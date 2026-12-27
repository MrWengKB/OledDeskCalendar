package com.oledcalendar

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.random.Random

/**
 * Single-activity host for the Minimal OLED Desk Calendar.
 *
 * Responsibilities:
 * - Locks orientation to landscape and enforces immersive full-screen mode.
 * - Requests [Manifest.permission.READ_CALENDAR] (no network permissions).
 * - Drives minute-aligned updates via Android's [Intent.ACTION_TIME_TICK] broadcast (zero polling).
 * - Evaluates [WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON] against the user's schedule.
 * - Observes [CalendarContract.CONTENT_URI] live while visible and refreshes on [onResume] + hourly fallback.
 */
class MainActivity : ComponentActivity() {

    private lateinit var settingsManager: SettingsManager
    private lateinit var calendarRepository: CalendarRepository
    private var sensorManager: SensorManager? = null
    private var lightSensor: Sensor? = null

    // Compose UI state
    private var settings by mutableStateOf(AppSettings())
    private var currentTime by mutableStateOf(LocalDateTime.now())
    private var monthCache by mutableStateOf<Map<YearMonth, MonthCalendarData>>(emptyMap())
    private var displayedYearMonth by mutableStateOf(YearMonth.now())
    private var availableCalendars by mutableStateOf<List<CalendarAccount>>(emptyList())
    private var hasCalendarPermission by mutableStateOf(false)
    private var batteryPercent by mutableStateOf<Int?>(null)
    private var isDarkEnvironment by mutableStateOf(false)
    private var showSettings by mutableStateOf(false)
    private var pixelShiftXDp by mutableFloatStateOf(0f)
    private var pixelShiftYDp by mutableFloatStateOf(0f)

    private var lastLoadedDate: LocalDate = LocalDate.now()
    private var calendarObserverRegistered = false
    private var systemReceiverRegistered = false
    private var lightSensorRegistered = false
    private var hasInitialLuxReading = false
    private var debouncedRefreshJob: Job? = null

    /**
     * Hardware ambient light sensor listener (zero permissions, ultra-low power).
     * Uses hysteresis (<= 5 lux enters night-red mode; >= 12 lux exits) to prevent flicker.
     */
    private val lightSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val lux = event.values.firstOrNull() ?: return
            val nextDark = when {
                !hasInitialLuxReading -> {
                    hasInitialLuxReading = true
                    lux <= DARK_LUX_ENTER_THRESHOLD
                }
                !isDarkEnvironment && lux <= DARK_LUX_ENTER_THRESHOLD -> true
                isDarkEnvironment && lux >= DARK_LUX_EXIT_THRESHOLD -> false
                else -> isDarkEnvironment
            }
            if (nextDark != isDarkEnvironment) {
                isDarkEnvironment = nextDark
                updateKeepScreenOn(LocalDateTime.now())
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val requestCalendarPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasCalendarPermission = granted
            if (granted) {
                registerCalendarObserverIfNeeded()
                refreshCalendarData()
            }
        }

