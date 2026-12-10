# Mock Loc

An Android app that sets your phone's location to anywhere on an OpenStreetMap map, and can **move** along real roads and paths at a speed you choose. It uses Android's official mock-location feature (Developer options), so no root is needed.

Built with Kotlin and [osmdroid](https://github.com/osmdroid/osmdroid). The APK is built by GitHub Actions, so you don't need Android Studio.

## Features

**Pick a place**
- Search by name (up to 5 results) or paste coordinates like `28.6139, 77.2090`.
- Tap the map to drop a pin. **Save pin / Favorites** keep places you use often.
- The map reopens where you left it, goes dark in dark mode, and caches tiles on the phone.

**Move realistically**
- **Move to pin** follows real roads, bike paths or footpaths (OpenStreetMap routing) with gentle acceleration and braking. If routing is unavailable it falls back to a straight line.
- Walk / Jog / Bike / Car presets, or a logarithmic speed slider from 0.1 to 120 km/h. Speed can be changed while moving.
- **Add stop** (up to 8) to route through several places in order. Long-press the chip to clear them.
- **Arrive** chip: pick how long the trip should take and the app works out the speed for the real route length.
- **Loop** walks the route back and forth. **Pause / Resume** freezes movement.
- **Joystick** mode: steer by hand (up = north); pushing further goes faster, up to the slider speed.

**Routes and tools**
- **Menu** chip (top left of the map): **Import GPX route** (follow a recorded or planned track from a `.gpx` file), **Recent places**, **Remove last stop**, a **Keep screen on while mocking** switch and **About**.
- **Long-press** the map to drop a pin and copy its coordinates.
- The notification shows your live speed and distance left while moving.

**Stay in control**
- **Timer** chip switches mocking off by itself after 15 min to 2 h.
- Notification with **Pause / Resume** and **Stop**, plus a **Quick Settings tile** to stop from anywhere.
- Mocks both the GPS/network providers and Google's Fused provider, so apps like Maps see it too.
- If the app crashes, the next launch shows the error with a **Copy** button.

## Install

1. Open the **Releases** page of this repo and download **MockLoc.apk** from the newest build.
2. Install it (allow "install unknown apps" for your browser or file manager if asked).

Every build is signed with the same key and has a higher version number, so a new APK installs **over** the old one and keeps your favorites and settings. Keep building from the **same repo**: the version number comes from the workflow run number, so a brand-new repo would start again at 1 and Android would refuse to install it over a newer version.

## Phone setup (one time)

1. Settings > About phone > tap Build number 7 times to enable Developer options.
2. Developer options > Select mock location app > Mock Loc.
3. App info > Battery > Unrestricted, so Android doesn't stop the app in the background.
4. Optional: turn off Google Location Accuracy so real Wi-Fi/cell positions aren't blended in.

## Quick start

1. Search for a place or tap the map, then press **Start here**.
2. Drop a new pin and press **Move to pin**. Pick a speed first if you want.
3. Press **Stop** (or the notification's Stop) to go back to your real location.

Tips: **Move to pin** also works before **Start here** (it starts from your last known position). Touching the map stops auto-follow; **Center** turns it back on. **Less / More** hides the extra controls to give the map more room. To add the Quick Settings tile, pull down the shade, tap the pencil/edit icon and drag **Mock Loc** into your active tiles.

## Build it yourself

**With GitHub (no computer tools needed)**
1. Put all files in a GitHub repo with `settings.gradle.kts` at the root, including `.github/workflows/build.yml` and `app/mockloc.keystore`.
2. The **Build APK** workflow runs on every push to `main` (or press **Run workflow** in the Actions tab). It runs the unit tests, builds the APK and publishes it on the Releases page. Pull requests are built and tested but not published.

**Locally**
```
gradle testDebugUnitTest   # unit tests
gradle assembleDebug       # APK in app/build/outputs/apk/debug/
```
Requires JDK 17 and the Android SDK (API 34).

## Project layout

| File | What it does |
|---|---|
| `MainActivity.kt` | Map, controls, favorites, start and move logic |
| `MockLocationService.kt` | Foreground service: moves along the route and pushes locations to the providers |
| `OsmApi.kt` | Place search (Nominatim) and routing (OSM routing servers) |
| `Helpers.kt` | Pure helpers: text formatting, speed slider scale, coordinate parsing, geo maths, GPX parsing, recent places (all unit-tested) |
| `JoystickView.kt` | On-screen joystick |
| `MockTileService.kt` | Quick Settings tile |
| `MockApp.kt` | Saves the last crash so it can be shown on next launch |

## Notes

- **Map data:** tiles, search and routing come from OpenStreetMap's public servers. The app identifies itself with a proper User-Agent as their policy requires and shows the "© OpenStreetMap contributors" credit (tap it for the licence). Keep usage personal and light. OpenStreetMap does not allow bulk pre-downloading, so there are no offline areas.
- **Signing key:** `app/mockloc.keystore` is committed so every build is signed the same way and updates install cleanly. It is a debug-grade key, not a secret. Don't reuse it for anything you publish publicly.
- **Package name:** the app id is still `com.example.mockloc`. Changing it would stop new APKs from installing over the old one.

## Responsible use

Mock location is meant for testing apps, privacy and development. Faking your position can break the terms of some apps and services, and doing it to deceive others (attendance, deliveries, games with rules against it) may have consequences. You are responsible for how you use it.

## Data and credits

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) (ODbL).
