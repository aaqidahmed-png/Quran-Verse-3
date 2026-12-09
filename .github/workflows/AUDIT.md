# Audit report

Scope: every source file, the manifest, resources and Gradle config.

## What was checked, and how
| Check | How | Result |
|---|---|---|
| Full-round verse order | Python port of the deck/pool/offline logic (`tests/deck_sim.py`), 3 full rounds of 6,236 verses with a randomly failing network | Each verse once, none skipped |
| Overlapping refreshes | 20 randomized runs with refreshes interleaved during a download | Deck position always stays in range |
| Offline first launch | Simulated | No crash, no skipped verse |
| Bismillah stripping | 6 cases on Uthmani-style text (including 1:1, 9:1 and 27:30) | All pass |
| Resource references | Script: every `R.*` and `@...` reference exists | All resolve |
| Manifest | Every component class exists; exported flags reviewed | OK |
| XML | All files parse | OK |
| Security greps | No plain-http URLs, no logging, no WebView | Clean |

NOT done: the code has not been compiled or run on a device or emulator (no Android SDK in the build
environment, and the compiler download was blocked). Do a first build in Android Studio and test on a
real phone; see "Please verify on a device" below.

## Issues found and fixed
| # | Severity | Problem | Fix |
|---|---|---|---|
| 1 | High | Turning auto-change off while a download was in flight could re-post the notification after the service stopped, leaving an undismissable ongoing notification | `destroyed` flag, guarded posts, notification cancelled in `onDestroy` |
| 2 | High | A slow prefetch could delay "Next verse" (same thread, lock held during network) | Separate refresh and prefetch threads; network never runs under the lock |
| 3 | High | `OutOfMemoryError` from a huge gallery photo is an `Error`, not an `Exception`, so it would crash the app | Photo loading and saving catch `Throwable`; photo downscaled to 1600 px |
| 4 | Medium | Server response was trusted: no size limit, verse number and surah/ayah values unchecked | 200 KB body cap, answer must match the requested verse, surah 1-114, ayah >= 1, text length caps, only known translation editions accepted |
| 5 | Medium | Foreground service start can be refused on Android 12+ when started from the background, which crashes | `VerseService.start` catches the failure |
| 6 | Medium | Saved-verse pool and 6,236-verse deck were re-parsed on every call and rewritten with every setting change | Held in memory; stored in a separate preferences file |
| 7 | Medium | Two refreshes overlapping could advance the deck twice | Position re-checked before advancing |
| 8 | Medium | Deck loaded from storage was trusted | Accepted only if it is a true permutation of 1..6236, otherwise reshuffled |
| 9 | Low | Notification permission was requested on every launch | Asked once |
| 10 | Low | Rapid unlock bursts caused a burst of downloads | 2-second throttle |
| 11 | Low | Half-written background photo possible on failure | Written to a temp file, then renamed |
| 12 | Low | Widget background was re-drawn (3 bitmaps) on every update | Cached by theme, opacity and photo version |
| 13 | Low | `allowBackup` was on; cleartext policy implicit | `allowBackup=false`, `usesCleartextTraffic=false` |
| 14 | Low | Settings result could touch a destroyed screen after rotation | Guarded |
| 15 | Low | Out-of-range opacity values in storage could break drawing | Clamped on read and write |
| 16 | Low | Two spots the Kotlin compiler might reject (shadowed name, non-local return in `synchronized`) | Rewritten more plainly |

## Second audit (after adding the full-screen verse)
| # | Severity | Problem | Fix |
|---|---|---|---|
| 17 | Medium | Full-screen verse left open with "stay until I close it" would still be there after the screen turned off and on again | Closed when the screen turns off |
| 18 | Medium | Turning on the full-screen verse while auto-change was off did nothing (it is drawn by the background service) | Enabling it also turns auto-change on |
| 19 | Medium | Many quick taps on "Next verse" during a slow or offline download queued many network requests | At most 2 refreshes waiting; extra taps are dropped |
| 20 | Low | Popup could appear after the screen was switched off again while the verse was loading | Checked before showing |
| 21 | Low | Full-screen verse buttons could sit under the navigation bar or a camera cut-out | Bottom padding for the navigation bar; cut-out mode set |
| 22 | Low | `BootReceiver` was exported without need | Not exported (Android still delivers the boot broadcast to it) |
| 23 | Medium | Every build was signed with a new random key, so a new APK could not be installed over the old one | Fixed personal signing key committed in `app/personal.jks`; later builds install as updates |

