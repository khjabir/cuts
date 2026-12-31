# Language packs: what is offered, and how each was measured

Captions need a speech model. Cuts downloads the one you choose, once, and after that works
with no connection. This page says which packs the app offers, why those, and how well each
did when it was tried.

## The rule for getting on the list

A pack is offered only if all of this is true:

1. Its licence allows it. Every pack here is MIT or Apache 2.0.
2. Its files were downloaded, and the app carries their sizes and SHA-256 checksums. The app
   fetches an exact revision of each file and refuses anything that doesn't match.
3. It was run on test recordings in each language it is offered for, through the same steps the
   app uses, and the result is in the table below.
4. It got no more than 60 words in 100 wrong in that language. Above that, captions are more
   work to fix than to type.

`tools/speech/measure_pack.py` does the measuring and `tools/speech/make_catalogue.py` writes
the app's list from the results, so the list cannot name a pack that was not measured.

## How the measuring was done

- **Recordings:** the first 40 recordings of the test part of [FLEURS](https://huggingface.co/datasets/google/fleurs)
  for each language. FLEURS is people reading sentences from Wikipedia aloud; it is published
  by Google under CC BY 4.0.
- **Steps:** exactly the app's. The voice detector cuts each recording into pieces of at most
  eight seconds and each piece is read on its own.
- **Scoring:** the text heard is compared with what was read, after removing punctuation and
  ignoring capitals. *Words wrong* is the usual word error rate: words added, dropped or
  changed, per hundred words read. *Letters wrong* is the same for letters. In languages that
  build long words (Tamil, Malayalam, Kannada, Telugu) one wrong letter spoils a whole word, so
  the words figure looks much worse than the captions read; the letters figure is the fairer
  guide there.
- **Speed** is how many seconds of speech were read per second on a two-core computer, and
  **memory** is the most the program used there. Neither says what a phone will do.

Read the numbers with these limits in mind:

- **Forty recordings is a small sample.** A figure could easily be five points off either way.
- **Read speech is the easy case.** Clear sentences, one speaker, no music. Talk in a real
  video, with slang, noise and two languages mixed, will do worse.
- **The packs may have met similar material.** The makers of Shruti list FLEURS among the data
  they trained on. The test part should have been held back, but the scores may still flatter it.
- **Nothing here was measured on a phone.**

## Results

Lower is better. Rows in **bold** are in the app.

| Language | Pack | Words wrong in 100 | Letters wrong in 100 | Speed | Memory |
|---|---|---|---|---|---|
| **English** | **Whisper tiny (104 MB)** | **23** | **14** | 14.7× | 343 MB |
| English | Whisper base (161 MB) | 25 | not kept | 7.2× | 497 MB |
| **Hindi** | **Shruti (53 MB)** | **25** | **20** | 9.5× | 282 MB |
| **Hindi** | **Whisper small, taught Hindi (375 MB)** | **20** | **12** | 0.7× | 944 MB |
| Hindi | Whisper tiny (104 MB) | 196 | 161 | 4.7× | 366 MB |
| Hindi | Dolphin base (104 MB) | 40 | 28 | 33.5× | 369 MB |
| **Bengali** | **Shruti (53 MB)** | **32** | **17** | 9.9× | 318 MB |
| Bengali | Dolphin base (104 MB) | 49 | 24 | 34.0× | 487 MB |
| **Marathi** | **Shruti (53 MB)** | **36** | **15** | 8.9× | 365 MB |
| Marathi | Dolphin base (104 MB) | 78 | 38 | 34.4× | 541 MB |
| **Telugu** | **Shruti (53 MB)** | **37** | **17** | 7.0× | 305 MB |
| Telugu | Whisper tiny, taught Telugu (103 MB) | 52 | 26 | 2.4× | 290 MB |
| Telugu | Dolphin base (104 MB) | 73 | 33 | 34.0× | 385 MB |
| **Tamil** | **Shruti (53 MB)** | **45** | **19** | 7.8× | 327 MB |
| **Tamil** | **Whisper small, taught Tamil (375 MB)** | **36** | **15** | 0.7× | 990 MB |
| Tamil | Dolphin base (104 MB) | 78 | 34 | 33.5× | 393 MB |
| **Gujarati** | **Shruti (53 MB)** | **32** | **19** | 7.5× | 311 MB |
| Gujarati | Dolphin base (104 MB) | 81 | 62 | 35.3× | 385 MB |
| **Urdu** | **Shruti (53 MB)** | **30** | **22** | 8.0× | 299 MB |
| Urdu | Dolphin base (104 MB) | 81 | 74 | 34.2× | 393 MB |
| **Kannada** | **Shruti (53 MB)** | **47** | **31** | 9.9× | 310 MB |
| Kannada | Whisper tiny, taught Kannada (103 MB) | 53 | 30 | 2.5× | 295 MB |
| Kannada | Dolphin base (104 MB) | 100 | 100 | 43.6× | 334 MB |
| **Malayalam** | **Shruti (53 MB)** | **39** | **16** | 7.3× | 349 MB |
| Malayalam | Dolphin base (104 MB) | 101 | 96 | 33.2× | 360 MB |
| **Punjabi** | **Shruti (53 MB)** | **32** | **23** | 9.1× | 304 MB |
| Punjabi | Dolphin base (104 MB) | 84 | 64 | 37.3× | 377 MB |
| **Assamese** | **Shruti (53 MB)** | **38** | **18** | 8.8× | 296 MB |
| **Nepali** | **Shruti (53 MB)** | **44** | **21** | 8.2× | 308 MB |
| Sindhi | Shruti (53 MB) | 108 | 120 | 9.6× | 282 MB |

## What the results say

- **The Shruti packs are the ones to use for Indian languages.** In the 12 languages offered they got
  between 25 (Hindi) and 47 (Kannada) words in 100 wrong, and between
  15 and 31 letters in 100. They read speech 7 to 10 times faster
  than it is spoken on the test computer and needed about 310 MB of memory. That is
  captions you correct, not captions you post untouched.
- **The heavy packs are more accurate and much slower.** Hindi: 20 words in 100 wrong against
  25; Tamil: 36 against 45. But on the test computer they read speech
  more slowly than it is spoken (0.7×) and needed nearly 1 GB of memory. They are offered with a
  warning. Their figures were taken before the app began cutting a stuck model's repeats short,
  which can only have helped them.
- **The general Whisper pack does not work for Indian languages.** On Hindi it got
  196 words in 100 "wrong", which is possible because it wrote long English sentences
  that nobody said. It is offered for English (23 wrong) and other world languages,
  where it was not measured.
- **A bigger general pack was no better.** Whisper base, half as big again, got 25 words in 100
  wrong on English against the small one's 23, on the same recordings and scored the same way.
  It skipped whole sentences, and until its repeats were cut short it was far worse (43). It was
  offered in 0.4.0 and is not now.
- **One pack for many languages (Dolphin) was fast and inaccurate:** 40 wrong on Hindi and
  worse elsewhere. Not offered. It was the only model that reports when each word is spoken.
- **Packs that lost to Shruti in their own language** are not listed: Whisper tiny taught
  Telugu (52 against 37) and Kannada (53 against 47).
- **Sindhi is not offered.** Its Shruti pack scored 108 wrong, most likely because it writes
  Sindhi in a different script from the test recordings' text. That was not looked into.
- **Not measured, so not offered:** the heavy Malayalam pack (it ran too slowly to finish in
  the time there was), and Shruti's packs for Odia, Bodo, Dogri, Konkani, Kashmiri, Maithili,
  Manipuri, Sanskrit and Santali, for which there were no test recordings to hand.
- **The scoring is strict.** A number written "100" where the reader said "one hundred" counts
  as wrong words, as does any difference in spelling. Published figures for these models use
  gentler rules and are lower.

## Where each pack comes from

| Pack | Made by | Licence | Fetched from |
|---|---|---|---|
| Shruti, one per language | Udgam Labs, built on Whistle by Cactus Compute | Apache 2.0 | huggingface.co/udgamlabs/Shruti-ONNX |
| Whisper tiny (and base, measured, not offered) | OpenAI; converted by the k2-fsa project | MIT | huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny and -base |
| Whisper small or tiny, taught one language | OpenAI; taught Hindi, Tamil, Telugu and Kannada by vasista22 at the Speech Lab, IIT Madras; converted by ippocode | Apache 2.0 | huggingface.co/ippocode/indic-asr-onnx |
| Dolphin base (measured, not offered) | DataoceanAI; converted by the k2-fsa project | Apache 2.0 | huggingface.co/csukuangfj/sherpa-onnx-dolphin-base-ctc-multi-lang-int8-2025-04-02 |

## A second line in another language

Captions can carry a second line, for a translation. Cuts does not write it for you, and this
is why: the only translator small enough to try was Whisper base's own (speech in, English
out), and on Hindi and Tamil it produced fluent English that had nothing to do with what was
said. A recording about atoms with unstable nuclei came back as "Some people are suffering
from some pain". A wrong subtitle that reads well is worse than none, so the second line is
yours to type, or to bring in from a subtitle file translated elsewhere.
