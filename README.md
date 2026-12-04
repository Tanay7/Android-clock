# GPS Clock

A precision clock for Android that takes its time from the satellites only, and works fully offline.
It has a HUD-style look and uses the same 59 backgrounds and 52 accent colours as Budget Tracker.

- **No network, ever.** The app has no `INTERNET` permission, so Android will not let it reach any
  network. Time, daylight saving, leap seconds and the time-zone map are all built in.
- **Satellite time, two ways:**
  - **Raw GNSS clock** (Android 10+ on receivers with raw measurements): GPS time =
    `TimeNanos − (FullBiasNanos + BiasNanos)`. The receiver stamps it on the phone's boot clock, so
    the result is typically well under a microsecond to tens of microseconds.
  - **GNSS fix time**: the satellite time of each position fix (1 ms resolution), paired with the
    boot-clock time the fix was computed. A minimum-delay filter keeps the best of the last 60 fixes.
    This is typically good to about 1–5 ms.
- **Holdover.** True UTC is kept as an offset from the boot clock (`elapsedRealtimeNanos`), which never
  jumps and keeps counting in deep sleep. The app measures the crystal's drift against the satellites
  and corrects for it between fixes. The sync also survives app restarts until the phone reboots,
  and the uncertainty shown grows with the time since the last sync.
- **Display latency compensation.** Each frame shows the time it will have when it reaches the
  screen, one refresh ahead.
- **All time zones and daylight saving** come from the phone's own IANA tz database: offset, DST
  state, the standard offset, next and previous changes, and a countdown to the next one.
- **Time zone from GPS, offline.** A built-in 0.05° (about 5.5 km) raster of the world's zone borders
  includes the oceans (Etc/GMT±n). It gives the zone at your position, including half-hour and
  45-minute zones and split regions like Arizona and Indiana.
- **Timescales:** UTC, GPS (with GPS week), TAI, Unix, Julian Date, MJD, day of year, ISO week,
  Greenwich and local mean sidereal time, and local mean solar time.
- **Leap seconds** come from the receiver when it reports them, otherwise from the IERS table
  (valid to 2027-06-28; the app warns if that date has passed).
- **Instruments:**
  - a dial with 60 second ticks, a millisecond sweep and a 24-hour ring
  - a satellite sky plot whose radar sweep is a true second hand
  - C/N0 signal bars per constellation (GPS, GLONASS, Galileo, BeiDou, QZSS, NavIC, SBAS)
  - position, phone-clock error (how far the phone's own clock is off), crystal drift and time to
    first fix
  - a world clock
- **Look:** Budget Tracker's backgrounds and accents (Midnight blue + Cyan by default). Digits can be
  Mono, Inter (tabular), Condensed or Light, in 12- or 24-hour format, with or without milliseconds.

## Screens

| Midnight blue + Cyan (default) | High contrast | Old paper |
|---|---|---|
| ![](docs/screen_midnight.png) | ![](docs/screen_high_contrast.png) | ![](docs/screen_old_paper.png) |

## Install

`release/GpsClock.apk` is a ready-to-install universal APK (Android 8.0+).

## Build

No Android Studio or SDK is needed:

```sh
./scripts/build-apks.sh     # → build/manual/GpsClock.apk (universal), .apks and .aab
```

Or open the project in Android Studio (Gradle, AGP 8.7). minSdk 26, targetSdk 35, plain Java with no
libraries.

## Tests

`app/src/test` holds plain JUnit tests for the core: leap seconds, GPS↔UTC, Julian dates, sidereal
time, the calendar checked against `java.time`, DST transitions, the zone map (Mumbai, Phoenix,
Indianapolis, St John's, the open sea…) and the clock model (fix filtering, drift, holdover, restore).

## Data

- `assets/tzgrid.bin`: rasterised from
  [timezone-boundary-builder](https://github.com/evansiroky/timezone-boundary-builder)
  (`timezones-with-oceans`, ODbL 1.0).
- Leap seconds: IERS `leap-seconds.list`.
- Inter font: SIL Open Font License (`assets/fonts/LICENSE-inter.txt`).
