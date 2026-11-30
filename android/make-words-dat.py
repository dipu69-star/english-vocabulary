#!/usr/bin/env python3
"""Regenerate assets/words.dat from the repo's assets/words.js (the RAW list).
Dedupes by word (first entry wins, same rule as the apps) and writes one
word per line, the 11 fields joined by U+0001."""
import json, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
s = (root / "assets" / "words.js").read_text(encoding="utf-8")
a = s.index("const RAW=[") + len("const RAW=")
b = s.rindex("];")
body = s[a:b].rstrip()
if body.endswith(","):
    body = body[:-1]
raw = json.loads(body + "]")
seen, words = set(), []
for r in raw:
    k = r[0].strip().lower()
    if k in seen:
        continue
    seen.add(k)
    words.append(r)
out = pathlib.Path(__file__).resolve().parent / "app/src/main/assets/words.dat"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_bytes(("\n".join("\u0001".join(r) for r in words) + "\n").encode("utf-8"))
print("words.dat:", len(words), "words")
