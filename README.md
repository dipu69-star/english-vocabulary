# English Vocabulary

**4,101 English words with Bangla meanings — a full native Android learning app.**

Version 2.2 is a real native app (Android framework APIs only, ~565 KB), fast
and smooth on normal phones, and it works completely offline. It is no longer
a website.

## Download
Get the latest APK from the
[Releases page](https://github.com/dipu69-star/english-vocabulary/releases/latest).
Open the downloaded `EnglishVocabulary.apk` to install. If an
"App scan recommended" box appears, don't worry — it shows for every app
installed outside the Play Store. Tap "Install without scanning", then Install.

Already have an older version? Just install the new APK over it — it updates
in place and keeps your favourites and learning progress.

## Features
- Bangla meaning + Bangla pronunciation + IPA for every word, English
  definition, example sentence with Bangla translation, synonyms — and
  antonyms for 1,166 words
- 20 categories, including Science, Sports, Politics, Literature, Finance,
  Communication, Social Life and Academic
- Smart search (exact word first) with search history, category & level
  filters (levels shown with CEFR bands A1–A2 / B1–B2 / C1)
- Home dashboard: words learned, review due, learning streak, daily goal,
  quiz accuracy, weekly activity
- Spaced-repetition flashcards (Again / Hard / Good / Easy) — words come
  back right before you forget them
- 8 quiz modes: English→Bangla, Bangla→English, synonyms, antonyms,
  fill in the blank, spelling, listening, mixed — with explanations after
  each answer, an optional auto-next (Off / 2s / 3s / 5s) that moves to the
  next question by itself, and quiz history
- Word of the Day, daily challenge, favourites, recently viewed, related words
- Personal notebook: add your own words and folders
- Pronunciation with US/UK accent and slow playback
- Light / Dark / System themes, seasonal snow & ember effects, and a
  floating bottom navigation bar with a highlighted current tab
- Learn modules: Grammar (11 topics explained in Bangla), 118 Idioms,
  121 Phrasal Verbs, and 20 Speaking-practice dialogues — all offline
- Backup & restore, batch vocabulary import (JSON/CSV) — no ads, no
  account, no tracking

## Source
The native app source is in [`android/`](android/). The full word list lives
in [`android/tools/words-v3.json`](android/tools/words-v3.json) — 4,101 words
with 12 fields each (including antonyms), easy to edit;
`android/tools/make-words-dat.py` packs it into the app's data file.
