# Mock Loc

An Android app that sets your phone's location to anywhere on an OpenStreetMap map, and can **move** along real roads and paths at a speed you choose. It uses Android's official mock-location feature (Developer options), so no root is needed.

Built with Kotlin and [osmdroid](https://github.com/osmdroid/osmdroid). The APK is built by GitHub Actions, so you don't need Android Studio.

## Features

**Pick a place**
- Search by name (up to 5 results, places near the visible map first) or paste coordinates: `28.6139, 77.2090`, or the degree format Google Maps shows, `28°36'50.0"N 77°12'32.4"E` (also `28.6139° N, 77.2090° E` and `N 28° 36.833' E 77° 12.533'`). The **×** button clears the search box.
- **Share a place to Mock Loc** from Google Maps, WhatsApp or any app (Share > Mock Loc): it drops the pin there. Works with Google Maps links (including `maps.app.goo.gl` short links), OpenStreetMap links, `geo:` links and coordinates in a message.
- Tap the map to drop a pin. **Save pin / Favorites** keep places you use often.
- **Map style** (Menu): Standard, Topographic (hills and contour lines) or Humanitarian (clear roads). All are free OpenStreetMap-based maps; the credit line changes with the style.
- Rotating the phone keeps everything (route, stops, preview) in place.
- The map reopens where you left it, goes dark in dark mode, and caches tiles on the phone.

**Move realistically**
- **Move to pin** follows real roads, bike paths or footpaths (OpenStreetMap routing) with gentle acceleration and braking. If routing is unavailable it falls back to a straight line.
- Walk / Jog / Bike / Car presets (the buttons show their km/h; **long-press one to set your own speed**), or a logarithmic speed slider from 0.1 to 120 km/h. **Tap the speed** to type an exact value. Speed can be changed while moving.
- The part of the route already travelled turns grey, and a progress bar fills under the status.
- **Add stop** (up to 8) to route through several places in order. Long-press the chip to see the list, show or remove a single stop, or clear them all. Set **Wait at each stop** in the Menu (30 s to 10 min) to stand still at every stop before carrying on; pausing doesn't use up the wait.
- Stops show as numbered orange circles on the map.
- **Arrive** chip (preset or **Custom...** minutes): pick how long the trip should take and the app works out the speed for the real route length (time spent waiting at stops is included).
- **Loop** walks the route back and forth. **Pause / Resume** freezes movement.
- **Joystick** mode: steer by hand (up = north); pushing further goes faster, up to the slider speed. The status shows your heading (N, NE, E...).
- **On arrival** (Menu): stay at the destination, switch mock location off, or **come back the same way** (one return trip, stops included).
- Stops you have planned are remembered if the app is closed.

**Routes and tools**
- **Menu** chip (top left of the map):
  - **Preview route to pin**: draws the route through your stops, zooms to fit it and shows its length and time, then **Go** or **Close**.
  - **Repeat last route**: walks the last route again (Move to pin, preview or GPX), stops and waits included.
  - **Saved routes**: keep routes you use often. **+ Save the last route** names the route you just walked; tap one to walk it, long-press for **Preview**, **Rename**, **Export as GPX file** (opens in Google Earth, Strava, OsmAnd...) or **Delete**.
  - **Wander around pin**: a random loop of real roads/paths within 200 m to 3 km of the pin, repeated until you press Stop (handy for testing fitness or tracking apps).
  - **Import GPX / KML route**: follow a recorded or planned track from a `.gpx` file, or a path drawn in Google My Maps / Google Earth (`.kml`).
  - **Recent places**, **Share pin** (coordinates plus an OpenStreetMap link), **Wait at each stop**, **Setup check**, **Map style**.
  - **Export favorites** as a Mock Loc backup (`.json`, to restore on a new phone) or as GPX waypoints (for OsmAnd, Google My Maps...).
  - **Import favorites** adds places you don't already have from a Mock Loc backup, **Google Takeout "Saved Places.json"** (your starred places in Google Maps), or GPX / KML files with named places.
  - A **Keep screen on while mocking** switch and **About**.
- **Long-press** the map for quick actions on that spot: **Move here**, **Jump here / Start mocking here**, **Add as a stop**, **Save as favorite**, **Share**, **Copy coordinates**. Tap the **Pin:** line to switch between decimal and degree format (28°36'50.0"N); long-press it to copy.
- Search results show how far each place is from the map centre.
- **Favorites**: tap to go there; long-press for **Add as stop**, **Share**, **Rename** or **Delete**.
- **Long-press the app icon** for shortcuts: **Stop** and **Repeat route**.
- The notification shows your live speed, distance left and ETA while moving.

**Look and feel**
- Floating search bar, a rounded bottom panel and Material 3 colours that follow light/dark mode.
- A coloured dot shows the state (green running, amber paused or waiting, grey stopped) and a progress bar fills as you move along the route.
- While moving, the blue dot becomes an arrow pointing the way you are going. The destination is a red pin.
- Dark mode uses a proper night map (water stays blue, parks stay green) instead of plain inverted colours.
- Buttons that can't do anything right now are greyed out; **Start here** becomes **Jump here** while mocking.

**Stay in control**
- **Timer** chip switches mocking off by itself after 15 min to 2 h, or any number of minutes (**Custom...**).
- Notification with **Pause / Resume** and **Stop**, plus a **Quick Settings tile** to stop from anywhere.
- Mocks both the GPS/network providers and Google's Fused provider, so apps like Maps see it too.
- If the app crashes, the next launch shows the error with a **Copy** button.

What changed recently: see [CHANGELOG.md](CHANGELOG.md).

## Install

1. Open the **Releases** page of this repo and download **MockLoc.apk** from the newest build.
2. Install it (allow "install unknown apps" for your browser or file manager if asked).

Every build is signed with the same key and has a higher version number, so a new APK installs **over** the old one and keeps your favorites and settings. Keep building from the **same repo**: the version number comes from the workflow run number, so a brand-new repo would start again at 1 and Android would refuse to install it over a newer version.

## Phone setup (one time)

**Menu > Setup check** shows which of these are done (✅ / ❌); tap a ❌ to fix it.


1. Settings > About phone > tap Build number 7 times to enable Developer options.
2. Developer options > Select mock location app > Mock Loc.
3. App info > Battery > Unrestricted, so Android doesn't stop the app in the background.
4. Optional: turn off Google Location Accuracy so real Wi-Fi/cell positions aren't blended in.

## Quick start

1. Search for a place or tap the map, then press **Start here**.
2. Drop a new pin and press **Move to pin**. Pick a speed first if you want.
3. Press **Stop** (or the notification's Stop) to go back to your real location.

Tips: **Move to pin** also works before **Start here** (it starts from your last known position). Touching the map stops auto-follow; the round **target button** on the map turns it back on (when not mocking it shows your real location). **Less / More** hides the extra controls to give the map more room. To add the Quick Settings tile, pull down the shade, tap the pencil/edit icon and drag **Mock Loc** into your active tiles.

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
| `MockLocationService.kt` | Foreground service: runs the movement every second and pushes locations to the providers |
| `OsmApi.kt` | Place search (Nominatim), routing (OSM routing servers) and expanding short map links |
| `Helpers.kt` | Pure helpers: text formatting, speed slider scale, coordinate parsing, geo maths, GPX and KML parsing, recent places, stop matching on a route, arrive-in speed, favorites merge, reading places from shared links, wander points, and `RouteWalker`, the movement engine (all unit-tested) |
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
