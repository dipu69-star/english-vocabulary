#!/usr/bin/env python3
"""Assemble the Phase 3 dataset: existing 2,935 rows + antonym backfill + new batches.
Writes tools/words-v3.json (array of 12-string arrays). Dedupe: case-insensitive by word, first wins
(existing rows win over new batches)."""
import json, sys, importlib.util, glob, os

HERE = os.path.dirname(os.path.abspath(__file__))

def load_mod(path, var):
    spec = importlib.util.spec_from_file_location("m_" + os.path.basename(path), path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
    return getattr(m, var)

existing = json.load(open("/tmp/existing.json"))
assert len(existing) == 2935 and all(len(r) == 11 for r in existing)

ant = {}
ant.update(load_mod(os.path.join(HERE, "antonyms.py"), "ANTONYMS"))
ant.update(load_mod(os.path.join(HERE, "antonyms2.py"), "ANTONYMS2"))
ant = {k.lower(): v for k, v in ant.items()}

# Weak / awkward entries dropped at assembly for quality (see report).
DROP = {
    # b01 science
    "solution mix", "orbit path", "universe size", "cyclone wind", "echo sound", "shadow length",
    # b02 sports
    "defeat score", "record break", "balance skill", "climbing sport", "shooting sport",
    # b03 politics
    "verdict day",
    # b06 daily
    "problem solve", "text message send",
    # b07 food
    "cloves spice",
    # b08
    "twins baby",
    # b09 travel
    "booking confirm", "river bank side",
    # b10 work
    "politician job", "pilot job", "driver job", "school teacher job", "order confirm",
}

rows, seen = [], set()
def add(row, source):
    key = row[0].strip().lower()
    if key in seen:
        return "dup"
    if key in DROP:
        return "drop"
    seen.add(key)
    rows.append(row)
    return "ok"

stats = {"existing": 0, "backfilled": 0}
for r in existing:
    row = list(r) + [ant.get(r[0].strip().lower(), "")]
    if row[11]:
        stats["backfilled"] += 1
    add(row, "existing")
    stats["existing"] += 1

batch_stats = {}
for f in sorted(glob.glob(os.path.join(HERE, "batches", "*.py"))):
    words = load_mod(f, "WORDS")
    ok = dup = drop = 0
    for w in words:
        assert len(w) == 12, (f, w[0], len(w))
        r = add(list(w), f)
        if r == "ok": ok += 1
        elif r == "dup": dup += 1
        else: drop += 1
    batch_stats[os.path.basename(f)] = (ok, dup, drop, len(words))

json.dump(rows, open(os.path.join(HERE, "words-v3.json"), "w"), ensure_ascii=False, indent=0)
print("existing rows:", stats["existing"], "| antonym-backfilled:", stats["backfilled"])
for k, v in batch_stats.items():
    print(f"{k}: kept={v[0]} dup={v[1]} dropped={v[2]} raw={v[3]}")
print("TOTAL ROWS:", len(rows), "| NEW WORDS KEPT:", len(rows) - 2935)
