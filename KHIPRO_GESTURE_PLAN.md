# Khipro gesture typing — accuracy-first plan

Goal: swipe (glide) typing on the QWERTY Khipro layout (`bn-BD` subtype, Latin keys,
Bengali output) with the **intended Bengali word as the top suggestion/commit** as often
as physically possible, and exact Bengali output by construction.

Non-goals (v1): Khipro Dark, space-aware multi-word gestures, replacing the native
(closed-source Google) gesture decoder, curated chat-spelling maps (unnecessary —
Khipro spelling is canonical/deterministic, unlike Avro).

Reference design: WMKeyboard (`wasi-master/wmkeyboard`) — `RomanizedIndex.deterministic()`
+ `KhiproRomanizer` pieces + premade `bn_khipro_glide` table. We adapt its *data
generation* to this repo's native decoder + binary dictionaries; we do not port its decoder.

## Architecture

```
swipe on qwerty_khipro ─┐
                        ├─► batch pointers ─► DictionaryFacilitatorImpl (batch+khipro routing)
tap-typing (unchanged) ─┘        │
                                 ├─► Latin glide dict (spellings, freq borrowed) ─► native decoder top-18
                                 │        │
                                 │        └─► KhiproEngine.convert(spelling) ─► Bengali candidates (deduped)
                                 │                     │
                                 │                     └─► optional Bengali-LM rerank (bn main dict unigram/bigram)
                                 └─► bn main/user dicts (tap mode, and all non-Khipro modes)
```

Key invariants:
- Tap typing untouched: its typed word is already Bengali (combiner feedback,
  `WordComposer.java:134`), served by `main_bn.dict`.
- Gesture output exactness: every shipped spelling is round-trip verified —
  `convert(spelling) == normalize(word)` against the *bundled* `bn-khipro.mim`.
  Converted output can therefore never be a non-word invented by transliteration.
- Only the bn-Khipro subtype (`CombiningRules=bn_khipro`) uses the new path; en_US and
  all other subtypes are unaffected. Kill-switch pref `PREF_KHIPRO_GESTURE` (default on
  only after P4 gates pass) restores prior behavior.

## P0 — Baseline inventory

- Dump `assets/dicts/main_bn.dict` (words + frequencies) with in-repo `Ver4DictDecoder`
  (`latin/makedict/`). Record: vocab size, freq distribution, alphabet actually used.
- Normalization audit: precomposed vs decomposed forms (য়/ড়/ঢ় U+09DF/U+09DC/U+09DD vs
  য+় sequences etc.). Decide canonical form (NFC) used for generation and commit.
- Inventory codepoints Khipro can never output (e.g. words needing `;` separator or
  blinder) → they are tap-only by design; quantify % overall and in top-1k/5k/20k.

Exit criteria: written inventory numbers; coverage denominators defined.

## P1 — Romanizer (offline generator)

New JVM tool (e.g. `tools/khipro-glide/`), reusing the app's actual `KhiproEngine`
(extract/copy the pure engine classes from `BnKhiproCombiner.kt` so generation can never
drift from runtime conversion; fuzz-check arbitrary Latin strings against the app engine).

Algorithm (mirrors WMKeyboard `khipro_romanizer.rs`):
1. Probe all 1–3 key sequences over `a-z` plus slicer variants (~55k), converting each
   alone / after consonant carrier `k` / after vowel carrier `a` / after reph carrier.
   Record added-Bengali-piece → shortest keys (keep ≤4 alternatives per piece).
2. Segment each Bengali word into pieces by context (start/consonant/vowel/reph),
   beam ≈12 cheapest cuts; verify whole-word `convert(keys) == word`; ≤32 finalists,
   shortest first. Add inherent-`o` variants (এখন = `ekhn` + `ekhon`).
3. Output `bn_khipro_glide.tsv`: `word<TAB>freq<TAB>spelling…` + coverage report.

Acceptance:
- 100% of emitted spellings round-trip through the bundled spec.
- Coverage reported overall and per freq band; target ≥99% of top-10k words
  (tune `MAX_KEYS`/beam/alternatives if missed).
- Spot cases pass: বাংলাদেশ=`baxladesh`, এখন=`ekhn/ekhon`, ঢাকা (dff piece),
  conjuncts, reph, candrabindu (slicer), য় normalization.

## P2 — Latin glide dictionary

- Build binary dict with in-repo `Ver4DictEncoder` (`latin/makedict/`):
  entries = Latin spellings; frequency = Bengali word's frequency (full per spelling v1);
  no bigrams/shortcuts in v1 (context handled in P5c); respect max word length.
- Ship as `assets/dicts/khipro_bn.dict`; report size. Regenerate whenever
  `bn-khipro.mim` or `main_bn.dict` changes (tool stamps spec hash into TSV header;
  CI unit test re-verifies a sample against the bundled spec).

