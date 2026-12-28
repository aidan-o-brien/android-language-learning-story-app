# Story Listener

Have Claude write a story at your level, or import a PDF, and hear it read aloud. Tracks your place in each story and how
many times you've heard each word. Android 8.0 or newer.

## Using it
The idea is a loop: get a story, listen to it, keep the words you didn't know, and have them come back
in the next story.

1. Pick a language mode at the top.
2. Tap **Make my next story**, choose a level, length and topic, then **Write my story**. Claude is asked
   to reuse the words you're learning, and the story goes straight into your library.
3. Press play. Tap a word to see it in English and **Save for review**; saved words are underlined.
   Tap elsewhere in a sentence, or hold it, to read from there.
4. **Review** brings saved words back as flashcards, after 1, 3, 7, 14, 30, then 60 days.
   "Forgot" starts a card again. *Listen first* plays the sentence before showing it.
5. **Progress** shows your streak, daily goal and last seven days, and saves or restores a backup.

### Stories included
French mode starts with four classics retold at B1, each in five chapters: *Le Comte de Monte-Cristo*,
*Les Misérables*, *Le Tour du monde en quatre-vingts jours* and *Le Fantôme de l'Opéra*. They sit below
your own stories, and one you delete stays deleted.

To include more, add a text file to `app/src/main/assets/stories/`, named like `fr-FR_5-name.txt`: a `# Title` line,
`## Chapter` headings, one paragraph per line, then a `NOTES` line followed by the study notes.

### Writing stories in the app
This needs your own Claude API key: create one at <https://platform.claude.com>, add some credit, and
paste it into the app once. API use is billed separately from a Claude subscription. Opus 5.6 is the
default at roughly 5¢ a story; Sonnet 5.6 and Haiku 5.5 cost less. The actual cost of each story is
shown when it's ready. A monthly spend limit can be set on the same site.

The key stays on the phone, is left out of backups, and is sent only to Claude. The level, length,
topic and the words you're learning are sent with each request.

Writing carries on if you leave the app, and a notification says when the story is ready (allow
notifications to see it).

Without a key, **Send to Claude** hands the same request to the Claude app; share the PDF it makes
back to Story Listener, or add any PDF with the + button.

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
