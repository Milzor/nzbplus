# Content rating (IARC questionnaire)

Play Console → App content → Content rating. The questionnaire must be answered truthfully and
updated when the content changes ([source](https://support.google.com/googleplay/android-developer/answer/9898843)).
Background: [PLAY_STORE.md §4.3–4.4](../PLAY_STORE.md).

## Category

**"All other app types"** (it is a utility / download tool, not a game, social or communication app).

## Draft answers

| Topic | Answer | Why |
|---|---|---|
| Violence, blood, fear | No | The app contains no such content itself. |
| Sexuality, nudity | No | Idem. |
| Language (profanity) | **No — after the owner fixes `welcome`** | The current empty-queue text in `values/strings.xml` (`welcome`) contains the Dutch insult "eikel". Replace it before release, otherwise the honest answer is "Yes, mild". |
| Controlled substances, gambling | No | No content, no simulated or real gambling. |
| Does the app allow users to interact or exchange content with each other? | No | NZB+ has no chat, posting or sharing between users. It only downloads from the user's own server. |
| Does the app share the user's current location with other users? | No | No location access. |
| Does the app allow users to purchase digital goods? | No (today). **Yes** once the subscription ships. | Update the questionnaire then. |
| Unrestricted internet access / web browser | **No** | The app has no browser or web view; it is an NNTP download client for the user's own server. Links open the external browser. If the form asks whether the app *can be used to obtain content from the internet*, answer **Yes** and describe it as below. |
| Is the app a "news" app / user-generated content? | No | Usenet newsgroups are not browsed or displayed; only files referenced in an NZB are downloaded. |

Suggested description where free text is asked:

> NZB+ is a download client. The user connects it to a Usenet news server from their own provider
> and adds NZB files they obtained themselves. The app downloads, verifies and extracts those
> files. It does not provide, browse, search or display any content itself.

Expected result: rated for everyone / PEGI 3 / USK 0 (or "Rating pending" variants per region).
The target audience is set separately to **18+** (App content → Target audience and content),
so the app is out of the Families programme.
