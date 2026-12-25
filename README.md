# Driveline Maps by Rockland AutoTek

The Driveline launcher's offline map and turn-by-turn navigation as its own app, with the
New York, New Jersey and Connecticut maps built into the APK.

- Map: Protomaps vector tiles drawn with MapLibre (Classic color by day, dark at night, 3D buildings)
- Search, directions, voice guidance, lane and exit signs, speed limits: built offline from OpenStreetMap
- Settings (gear, top right): navigation, display, offline maps (add more regions online), traffic, units, About

## Build

Actions tab > **Build Driveline Maps** > **Run workflow** (about 30-60 minutes).
It builds the maps fresh from OpenStreetMap every time, then the APK.
Download `DrivelineMaps.apk` from Releases.

Needs the 4 repo secrets: `KEYSTORE_B64`, `STORE_PASS`, `KEY_ALIAS`, `KEY_PASS`.

## Change the maps

Edit `maps.json`: add or remove Geofabrik regions (e.g. `north-america/us/pennsylvania`).
GitHub releases are limited to 2 GB per file; if the APK gets too big set `"maxZoom": 14`.

## Credits

Map data © OpenStreetMap contributors (ODbL). Map tiles © Protomaps. Map display: MapLibre.
