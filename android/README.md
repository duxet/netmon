# netmon for Android

A native client for netmon's [API](../README.md#api), in Kotlin with Jetpack Compose and
Material 3. What it does for people is in the [main README](../README.md#android-app);
this is about working on it.

## Building

It needs JDK 17 or later and the Android SDK, with `ANDROID_HOME` set or `sdk.dir` in
`local.properties`. The Android Gradle plugin installs the SDK platform it compiles
against (37) once the SDK's licenses are accepted (`sdkmanager --licenses`).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit tests, on the JVM
./gradlew lintDebug
./gradlew installDebug         # onto a connected phone or emulator
```

Debug builds are `io.github.duxet.netmon.debug`, so they install next to a release.
Releases take netmon's version, `-PnetmonVersion=1.2.3`, whose version code is 10203;
other builds are `dev`. Release builds are minified with R8, and signed when
`NETMON_ANDROID_KEYSTORE`, `NETMON_ANDROID_KEYSTORE_PASSWORD`, `NETMON_ANDROID_KEY_ALIAS`
and, if it differs, `NETMON_ANDROID_KEY_PASSWORD` name a key; see
[Releasing](../README.md#releasing).

To try it against a netmon on your computer from the emulator, give it the address
`10.0.2.2`, which is the computer's `localhost`.

## How it is made

- `data/`: the API's models (`Models.kt`, named as in `api/dto.go`), the client
  (`NetmonApi.kt`, OkHttp and kotlinx.serialization), the settings (DataStore, with the
  token encrypted by a keystore key in `SecretBox.kt`) and the cookie jar that shares the
  WebView's cookies, where signing in leaves netmon's session.
- `model/`: what the pages show, worked out from the API's answers. `TrafficSeries.kt`,
  `Live.kt` and the device and flow helpers are ports of `client/src/lib/timeseries.ts`,
  `live.ts` and `network.ts`, so that both show the same numbers: change them together.
- `ui/`: a page per destination, each with its ViewModel. `Loader` loads a page's data
  for the time range, again every minute while it is visible, and keeps what it showed
  while it loads again. Charts are drawn on a `Canvas`.
- `notifications/`: the WorkManager job that checks for firing alerts.

The app targets API 36: apps that target 37 need the `ACCESS_LOCAL_NETWORK` permission
to reach the local network, so moving to 37 means asking for it.
