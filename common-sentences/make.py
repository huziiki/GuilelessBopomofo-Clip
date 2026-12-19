"""Turns sentences.txt into app/src/main/assets/common_sentences.tsv: sentence<TAB>bopomofo.

Each sentence is split into libchewing's own words, longest first, the most used reading kept,
so its Bopomofo is what libchewing itself would read. A sentence it cannot read is reported.
"""
import collections
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
DICT = ROOT / "app/src/main/cpp/libs/libchewing/data/dict/chewing"
OUT = ROOT / "app/src/main/assets/common_sentences.tsv"
MAX_WORD = 11

readings = {}  # word -> (freq, bopomofo), the most used reading
for name in ("word.csv", "tsi.csv"):
    for line in (DICT / name).read_text(encoding="utf-8").splitlines():
        if line.startswith("#"):
            continue
        parts = line.split(",")
        if len(parts) < 3:
            continue
        word, freq, bopo = parts[0], int(parts[1] or 0), parts[2]
        if word not in readings or freq > readings[word][0]:
            readings[word] = (freq, bopo)


def read(sentence):
    out, i = [], 0
    while i < len(sentence):
        for n in range(min(MAX_WORD, len(sentence) - i), 0, -1):
            hit = readings.get(sentence[i:i + n])
            if hit:
                out.append(hit[1])
                i += n
                break
        else:
            return None
    return " ".join(out)


rows, seen, bad = [], set(), []
for line in (ROOT / "common-sentences/sentences.txt").read_text(encoding="utf-8").splitlines():
    s = line.strip()
    if not s or s.startswith("#") or s in seen:
        continue
    seen.add(s)
    if len(s) > MAX_WORD:
        bad.append(s + " (too long)")
        continue
    bopo = read(s)
    if bopo is None:
        bad.append(s)
    else:
        rows.append(f"{s}\t{bopo}")
OUT.write_text("\n".join(rows) + "\n", encoding="utf-8")
print(f"{len(rows)} sentences -> {OUT}")
for b in bad:
    print("unreadable:", b, file=sys.stderr)
