# Building INAIR OS Toolkit

## Requirements

- Java 17
- Android SDK Platform 35
- Android NDK 27.0.12077973 and CMake 3.22.1 (Gradle builds the two native libraries, for the
  Pod's buttons and trackpad and for the USB camera, from `app/src/main/cpp`)

Android Studio can install the SDK, NDK and CMake from its SDK Manager.

## Build

```sh
./gradlew :app:assembleDebug      # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:bundleDebug        # bundle: app/build/outputs/bundle/debug/app-debug.aab
./gradlew :app:lintDebug          # lint report: app/build/reports/lint-results-debug.html
```

On Windows use `gradlew.bat`. The first run downloads Gradle 9.5.1.

Debug builds keep Toolkit's diagnostic logging on and are signed with your local debug key.
They are not debuggable, so an ADB session can't run code as Toolkit (in Root mode that would
mean running as root).

## Tests

The checks in `app/src/androidTest` are instrumentation runners that run on an Android 15
(API 35) emulator. Build and install both APKs, then run a runner with `am instrument`:

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e fixture fixes988 \
    app.inairos.toolkit.test/app.inairos.toolkit.PopupPolishInstrumentation
```

Each runner class says which arguments it takes. Some checks change the emulator's settings
(display size, accessibility, installed test apps), so use an emulator you keep for testing,
not a phone you use. Nothing in the tests needs a real Pod.

## Release builds

See [RELEASING.md](RELEASING.md).