## P3 — Runtime integration

- Layout: new `layouts/main/qwerty_khipro.txt` = `qwerty.txt` + `/` (slicer) key, so
  slicer spellings have a key center in `ProximityInfo`. Point the subtype at it
  (`method.xml`: `KeyboardLayoutSet=MAIN:qwerty_khipro|FUNCTIONAL:functional_keys_khipro,CombiningRules=bn_khipro,...`).
- Loader: dedicated lazy loader in `DictionaryFacilitatorImpl` (extract like main dicts
  via `DictionaryInfoUtils` pattern, but custom filename — the `main_[locale].dict`
  convention must not be reused); opened only when bn-Khipro + gesture actually used.
- Routing in `getSuggestionResults`: if `composedData.mIsBatchMode && khiproGlideOn &&
  subtype is bn_khipro` → query Latin dict (skip bn main/user dicts for batch), convert
  each result via `KhiproEngine.convert()`, dedupe by Bengali word keeping best score/order.
  Downstream (strip, commit, learning, rejected-suggestion logic in
  `Suggest.getSuggestedWordsForBatchInput`) then sees Bengali only.
  Force space-aware gesture off for this path in v1 (`Defaults.PREF_GESTURE_SPACE_AWARE=false`
  already; do not honor the pref here yet).
- Verify lowercase-spelling/caps interaction: batch typed word is empty; decoder uses
  pointers + current keyboard proximity — test gesture starting with shift/auto-caps active.

## P4 — Evaluation harness (accuracy gate)

Android instrumented test generating synthetic trails and measuring end-to-end (through
`Suggest` batch path, not just the dict):

- Trails: key-center path through the spelling's keys on `qwerty_khipro`, arc-interpolated
  between centers, sampled like real pointers; jitter σ ∈ {0, 0.15, 0.3}×key-width;
  speed variation. Both canonical and inherent-`o` variant trails.
- Corpus: stratified held-out sample by freq band (top-100 / 1k / 10k / tail), words the
  tuner must not overfit to individually.
- Metrics: coverage %, native top-18 hit %, **top-1 %**, top-5 (strip) %, mean rank;
  failure taxonomy: no-spelling / variant-mismatch / spatial-miss / freq-outranked / case.
- Baseline for comparison: same harness on en_US glide (known-good) to calibrate targets.
- Gate (provisional, revised after baseline): enable by default only if top-1/top-5 on
  top-10k synthetic trails are in the same band as the English baseline.

## P5 — Accuracy tuning (data-driven, in order)

a. **Variant policy:** inherent-`o` variants on/off, piece-alternatives cap, per-variant
   frequency priors (canonical 100% → variants discounted). Re-run P4 harness per change.
b. **Frequency shaping:** repair frequent-word underranking (scale/shift Latin freqs);
   check short-word (≤3 keys) confusion sets specifically.
c. **Bengali LM rerank:** within native top-18 converted candidates, rescore with
   `main_bn.dict` unigram frequency + bigram boost for (previous Bengali word, candidate)
   (next-word suggestions from bn dict as boost set). Tune blend weight on harness.
   Note previous-word context for the *native* Latin query stays unigram-only in v1.
d. **Personal words:** romanize user-history Bengali words on-device (pieces romanizer
   ported to Kotlin, cached; rebuilt debounced on history change), query ahead of main
   Latin dict, convert+dedupe identically.
e. **Edge fixes from taxonomy:** slicer/candrabindu trails, reph paths, long-word drift
   (consider spelling variants that shorten path), shift-start gestures.

## P6 — Hardening & ship

- Unit tests: routing gate, conversion+dedupe, kill-switch; CI sample round-trip of the
  shipped dict (e.g. 2k random entries) vs bundled spec; dict loads and header locale sane.
- Manual device QA: real swipes (conjuncts, reph, candrabindu, long words), tap-typing
  regression, en_US glide regression, symbols/emoji unaffected, locked/password fields.
- Rollout: `PREF_KHIPRO_GESTURE` default on only if P4 gates pass; otherwise default off.

## Risks

| Risk | Mitigation |
|---|---|
| Spec (`bn-khipro.mim`) updates invalidate spellings | Generate from bundled spec only; stamp hash; CI round-trip test |
| Native top-18 misses intended word | Variant/freq tuning (P5a/b); rerank only reorders — measured explicitly in P4 |
| Words needing `;`/blinder ungesturable | Quantified in P0; tap fallback (existing behavior) |
| Dict size / load time | Report in P2; lazy-load only for bn-Khipro gesture |
| Caps/shift breaks lowercase spellings | P3 check + P4 case-failure metric |
| Python/Kotlin engine drift in generation | Generate with actual app engine classes (P1), fuzz parity |
