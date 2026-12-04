# GPS Clock

A precision clock for Android 16 and 17 that takes its time from the satellites only and works fully
offline. The look is simple and card-based, like Budget Tracker and Task Tracker, with the same 59
backgrounds and 52 accent colours.

- **No network, ever.** The app has no `INTERNET` permission, so Android will not let it reach any
  network. Time, daylight saving, leap seconds and the time-zone map are all built in.
- **Satellite time, as precise as the phone allows:**
  - **Raw GNSS clock** (receivers with raw measurements): GPS time =
    `TimeNanos − (FullBiasNanos + BiasNanos)`. The receiver stamps it on the phone's boot clock.
    The app asks for full tracking (no duty cycling). A Kalman filter follows the offset between
    UTC and the boot clock and the boot clock's rate error, so every reading counts, weighted by how
    well the phone's clock can have held since; it never assumes less noise than the readings show,
    and ignores isolated jumps. In simulation (±50 µs timestamp jitter) it is about 4× more accurate
    than a 30 s line fit. Typically a few to tens of microseconds; it is only trusted after a
    position fix agrees with it.
  - **GNSS fix time**: the satellite time of each position fix (1 ms resolution), paired with the
    boot-clock time the fix was computed. A minimum-delay filter keeps the best of the last 60 fixes.
    This is typically good to about 1–5 ms.
  - **Instant start**: the receiver's last fix (from any app) is used at once, as holdover, until the
    first new fix arrives.
- **Holdover.** True UTC is kept as an offset from the boot clock (`elapsedRealtimeNanos`), which never
  jumps and keeps counting in deep sleep. The app measures the crystal's drift against the satellites
  and corrects for it between fixes. The sync survives app restarts until the phone reboots, and the
  ± figure grows with the time since the last sync.
- **Display delay correction.** Each frame is drawn for the middle of its time on screen (the frame
  timeline's expected presentation time plus half a refresh), so the digits are right when they are
  seen, and the app asks for the display's highest refresh rate (e.g. 120 Hz) so each frame is
  shorter. Both can be turned off in Settings.
- **Four time zones** of your choice on the Clock screen (tap one to change it), each with its
  abbreviation, UTC offset, daylight-saving state and difference from your time.
- **Home-screen widget** with the same four zones: a 2×2 grid, or one row of four when it is short
  and wide. The launcher keeps it ticking (daylight saving included) with no updates from the app.
  The widget shows the phone's own clock: widgets cannot read the satellites.
- **All time zones and daylight saving** come from the phone's own IANA tz database: offset, DST
  state, the standard offset, and the next and previous changes.
- **Time zone from GPS, offline.** A built-in 0.05° (about 5.5 km) raster of the world's zone borders
  includes the oceans (Etc/GMT±n). It gives the zone at your position, including half-hour and
  45-minute zones and split regions like Arizona and Indiana.
- **Precision screen:** source, ± uncertainty, last sync, how far the phone's own clock is off,
  crystal drift, display delay, raw clock state, leap seconds, time to first fix; a satellite sky
  plot whose sweep is a true second hand; signal bars per constellation (GPS, GLONASS, Galileo,
  BeiDou, QZSS, NavIC, SBAS); UTC, GPS (with week), TAI, Unix, Julian Date, MJD, day of year, ISO week,
  sidereal and mean solar time; daylight saving details; position.
- **Leap seconds** come from the receiver when it reports them, otherwise from the IERS table
  (valid to 2027-06-28; the app warns if that date has passed).
- **Every screen size:** phones get a bottom navigation bar; tablets, unfolded foldables, landscape
  and desktop windows get a navigation rail and two columns. The app resizes freely, draws edge to
  edge and supports predictive back.

## Screens

| Clock (Kraft paper + Emerald) | Precision | Light | Old paper |
|---|---|---|---|
| ![](docs/clock.png) | ![](docs/precision.png) | ![](docs/light.png) | ![](docs/old_paper.png) |

| Tablet | Unfolded foldable |
|---|---|
| ![](docs/tablet.png) | ![](docs/foldable.png) |

| Widget, 2×2 | Widget, one row |
|---|---|
| ![](docs/widget-grid.png) | ![](docs/widget-row.png) |

## Install

`release/GpsClock.apk` is a ready-to-install universal APK for Android 16 and newer (minSdk 36,
targetSdk 37). It is signed with the same key as 1.0, so it installs as an update.

## Build

No Android Studio or SDK is needed:

```sh
./scripts/build-apks.sh     # → build/manual/GpsClock.apk (universal), .apks and .aab
```

Or open the project in Android Studio (Gradle 9.5, AGP 9.3). compileSdk 37, minSdk 36, targetSdk 37,
plain Java with no libraries.

## Tests

```sh
./scripts/test.sh                                      # all tests
SCREENSHOTS=build/screenshots ./scripts/test.sh ScreensTest WidgetTest   # also saves screenshots
```

- `CoreTest`: leap seconds, GPS↔UTC, Julian dates, sidereal time, the calendar checked against
  `java.time`, DST transitions, the zone map (Mumbai, Phoenix, Indianapolis, St John's, the open sea…)
  and the clock model (fix filtering, the raw-clock Kalman filter, drift, holdover, seeding, restore).
- `ScreensTest` (Robolectric, Android 16): both screens on a small phone, a phone, a phone in
  landscape, an unfolded foldable, a tablet and a desktop window with a simulated sky; checks that the
  clock follows the satellites and not the phone's clock, that a resize keeps the sync and the tab,
  and the no-permission state.
- `WidgetTest`: both widget layouts show the zones chosen in the app.

## Data

- `assets/tzgrid.bin`: rasterised from
  [timezone-boundary-builder](https://github.com/evansiroky/timezone-boundary-builder)
  (`timezones-with-oceans`, ODbL 1.0).
- Leap seconds: IERS `leap-seconds.list`.
- Inter font: SIL Open Font License (`assets/fonts/LICENSE-inter.txt`).
