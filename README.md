# Unbajaj v2

[Download the Android APK](https://github.com/A7GoD/unbajaj/releases/latest/download/unbajaj-v2.apk)

Version 2.4.0 · [Changelog](CHANGELOG.md)

A standalone Android companion for forwarding Google Maps directions to a
Pulsar N250 instrument cluster over Bluetooth LE. No Bajaj account or registration.
Google Maps handles routing on the phone. Unbajaj uses the internet only for
app updates.

## First ride

1. Install the APK on Android 13 or newer. Disconnect other apps using the bike.
2. Turn on the ignition. Tap **Find bike**, allow Nearby devices, select your
   cluster and accept Android's pairing prompt if shown.
3. While parked, use the navigation simulator (choose one scenario or run all).
   Turn distances count down 200 → 100 → 50 metres. Choose **Destination
   reached** to test the cluster's arrival animation. Playback stops if you exit the
   simulator or start live Maps navigation.
4. Grant **Unbajaj v2** notification access and start a route in Google Maps.
   Unbajaj sends ETA (arrival time) and ETD (remaining route distance) when
   available from Maps. The [standard N250 JR34 manual, p. 15](https://cdn.bajajauto.com/-/media/assets/bajajauto/customer-service/owners-manual/owners-manual-pdf/owner-manual-pdf-2026/pulsar-n250.pdf#page=15)
   lists both on the information display. ETA uses the arrival clock time in
   the notification. ETD uses the route summary distance or, for Maps progress
   notifications with metre counts, total distance minus distance travelled.
   Near-turn estimated distances use the last known distance for
   that same maneuver and route progress; they are estimates, not live telemetry.
   The app remembers the selected bike and retries lost connections until you
   tap **Disconnect**.

## App updates

When you open the dashboard, Unbajaj checks GitHub Releases at most once
every 24 hours. It skips the check offline and does not schedule background
wakeups. The request sends no bike, route, notification or diagnostic data.
Allow notifications to see update alerts. Open **Settings → Updates** to
disable automatic checks or check manually.

Tap **Download** to fetch an update. Unbajaj verifies the APK's SHA-256,
package name, version and signing certificate. Disconnect the bike before
installing. Android may ask you to allow installs from Unbajaj; you still
confirm each update in the system installer. If your current version predates
2.4.0, install the first update from GitHub manually.

## Home screen and automation

Pair the bike in Unbajaj first. Long-press an empty area on the home screen,
choose **Widgets → Unbajaj v2 → Bike connection**, then resize the widget
between 1×1 and 2×1. Tap **Cancel** to stop a connection attempt.

Long-press the Unbajaj app icon for **Connect** and **Disconnect**. On
supported launchers, drag either shortcut onto the home screen. Repeating
an action keeps the requested state. Disconnect uses the same auto-connect
pause as the dashboard.

- **Samsung Modes and Routines:** In a routine's **Then** section, choose
  **Apps → Open an app or do an app action**. Look for Unbajaj's **Connect**
  or **Disconnect** action. Availability depends on the One UI version and
  launcher; opening the main app alone does not run a shortcut.
- **Tasker / MacroDroid:** Use **Send Intent** with target **Activity**,
  package `app.unbajaj.v2`, and class `unbajaj.QuickAction`. Set **Action**
  to `app.unbajaj.v2.action.CONNECT` or `app.unbajaj.v2.action.DISCONNECT`.
  Leave data and extras blank. The actions use only the bike saved in Unbajaj.
  Android may restrict launching activities in the background or while locked.

## Arrival

Unbajaj sends the cluster's **Destination reached** command once when Maps
reports 80 metres or less to the final destination, or confirms arrival.
The threshold applies to the whole remaining route, not the next turn.
Cancelling navigation by itself does not trigger the command. If Maps ends
without reporting either signal, Unbajaj cannot confirm arrival.

## Automatic bike connection

Opt in using the automatic connection setting for a saved bike, which may
already be bonded. Android will ask you to confirm a Companion Device
association while the cluster is advertising; Nearby devices and system
companion permissions are required.
Location services may also need to be enabled during association. Android
detects the bike's Bluetooth presence, not its ignition state. No internet or
separate account is required. Disconnect pauses automatic connection until the
bike disappears and returns; turn the automatic setting off to disable it.

The listener filters for Google Maps. The selected Bluetooth address and name
are saved locally. The cluster panel shows connection diagnostics. A bounded
event log in the app-specific `nav-link.txt` file distinguishes Bluetooth
disconnects from navigation stops. It contains no routes or notification text.

The parked simulator's sample ETA and remaining distance are clearly marked as
test data and shown only while a simulation is playing.

## Checking connection stability

On compatible clusters the app sends a separate phone-status heartbeat once a
second, including while Maps is idle. It carries a counter and a coarse battery
level, with caller details and phone model left blank. This targets the N250
standard JR34 general-status protocol (55 bytes).

While parked with the ignition on, connect and run all simulator scenarios
(about three minutes). Check the drop and reconnect counts before and after.
If the link drops, `Android/data/app.unbajaj.v2/files/nav-link.txt` on the
phone records heartbeat activity and Bluetooth status codes.

## Compatibility

Designed for the 2026 Pulsar N250 and English Maps instructions. The parser
waits for a usable next-turn distance instead of sending 0 m for a compass
heading alone. If Maps resources
are unavailable, text parsing remains available. The phone screen does not need
to stay on.

Version 2.3 locally reads installed Google Maps SVG resources through a narrow
package-visibility query and compares their bitmap alpha masks. Bitmap matching
itself requires no additional permissions. Version 2.3 declares Android
companion presence and foreground service permissions for automatic connection.
It bundles no Maps assets. Shared or ambiguous icons have
limited coverage; English guidance is preferred to disambiguate forks and
ramps. This is not full maneuver coverage.

| Maps instruction | v2.3 support |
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

The script runs packet, parser, guidance and arrival tests, builds `unbajaj-debug.apk`, then checks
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
