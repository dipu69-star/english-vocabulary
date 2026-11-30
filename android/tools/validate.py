#!/usr/bin/env python3
"""Phase 3 dataset validation (required checks from the task)."""
import json, collections, re

rows = json.load(open("words-v3.json"))
CATS = {"daily","food","travel","education","business","health","tech","nature",
        "emotion","family","work","advanced",
        "science","sports","politics","literature","finance","communication","social","academic"}
LEVELS = {"Beginner","Intermediate","Advanced"}

total = len(rows)
words = [r[0] for r in rows]
uniq = len({w.strip().lower() for w in words})
print("total rows:", total)
print("unique words (case-insensitive):", uniq, "== total:", uniq == total)
bad_fields = [r[0] for r in rows if len(r) != 12]
print("rows not exactly 12 fields:", len(bad_fields), bad_fields[:5])
bad_empty = [r[0] for r in rows if not r[0].strip() or not r[3].strip()]
print("rows with empty word/banglaMeaning:", len(bad_empty), bad_empty[:5])
bad_cat = [r[0] for r in rows if r[5] not in CATS]
print("rows with unknown category:", len(bad_cat), bad_cat[:5])
bad_lvl = [r[0] for r in rows if r[6] not in LEVELS]
print("rows with unknown level:", len(bad_lvl), bad_lvl[:5])
bad_pos = [r[0] for r in rows if not r[4].strip()]
print("rows with empty POS:", len(bad_pos))
empty_def = [r[0] for r in rows if not r[7].strip() or not r[8].strip() or not r[9].strip()]
print("rows with empty definition/example/exampleBn:", len(empty_def), empty_def[:5])
empty_ipa = [r[0] for r in rows if not r[1].strip()]
print("rows with empty IPA:", len(empty_ipa), empty_ipa[:5])

old, new = rows[:2935], rows[2935:]
print("\nOLD words:", len(old), "| antonym coverage:", sum(1 for r in old if r[11].strip()))
print("NEW words:", len(new), "| antonym coverage:", sum(1 for r in new if r[11].strip()))
print("TOTAL antonym pool:", sum(1 for r in rows if r[11].strip()))

print("\nPer-category (total / new):")
ct, cn = collections.Counter(r[5] for r in rows), collections.Counter(r[5] for r in new)
for c in sorted(ct, key=lambda c: -ct[c]):
    print(f"  {c:14s} {ct[c]:5d}  (+{cn[c]})")
print("\nPer-level (total / new):")
lt, ln = collections.Counter(r[6] for r in rows), collections.Counter(r[6] for r in new)
for l in ["Beginner","Intermediate","Advanced"]:
    print(f"  {l:14s} {lt[l]:5d}  (+{ln[l]})")

# words.dat round-trip check
dat = open("../app/src/main/assets/words.dat", encoding="utf-8").read().rstrip("\n").split("\n")
print("\nwords.dat lines:", len(dat), "| fields per line all 12:", all(len(l.split("\u0001")) == 12 for l in dat))
