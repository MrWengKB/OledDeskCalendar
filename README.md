# Minimal OLED Desk Calendar (Android)

An ultra-low-power, offline-first landscape desk calendar designed to repurpose an old OLED Android phone during office hours.

## Key Features
- **Strictly Offline**: Only requests `android.permission.READ_CALENDAR` (no `INTERNET` permission). Reads directly from Android's local `CalendarContract.Instances` provider.
- **True OLED Black (`#000000`)**: Minimalist 50/50 landscape split-screen layout with a bold static `HH:MM` digital clock on the left, a compact monthly calendar on the top-right, and color-coded agenda cards on the bottom-right.
- **Chinese Lunar Calendar & 24 Solar Terms (农历 / 二十四节气)**: Displays 2-character Chinese lunar dates stacked vertically beside each date using Android's built-in ICU `ChineseCalendar` and offline astronomical solar longitude calculation (节气 replaces the lunar date; 初一 displays the lunar month name).
- **Tap-to-View Agenda**: Dates with events show a subtle indicator dot; tapping any event date displays that day's color-coded events immediately.
- **Automatic Night-Red Mode**: Uses the phone's hardware ambient light sensor (`Sensor.TYPE_LIGHT`, zero extra permissions) to turn all non-black UI elements into pure OLED red (`G = 0, B = 0`) in dark rooms.
- **Zero-Polling Efficiency**: Updates strictly on Android's `ACTION_TIME_TICK` minute boundary, refreshes on `onResume`, reacts live via `ContentObserver` when the OS syncs calendars, and includes an hourly fallback.
- **Burn-In Protection**: Randomly shifts the root layout by `-4dp` to `+4dp` every 5 minutes.
- **Always-On Schedule**: Automatically toggles `FLAG_KEEP_SCREEN_ON` based on configurable start/end times and a weekday-only / weekend toggle.
- **Hidden Settings**: Double-tap or press-and-hold the digital clock for 2 seconds to configure calendars, always-on hours, weekend mode, 12/24h format, week start day, night-red mode, and app-window brightness (`1%`–`50%`).

## Building
1. Open `OledDeskCalendar` in **Android Studio** (JDK 17) or build from CLI:
   ```bash
   ./gradlew assembleDebug
   ```
2. Install `app/build/outputs/apk/debug/app-debug.apk` on your Android 8.0+ (API 26+) OLED device.
