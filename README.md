# Sourcerer

**Know what to pay, even without a signal.**

Sourcerer is an Android app for second-hand resellers. You take a photo or describe the item, Gemma identifies it on the phone, and the app works out the most you should pay after fees, shipping, and the margin you actually want. There is no server. Photos never leave the device, and the only network request in the whole app is the one-time model download.

This is a rebuild in progress, not a release. Real photo inference, memory use, and latency remain unmeasured. The workflow tests run against a clearly isolated fake identifier, so they say nothing about the model's quality.

## What runs where

- **Identification.** Gemma 4 E2B through LiteRT-LM, on the phone. The pinned 2.59 GB model is fetched with Android DownloadManager and checked against a pinned byte count and SHA-256 before it becomes usable. You can also import the same `.litertlm` file from storage.
- **Pricing.** Plain Kotlin in the `domain` package, with no Android imports, and a JVM test that keeps it that way. Comparable sales come from your own history or from 1–10 sold prices you enter by hand. Every figure shows its source: `LOCAL_HISTORY`, `MANUAL`, or `ESTIMATE`.
- **Storage.** Room holds items and sold history; DataStore holds cost settings and the language backend choice. Auto backup and device-transfer extraction are disabled.
- **Network.** One browser action, "Check sold on eBay", opens a sold-listing search. It passes search words and never the photo. No scraper, no comps API.

The model only identifies. Fees, ceilings, and verdicts are computed by the Kotlin code, not by the model, and a weak identification can never produce a BUY. With no price evidence, the app answers UNKNOWN instead of guessing.

## Workflow

1. Download or import the model, then tap Load Gemma. GPU is the default language backend; Settings also offers CPU. Vision always runs on GPU.
2. Take a photo, pick one from the gallery, or type a note. The buy price is optional. The item is saved before inference runs, failed scans included.
3. Check the identification's confidence and caveats. Pricing uses similar sales from your history, or 1–10 hand-entered sold prices.
4. Skip the buy price and you get an offer ceiling rather than a BUY verdict. The ceiling respects both your target multiple and minimum profit.
5. Move items through SOURCED, BOUGHT, LISTED, SOLD, and PASSED. Generate a listing, edit its claims, then copy or share the text. Recording a sale writes it to local sold history in one transaction; correcting a sale updates the existing row instead of adding another.
6. Insights shows revenue, sell-through, realised profit, and estimated unsold profit. Realised profit is gross, before selling fees and shipping.

Every finished scan leaves a "What ran where" receipt with providers, timings, and whether each step ran on the device.

## Build

Requires JDK 17, Android SDK platform 37.2, and the usual SDK tools. The minimum supported version is Android 12 (API 31). The Gradle wrapper is pinned, and the first build downloads dependencies. No JavaScript toolchain is involved.

Point `JAVA_HOME` and `ANDROID_HOME` at your installs, or put the SDK path in the ignored `android/local.properties`.

```bash
./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
./android/gradlew -p android :app:assembleDebugAndroidTest
./android/gradlew -p android :app:assembleRelease :app:lintRelease
```

The debug APK lands at `android/app/build/outputs/apk/debug/app-debug.apk`, and the unsigned release build at `android/app/build/outputs/apk/release/app-release-unsigned.apk`. Release signing and Play distribution are out of scope for now. Keep model files, SDK paths, and keystores out of git.

## Model setup

The download URL, revision, byte count, and SHA-256 are pinned in [`ModelArtifact.kt`](android/app/src/main/java/app/sourcerer/model/ModelArtifact.kt). The model is Apache-2.0 and is not bundled in the APK.

Plan for either 5.44 GB free (download plus temporary verification space) or 2.85 GB for a local import. Wi-Fi-only download is the default, and an interrupted download is picked up again after you restart the app. Anything that fails the size or hash check is rejected. Tap Load Gemma only after verification passes.

For import, pick the exact pinned `.litertlm` file in the system file picker. If loading fails, try the other language backend in Settings and load again from Scan. A failed backend is not evidence that the device cannot run the model.

## Sold-history CSV

The file needs a header and positive USD prices. Accepted title headers are `title` and `item title`; price headers are `price`, `sold for`, and `total`; `category` and `date` (or `sold date`, `sale date`) are optional.

```csv
title,category,price,sold date
"Example used jacket",clothing,"$45.00",2026-12-01
```

Rows that fail parsing are skipped and counted. Files are capped at 10 MB, and re-importing a file adds its rows again. The example above is synthetic, not market data.

## Tests

- JVM tests cover the domain rules: money, verdicts, comps statistics, malformed model output, listing parsing, history matching, CSV import, model integrity, and scan failure and cancellation.
- Instrumented tests cover Room transactions, JSON round trips, settings, fresh-install setup, and the full Compose, ViewModel, pipeline, and storage flow with the fake identifier, including invalid prices, failed scans, edited listings, sale history, and large-font light and dark rendering.
- The 30-item identification eval is opt-in. It reports text-only and photo-only runs separately, skips items whose photos are missing, and treats a missing model as a skipped run rather than a pass.

Run the instrumented suite with a device attached:

```bash
./android/gradlew -p android :app:connectedDebugAndroidTest
```

The eval against the real model is a separate, explicit step:

```bash
adb shell am instrument -w \
  -e class app.sourcerer.eval.IdentifyEval \
  -e runModelEval true \
  app.sourcerer.test/androidx.test.runner.AndroidJUnitRunner
```

It writes `files/eval/identify-results.json` inside app-private storage. Real photos go in `android/app/src/androidTest/assets/eval/photos/`, named after the item ID. No photos or results in the repository were invented.

Application licence: [MIT](LICENSE).
