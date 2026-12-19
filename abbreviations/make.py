"""Writes app/src/main/assets/abbreviations.tsv: marks<TAB>word word ..., commonest first.

The marks are the first Bopomofo mark of each character's reading (希望: ㄒㄨ), as when a
word is typed with one key per character. libchewing's fuzzy engine reads such keys as one
syllable when they could make one (ㄒ then ㄨ becomes ㄒㄨ), and so finds nothing; this
table finds the words all the same. Words of two to four characters, used often enough."""
import pathlib, collections
ROOT = pathlib.Path(__file__).resolve().parent.parent
TSI = ROOT / "app/src/main/cpp/libs/libchewing/data/dict/chewing/tsi.csv"
OUT = ROOT / "app/src/main/assets/abbreviations.tsv"
MIN_FREQ = 50
PER_KEY = 12
by_marks = collections.defaultdict(dict)
for line in TSI.read_text(encoding="utf-8").splitlines():
    if line.startswith("#"): continue
    p = line.split(",")
    if len(p) < 3 or not 2 <= len(p[0]) <= 4: continue
    f = int(p[1] or 0)
    if f < MIN_FREQ: continue
    syllables = p[2].split(" ")
    if len(syllables) != len(p[0]): continue
    marks = "".join(s[0] for s in syllables)
    by_marks[marks][p[0]] = max(f, by_marks[marks].get(p[0], 0))
with open(OUT, "w", encoding="utf-8", newline="\n") as out:
    for marks in sorted(by_marks):
        words = sorted(by_marks[marks], key=by_marks[marks].get, reverse=True)[:PER_KEY]
        out.write(marks + "\t" + " ".join(words) + "\n")
print(len(by_marks), "keys ->", OUT)
