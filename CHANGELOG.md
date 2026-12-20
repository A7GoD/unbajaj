# Changelog

## 2.4.0 — Home screen, automation and app updates

- Added a resizable bike connection widget with compact 1×1 and wider 2×1 layouts.
- Added separate Connect and Disconnect launcher shortcuts and activity intents for automation. See the [setup instructions](README.md#home-screen-and-automation).
- Check GitHub Releases on dashboard launch at most once per day. Automatic checks skip offline launches and can be disabled in Settings.
- Download updates on request, verify the APK and confirm installation through Android. Internet and network state permissions are for updates; bike connection and navigation remain offline.

## 2.3.1 — Destination reached

- Send the cluster's arrival command once when Maps confirms arrival or reports 80 m or less remaining on the route. A short pause before NAV OFF gives the cluster time to play its animation.
- Added **Destination reached** to the parked simulator, both as a standalone scenario and at the end of the full sequence.

## 2.3.0 — Bluetooth stability, ETA and ETD

### Bluetooth

- Added a one-second, 55-byte phone-status heartbeat for the standard Pulsar N250 (non-SS). It targets the Bluetooth timeouts observed about 65 seconds after connecting. The fix still needs confirmation on the bike.
- Retry busy or congested writes before reconnecting. Heartbeat and turn messages take turns using the Bluetooth connection.
- The dashboard now shows heartbeat status, connection drops and retries. A local `nav-link.txt` log distinguishes Bluetooth disconnects from navigation stops without recording street names or notification text.

### Navigation

- Brief gaps in Google Maps updates no longer immediately send NAV OFF. Live navigation starts and reconnects with the actual turn instead of a placeholder at 0 m.
- When Maps hides the next-turn distance, Unbajaj can estimate it from recent route progress for the same maneuver. Estimates are marked with `~` on the phone.
- Forward ETA (arrival time) and ETD (remaining route distance) when available from Maps. The parked simulator includes sample values.
- Removed the blinking option. Turn arrows now stay steady at all distances.

### Updating and testing

Install `unbajaj-v2.apk` over v2.2.0. No new permissions are required.

Packet, parser and guidance tests passed. A 210-second simulated Bluetooth session sent 210 heartbeats and 151 navigation frames without overlapping writes. To check the physical cluster, run all simulator scenarios while parked and compare the drop and reconnect counters before and after.
