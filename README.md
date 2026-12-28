# Story Listener

Import a PDF story and have your phone read it aloud. Tracks your place in each story and how
many times you've heard each word. Android 8.0 or newer.

## Using it
The idea is a loop: get a story, listen to it, keep the words you didn't know, and have them come back
in the next story.

1. Pick a language mode at the top.
2. Tap **Make my next story**, choose a level, length and topic, and send the request to the Claude app.
   It asks Claude to reuse the words you're learning. Share the PDF back to Story Listener.
3. Press play. Tap a word to see it in English and **Save for review**; saved words are underlined.
   Tap elsewhere in a sentence, or hold it, to read from there.
4. **Review** brings saved words back as flashcards, after 1, 3, 7, 14, 30, then 60 days.
   "Forgot" starts a card again. *Listen first* plays the sentence before showing it.
5. **Progress** shows your streak, daily goal and last seven days, and saves or restores a backup.

### Listening practice
Under each story (swipe the row to see them all):
- **Hide text**: listen first, tap a sentence to reveal it.
- **English**: the current sentence's translation underneath.
- **Pause to repeat**: a gap after each sentence for you to say it.
- **Slow replay**: each sentence again, slower. Its words are counted once.
- **Sleep timer**: 10, 20 or 30 minutes, stopping at the end of a sentence.

The list icon picks a chapter, the info icon shows new vocabulary and grammar notes, and the **Words**
tab lists every word you've heard.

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
