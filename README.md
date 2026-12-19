# Unbajaj v2

[Download the Android APK](https://github.com/A7GoD/unbajaj/releases/latest/download/unbajaj-v2.apk)

Version 2.2.0

A standalone Android companion for forwarding Google Maps directions to a
Pulsar N250 instrument cluster over Bluetooth LE. No Bajaj account, registration,
or internet permission. Google Maps handles routing on the phone.

## First ride

1. Install the APK on Android 13 or newer. Disconnect other apps using the bike.
2. Turn on the ignition. Tap **Find bike**, allow Nearby devices, select your
   cluster and accept Android's pairing prompt if shown.
3. While parked, use the navigation simulator (choose one scenario or run all).
   Its distance counts down 200 → 100 → 50 metres. It stops if you exit the
   simulator or start live Maps navigation.
4. Grant **Unbajaj v2** notification access and start a route in Google Maps.
   The app remembers the selected bike and retries lost connections until you
   tap **Disconnect**.

## Automatic bike connection

Opt in using the automatic connection setting for a saved bike, which may
already be bonded. Android will ask you to confirm a Companion Device
association while the cluster is advertising; Nearby devices and system
companion permissions are required.
Location services may also need to be enabled during association. Android
detects the bike's Bluetooth presence, not its ignition state. No internet or
separate account is required. Disconnect pauses automatic connection until the
bike disappears and returns; turn the automatic setting off to disable it.

The optional navigation-arrow blink setting may blink the arrow under 100 m
when supported. It is not a road indicator or handlebar turn signal.

The listener filters for Google Maps. The selected Bluetooth address and name
are saved locally. The app does not save routes or notification text.

## Compatibility

Designed for the 2026 Pulsar N250 and English Maps instructions. The parser
supports initial compass headings and text maneuvers with distances. Except for
an initial heading, a recognizable next distance is required. If Maps resources
are unavailable, text parsing remains available. The phone screen does not need
to stay on.

Version 2.2 locally reads installed Google Maps SVG resources through a narrow
package-visibility query and compares their bitmap alpha masks. Bitmap matching
itself requires no additional permissions. Version 2.2 declares Android
companion presence and foreground service permissions for automatic connection.
It bundles no Maps assets and uses no internet. Shared or ambiguous icons have
limited coverage; English guidance is preferred to disambiguate forks and
ramps. This is not full maneuver coverage.

| Maps instruction | v2.2 support |
| --- | --- |
| Straight, left, right, slight or sharp turns | Yes, for recognized English text |
| U-turn, merge, keep or bear left/right | Yes, for recognized English text |
| Y-fork and ramps | Some icons may be shared or ambiguous; English guidance helps distinguish forks and ramps |
| Roundabout | Clockwise/counterclockwise and angle can be read from a recognizable icon; numbered exit comes from text |
| Direction shown only as an image | Limited to recognizable, unambiguous Maps icons |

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

Optional developer check on Windows, using a locally pulled Maps base APK
(the APK and its assets are not shared):

```powershell
python tests/check-device.py path-to-maps-base.apk --serial SERIAL
```

Add `--independent` to use PyMuPDF for independent SVG rendering.

Independent project, unaffiliated with Bajaj Auto or Google.
