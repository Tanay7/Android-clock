# GPS Clock

A precision clock for Android 16 and 17 that takes its time from the satellites only and works fully
offline. The look is simple and card-based, like Budget Tracker and Task Tracker, with the same 59
backgrounds and 52 accent colours.

- **No network, ever.** The app has no `INTERNET` permission, so Android will not let it reach any
  network. Time, daylight saving, leap seconds and the time-zone map are all built in.
- **Satellite time.** Until the first fix the phone's own clock is shown, marked "not synced"; then:
  - **Raw GNSS clock** (receivers that share raw measurements): GPS time =
    `TimeNanos − (FullBiasNanos + BiasNanos)`, stamped by the receiver with the phone's boot clock. The
    app asks for full tracking (no duty cycling). A Kalman filter follows the offset between UTC and
    the boot clock and the boot clock's rate error, so every reading counts. It measures the readings'
    noise itself instead of trusting the receiver's figure, and ignores isolated jumps. Raw time is
    used only while a position fix from the last 30 s agrees with it.
  - **GNSS fix time**: the satellite time of each position fix (1 ms steps), paired with the fix's
    boot-clock stamp. The least-delayed of the last 60 fixes is used.
  - **Instant start**: the receiver's last fix (from any app) is used at once, as holdover, until the
    first new fix arrives.
- **Holdover.** True UTC is kept as an offset from the boot clock (`elapsedRealtimeNanos`), which never
  jumps and keeps counting in deep sleep. The app measures the crystal's drift against the satellites
  and corrects for it between fixes. The sync survives app restarts until the phone restarts, and the
  ± figure grows with the time since the last sync.
- **Display delay correction.** Each frame is drawn for the middle of its time on screen (the frame
  timeline's expected presentation time plus half a refresh), so the digits are right when they are
  seen, and the app asks for the display's highest refresh rate (e.g. 120 Hz) so each frame is
  shorter. Both can be turned off in Settings.
- **Top card:** UTC by default; tap its first line (or use Settings) for the phone's time zone, the
  zone at the GPS position or any other.
- **Four time zones** of your choice below it (tap one to change it), each with its abbreviation, UTC
  offset, daylight-saving state, and difference and day compared with the top card. By default
  Kolkata, Dublin, Denver and Chicago.
- **Home-screen widget** with the same four zones: a 2×2 grid, or one row when it is short: of four
  zones if it is wide enough, else of the first two. The launcher keeps it ticking (daylight saving
  included) with no updates from the app. It shows the phone's own clock: widgets cannot read the
  satellites.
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
  (known good to 2027-06-28; after that the app says it may be out of date).
- **Every screen size:** phones get a bottom navigation bar; tablets, unfolded foldables, landscape
  and desktop windows get a navigation rail and, if the text size leaves room, two columns. The app
  resizes freely, draws edge to edge and supports predictive back.

## How accurate is it?

The ± on screen is an estimate from what the receiver reports and the noise the app sees. It is not a
guarantee, and the app's accuracy has not been measured against a reference clock on a real phone.

In simulation (a phone clock wandering by up to ±15 ppm, 40 runs of 400 s, `RegressionTest`) the
Kalman filter gives:

| Receiver claims | Real noise of each reading | Error (rms) | Shown |
|---|---|---|---|
| ±20 µs | 20 µs | 3.5 µs | ±6.5 µs |
| ±46 µs | 46 µs | 8.0 µs | ±14.5 µs |
| ±14 ns | 20 µs | 3.6 µs | ±6.1 µs |
| ±46 µs | 2 µs, and a constant error of 40 µs | 40 µs | ±45.9 µs |

The last line is the limit: averaging removes noise but not a constant error, which no app can see
without a second reference. So if a receiver claims ±46 µs and its readings hardly vary, ±46 µs stays
on screen. On fixes alone (no raw measurements) ±1 ms is the least shown, and ±10 ms when the phone
does not say how good a fix's time stamp is.

A phone's own clock is set over the network now and then and drifts in between, so it can be well off;
the Precision screen shows by how much.

## Screens

From the tests, with a simulated receiver:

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
targetSdk 37). It is signed with the same key as the earlier releases, so it installs as an update.
`release/SHA256SUMS` has the checksums.

## Build

No Android Studio or SDK is needed:

```sh
./scripts/build-apks.sh     # → build/manual/GpsClock.apk (universal), .apks and .aab
```

Or use Gradle (`./gradlew assembleRelease lintDebug`, needs the Android SDK) or Android Studio: Gradle
9.5, AGP 9.3, compileSdk 37, minSdk 36, targetSdk 37, plain Java with no libraries.

## Tests

```sh
./scripts/test.sh                    # all tests, on Android 16 and 17
./scripts/test.sh DataflowTest       # one class
SCREENSHOTS=build/screenshots ./scripts/test.sh ScreensTest WidgetTest   # also saves screenshots
```

They run on simulated phones ([Robolectric](https://robolectric.org)), not on real ones.

- `CoreTest`: leap seconds, GPS↔UTC, Julian dates, sidereal time, the calendar checked against
  `java.time`, DST transitions, the zone map and the clock model.
- `RegressionTest`: one test for each bug found in the core, every formula against independent sources
  (the JDK, Meeus, IERS), and the accuracy simulation above.
- `DataflowTest`: from a simulated receiver to the digits on screen: bad data, holdover, location off,
  permission refused, updates from older versions, daylight saving ending, every zone.
- `ScreensTest`, `LayoutTest`: both screens on phones, a foldable, a tablet and a desktop window; no
  text is cut off at any text size, in English, German, Arabic and Hindi, and the digits stay in
  place when the phone's own font replaces the app's.
- `CombinationsTest`: 512 combinations of the settings, and all 59 backgrounds with all 52 accents.
- `MonkeyTest`: a random user on three devices with a random receiver; after each step the clock must
  agree with itself and with the truth.
- `WidgetTest`: the widget's layout for every size, and its zones.

## Data

- `assets/tzgrid.bin`: rasterised from
  [timezone-boundary-builder](https://github.com/evansiroky/timezone-boundary-builder)
  (`timezones-with-oceans`, ODbL 1.0).
- Leap seconds: IERS `leap-seconds.list`.
- Inter font: SIL Open Font License (`assets/fonts/LICENSE-inter.txt`).
