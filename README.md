# Calendar Alarm

An Android app written 100% in Kotlin that monitors Google Calendar on the device via Android's **Calendar Provider API** and triggers **Google Clock-style alarms** on the Alarm audio channel (`AudioAttributes.USAGE_ALARM`).

## Key Features
- **Rule-based event title matching**: Supports `Contains`, `Regex`, `Starts with`, and `Exact match` with priority ordering (top-most matching rule wins) and live preview of matching upcoming events.
- **Event description `Alarm` directives**: For events owned by you, adding a line starting with `Alarm` (case-insensitive) in the description creates an alarm using global defaults and overrides any matching title rule. Optional inline overrides are supported, e.g. `Alarm 5m Notification 1h Snooze 10m Ringtone Blue Moon` (`lead`/`before`, `notification`/`notify`/`notif`/`pre` with duration or `off`/`none`, `snooze`, `ringtone`/`tone`/`sound`).
- **Per-rule overrides & global defaults**: Configure default reminder lead time, alarm ringtone (`TYPE_ALARM`), pre-alarm notification time, and snooze length globally, and optionally override any of them per rule.
- **Smart calendar filtering**:
  - Automatically ignores **all-day events** even if they match a rule.
  - Automatically ignores events where you **RSVP'd No** (declined) or cancelled events.
  - Defaults to all visible Google Calendar accounts (`com.google`) with a Settings picker to toggle specific Google or non-Google calendars.
- **Automatic update & recurrence tracking**:
  - Mirrors recurring event rules natively via `CalendarContract.Instances` over a rolling lookahead window (preserving single-instance edits, deletions, and DST shifts).
  - Detects calendar updates via `WorkManager` `ContentUriTrigger`, an in-process `ContentObserver`, periodic sync, and system boot/time/timezone receivers.
- **Pre-alarm notice with one-tap snooze & cancel**: Posts a notification ahead of the alarm trigger time with **Snooze** (delays the alarm by the alarm's snooze override or global snooze setting) and **Cancel alarm** actions for that specific occurrence without affecting other occurrences.
- **Google Clock-style ringing UX**: Full-screen lock-screen `AlarmRingingActivity` with a pulsing slide-to-snooze / slide-to-stop pill, accessible buttons, gradual volume crescendo, alarm-channel vibration, and heads-up notifications when unlocked.

## Tech Stack
- Kotlin 2.0 + Gradle Kotlin DSL (`*.gradle.kts`, Version Catalog)
- Jetpack Compose + Material 3 (Dynamic Color + Google Clock-inspired dark theme)
- Koin (`koin-android`, `koin-androidx-compose`, `koin-androidx-workmanager`, `koin-test`)
- Room + Jetpack DataStore + WorkManager + AlarmManager (`setAlarmClock`)

## Building

Ensure your Android SDK is available at `~/Android/Sdk/` (or set `sdk.dir` in `local.properties` / `ANDROID_HOME`):

```bash
./gradlew testDebugUnitTest assembleDebug lintDebug
```
