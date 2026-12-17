# Samsung Health Bridge — stage 1 read-only probe

Purpose: test, on the owner's mainland Samsung Health 7.1.4.004 with the
official Samsung Health Data SDK Developer mode already enabled, whether
steps, heart rate, sleep, and body composition can be read. This stage does
not write Samsung Health, does not write Health Connect, does not use Root,
LSPosed, region changes, or the Set features password.

## Current stop point (2026-12-13)

Not built. This VM has no Java, Gradle, Android SDK/sdkmanager, or adb, and
the proprietary Samsung AAR is intentionally absent. Samsung's developer
terms say full SDK access requires a Samsung Account and downloads are
subject to the applicable EULA/additional terms. The account holder must
download Samsung Health Data SDK v1.1.0 from Samsung's official page and
provide/place its `libs/*.aar` in `app/libs/` for this personal test; do not
use a third-party copy or commit/redistribute it.

Official page: https://developer.samsung.com/health/data/overview.html

After the AAR is present, install JDK 17 + Android SDK 35 + Gradle/Android
Studio, compile, and fix any import/signature drift against the AAR's own
API reference before considering a device install. The source here is based
on Samsung's public API/guide signatures but is explicitly uncompiled.

## Evidence and limits

- Overview: read types include Body composition, Heart rate, Sleep, Steps;
  Samsung Health 6.30.2+, Android 10+, Java 17+, no emulator.
  https://developer.samsung.com/health/data/overview.html
- Process: Developer mode is for testing/debugging; writing to Samsung
  Health needs an approved partnership access code; distribution needs a
  partner request, otherwise the app works only with Developer mode on.
  http://developer.samsung.com/health/data/process.html
- Migration guide: read-only development/testing can use Developer mode
  without a partner request; maps Weight to BodyCompositionType and gives
  sleep/weight/heart-rate read patterns.
  https://developer.samsung.com/health/data/migration-guide/overview.html
- Read guide: https://developer.samsung.com/health/data/guide/hello-sdk/read-data.html
- Terms: http://developer.samsung.com/terms?version=6&location=us

No China/mainland exclusion was found in the official overview, process,
release-note, FAQ, or migration pages checked. That is not proof the
mainland 7.1.4.004 build will authorize reads: the probe isolates each type
and prints the exact exception so the real device decides.

## Stage 2, only if stage 1 reads work

Add AndroidX Health Connect with user-granted WRITE_STEPS,
WRITE_HEART_RATE, WRITE_SLEEP, and WRITE_WEIGHT permissions, stable client
record IDs/upsert semantics, and a narrow time window. Do not add this until
real Samsung timestamps/field types are observed, to avoid duplicates or
wrong units. Android official overview:
https://developer.android.com/codelabs/health-connect
