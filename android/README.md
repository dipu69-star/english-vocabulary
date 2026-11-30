# English Vocabulary — native Android app

This folder is the full native Android version of English Vocabulary
(package `io.github.dipu69_star.twa`). It is **not** a website or a web
wrapper: it is a real app built with Android framework APIs only (no
third-party libraries), so it stays light (~565 KB) and smooth on normal
phones. It installs as an update over the old web-wrapper version (same
package name, same signing key).

## 2.0 platform modules
- `Theme.java` — Light/Dark/System palettes
- `LearnDb.java` — SQLite learning store (SRS progress, custom words,
  search history, recently viewed, quiz log, activity days)
- `Srs.java` — pure spaced-repetition scheduling (SM-2-lite), unit-tested
  on the JVM together with the search ranking
- `Content.java` — lazy parser for the learning-content assets:
  `grammar.json` (11 topics), `idioms.json` (118), `phrasal.json` (121),
  `conversations.json` (20 dialogues), all bundled offline

## Features
- 2,935 words, fully offline: Bangla meaning, Bangla pronunciation, IPA,
  part of speech, English definition, example sentence + Bangla translation,
  synonyms
- Search with relevance ranking (exact word first, then prefix, contains,
  Bangla meaning) — same logic as before
- Category and level filters, Word of the Day, favourites (★)
- Flashcards with a "learned so far" counter, 10-question quiz with a best
  score (distractors always have different meanings)
- Pronunciation via Android text-to-speech (en-US)
- Online dictionary lookup for words not in the library yet
- In-app update checker (reads this repo's latest GitHub release)
- Seasonal effects: delicate snow in winter, embers in summer

## Data
The word list lives in `../assets/words.js` (edit that file to add words).
Run `python3 make-words-dat.py` to regenerate `app/src/main/assets/words.dat`
for the app. Launcher icons are generated from the 512×512 store icon.

## Build
`manual-build.sh <versionCode> <versionName>` runs the manual pipeline
(aapt2 → javac → d8 → zipalign → apksigner) and signs with the project's
keystore.
