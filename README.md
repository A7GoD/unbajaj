# Unbajaj v2

[Download the Android APK](https://github.com/A7GoD/unbajaj/releases/latest/download/unbajaj-v2.apk)

A standalone Android companion for forwarding Google Maps directions to a
Pulsar N250 instrument cluster over Bluetooth LE. No Bajaj account, registration,
or internet permission. Google Maps handles routing on the phone.

## First ride

1. Install the APK on Android 13 or newer. Disconnect other apps using the bike.
2. Turn on the ignition. Tap **Find bike**, allow Nearby devices, select your
   cluster and accept Android's pairing prompt if shown.
3. While parked, use **Test display** with Maps navigation stopped. Look for
   a left turn in 200 m, followed by a clear display after six seconds.
4. Grant **Unbajaj v2** notification access and start a route in Google Maps.
   The app remembers the selected bike and retries lost connections until
   you tap **Disconnect**.

The listener filters for Google Maps. The selected Bluetooth address and name
are saved locally. The app does not save routes or notification text.

## Compatibility

Designed for the 2026 Pulsar N250 and English Maps instructions. The parser
supports initial compass headings and text maneuvers with distances.

| Maps instruction | v2.0 support |
| --- | --- |
| Straight, left, right, slight or sharp turns | Yes, for recognized English text |
| U-turn, merge, keep or bear left/right | Yes, for recognized English text |
| Y-fork | Keep arrow for “keep left/right”; no dedicated fork symbol |
| Roundabout and numbered exits | No |
| Dedicated ramp or exit arrows | No |
| Direction shown only as an image | No |

Bluetooth acknowledgement does not
confirm that the cluster displayed the turn. Verify the display while parked.

## Build on Windows

Requires Python 3.10+, JDK 21 (Android Studio's bundled JBR works), Android SDK
Platform 34 and Build Tools 36.0.0. Set `JAVA_HOME` and `ANDROID_HOME` if using
nonstandard locations.

```powershell
python build.py
```

The script runs parser and packet tests, builds `unbajaj-debug.apk`, then checks
its signature and alignment. It creates a local signing key in `.local/`.
Local builds cannot update the published APK because their signatures differ.
For release builds, `UNBAJAJ_SIGNING_DIR` points to a directory containing
`unbajaj.p12` and a `password` file.

Independent project, unaffiliated with Bajaj Auto or Google.
