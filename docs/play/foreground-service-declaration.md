# Foreground service and background transfer declaration

Play Console → App content → **Foreground service permissions**. Required because NZB+ targets
Android 14+ and declares `FOREGROUND_SERVICE_DATA_SYNC`
([source](https://support.google.com/googleplay/android-developer/answer/13392821)). Background:
[PLAY_STORE.md §4.6–4.7](../PLAY_STORE.md).

## What the app declares

| Manifest entry | Used for |
|---|---|
| `RUN_USER_INITIATED_JOBS` + `DownloadJobService` (`BIND_JOB_SERVICE`) | **Android 14+**: downloads run as a user-initiated data transfer (UIDT) job |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC` + `DownloadService` (`foregroundServiceType="dataSync"`) | **Android 10–13**, and on 14+ only as a fallback when the job cannot be scheduled |
| `WAKE_LOCK` | Partial wake lock + Wi-Fi lock while bytes are actually transferred |
| `RECEIVE_BOOT_COMPLETED` (merged in by WorkManager) | Only WorkManager's own rescheduling of the periodic watched-folder scan after a reboot. Nothing starts a transfer or a foreground service at boot. |
| *not declared*: `specialUse`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | — |

Design (code in `app/src/main/kotlin/nl/milzor/nzbplus/service/`):

- The transfer is started only from a user action: adding an NZB, resuming the queue while the
  app is visible, or tapping **Resume** in our notification (`BackgroundTransfer.start`).
- On Android 14+ a UIDT job is scheduled with `setUserInitiated(true)`, a network constraint and an
  estimated byte count; it shows the progress notification via `setNotification` and reports
  transferred bytes. It ends itself (`jobFinished`) as soon as the queue is empty or paused.
- If Android stops the job (user stop in Task Manager, quota) or the dataSync service reaches its
  6-hour limit (`Service.onTimeout`, Android 15+), the queue is paused and a notification with
  **Resume** is shown. Loss of network lets JobScheduler restart the job when the network returns.
- NZBs added in the background by the watched folder (WorkManager) do not start a transfer;
  the user gets a notification and downloads start when they open the app.
- Verification/repair/extraction of a job happens right after its download, inside the same
  transfer, so the user gets a usable result. The job ends when nothing is left to process.
- Demo mode never starts a job or service.

## Form answers (dataSync)

**Foreground service type:** Data sync

**Use case:** *Network transfer: upload or download* (if the list offers it), otherwise *Other*
with the description below.

**Description (paste, English):**

> NZB+ is a Usenet download client. When the user adds an NZB file or taps Resume, the app
> downloads the files listed in it from the user's own news server, then verifies, repairs and
> extracts them. On Android 14 and later this runs as a user-initiated data transfer job; the
> dataSync foreground service is used on Android 10 to 13, and on newer versions only when the job
> cannot be scheduled. The transfer is always started by the user, shows an ongoing notification
> with progress and a Pause button, and stops as soon as the queue is finished or paused.

**User impact if the task is deferred or interrupted (paste):**

> Downloads are often several gigabytes and take minutes to hours. If the system stopped the
> transfer when the user leaves the app or the screen turns off, the download would stall and the
> user would have to keep the app open the whole time. Partly downloaded files would also stay
> unverified and unusable until the user returns.

**Video link:** an unlisted YouTube video (30–60 s) showing:

1. Open NZB+, add an NZB (Queue → Add NZB, or open an .nzb from Files).
2. The progress notification appears (pull down the shade), with speed and the Pause button.
3. Press Home / turn off the screen; after a moment turn it on again: the download continued.
4. Tap Pause in the notification; the notification changes to "Downloads paused" with Resume.

Record it with a real server (e.g. the test NNTP server from `tools/nntp-server` reachable from a
device on the LAN, or a provider test account), **not** in demo mode: demo mode does not start
the background transfer. Use neutral file names (own test data, Linux ISOs).

- [ ] Video recorded and uploaded (unlisted): `<VIDEO_URL>`