    /**
     * Lightweight observer that reacts when Android's Calendar Provider writes newly synced events
     * (e.g., when the user briefly disables Airplane Mode from the quick settings shade).
     */
    private val calendarContentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            onChange(selfChange, null)
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            // Debounce burst writes during calendar sync into a single query.
            debouncedRefreshJob?.cancel()
            debouncedRefreshJob = lifecycleScope.launch {
                delay(500L)
                refreshCalendarData()
            }
        }
    }

    /**
     * Receives system minute ticks, clock/date changes, and battery updates while visible.
     * Uses Android's built-in ACTION_TIME_TICK so the app performs zero polling between minutes.
     */
    private val systemEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED -> handleTimeTick(forceCalendarCheck = intent.action != Intent.ACTION_TIME_TICK)

                Intent.ACTION_BATTERY_CHANGED -> updateBatteryFromIntent(intent)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        configureWindowForOled()

        settingsManager = SettingsManager(this)
        calendarRepository = CalendarRepository(contentResolver)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
        settings = settingsManager.loadSettings()
        hasCalendarPermission = checkCalendarPermission()

        applyWindowBrightness(settings.brightnessOverride)
        updateKeepScreenOn(LocalDateTime.now())

        if (!hasCalendarPermission) {
            requestCalendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
        }

        setContent {
            val oledDarkScheme = darkColorScheme(
                primary = Color(0xFFC62828),
                background = Color.Black,
                surface = Color(0xFF111111),
                onBackground = Color(0xFFE0E0E0),
                onSurface = Color(0xFFE0E0E0)
            )

            MaterialTheme(colorScheme = oledDarkScheme) {
                BackHandler(enabled = showSettings) {
                    closeSettings()
                }

                if (showSettings) {
                    SettingsScreen(
                        settings = settings,
                        availableCalendars = availableCalendars,
                        hasCalendarPermission = hasCalendarPermission,
                        onUpdateSettings = { updated ->
                            val calendarsChanged = updated.selectedCalendarIds != settings.selectedCalendarIds
                            settings = updated
                            settingsManager.saveSettings(updated)
                            applyWindowBrightness(updated.brightnessOverride)
                            updateKeepScreenOn(LocalDateTime.now())
                            if (calendarsChanged) {
                                refreshCalendarData()
                            }
                        },
                        onManualRefresh = { refreshCalendarData() },
                        onRequestCalendarPermission = {
                            requestCalendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                        },
                        onClose = { closeSettings() }
                    )
                } else {
                    CalendarScreen(
                        currentTime = currentTime,
                        monthCache = monthCache,
                        displayedYearMonth = displayedYearMonth,
                        settings = settings,
                        batteryPercent = batteryPercent,
                        hasCalendarPermission = hasCalendarPermission,
                        isNightRedMode = settings.nightRedModeEnabled && isDarkEnvironment,
                        pixelShiftXDp = pixelShiftXDp,
                        pixelShiftYDp = pixelShiftYDp,
                        onChangeDisplayedMonth = { targetMonth ->
                            displayedYearMonth = targetMonth
                            loadMonthIfNeeded(targetMonth)
                        },
                        onOpenSettings = {
                            showSettings = true
                            refreshCalendarData()
                        },
                        onRequestCalendarPermission = {
                            requestCalendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveMode()
        hasCalendarPermission = checkCalendarPermission()

        val now = LocalDateTime.now()
        currentTime = now
        applyWindowBrightness(settings.brightnessOverride)
        updateKeepScreenOn(now)

        registerSystemReceivers()
        registerCalendarObserverIfNeeded()
        registerLightSensor()
        refreshCalendarData()
    }

    override fun onPause() {
        super.onPause()
        debouncedRefreshJob?.cancel()
        unregisterLightSensor()
        unregisterCalendarObserver()
        unregisterSystemReceivers()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveMode()
        }
    }

    private fun closeSettings() {
        showSettings = false
        applyImmersiveMode()
        val now = LocalDateTime.now()
        currentTime = now
        applyWindowBrightness(settings.brightnessOverride)
        updateKeepScreenOn(now)
        refreshCalendarData()
    }

    private fun handleTimeTick(forceCalendarCheck: Boolean) {
        val now = LocalDateTime.now()
        val dateChanged = now.toLocalDate() != lastLoadedDate
        currentTime = now

        // Re-evaluate always-on screen schedule every minute.
        updateKeepScreenOn(now)

        // OLED burn-in protection: shift layout by -4dp..+4dp every 5 minutes.
        if (now.minute % 5 == 0) {
            pixelShiftXDp = Random.nextFloat() * 8f - 4f
            pixelShiftYDp = Random.nextFloat() * 8f - 4f
        }

        // Periodic fallback: refresh calendar once per hour, on midnight rollover, or on time/timezone change.
        if (dateChanged && displayedYearMonth == YearMonth.from(lastLoadedDate)) {
            displayedYearMonth = YearMonth.from(now.toLocalDate())
        }
        if (forceCalendarCheck || dateChanged || now.minute == 0) {
            refreshCalendarData()
        }
    }

    /**
     * Adds or clears [WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON] based on night (red) mode
     * and the user's weekday/weekend and start/end time schedule. Night (red) mode always stays
     * awake without dimming; outside both, Android naturally sleeps per system display timeout.
     */
    private fun updateKeepScreenOn(now: LocalDateTime) {
        val isNightRedActive = settings.nightRedModeEnabled && isDarkEnvironment
        if (isNightRedActive || settings.isWithinKeepAwakeSchedule(now)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun applyWindowBrightness(brightness: Float) {
        val params = window.attributes
        params.screenBrightness = brightness.coerceIn(
            AppSettings.MIN_BRIGHTNESS,
            AppSettings.MAX_BRIGHTNESS
        )
        window.attributes = params
    }

    private fun configureWindowForOled() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        applyImmersiveMode()
    }

    private fun applyImmersiveMode() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun checkCalendarPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun refreshCalendarData() {
        if (!checkCalendarPermission()) {
            hasCalendarPermission = false
            monthCache = emptyMap()
            availableCalendars = emptyList()
            return
        }

        hasCalendarPermission = true
        val selectedIds = settings.selectedCalendarIds
        val today = LocalDate.now()
        val todayMonth = YearMonth.from(today)
        val currentDisplayed = displayedYearMonth

        lifecycleScope.launch {
            val (calendars, loadedMap) = withContext(Dispatchers.IO) {
                val calList = calendarRepository.getAvailableCalendars()
                val monthsToLoad = linkedSetOf(todayMonth, currentDisplayed)
                val map = monthsToLoad.associateWith { ym ->
                    calendarRepository.getMonthData(selectedIds, ym)
                }
                calList to map
            }
            availableCalendars = calendars
            monthCache = loadedMap
            lastLoadedDate = today
        }
    }

    private fun loadMonthIfNeeded(yearMonth: YearMonth) {
        if (monthCache.containsKey(yearMonth) || !checkCalendarPermission()) return
        val selectedIds = settings.selectedCalendarIds
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                calendarRepository.getMonthData(selectedIds, yearMonth)
            }
            monthCache = monthCache + (yearMonth to data)
        }
    }

    private fun registerCalendarObserverIfNeeded() {
        if (calendarObserverRegistered || !checkCalendarPermission()) return
        try {
            contentResolver.registerContentObserver(
                CalendarContract.CONTENT_URI,
                true,
                calendarContentObserver
            )
            calendarObserverRegistered = true
        } catch (_: SecurityException) {
            calendarObserverRegistered = false
        }
    }

    private fun unregisterCalendarObserver() {
        if (!calendarObserverRegistered) return
        contentResolver.unregisterContentObserver(calendarContentObserver)
        calendarObserverRegistered = false
    }

    private fun registerSystemReceivers() {
        if (systemReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        val stickyBattery = ContextCompat.registerReceiver(
            this,
            systemEventReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        if (stickyBattery != null) {
            updateBatteryFromIntent(stickyBattery)
        }
        systemReceiverRegistered = true
    }

    private fun unregisterSystemReceivers() {
        if (!systemReceiverRegistered) return
        unregisterReceiver(systemEventReceiver)
        systemReceiverRegistered = false
    }

    private fun updateBatteryFromIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) {
            batteryPercent = ((level * 100f) / scale).toInt().coerceIn(0, 100)
        }
    }

    private fun registerLightSensor() {
        if (lightSensorRegistered) return
        val sensor = lightSensor ?: return
        hasInitialLuxReading = false
        lightSensorRegistered = sensorManager?.registerListener(
            lightSensorListener,
            sensor,
            SensorManager.SENSOR_DELAY_NORMAL
        ) == true
    }

    private fun unregisterLightSensor() {
        if (!lightSensorRegistered) return
        sensorManager?.unregisterListener(lightSensorListener)
        lightSensorRegistered = false
    }

    companion object {
        private const val DARK_LUX_ENTER_THRESHOLD = 5f
        private const val DARK_LUX_EXIT_THRESHOLD = 12f
    }
}
