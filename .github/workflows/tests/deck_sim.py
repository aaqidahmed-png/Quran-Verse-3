"""Faithful port of VerseRepository's deck / pool / offline logic, stress-tested with random failures."""
import random, unicodedata

TOTAL = 6236
class Repo:
    def __init__(self, rng):
        self.rng = rng; self.pos = 0; self.deck = None; self.pool = []; self.cur = None
        self.rounds_done = 0
    def new_deck(self):
        d = list(range(1, TOTAL + 1)); self.rng.shuffle(d); self.deck = d; self.pos = 0; return d
    def load_deck(self): return self.deck or self.new_deck()
    def add_pool(self, n):
        if n in self.pool: return
        self.pool.append(n)
        while len(self.pool) > 120: self.pool.pop(0)
    def refresh(self, online, interleave=None):
        deck = self.load_deck(); p = min(max(self.pos, 0), len(deck) - 1); number = deck[p]
        got = number in self.pool or online
        if interleave: interleave()           # another refresh sneaks in during the "download"
        if got:
            self.add_pool(number)
            deck2 = self.load_deck()
            if min(self.pos, len(deck2) - 1) == p:
                if p + 1 >= len(deck2): self.rounds_done += 1; self.new_deck()
                else: self.pos = p + 1
            self.cur = number
            return number
        fallback = [x for x in self.pool if x != self.cur]
        if fallback: self.cur = self.rng.choice(fallback)
        return None
    def prefetch(self, count, online):
        deck = self.load_deck(); pos = self.pos
        for i in range(count):
            n = deck[(pos + i) % len(deck)]
            if n in self.pool: continue
            if not online: return
            self.add_pool(n)

def test_full_round_no_repeat_no_skip(seed):
    rng = random.Random(seed); r = Repo(rng); shown = []
    while r.rounds_done == 0:
        online = rng.random() < 0.55                     # flaky network
        r.prefetch(rng.choice([0, 3, 10]), online)
        n = r.refresh(online)
        if n is not None: shown.append(n)
    assert len(shown) == TOTAL, len(shown)
    assert len(set(shown)) == TOTAL, "a verse repeated within a round"
    assert sorted(shown) == list(range(1, TOTAL + 1)), "a verse was skipped"

def test_interleaved_refreshes(seed):
    rng = random.Random(seed); r = Repo(rng); shown = []
    for _ in range(3000):
        def inner():
            n2 = r.refresh(True)
            if n2: shown.append(n2)
        n = r.refresh(True, interleave=inner if rng.random() < 0.3 else None)
        if n: shown.append(n)
    # With overlapping refreshes a verse may be shown twice but the deck must never go out of range
    assert 0 <= r.pos < TOTAL

def test_offline_first_launch():
    r = Repo(random.Random(1))
    assert r.refresh(False) is None and r.cur is None and r.pos == 0   # nothing saved: no crash, no skip

for s in range(3): test_full_round_no_repeat_no_skip(s)
for s in range(20): test_interleaved_refreshes(s)
test_offline_first_launch()
print("deck tests passed: 3 full rounds (6236 verses, flaky network) with no repeat/skip; 20 interleaving runs; offline first launch")

# ---- Bismillah stripping on realistic Uthmani strings ------------------------
def plain(w): return "".join(c for c in unicodedata.normalize("NFD", w) if unicodedata.category(c) != "Mn")
def strip(text, surah, ayah):
    if ayah != 1 or surah in (1, 9): return text
    words = text.strip().split(" ")
    if len(words) > 4 and plain(words[0]) == "بسم": return " ".join(words[4:])
    return text
BISM = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"
cases = [
    (BISM + " الٓمٓ", 2, 1, "الٓمٓ"),                          # prefixed: stripped
    ("الٓمٓ", 2, 1, "الٓمٓ"),                                    # already clean: untouched
    (BISM, 1, 1, BISM),                                          # Al-Fatiha 1:1 is a real verse
    ("بَرَآءَةٌ مِّنَ ٱللَّهِ", 9, 1, "بَرَآءَةٌ مِّنَ ٱللَّهِ"),  # At-Tawbah: no Bismillah
    (BISM + " قُلْ هُوَ ٱللَّهُ أَحَدٌ", 112, 1, "قُلْ هُوَ ٱللَّهُ أَحَدٌ"),
    ("بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ", 27, 30, "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"),  # 27:30 contains it legitimately (ayah != 1)
]
for text, s, a, want in cases:
    got = strip(text, s, a); assert got == want, (s, a, got)
print("bismillah tests passed:", len(cases), "cases")
