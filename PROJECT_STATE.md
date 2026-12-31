# ⏰ Fo2 (Alarm App) - Project Architecture & State Ledger

> **Last Updated:** November 11, 2026  
> **Current Version:** `1.0.8` (`versionCode = 9`, `versionName = "1.0.8"`)  
> **Target OS:** Android 15/16 (API 35+) | **Min SDK:** Android 12 (API 31)  
> **GitHub Repository:** `https://github.com/omar15912007-hash/Fo2-alarm`  
> **Developer:** Egyptian Developer 🇪🇬

---

## 🛠️ Local Environment & Build Paths

- **Workspace Directory:** `F:\made alarm`
- **Compiled Output APK:** `F:\made alarm\Alarm.apk` (~57.7 MB Release APK, reduced from 105.6 MB)
- **Local MinGit Tool:** `F:\mingit\cmd\git.exe`
- **Java Home:** `F:\android studio\jbr`
- **Android SDK Path:** `F:\android studio2` (Configured in `F:\made alarm\local.properties`)
- **Build Command:**
  ```cmd
  set JAVA_HOME=F:\android studio\jbr
  gradlew.bat assembleDebug
  ```

---

## 🚀 Key Modules & Architecture

1. **Service Layer (`com.fajralarm.app.service`):**
   - [`AlarmService.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/service/AlarmService.kt): Strict 3-step lifecycle teardown:
     1. Stop audio playback & release `MediaPlayer`.
     2. Release CPU `WakeLock` safely.
     3. Call `stopForeground(STOP_FOREGROUND_REMOVE)` and `stopSelf()`.

2. **Receiver Layer (`com.fajralarm.app.receiver`):**
   - [`AlarmReceiver.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/receiver/AlarmReceiver.kt): Exact alarm delivery via `AlarmManager.setAlarmClock`.
   - [`WakeUpCheckReceiver.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/receiver/WakeUpCheckReceiver.kt): Follow-up wake-up check defaulted to `OFF`. Shows a high-priority heads-up notification with interactive `"I'm Awake"` button before sounding the siren. Features distinct, cancellable request codes for check, confirm, and timeout.
   - [`AlarmScheduler.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/receiver/AlarmScheduler.kt): Schedules and cancels alarms with `FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE`.

3. **Data Layer (`com.fajralarm.app.data`):**
   - [`AlarmModel.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/data/AlarmModel.kt): Data models for alarms, missions, and preferences.
   - [`AlarmRepository.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/data/AlarmRepository.kt): Local persistence via SharedPreferences/JSON. No mock seed alarms (clean `emptyList()` for new users). Tracks `hasCompletedOnboarding`.

