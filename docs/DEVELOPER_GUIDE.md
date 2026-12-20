# INAIR OS Toolkit Developer Guide

[README](../README.md) · [Build instructions](BUILDING.md) · [User guide](USER_GUIDE.md) · [Release instructions](RELEASING.md)

You can build Toolkit, explore its settings and run emulator checks without an INAIR Pod or the project’s signing key. For a first change, pick a setting you can see in the app and follow it through the code.

[Follow a setting](#follow-a-setting-through-the-app) · [Find a feature](#find-the-code-behind-a-feature) · [Run a check](#run-a-focused-check) · [Submit a change](#before-opening-a-pull-request)

## Start with a working build

1. Fork the repository, clone your fork and open the folder containing `settings.gradle` in Android Studio.
2. Follow the [build instructions](BUILDING.md#requirements) to install Java 17, the Android SDK, NDK and CMake. Use the Gradle wrapper included in the repository.
3. Build the app and its test APK with `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest`. On Windows, use `.\gradlew.bat` in place of `./gradlew`.

Your local build uses your own debug key. Start on a disposable emulator to keep your installed copy and its data intact. If you distribute a fork, follow the [release instructions](RELEASING.md) and keep your signing key private.

## Follow a setting through the app

Try **Draw strictness**. It controls how closely a drawing must match a saved gesture. In Android Studio, press **Shift** twice and search for the class or method names below.

1. **Find the control.** `DrawSettingsActivity` builds the **Gesture detection** control. It translates the selected position into a strictness value before calling `DrawGestureStore.setStrictness()`. The position on screen and the saved value can differ.
2. **Read the saved value.** `DrawGestureStore.strictness()` handles missing or invalid values. Its `resetSettings()` method resets matching and display preferences while keeping recorded gestures.
3. **Follow the behavior.** `DrawModeController` reads the setting and passes it to `DrawGestureMatcher.match()`. `DrawGesturesActivity` also uses it when testing gestures. Check both paths if you change how matching works.
4. **Check search and backups.** Search for `Draw strictness` in `SettingsSearch` and `AllSettingsCatalog`. Then find `KEY_STRICTNESS` in `SettingsBackup` to see which values a backup can restore.

For a small first contribution, try a new search phrase for this setting. Check that it opens **Gesture detection** from both the home screen search and **All settings**. Existing search terms should still work.

## Find the code behind a feature

Most app classes live in `app/src/main/java/app/inairos/toolkit/`. Activities build much of the interface in Java. Start with `MainActivity` for the home screen and `ToolkitApplication` for app initialization.

### Shizuku, Root and the running service

`ControlOverlayService` coordinates the foreground service, gesture feedback and shortcuts. `ControllerServiceSession` keeps a late callback from an earlier stop request from shutting down a newly started session.

`PrivilegeBridge` connects the app to the privileged helper. Shizuku binds `PrivilegedUserService` as a user service. The direct Root path uses `DirectRootService` to create the same helper. When a feature fails under only one access method, check its connection and authorization first.

- `IPrivilegedService.aidl` defines requests to the helper. `IGestureEventCallback.aidl` carries events back. Both are under `app/src/main/aidl/app/inairos/toolkit/`.
- Preserve the helper’s caller checks in `HelperCallerGate`. Append new Binder methods so existing calls keep their order. When changing the privileged service, increment `versionCode` in `app/build.gradle` so Toolkit can replace an older running helper.

### Gestures, buttons and voice

- **Draw.** `RawPodInputController` handles Pod input. Stroke callbacks reach `ControlOverlayService`, which passes them to `DrawModeController`. Check the live preview separately from the action that runs on release.
- **Home and touch edges.** `ButtonRemappingActivity` and `DrawGesturesActivity` share `ShortcutActionChoices` and `ShortcutActionMenu`. The picker shows choices. Each activity owns its saved assignments. When adding an action, check availability and execution in Single-window and Multi-window, in both 2D and 3D.
- **Voice.** Start with `VoiceCommands.match()` for phrase recognition and `VoiceCommandSession` for execution. Use **Test a command** to check a phrase without running its action.

### Automations and displays

- `PerAppAutomationsActivity` edits rules. `PerAppAutomationSettings` stores separate choices for each window mode. For unexpected timing, follow task changes from `WindowTaskObserver` into `PrivilegedUserService`. Check `AutomationRuns` before changing how delayed steps are canceled or restarted.
- For a display being plugged in or unplugged, start with `ConnectAutomation` and `DisconnectAutomation`. For the **Window & Display** popup, start with `DisplayModePanel` and `WindowSceneControl`. Check which display is connected. XR glasses and HDMI displays offer different controls.

### Pod widgets and native code

`PodWidgetDeckActivity` shows the deck on the Pod. `WidgetDeckSettingsActivity` configures it. `WidgetNavigationSettings` manages changes to navigation. Keep the IDs in `WidgetPages` stable so a saved shortcut still opens the same page after an update.

The C sources and `CMakeLists.txt` live in `app/src/main/cpp/`. Start with `NativeInputGrab` for the input library or `UvcStream` for USB camera streaming.

## Run a focused check

Use a disposable Android 15 (API 35) SDK emulator. Some tests change preferences or display settings. With only that emulator connected, follow the [test setup](BUILDING.md#tests) to install both APKs. Run this settings search check on one line.

```sh
adb -e shell am instrument -w -e settingsSearch 1 app.inairos.toolkit.test/app.inairos.toolkit.SettingsDesignInstrumentation
```

Look for `result=PASS` and a count of settings search checks. If the check fails, start with the first failing label or destination in the output. The runner calls `SettingsSearchChecks`. Other runners are listed in `app/src/androidTest/AndroidManifest.xml`, with their code under `app/src/androidTest/java/app/inairos/toolkit/`.

## Before opening a pull request

- Describe the original behavior, your change and how to reproduce it. List what you tested on an emulator and what you verified on a Pod. Flag anything that still needs hardware.
- For a saved setting, check fresh defaults, upgrades, both searches and [backup, restore and reset](USER_GUIDE.md#settings-backup-and-restore). Keep credentials and device-specific data out of portable backups.
- Run `./gradlew :app:lintDebug` and the relevant checks. For a bug fix, show how the same check behaves before and after the change.
- Update the [user guide](USER_GUIDE.md) for visible changes. Include [attribution](../THIRD_PARTY_NOTICES.txt) for new dependencies or [assets](ASSETS.md). Remove personal details from screenshots and logs. [Report security issues privately](../SECURITY.md).
