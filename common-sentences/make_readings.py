"""Writes app/src/main/assets/word_readings.tsv: word<TAB>reading|reading..., likeliest first.

Every character, and the words of two to four characters libchewing uses at least
MIN_FREQ times, so a sentence picked from initials alone can be given its full Bopomofo.
"""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
DICT = ROOT / "app/src/main/cpp/libs/libchewing/data/dict/chewing"
OUT = ROOT / "app/src/main/assets/word_readings.tsv"
MIN_FREQ = 50

readings = {}
for name in ("word.csv", "tsi.csv"):
    for line in (DICT / name).read_text(encoding="utf-8").splitlines():
        if line.startswith("#"):
            continue
        parts = line.split(",")
        if len(parts) < 3 or len(parts[0]) > 4:
            continue
        freq = int(parts[1] or 0)
        by_reading = readings.setdefault(parts[0], {})
        by_reading[parts[2]] = max(freq, by_reading.get(parts[2], 0))

rows = []
for word, by_reading in readings.items():
    if len(word) > 1 and max(by_reading.values()) < MIN_FREQ:
        continue
    ordered = sorted(by_reading, key=by_reading.get, reverse=True)
    rows.append(word + "\t" + "|".join(ordered))
OUT.write_text("\n".join(rows) + "\n", encoding="utf-8")
print(len(rows), "words ->", OUT)
