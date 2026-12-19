"""Builds assets/next_words.tsv: for each word, the words that most often follow it, from
libchewing's bigram language model. One line per word: word<TAB>next1 next2 ..."""
import sys, collections
SRC = "app/src/main/cpp/libs/libchewing/data/dict/chewing_v4/static_lm.arpa"
OUT = "app/src/main/assets/next_words.tsv"
PER_WORD = 30
MIN_LOGPROB = -2.6          # rarer pairs than this are no help
SKIP = set("的了是在與及和等或而之也就都把被對從向於並且但")  # glue words: not worth offering
follow = collections.defaultdict(list)
in_bigrams = False
with open(SRC, encoding="utf-8") as f:
    for line in f:
        if line.startswith("\\2-grams:"): in_bigrams = True; continue
        if line.startswith("\\end\\"): break
        if not in_bigrams: continue
        parts = line.split()
        if len(parts) < 3: continue
        p, a, b = float(parts[0]), parts[1], parts[2]
        if p < MIN_LOGPROB or b in SKIP or a in SKIP or "<" in a or "<" in b: continue
        follow[a].append((p, b))
n = 0
with open(OUT, "w", encoding="utf-8", newline="\n") as out:
    for a in sorted(follow):
        nexts = [b for p, b in sorted(follow[a], reverse=True)[:PER_WORD]]
        if nexts:
            out.write(a + "\t" + " ".join(nexts) + "\n"); n += 1
print(n, "words")
