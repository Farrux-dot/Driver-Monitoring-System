# Android Toolchain Foundation

Milestone 1 establishes a minimal native Android project without camera,
MediaPipe, driver-state, risk, alert, or logging features.

## Verified local installation

The Windows development machine is configured with:

- Android Studio Rabbit 1 (2026.2.1): `D:\Android\Studio\android-studio`
- bundled JetBrains Runtime / JDK 25.0.3
- Android SDK: `D:\Android\Sdk`
- Android SDK Platform 37.0, revision 2
- Android SDK Build Tools 36.0.0
- Android SDK Platform Tools 37.0.1
- Gradle 9.6.0 wrapper with a pinned SHA-256 checksum
- Gradle cache: `D:\Android\GradleUserHome`
- Android project: `android\`

The following user environment variables point to D: and become visible after
opening a new PowerShell window:

- `JAVA_HOME=D:\Android\Studio\android-studio\jbr`
- `ANDROID_HOME=D:\Android\Sdk`
- `ANDROID_AVD_HOME=D:\Android\Avd`
- `GRADLE_USER_HOME=D:\Android\GradleUserHome`

The SDK path is also stored locally in `android\local.properties`. That file is
ignored by Git because every developer or build machine may use a different SDK
location. The Android tools and caches are not part of the repository and do
not affect its portability.

## Project versions

- Android Gradle Plugin 9.4.0
- Kotlin and Compose compiler plugin 2.4.10
- Compose BOM 2026.09.00
- minimum Android API 26
- target Android API 37
- Java language level 17

## Open the project

Open the `android` directory in Android Studio, not the repository root. Android
Studio uses its bundled JDK and reads `local.properties` automatically.

## Command-line verification

Open a new PowerShell window, then run from the repository root:

```powershell
cd "D:\Github\Driver Monitoring System\android"
.\gradlew.bat testDebugUnitTest assembleDebug
```

The debug APK is generated at:

```text
android\app\build\outputs\apk\debug\app-debug.apk
```

The first build downloads pinned Gradle and Maven dependencies. Later builds
reuse the Gradle cache on D:.

## Verification result

The Android unit test and debug APK build completed successfully. The existing
desktop suite also remained green with 66 passing Python tests.

No physical Android device was connected. Emulator runtime validation was not
completed because the emulator and system-image download was impractically slow
on the available connection. This is a validation limitation, not a source-code
or disk-layout failure. A physical Android device is preferred for later camera
and performance testing.

## Scope boundary

The Milestone 1 screen confirms that the Android build toolchain works. It does
not request camera permission and does not contain CameraX, MediaPipe, facial
landmark, DMS feature, risk, alert, or session-logging code.
