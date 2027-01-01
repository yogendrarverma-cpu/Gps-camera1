# GPS Camera (Android)

A native Android camera starter project. It captures a full-resolution CameraX photo, burns a date/time + latitude/longitude + accuracy watermark into the JPEG, writes GPS coordinates into EXIF, and saves the result to `Pictures/GPS Camera`.

## Build APK

1. Install Android Studio (current stable) with Android SDK Platform 35 and Android SDK Build-Tools.
2. Open this folder (`GPSCamera`) in Android Studio.
3. Allow Gradle sync and dependency downloads.
4. Select **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. The debug APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

Or from a terminal with JDK 17+ and Android SDK configured:

```bash
gradle assembleDebug
```

## Notes

- Camera and location permissions are requested at first launch.
- GPS can take time to obtain a fix. A photo taken before a location fix is clearly marked as not location verified and will not get EXIF GPS coordinates.
- For best accuracy, enable device Location and capture outdoors with a clear sky view.
- The app currently uses device GPS/network location providers and does not require a map API key or internet connection for coordinates.
- Address reverse-geocoding, front-camera selection, zoom/flash controls, and in-app gallery are not included in this first build.
