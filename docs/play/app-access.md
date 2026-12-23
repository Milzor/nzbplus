# App access: instructions for Google Play reviewers

Play Console → *App content* → *App access*. Choose **"All or some functionality in my app is
restricted"** and add the instructions below as one set (English, max. 5 sets; see
[PLAY_STORE.md §4.5](../PLAY_STORE.md)). Name of the set: **Demo mode (no account needed)**.

NZB+ has no login, no account and (for now) no paywall. The only thing a reviewer lacks is a
Usenet (NNTP) server: NZB+ is a download client and the user brings their own provider. Demo mode
covers that.

## Text to paste into Play Console

> NZB+ is a download client for Usenet (NNTP). It has no account or login of its own; users
> connect it to a news server from their own Usenet provider. To review the app without such a
> server, use the built-in demo mode:
>
> 1. Open NZB+ and go to the **Settings** tab (left rail on tablets, bottom bar on phones).
> 2. Scroll to the card **About and help** and switch on **Demo mode**.
> 3. An amber banner "DEMO MODE: simulated downloads, no data is transferred" now appears at the
>    top of every screen. The **Queue** tab shows sample jobs that "download", get verified,
>    repaired and extracted, and then move to the **History** tab with a processing log.
> 4. Tap **Add sample download** (in the banner or in the settings card) to add another job. You
>    can pause, resume, reorder, change priority and remove jobs, set a speed limit, and retry
>    failed jobs in History. Adding any .nzb file via **Add NZB** also works in demo mode.
> 5. In demo mode, **Test connection** in the server dialog is simulated and makes no network
>    connection.
> 6. Switch demo mode off with **Turn off** in the banner. The real download engine is then used
>    again; it needs a news server (host, port, user name, password) from a Usenet provider.
>
> Demo mode does not transfer any data. Real downloads run as a user-initiated data transfer job
> (Android 14+) or a dataSync foreground service (Android 10–13), always with a notification.

## Optional: a real server for the reviewer

Only needed if Google asks for a working download. Then add a second set with a test account at a
Usenet provider (paid by the owner, reusable, no 2FA) and a small, freely licensed test NZB (for
example one you posted yourself). Fill in:

| Field | Value |
|---|---|
| Host | `<provider host>` |
| Port / SSL | `563`, SSL/TLS on |
| User name | `<user>` |
| Password | `<password>` |
| Test NZB | `<public URL of a small own .nzb>` |

Do not put a real account in this repository.

## Checklist before submitting

- [ ] Build that is uploaded has demo mode (Settings → About and help → Demo mode).
- [ ] The banner and the sample jobs are visible on a tablet and a phone screen.
- [ ] The instructions above are pasted in English.
- [ ] If a subscription is added later: describe the free mode and give a promo code (PLAY_STORE.md §9.1).
