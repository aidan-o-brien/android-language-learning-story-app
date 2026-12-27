# Story Listener

Import a PDF story and have your phone read it aloud. Tracks your place in each story and how
many times you've heard each word. Android 8.0 or newer.

## Using it
1. Pick a language mode at the top. Stories and words are shown for that language only.
2. Tap **Copy a story prompt for Claude**, fill in the level and topic in the Claude app, and share the
   PDF back to Story Listener (or tap **Import PDF**).
3. Press play. Tap any sentence to jump to it. The list icon picks a chapter; the info icon shows
   new vocabulary and the grammar notes.
4. The **Words** tab lists every word you've heard in the current language.

A word is counted when its sentence has been read to the end, so skipping doesn't count and
listening again does.

Chapters are found from headings in larger type, or lines such as "Chapitre 2". Everything after a
line saying **STORY NOTES** is shown as notes, and is neither read aloud nor counted.

If a language has no voice, add it under your phone's **Text-to-speech** settings.

## Building
`gradle testDebugUnitTest assembleDebug` with the Android SDK (platform 35) installed.
The APK is written to `app/build/outputs/apk/debug/`.

**Signing key:** to update an installed copy without erasing your progress, put your original
`debug.keystore` in the project root before building. It is git-ignored on purpose: don't commit it.
