#!/usr/bin/env python3
"""Regenerate app/src/main/assets/words.dat from tools/words-v3.json.

words-v3.json is the single editable dataset: an array of rows, each row an
array of 12 strings in this order:
  word, ipa, banglaPronunciation, banglaMeaning, pos, category, level,
  definition, example, exampleBangla, synonyms, antonyms
(11-field rows are accepted and padded with an empty antonyms field.)

Dedupes by word, case-insensitive, first entry wins (same rule as the apps
and the older words.js converter), then writes one word per line with the
12 fields joined by U+0001.
"""
import json, pathlib

here = pathlib.Path(__file__).resolve().parent
proj = here.parent
raw = json.loads((here / "words-v3.json").read_text(encoding="utf-8"))

seen, words = set(), []
for r in raw:
    r = [str(x) for x in r]
    if len(r) == 11:
        r = r + [""]
    assert len(r) == 12, f"row for {r[0]!r} has {len(r)} fields"
    k = r[0].strip().lower()
    if k in seen:
        continue
    seen.add(k)
    words.append(r)

out = proj / "app/src/main/assets/words.dat"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_bytes(("\n".join("\u0001".join(r) for r in words) + "\n").encode("utf-8"))
print("words.dat:", len(words), "words")
