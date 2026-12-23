<p align="center">
  <img src="docs/icon/nzbplus-icon-512.png" width="128" alt="NZB+ icon">
</p>

# NZB+

NZB+ is a Usenet downloader for Android tablets, inspired by [SABnzbd](https://github.com/sabnzbd/sabnzbd).
Add an `.nzb` file and NZB+ downloads the articles from your news server, decodes them, checks and
repairs them with par2, unpacks the archives and moves the result to `Download/NZB+`.

Built for (and tested on) a Samsung Galaxy Tab A9+ with Android 16, but it runs on any Android 10+
device with an `arm64-v8a` or `x86_64` CPU.

## Features

- Queue with priorities, pause/resume per job or for everything, and a speed limit
- Several news servers with SSL, login, multiple connections and priority-based failover
- Fast yEnc decoding with CRC checks
- par2 verify and repair; extra recovery volumes are only downloaded when needed (like SABnzbd)
- Unpacking of RAR (including RAR5, multi-volume and password-protected) and zip
- History with the log of every post-processing step, and retry for failed jobs
- Downloads you start keep running in the background with a progress notification (a user-initiated
  data transfer job on Android 14+, a `dataSync` foreground service on Android 10–13)
- Demo mode with simulated downloads (Settings → About and help), for trying the app without a server
- Open or share `.nzb` files from any app, file manager or browser
- Available in English, Dutch, German and French; follows the device language, or pick one in
  Settings › Language (also under the per-app language in Android 13+ system settings)
- Tablet-first Material 3 UI with navy and amber styling

## Install

Download the APK from the [latest release](https://github.com/Milzor/nzbplus/releases/latest) and
open it on your device (allow installing from unknown sources when asked), or install it from a
computer:

```sh
adb install -r nzbplus-v0.0.1.apk
```

Then open **Settings**, add your news server and press **Test connection**.

## Build

Requirements:

- JDK 17
- Android SDK with platform `android-37.0` and build-tools `37.0.0`

```sh
# point Gradle at your SDK (or set ANDROID_HOME)
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties

./gradlew :core:test testDebugUnitTest   # unit tests
./gradlew assembleDebug                  # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug                   # build and install on a connected device
```

### Install on a tablet over Wi-Fi

Enable **Developer options → Wireless debugging** on the device, then:

```sh
adb pair <ip>:<pairing-port> <pairing-code>   # once, from "Pair device with pairing code"
adb connect <ip>:<port>                       # port shown on the Wireless debugging screen
./gradlew installDebug
```

### Release builds

`./gradlew assembleRelease` signs with the key described in
`~/.android/nzbplus-release.properties`:

```properties
storeFile=/path/to/nzbplus-release.jks
storePassword=...
keyAlias=nzbplus
keyPassword=...
```

Without that file the release build falls back to the debug key. Keep the release key safe: Android
only installs an update over an existing NZB+ when it is signed with the same key.

## Releases and CI

GitHub Actions (`.github/workflows/android.yml`) runs the tests and builds a debug APK on every push
and pull request; the APK is attached to the run as an artifact.

To publish a release, bump `versionCode` and `versionName` in `app/build.gradle.kts` and push a tag:

```sh
git tag v0.0.2 && git push origin v0.0.2
```

CI then builds a release APK and an Android App Bundle (`.aab`, for Google Play), signed with the
key from the repository secrets `NZBPLUS_KEYSTORE_BASE64`, `NZBPLUS_KEYSTORE_PASSWORD`,
`NZBPLUS_KEY_ALIAS` and `NZBPLUS_KEY_PASSWORD`, and attaches both to a new GitHub release. Every
Gradle step also gets `NZBPLUS_UNLOCK_HASH` (see [Monetisation](#monetisation)). Release builds are
minified with R8 (keep rules in `app/proguard-rules.pro`).

## Google Play

Store listing drafts, the data safety, content rating, foreground service and app access
(reviewer) notes and the feature graphic are in [`docs/play/`](docs/play/); the background and
sources are in [`docs/PLAY_STORE.md`](docs/PLAY_STORE.md). The privacy policy is published from
[`docs/privacy/`](docs/privacy/index.html) with GitHub Pages:
<https://milzor.github.io/nzbplus/privacy/>.

> The repository uses SHA-256 git object IDs, which `actions/checkout` cannot fetch, so the workflow
> checks out with plain `git` commands.

## Monetisation

A subscription model is **prepared but switched off**. Everything hangs off one constant,
`BillingConfig.ENABLED` in `app/src/main/kotlin/nl/milzor/nzbplus/billing/BillingConfig.kt`:

| | `ENABLED = false` (current builds) | `ENABLED = true` |
|---|---|---|
| Adding NZBs | Unlimited | Free tier: `FREE_NZBS_PER_DAY = 1`, counter resets at local midnight |
| Paywall, premium chip, Settings → Subscription | Not shown | Shown |
| Google Play Billing | `BillingClient` is never created | Subscription `nzbplus_premium`, base plan `monthly` (€3/month), offer `trial-7d` |
| Gift code | Not shown | Settings → Subscription, checked against `BuildConfig.UNLOCK_HASH` |

How it fits together (package `billing/`):

- `BillingFeature.create()` reads the switch. The app container always wraps the engine with
  `BillingFeature.gate()` (`GatedDownloadManager`), so the picker, open/share intents and the
  watched folder all pass the same add gate. With billing off that gate lets everything through.
- `EntitlementManager` combines Play Billing (`PlayBillingSource`, Play Billing Library 9.2.1), the
  gift-code flag, a 14-day offline cache and the daily counter. `EntitlementResolver` holds the
  pure rules. Jobs already in the queue are never blocked.
- Purchases are acknowledged, pending and on-hold subscriptions do not unlock Premium, and builds
  without Google Play (sideloaded, GitHub releases) show "not available" while the free tier and
  gift codes keep working. Verification is client-side only (`queryPurchasesAsync()`).
- Gift codes: only a PBKDF2-SHA256 hash is built in, never the code. The input is trimmed,
  compared in constant time off the main thread, and limited to 5 tries per minute.

The hash comes from the environment variable `NZBPLUS_UNLOCK_HASH` (CI secret of the same name) or
from `unlockHash=` in `~/.android/nzbplus-release.properties`; without either, gift codes are off.
Generate one without the code ending up in your shell history:

```sh
python3 -c 'import base64,getpass,hashlib,os; c=getpass.getpass("Code: ").strip().encode(); s=os.urandom(16); n=600000; print("pbkdf2-sha256$%d$%s$%s" % (n, base64.b64encode(s).decode(), base64.b64encode(hashlib.pbkdf2_hmac("sha256", c, s, n, 32)).decode()))'
```

To switch it on: create the product in Play Console (see "In Play Console aanmaken" in
[docs/PLAY_STORE.md](docs/PLAY_STORE.md)), set `ENABLED = true`, and ship through a Play test track.

## Project layout

| Path | What |
|---|---|
| `core/` | Pure Kotlin/JVM: NZB parser, yEnc decoder, NNTP client, download engine, par2/unrar wrappers. Shared contracts are in `core/api/Contracts.kt`. |
| `app/` | Android app: Compose UI (`ui/`), foreground service, settings (DataStore), storage, `.nzb` import |
| `app/src/main/res/values*/` | Strings: English in `values/`, translations in `values-nl/`, `values-de/` and `values-fr/` |
| `app/src/main/jniLibs/` | `par2` (par2cmdline-turbo) and `unrar` built for Android, packaged as `lib*.so` |
| `tools/native/` | Script that rebuilds those binaries with the Android NDK |
| `docs/` | Build plan and icon sources |

### Translations

All user-facing text lives in string resources (`strings.xml`, `strings_platform.xml` and
`strings_messages.xml`). `:core` has no Android resources, so it reports messages as a
`UserMessage` (a `MessageKey` plus arguments, see `core/api/UserMessage.kt`) and the app turns
them into text in `ui/text/Messages.kt`. To add a message, add a key at the end of `MessageKey`,
map it in `Messages.kt` and add the string to all four `values*` folders; `MessagesTest` fails when
one is missing. Lint (`./gradlew :app:lintDebug`) reports missing or extra translations.

Post-processing works the way SABnzbd does it: NZB+ starts the bundled `par2` and `unrar`
executables from the app's native library folder.

## Licenses

NZB+ is licensed under the Apache License 2.0. The bundled binaries keep their own licenses:
par2cmdline-turbo (GPL-2.0) and unrar (freeware UnRAR license, extraction only). See
[`tools/native/README.md`](tools/native/README.md). The app shows all license texts, the GPL source
offer and the third-party list under Settings → About NZB+.

Privacy: NZB+ has no account, analytics, ads or tracking and only connects to the news servers you
add. See the [privacy policy](https://milzor.github.io/nzbplus/privacy/).
