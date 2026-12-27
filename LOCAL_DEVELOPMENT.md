# ServiceApp Android — temporary local development

Repository: https://github.com/ServiceAppmobi/2026.10.10-Android-ServiceApp
Branch for temporary setup: `ops/temporary-local-dev-20261225`

## Requirements on the Mac
- Android Studio (includes Android SDK Manager and emulator tools).
- JDK 17 (the repository's GitHub Actions build uses Temurin 17).
- Android SDK platform/build tools required by the project.
- Git.

## Clone and open
```bash
git clone https://github.com/ServiceAppmobi/2026.10.10-Android-ServiceApp.git
cd 2026.10.10-Android-ServiceApp
git fetch origin
git switch ops/temporary-local-dev-20261225
```

Open the **android-app** directory in Android Studio. Use the checked-in Gradle wrapper; do not upgrade Gradle or Android Gradle Plugin as part of environment setup.

## Build and run unit tests
```bash
cd android-app
chmod +x gradlew
./gradlew assembleProductionDebug testProductionDebugUnitTest --no-daemon
```

The debug APK is expected under:
`android-app/app/build/outputs/apk/production/debug/`

## Install on a connected Android phone
Enable Developer options and USB debugging on the phone, connect it to the Mac, approve the computer on the phone, then:
```bash
adb devices
adb install -r app/build/outputs/apk/production/debug/*.apk
```

Alternatively, open the project in Android Studio and use Run on the selected device/emulator.

## Safety
- Do not create, rotate, or replace any Play signing keys.
- Do not commit keystores, `Sign.properties`, API keys, Firebase secrets, or local configuration.
- Keep the existing shared WebService endpoint unchanged. If AWS is unavailable, UI and isolated tests can continue, but backend-dependent flows require an available backend or explicitly configured test doubles.
- This local guide does not deploy anything to AWS or Google Play.
