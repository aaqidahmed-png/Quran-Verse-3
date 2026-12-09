# Quran Verses (Android)

Shows a random verse of the Quran (Arabic + translation) and changes it:
- every time the phone is unlocked
- every 5 minutes

Where you see it: an ongoing notification (visible on the lock screen), a home-screen widget, and the app itself.

## Build
1. Install Android Studio (Koala or newer).
2. File > Open > select this folder. Let Gradle sync.
3. Plug in a phone (USB debugging on) and press Run, or Build > Build APK(s).
   The APK is in app/build/outputs/apk/debug/.

## Notes
- Verses come from https://api.alquran.cloud (Uthmani text, Sahih International English, Bengali).
  Each verse is cached on the phone, so it keeps rotating through saved verses when offline.
  First launch needs internet once.
- Allow notifications when asked (Android 13+).
- Some phones (Xiaomi, Oppo, Vivo, Samsung) kill background apps: set the app's battery usage to "Unrestricted".

## Appearance (Settings screen)
- Themes: Emerald, Night aurora, Mountain dusk, Sea sunset, Midnight, or your own photo.
- Fonts: built-in families, plus any .ttf/.otf you drop into app/src/main/assets/fonts
  (see the README.txt there). Fonts apply inside the app only; the notification and widget use the system font.
- Opacity sliders: verse panel, text, and widget background.

## Quality
See AUDIT.md for the audit, the fixes, and a device checklist. `python3 tests/deck_sim.py` runs the logic stress tests.

## Get the APK without Android Studio
1. Create a free GitHub account and a new repository; upload this whole folder (including the hidden .github folder).
2. Open the repository's Actions tab > "Build APK" > Run workflow.
3. When it finishes (about 5 minutes), open the run and download "QuranVerses-apk" (a zip containing app-debug.apk).
4. Copy app-debug.apk to your phone, open it, and allow "Install unknown apps" for your file manager or browser when asked.
(This is a debug-signed APK, fine for personal installation. It is not for the Play Store.)

## Full-screen verse after unlock
Settings > "Show the verse full screen after I unlock". Android asks you to allow "Display over other apps".
Optional: also every 5 minutes while you use the phone, and an auto-close timer.
On some phones (Xiaomi, Oppo, Vivo) also allow "Display pop-up windows while running in the background" in the app's permissions.

## Keeping it alive on Samsung
Settings > Battery > Background usage limits > Never sleeping apps > add Quran Verses.
Without this, the phone may stop the app and the full-screen verse will not appear after unlock.

## Updating the app
Builds are now signed with a fixed key (`app/personal.jks`). The first time after this change you must uninstall the
old app once; after that, new builds install over it and keep your settings and verse position.

## Verse on the lock screen
Settings > "Show the verse full screen on my lock screen". Every time the screen wakes, a full-screen verse page opens
over the lock screen. "Next verse" changes it; "Unlock" shows the normal PIN / fingerprint prompt. Needs
"Display over other apps". The verse changes each time the screen turns off, so a fresh one is ready when you wake the phone.

## Lights and touch effects
Settings > "Animated lights and glow" (0% turns them off). Soft lights and stars drift behind the verse and shift as you
tilt the phone; the verse panel has a slow glowing edge; touching the screen sends out a ring of light; swiping the verse
sideways shows the next one. They are switched off automatically if the phone has animations turned off.

## Screens (bottom bar)
- **Today**: the verse, Next verse, Save, Share, Memorise. Swipe the verse sideways for the next one.
- **Search**: type a word (English, Arabic or Bengali), a reference such as 2:255, or tap a topic.
- **Memorise**: add verses by reference (or tap Memorise on Today). Practice shows the opening words, you recall the rest.
- **Favorites**: verses you saved.
- **Settings**: theme, fonts, opacity, lights, languages (English, Bengali, Urdu, or two together), change on unlock,
  timer (off / 5 / 15 / 30 minutes / hourly), full-screen options, add home-screen widget, lock-screen diagnostics.
