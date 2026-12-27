# Story Listener

Import a PDF story and have your phone read it aloud. Tracks your place in each story and how
many times you've heard each word. Android 8.0 or newer.

## Using it
1. Pick a language mode at the top. Stories and words are shown for that language only.
2. Tap **Copy a story prompt for Claude**, fill in the level and topic in the Claude app, and share the
   PDF back to Story Listener (or tap **Import PDF**).
3. Press play. Tap any sentence to jump to it. The list icon picks a chapter; the info icon shows
   new vocabulary and the grammar notes.
4. Tap a word to see it in English (tap elsewhere in a sentence, or hold it, to read from there).
5. The **Words** tab lists every word you've heard in the current language.

## Voices
The voice icon in a story lets you pick among your phone's voices (free), or use a much more natural
AI voice from Google Cloud Text-to-Speech ("Chirp 3: HD"). For the AI voice:

1. In the [Google Cloud console](https://console.cloud.google.com/), create a project and turn on billing.
2. Enable the **Cloud Text-to-Speech API**.
3. Under **APIs & Services → Credentials**, create an API key and restrict it to that API.
4. Paste it into the app's voice screen. Never commit it to this repository.

Google gives a monthly free allowance and charges beyond it: check
[current pricing](https://cloud.google.com/text-to-speech/pricing). Setting a budget alert is sensible.
The text of your stories is sent to Google when this voice is used. Audio is cached on the phone.

Word translation runs on the phone (Google ML Kit), after a one-off download per language.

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
