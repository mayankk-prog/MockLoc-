# Changelog

Newest first. The version number on the phone (Menu > About) is `1.<build number>`.

## December 2026: big update

### Look and feel
- New app icon (pin with a dotted trail), including a themed-icon version for Android 13+.
- The round target button shows your **real** location when not mocking (the mock position while mocking).
- New design: floating search bar, rounded bottom panel, Material 3 colours for light and dark mode.
- Status dot (green running, amber paused or waiting, grey stopped) and a route progress bar.
- The live position becomes an arrow pointing the way you move; the destination is a red pin.
- The part of the route already travelled turns grey.
- Proper night map in dark mode (water stays blue).
- Buttons grey out when they can't do anything; **Start here** becomes **Jump here** while mocking.
- **Map style** (Menu): Standard, Topographic or Humanitarian.
- Rotating the phone keeps the route, stops and preview. Reopening the app during a trip shows its route again.

### Places
- **Share a place to Mock Loc** from Google Maps, WhatsApp or any app (including `maps.app.goo.gl` short links,
  OpenStreetMap links, `geo:` links and coordinates in a message).
- Search shows places near the visible map first, has a clear (x) button, and reads coordinates in
  Google's degree format (`28°36'50.0"N 77°12'32.4"E`) as well as decimals.
- **Share pin** (Menu). Tap the Pin line to switch decimal / degree format, long-press to copy.
- Search results show the distance to each place.
- Favorites: long-press for **Add as stop**, **Share**, **Rename**, **Delete**; **Export / Import favorites** (Mock Loc backup or GPX; import also reads Google Takeout Saved Places and KML).

### Routes and movement
- **Preview route to pin**: see the route, its length and time before walking it.
- **Wait at each stop** (30 s to 10 min), counted in the **Arrive** time.
- Stops are numbered on the map (1, 2, 3...) and renumber when one is removed.
- **Timer** and **Arrive** have a **Custom...** option for any number of minutes.
- **On arrival** (Menu): stay at the destination, switch mock location off, or come back the same way.
- **Long-press the map** for quick actions: Move here, Jump here, Add as stop, Save as favorite, Share, Copy.
- Planned stops survive the app being closed. Joystick mode shows your compass heading.
- **Stops list**: long-press the Stops chip to see stops in order, show or remove one, or clear all.
- **Repeat last route** and **Saved routes** (name, walk, preview, rename, export as GPX, delete).
- **Wander around pin**: a random looped walk on real roads within 200 m to 3 km.
- **Import GPX / KML** (KML from Google My Maps / Google Earth).
- Tap the speed to type an exact km/h value. Long-press Walk / Jog / Bike / Car to set your own speed for that button.
- The notification shows speed, distance left and ETA.

### Other
- **Setup check** (Menu): mock location app, location, notifications and battery, each with a one-tap fix.
- Long-press the app icon: **Stop** and **Repeat route** shortcuts.
- A short "What's new" note appears once after updating.
- GitHub release notes list what changed in each build.
- Movement (speeding up, braking, stop waits, Loop, arrival) now lives in a tested engine (`RouteWalker`);
  unit tests simulate whole trips.
- If Mock Loc is unselected as the mock location app while running, it stops and says so (before, it
  silently went back to the real location while still showing "active").
- If Android refuses to start the location service, the app shows why instead of crashing.
- Joystick steering is tested too (`Joystick`).
- 70 unit tests: coordinates, links, KML/GPX, routes, favorites, simulated trips and joystick.
