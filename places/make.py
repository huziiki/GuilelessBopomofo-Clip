"""Writes app/src/main/assets/places.tsv: abbreviation<TAB>place place ...

The abbreviation is the first Bopomofo mark of each character's reading (嘉義市: ㄐㄧㄕ), as
when a place is typed with one key per character. Readings come from libchewing's dictionary:
the whole name when it is a word there, otherwise the longest words it holds, character by
character at worst. 臺 names are given with 台 too."""
import pathlib, collections
ROOT = pathlib.Path(__file__).resolve().parent.parent
DICT = ROOT / "app/src/main/cpp/libs/libchewing/data/dict/chewing"
OUT = ROOT / "app/src/main/assets/places.tsv"
SUFFIXES = "縣市鄉鎮區"

best = {}  # word -> (freq, reading)
for name in ("word.csv", "tsi.csv"):
    for line in (DICT / name).read_text(encoding="utf-8").splitlines():
        if line.startswith("#"): continue
        p = line.split(",")
        if len(p) < 3: continue
        f = int(p[1] or 0)
        if p[0] not in best or f > best[p[0]][0]: best[p[0]] = (f, p[2])

def reading(name):
    out, i = [], 0
    while i < len(name):
        for j in range(len(name), i, -1):
            if name[i:j] in best:
                out += best[name[i:j]][1].split(" "); i = j; break
        else:
            return None
    return out

names = []
for line in (pathlib.Path(__file__).parent / "places.txt").read_text(encoding="utf-8").splitlines():
    if not line.strip() or line.startswith("#"): continue
    county, towns = line.split(":")
    county = county.strip()
    names += [county, county[:-1]]
    for t in towns.split():
        names.append(t)
        if len(t) > 2: names.append(t[:-1])
        names.append(county + t)
        names.append(county[:-1] + t)
names += [n.replace("臺", "台") for n in names if "臺" in n]

by_abbr = collections.defaultdict(list)
for n in dict.fromkeys(names):
    r = reading(n)
    if not r or len(r) != len(n): print("no reading:", n); continue
    by_abbr["".join(s[0] for s in r)].append(n)
with open(OUT, "w", encoding="utf-8", newline="\n") as out:
    for abbr in sorted(by_abbr):
        out.write(abbr + "\t" + " ".join(by_abbr[abbr]) + "\n")
print(sum(map(len, by_abbr.values())), "names ->", OUT)
