# Data safety form (Play Console → App content → Data safety)

Draft answers for NZB+ as built on `feat/play` (December 2026). Re-check them whenever a library or
feature is added: an analytics/crash SDK, an in-app web view, Play Billing or any server of our own
changes the answers. Background and sources: [PLAY_STORE.md §4.1–4.2](../PLAY_STORE.md).

## Basis for the answers

Verified in the code (and by the `play-policy-insights` audit of 23-12-2026, status "Compliant"):

- Dependencies: AndroidX (Core, Activity, Lifecycle, Compose, Material 3, Navigation 3, DataStore,
  DocumentFile, WorkManager, Fragment), Kotlin stdlib, kotlinx.coroutines, kotlinx.serialization and
  Google Play Billing (inactive while `BillingConfig.ENABLED = false`). No
  analytics, advertising, crash-reporting or HTTP-client libraries (OkHttp was removed as unused).
- The only network traffic is NNTP (plain or TLS) to the news servers the **user** configures:
  login (AUTHINFO user/password) and `BODY <message-id>` requests for the articles in the NZB.
- Links (source code, licenses, privacy policy) open in the user's browser via `ACTION_VIEW`.
- Settings (incl. server passwords) are stored in app-private DataStore and excluded from cloud
  backup (`data_extraction_rules.xml`, `backup_rules.xml`). Queue, history and downloads stay on
  the device.

"Collected" in Play's sense means transmitted off the device to the developer or a third party.
Data sent to a service the user chooses and controls (here: their own Usenet provider) where the
developer never receives it is the closest match to Google's "user's own cloud storage" example,
which needs no declaration. This is our reading; Google does not mention NNTP servers explicitly
**[not verified]**.

## Answers

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **No** |
| Is all of the user data collected by your app encrypted in transit? | n/a (nothing collected). If Play still asks: Yes for TLS servers; the user can choose a plain server, so answer conservatively. |
| Do you provide a way for users to request that their data is deleted? | n/a (nothing collected). In-app deletion of jobs/history/servers and uninstall remove everything. |
| Independent security review (MASVS) | No |
| UPI / Families | Not applicable (target audience 18+) |

Result on the store page: **"No data collected"** and **"No data shared with third parties"**.

## When the answers change

| Change | Impact |
|---|---|
| Play Billing subscription (groundwork is in the code since the billing merge, behind `BillingConfig.ENABLED = false`; it already adds the `com.android.vending.BILLING` permission, which needs no data safety entry by itself) | Purchase history is handled by Google Play. Google's guidance: data collected by Google Play's billing for the purchase is not declared by the developer, but if the app itself sends purchase tokens to a server of ours, declare *Financial info → Purchase history*. Re-check when billing ships. |
| Crash reporting (Firebase Crashlytics, Sentry, …) | Declare *App info and performance → Crash logs / Diagnostics*, collected, not shared, purpose *App functionality / Analytics*. Avoid if possible. |
| In-app indexer search or any HTTP API of ours | Re-evaluate *App activity* and *Search history*. |

## Privacy policy URL

`https://milzor.github.io/nzbplus/privacy/` (source: [`docs/privacy/`](../privacy/index.html),
also in nl/de/fr). Before submitting:

- [ ] Replace `CONTACT_EMAIL` in `docs/privacy/*/index.html` and in
      `app/src/main/res/values/strings_play.xml` (`contact_email`).
- [ ] Enable GitHub Pages for the repository (Settings → Pages → *Deploy from a branch*,
      branch `main`, folder `/docs`) and check that the URL above loads without login.
