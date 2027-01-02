# Shared keyboard data

Used by both the Android and the iOS keyboard. Both read these files on the phone; nothing is sent anywhere.

| File | What |
|---|---|
| `lexicon.tsv` | Word and word-pair frequencies, Mongolian and English. Built by `tools/lexicon/build.py` |
| `chat.tsv` | Hand-written chat spellings, such as `bn` and `bnu` |
| `english.tsv` | Loanwords by hand: how they are written in Cyrillic and in English |
| `sounds.tsv` | 12,000 English words, how common and how each is said. Built by `tools/english/sounds.py` |
| `heard.tsv` | English words known by their sound: what Cyrillic becomes in Latin letters. Java, Swift and Rust must pass |
| `translit.tsv` | Golden cases that the Java and the Swift code must both pass |
| `mail.tsv` | Misspelled Gmail addresses that no letter reaches, refused when an account is made: the apps and the site |
| `glide.tsv` | Words slid over the keys: keyboard, word before, what must be read, the way of the finger. The ways are made up, with a real finger's misses; nobody's swipes are in it |
| `emojifind.tsv` | The words an emoji is found by, Mongolian and English. Built by `tools/emoji/build.py` |
| `find.tsv` | What is found for a word; the Java and the Swift code must both pass |
| `sfx/` | Key and voice sounds, made from scratch by `tools/make_sfx.py` |
| `fonts/` | Onest, the site's font, cut to our letters by `tools/make_fonts.py`. SIL OFL 1.1, licence next to the files |

## Attribution

`lexicon.tsv` contains word counts derived from
[FineWeb-2](https://huggingface.co/datasets/HuggingFaceFW/fineweb-2) (`khk_Cyrl`) and
[FineWeb](https://huggingface.co/datasets/HuggingFaceFW/fineweb) (English) by Hugging Face, made available under the
[Open Data Commons Attribution License 1.0](https://opendatacommons.org/licenses/by/1-0/).
It holds counts only, no sentences. Both apps name the source in their settings screen.

`emojifind.tsv` contains emoji names and keywords from [Unicode CLDR](https://cldr.unicode.org), cut and mixed with our own words.
Copyright © 2001–2026 Unicode, Inc., under the [Unicode License v3](https://www.unicode.org/license.txt); the text is in
`tools/emoji/LICENSE`.