Reviewed and found fine: the permission round-trip (switch stays off until Android confirms "Display over other apps",
and shows off again if the permission is later revoked); overlay add/remove on the main thread only; no leaked window on
service stop; Next on the overlay restarts the auto-close timer; deck logic unchanged (simulation re-run, passes).

## Lock-screen verse (added after the second audit)
- New `LockVerseActivity`, shown above the lock screen with `setShowWhenLocked`; closes on screen-off and on unlock.
- Opened by the service on screen-on, only when the phone is locked and "Display over other apps" is granted.
- A 1-pixel invisible overlay window is kept so Android 15 still allows the background start.
- NOT verified on a device: some phones (or Android versions) may refuse to start a page from the background.
  If so, the notification still works and the after-unlock popup is the fallback.

## Search, Memorise, Favorites and Settings additions
- Word search and topic chips use the alquran.cloud search endpoint; the response format was written from the public
  documentation and NOT verified against the live service. If a search fails the screen says so; verse loading is unaffected.
- The Urdu translation (`ur.jalandhry`) is requested together with the others. If the service rejects it, loading falls back
  to the earlier set of translations, so verses always load.
- Saved verses from before the update have no Urdu text; they are downloaded again when needed (offline, the old copy is used).
- Topic chips search for a related word; they do not show verse counts.

## Known limits (by design, not bugs)
- The personal signing key and its password are in the repository. That is fine for a private repository and a phone
  you own, but do not publish this app with it.
- The full-screen verse needs "Display over other apps". Some phones (Xiaomi, Oppo, Vivo) also need
  "Display pop-up windows while running in the background". Banking and some secure apps hide overlays by design.
- Android may stop background apps on some phones (Xiaomi, Oppo, Vivo, Samsung). Set battery use to Unrestricted.
- The 5-minute timer does not run while the phone is in deep sleep; the next unlock changes the verse anyway.
- The notification is not themed and uses the system font (Android does not allow otherwise). The widget uses theme colours but the system font.
- `BootReceiver` is exported (required to receive the boot broadcast). The worst another app can do is
  start this app's own service, and only when auto-change is on.
- `foregroundServiceType="specialUse"` is fine for sideloading; Google Play requires a justification form.
- The verse API (alquran.cloud) is a third-party service. If it is down, saved verses keep rotating.

## Please verify on a device
1. First build compiles (Kotlin 1.9.24, AGP 8.5.2, compileSdk 34).
2. Verse text: the first ayah of a surah (for example 2:1, 112:1) shows no leading Bismillah, in Arabic and in both translations. The Arabic is handled in code; the English and Bengali were not verified against the live API.
3. Unlock and 5-minute changes work with the screen off for a while; battery setting on Unrestricted.
4. Turn auto-change off: the notification disappears and stays gone.
5. Airplane mode: the app keeps showing saved verses and does not crash.
6. Pick a very large photo for the background; rotate the phone while it loads.

## Lock-screen audit (final pass)
Verdict: the big full-screen verse on the lock screen cannot be proven without a phone. Three layers are now built:
1. LockVerseActivity over the lock screen (needs "Display over other apps"); Next is not possible there on every phone, Unlock is.
2. Backup: if Android refuses to open it, the service posts a full-screen-intent notification (Android 14+: allow in Settings > Allow full-screen notifications).
3. Guaranteed: "Show the verse as my lock-screen wallpaper" draws the verse big behind the clock; Next verse stays in the notification.
Other fixes: 5 s throttle on screen-off refresh, Memorise no longer re-picks on resume, "Qur" topic keyword, battery and full-screen shortcuts, new diagnostics lines.
Not verified here: Kotlin compile (first GitHub build), search endpoint format, Samsung behaviour.
