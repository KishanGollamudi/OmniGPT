# OmniGPT Android

The client defaults to `https://omnigpt-flqo.onrender.com`. Change the Server URL on the sign-in screen for local testing; Android Emulator users can typically reach a host machine at `http://10.0.2.2:8000`.

Build and test from this directory:

```sh
./gradlew lint testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. The `Android debug APK` GitHub Actions artifact contains the same APK and includes these install instructions in its workflow summary.