4. **UI Layer (`com.fajralarm.app.ui`):**
   - [`MainActivity.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/MainActivity.kt): Navigation, FTUX onboarding bottom sheet/modal, and interactive empty state (`+ Create Your First Alarm`).
   - [`AlarmEditorScreen.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/ui/screens/AlarmEditorScreen.kt): Decoupled 3D haptic wheel picker, single-line stabilized label input without typing vibrations, repeat day chips, and presets.
   - [`SoundPickerSheet.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/ui/screens/SoundPickerSheet.kt): Rigid 64dp card height with unified horizontal PLAYING pill and stop icon. Concurrency control and audio release on dismiss.
   - [`MissionsPreviewTab.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/ui/screens/MissionsPreviewTab.kt): Flexbox weights, 76dp action buttons, balanced typography, and 120dp bottom scrolling clearance.
   - [`GlobalSettingsTab.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/ui/screens/GlobalSettingsTab.kt): Anti-cheat switches, quick mutes, mission inactivity limits, and permission deep links.

5. **Updater Engine (`com.fajralarm.app.updater`):**
   - [`AppUpdateManager.kt`](file:///f:/alarmy/app/src/main/java/com/fajralarm/app/updater/AppUpdateManager.kt): GitHub OTA auto-updater checking `update_manifest.json`.
   - `update_manifest.json`: Configured for v1.0.1 download from GitHub releases.

---

## 📦 GitHub Release History

- **v1.0.0 (Archived Base):** Initial release.
- **v1.0.1:** Comprehensive QA overhaul, phantom ringing fix, FTUX, empty state UI, ringtone 64dp pill.
- **v1.0.2:** Repeating alarm persistence fix, notification/ringing refinements.
- **v1.0.3:** Calibrated 3D icon safe-zone & 4x supersampled mipmaps + transparent in-app `app_logo.png` + monochrome `ic_stat_alarm.xml`, removed unused CameraX/MLKit bloat, fixed Snooze/Next Alarm/Preview/WalkSteps/Button interaction bugs, real streak computation, and unit test suite (`AlarmLogicTest`).
- **v1.0.4:** Fixed Wake-Up Check to display a full-screen on-display countdown UI (`WakeUpCheckScreen`) with `AlarmManager.setAlarmClock` and an interactive `"I'm Awake! (أنا صاحي)"` button, eliminated infinite 1-minute alarm re-trigger loops, fixed `PARTIAL_WAKE_LOCK` crash, resolved watchdog race condition on alarm dismissal (`AlarmService.stopAlarmNow`), and overhauled the Permissions Checklist & FTUX Onboarding with `PermissionStatusHelper` + multi-stage reactive state refresh.
- **v1.0.5:** Full Alarmy dark-mode UI layout, removed 12 musical/unused audio files leaving 17 non-musical built-in ringtones, added `SoundCatalog` with custom device ringtone import/delete (`MP3/M4A/WAV/OGG`), Typing Mission overhaul (live per-character highlight, anti-paste, `adjustResize`), and fixed core bugs across `AlarmService`, `WakeUpCheckReceiver`, `AlarmRingingActivity`, `AlarmAccessibilityService`, `WheelTimePicker`, all 6 mission views, and `GlobalSettingsTab`.
- **v1.0.6:** Switched the UI theme to deep Black & Electric Blue (`#0A0C12` / `#131722` / `#2979FF` / `#38BDF8`) and replaced stacked AM/PM buttons in `WheelTimePicker` with an aligned scrollable/tappable `AM`/`PM` `FiniteWheel` inside the unified `60dp` selection frame.
- **v1.0.7:** Overhauled Wake-Up Check end-to-end (persisted `PendingWakeUpCheck` across reboots/updates, DND-bypassing alarm notification channel `v4`, per-alarm notification IDs, wall-clock synced countdown, active-ringing & stale-timeout guards, live main-screen banner with `"I'm Awake"`, and 15s preview button in `AlarmEditorScreen`). Fixed `AlarmRingingActivity.onNewIntent` progress wipeout, `MissionType.NONE` `LaunchedEffect`, `AlarmService` fade/vibrate/stop races, `AlarmAccessibilityService` extra forwarding, `Shake`/`Walk`/`Squat`/`MemoryMatrix`/`Typing` mission edge cases, `AppUpdateManager` HTTPS/redirect/throttled atomic downloads, year-boundary `Tomorrow` formatting, and `HistoryStatsTab` streak icon.
- **v1.0.8 (Current Flagship):** Added mandatory, crystal-clear Android 13+ `RestrictedSettingsGateScreen` (with `requireRestrictedSettingsGate` toggle in Settings, default `true`), fixed **Prevent Uninstall (Device Admin)** activation (`ACTION_ADD_DEVICE_ADMIN` without `FLAG_ACTIVITY_NEW_TASK`, `force-lock` policy XML, receiver `label`/`description` + `onDisableRequested`, direct switch inside `Anti-Cheat`), hardened `AlarmAccessibilityService` against `DeviceAdmin`/`Uninstall`/`com.miui.securitycenter`, crafted a new Black & Electric Blue Swiss horological twin-bell logo & adaptive icons via **VectorCraft + PhotoCraft**, and completed a `frontend-design` + `unslop-ui` (`--surface`) polish pass across all screens.
