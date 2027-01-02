# ZEV Voice: guide for agents and new contributors

Mongolian-first keyboard with voice typing. Speak or type, check the text, insert it. Nothing is ever sent for the user.

## Map

| Path | What | Notes |
|---|---|---|
| `app/`, `index.py`, `vercel.json` | API: FastAPI, Python 3.12 | `python -m app` locally, `index.py` on Vercel |
| `site/` | Website: Next.js | Read `site/AGENTS.md` before touching it. Owner: Хүслэн |
| `android/` | Keyboard: plain Java, no libraries | API 26+, `android/README.md` |
| `ios/` | Keyboard + app: Swift, built with xtool | `ios/README.md`. `project.yml` and `.github/workflows/ios.yml` build it on a Mac, `docs/iphone-free.md`, `docs/testflight.md` |
| `desktop/` | Windows, Mac and Linux app: Rust + Tauri, one shortcut | `desktop/README.md`, built by `.github/workflows/desktop.yml` and `mac.yml` |
| `shared/` | Word list, chat spellings, snippet, app and manner cases, golden cases, sounds (`sfx/`), font (`fonts/`) | Used by Android **and** iOS |
| `native/` | Speech without the internet: `tinyasr` (Apache 2.0, upstream as it is) and ours, `zev-asr`, in Rust | Used by all three apps. Read `docs/hybrid-asr.md` |
| `firebase/` | Firestore rules: usage limits, download links | `sh firebase/test.sh` runs them in Google's emulator |
| `supabase/` | Not used since 2026-12-22, kept as a fallback | `supabase/README.md` |
| `benchmark/`, `training/`, `tools/` | Measurements, own-model work, word list builder | Not deployed |
| `docs/` | `deploy.md`, `api-contract.md`, `gemini-provider.md` | `payments.md`: buying with QPay, open on the site since 2026-12-29. `stores.md`: what the App Store, Google Play and Microsoft Store still need. `roadmap.md`: what to build next, measured and read. User-facing docs are in Mongolian |

Voice: phone → `wss /v1/live` (sound while speaking; nothing is written in the field before it is finished) → `gemini-transcribe-live-1`; where a language was downloaded and the way is «Автомат», our own model hears the same sound on the device and the server joins the two: where they differ in more than two words a light Gemini model that hears the sound too chooses, Claude (the two texts only) when Google is full, and a rule when neither answers in time or something nobody heard came back (`app/ears.py`, `choose` in `gemini_text.py`, `docs/two-ears.md`). The app fetches Mongolian by itself on Wi-Fi once the person agreed and went on, and asks first on paid data; who stops or removes it is not asked again (`Getting.settle`, `settleHear`, `better` in the desktop's `main.js`); if anything fails, the same sound goes `POST /v1/transcribe` (WAV + Firebase ID token) → `gemini-transcribe-1` → text → straight into the field at the cursor, with a button that takes exactly that back.
Tidy, translate, hard Latin text: `POST /v1/text` → `gemini-3.1-flash-lite`, checked by `gemini_text.check`.
"Зэв ээ" (`task=edit`, `reply`): Claude when `ZEV_CLAUDE_API_KEY` is set, with the same prompts and checks: Haiku writes, changes and answers messages, Sonnet takes questions and pictures; a sum, a percentage, the date and the time are answered by `app/sums.py` with no model at all; without credit or an answer, Gemini (`app/engines/claude_text.py`, `docs/claude.md`).
Without the internet, or on «Зөвхөн офлайн»: phone or computer → `native/zev-asr` → the same field. It comes off the same minutes.
Typing, Latin ↔ Cyrillic and the learned style run on the phone, offline and free.

## Rules that must not break

1. Never auto-send, press Enter for the user, or change text that is already sent.
2. MN/EN typing works offline. Offline speech works after a language was downloaded (since 2027-01-01). It was tried in tests, emulators and on Linux, not on real phones: promise no speed or battery for it. On «Зөвхөн офлайн» no sound and no spoken text goes to any server, not even when the device fails (`OfflineTest`, `desktop/tests/offline.mjs`, `VoicesTests`).
3. No audio or text in logs, databases, telemetry or files. One exception, off until the user turns it on: their own words and short phrases, `voice_words/{uid}`, which no other user can read. A second: one answer of Zev that the user reports as wrong with the flag and a second tap, `voice_reports`, which only an admin reads and then deletes. A third: what the user's own ChatGPT or Claude wrote about them through their private link, `voice_about/{uid}`, locked with the server's key and deleted once an app of theirs has shown it. ZEVQORA gets model, latency, tokens, cost, status only.
4. Style learning is asked about when the app is set up, with the switch on (the user's wish, 2027-01-01); nothing is learned before the person goes on, and one switch turns it off. It stays encrypted on the device (`Store.java`, `Safe.swift`, `own.rs`; own words, phrases and «Миний тухай» too), never reads other people's messages, skips password and incognito fields.
5. Never weaken sign-in, TLS, rate or daily limits. `index.py` refuses to start without sign-in and the shared limit.
6. The Gemini and Claude keys live only on the server. Apps get the Firebase Web API key, restricted to sign-in, from `/v1/config` or `app/web-key.txt`; nobody types it. Never one of those keys or a service account.
7. Free Gemini tier: public or team test clips only, because Google may read them. Real users need the paid tier.
8. Gemini and Claude output must not become training labels for our own model (Google's and Anthropic's terms).
9. A rewrite may not change numbers, names, negation or certainty. If a check fails, keep the original text. When the user says how to change a selected text (`task=edit`), only that may change; a number nobody said is refused. With nothing selected, "it" is the field the user is writing in, and it is read only when they ask to change it. Zev reads what the user selected, never a chat by itself. What they copied and pictures leave the device only after a tap or when they ask about it (`Order.copied`), and never from a password or incognito field. When the user asks Zev something, the answer (`answer=true`) is shown apart and goes into the field only by «Оруулах»; the last four are kept in memory only and used for five minutes. Of their style only `manner` goes along (counts, single short forms, emoji), never a message and never their age. What they wrote about themselves on «Миний тухай» (`about`) goes along only with `edit` and `reply`, and is background, never an order.
10. State what was measured and what was not. A mock or stub result is never reported as quality.

## Checks

Run what you touched, all of it before a pull request:

```bash
python scripts/voices.py /tmp/voices && export ZEV_MODELS=/tmp/voices   # speech without the internet, about 80 MB
cd native/zev-asr && cargo test --release --features jni
pip install -r requirements-dev.txt && python -m pytest -q tests
sh firebase/test.sh
npm --prefix site ci && npm --prefix site run build
sh android/tests/run.sh
cd android && gradle :app:testDebugUnitTest :app:assembleDebug
cd ios && swift test
cd desktop && cargo test
```

- Changed a route or a reply? Run `python scripts/export_openapi.py` and update `docs/api-contract.md`.
- Numbers and clock times: `app/numbers.py`. A phrase with a second meaning ("хоёр сая ирлээ", "гурван цаг хүлээсэн") stays as heard; add both sides to `tests/test_numbers.py`.
- Plans: an amount a month and a minute a day when it is gone. "Зэв ээ" (`task=edit`) is for Plus and Pro; Free gets a taste of 5 a month (`plans.TASTE`), then 402 `plan_required` and one button to the plans. Every other feature is for everybody. `app/plans.py` and `firebase/firestore.rules` hold the same numbers: publish the rules first, the API right after. A plan comes only from a signed claim, from an admin (`voice_grants`, the rules check who) or from a promo code an admin made (`app/codes.py`, `voice_codes`), never from the app. The sale and the codes are changed in `/admin`.
- Buying happens in the apps («Багц») and on the site's `/account`, one account for all: `app/pay.py`, `app/qpay.py` (QPay through qpay.asuu.app, our own page `/pay/…`), on with `QPAY_LIVE=true`, one letter after each payment (`mail.receipt`), and `SELLING` in `site/lib/plans.ts` for the buttons. A build for the App Store or Google Play sells only through that store: `docs/stores.md`. The words of that page are the same in all three apps: `shared/plans.tsv`. Prices also stand in `app/plans.py` and `site/lib/plans.ts`.
- The site counts pages and clicks in numbers only, never who: `site/lib/counts.ts` holds the closed lists. `/admin` shows them to an account with the admin role (`scripts/set_role.py`), and the people, plans, devices and daily ceiling. The site has no rights of its own: every read and change goes with the admin's token and `firebase/firestore.rules` decides.
- What the API refused is counted by kind, hour and country, never who: `app/guard.py`, `voice_guard`, shown in `/admin` → «Аюулгүй байдал». When a level of `app/alarm.py` is passed, every admin gets one email. Free may fill 70% of the day's ceiling (`myTotal` in the rules).
- Every half hour `.github/workflows/watch.yml` asks the site and the server like a visitor and opens one issue when they do not answer: `docs/deploy.md`, «Унасан үед». Moved an address? Change it there too.
- The guide on the site (`/docs`): `site/lib/docs.ts`. One subject a page, at most four steps, a step is one sentence. Changed how something is done in the apps? Change it there too.
- Emails to many people go only after an admin saw them and confirmed, in `/admin` → «Хүлээлт, тест» (`app/waitlist.py`): the waiting list (`waitlist`, written by the separate `Zev-Voice-Waitlist` site) gets one email ever, Android testers (`voice_testers`, from the site's `/test`) get each email once and can leave by its link. `firebase/firestore.rules` holds the waiting list's rules too: do not publish rules without them.
- Signs and emoji said aloud ("шинэ мөр", "зүрх эможи"): `app/spoken.py`. Which emoji stand first by age: `shared/emoji.tsv`, both phones. The age never leaves the device.
- English words in speech: `app/vocabulary.txt`. Add a Cyrillic spelling only if it cannot mean anything else. Other English words are known by their sound: `tools/english/words.txt`, then `tools/english/build.py`, never `app/english.tsv` by hand.
- Typing must stay as fast after much was learned: one key asks the app for its text once or twice (`Typist.stale`), and what `Style` knows is counted when it is learned, not when it is read. `TypingTest`, `oneQuestionForAKey`.
- Changed the Latin ↔ Cyrillic code? Change Java (`Translit`, `Style`, `Lexicon`), Swift and the desktop's `letters.rs` together; `shared/translit.tsv` must pass in all three.
- An English word that was written in Cyrillic by its sound («вэйт лист») becomes English in Latin letters: `Sounds.java`, `Sounds.swift` and `sounds.rs` change together; `shared/heard.tsv` must pass in all three. A word that is Mongolian, with or without an ending, is never touched. `shared/sounds.tsv` is made by `tools/english/sounds.py`, by hand only `tools/english/modern.txt`. Never mend one word where the rule is wrong: `docs/latin.md`.
- On the Latin layout the suggested words are Latin too: English, and Mongolian the way the user writes it. `Lexicon.latin` in Java and Swift change together; `shared/latin.tsv` must pass in both. Cyrillic is offered there only when «Кирилл» is on.
- The iPhone keyboard has Apple's measures, which differ before and after iOS 26: `Palette.glass`, `ios/README.md`. A Samsung starts with the Samsung look (`Skin.usual`). The font on the keys is the phone's own until the user chooses (`Skin.FONTS`, `KeyForm.fonts`). All emoji: `shared/emoji.tsv`, both phones; what was used last is kept locked on the device.
- An emoji by its word («Эможи хайх»): `Find.java` and `Find.swift` change together; `shared/find.tsv` must pass in both. The words are `shared/emojifind.tsv`, made by `tools/emoji/build.py` from Unicode's own names and `tools/emoji/everyday.tsv`, by hand only there. The word goes neither into the field nor to the server.
- A sum in the field ("3*4500="): `Sums.java` and `Sums.swift` change together; `shared/sums.tsv` must pass in both. The answer is only offered, on the phone, exact.
- Silence is never given to the live model: `audio.Gate`, measured in `docs/gemini-provider.md`. A pause under 1.2 s goes whole. The user pays for what was passed on, not for silence.
- The height of the keys («Өндөр») is on both phones. The keyboard that lies anywhere («Хөвдөг гар», `Loose.java`) is Android only: iOS gives a keyboard no such place.
- At night the apps have a clear, full blue (`#1b4b8a`), never black, near-black navy or a greyed blue, which looks like smoke: the user's own wish. Everything is sharp: no blur, glow, mist or fading edges, and panels nothing shines through. `ZevUi.java`, `Glass.java`, `Face.java`, `ZevVoiceApp.swift`, `Home.swift`, `Theme.plain`, `desktop/ui/style.css`; `sky_night.webp` is drawn by `tools/make_night.py`. Sky blue is for buttons, yellow for links and signs. The first screen says in three lines what Zev does, on all three.
- How people write Mongolian in Latin letters was counted: `docs/latin.md`. English words stay English there: `shared/english.tsv`, by hand, only a word that means nothing else in Mongolian.
- «Миний тухай»: the user takes one question to their own ChatGPT, Gemini or Claude and brings the answer back by copying; no account of theirs is connected. The page and the question are the same in all three apps: `shared/about.tsv`. It lies locked on the device and is never put into the lists that sync. With a private link from the site's `/account` their assistant sends it by itself: `app/mcp.py`, an MCP server with one tool (`POST /mcp/{uid}-{secret}`; only the hash of the secret is kept, and the address is never logged). It gets what the assistant writes when it is asked, never chats. The app shows it before it counts.
- «Залилан шалгах» (`task=scam`) and «Гол санааг нь харах» (`task=gist`) are for everybody. The first line of a fraud answer is the verdict, drawn bold. The first never says that something is safe and never opens a link; what to do is written in `gemini_text.py`, not by the model. When its button is offered: `risky` in `Clips.java`, `Clips.swift` and `orders.rs` change together; `shared/risky.tsv` must pass in all three.
- A slip of the finger («маргаш»): `Lexicon.near` in Java and Swift change together; `shared/near.tsv` must pass in both. It is only offered. What Google or another password manager saved comes in Android's own row (`Fill.java`); the keyboard never knows what is in it.
- The button beside selected text on Windows and Linux: `spot.rs`. It reads nothing before a tap (`task=explain`, `translate`, or the window for questions). On Android the same three stand behind «Зэвээс асуух» in the menu of any app's selected text: `ReadActivity.java`; it only shows the answer and gives nothing back to that app.
- Sliding over the letters: `Glide.java` and `Glide.swift` change together; `shared/glide.tsv` must pass in both. Its ways are made on a disk thread after the word list. Nothing of a way is kept.
- Speech without the internet: who listens (`Voices.phone` in Java and Swift, `first` in `offline.rs`) and the page «Яриа таних горим» change together. What was heard is written by `native/zev-asr` the way the server writes it: changed `app/numbers.py` or `app/spoken.py`? Change `numbers.rs`, `spoken.rs` too, `native/zev-asr/tests/text.tsv` must pass. The files are named in `shared/voices.tsv`; none goes into Git. One switch in each app turns it off.
- What a device hears by itself is the user's time too: it comes off the same minutes, also without the internet, and nothing is heard when they are gone. `Minutes.java`, `Minutes.swift` and `minutes.rs` change together; `shared/minutes.tsv` must pass in all three. The server is told the seconds, nothing else (`POST /v1/heard`, `near` in the rules), and what it may have counted already is not counted twice.
- A recording made into text: `FileSpeech.java`, `FileSpeech.swift`, `file.rs`. Cut and resampled on the device, sent piece by piece to `/v1/transcribe`, at most five in ten seconds and twenty a minute; the file is never written or kept. Same words and order on all three.
- New phone versions: `scripts/release_phones.py <apk> <ipa>`. Android puts them in after a tap (`Updater.java`), the only place that may install, and only this app. It is in `src/site`; the Google Play build (`-PzevStore`, `src/store`) has neither it nor its two permissions.
- The builds for the stores (`Channel.java`, `Channel.swift`): no updating itself, no prices, no buying, 18+. New code that sells or updates asks `Channel` first. `docs/stores.md`.
- The Windows app in the Microsoft Store is the same program in Microsoft's package (`desktop/store/`, `store.rs`). In it: no updating itself, and starting with the computer goes through Windows. It may sell with QPay, Microsoft allows that.
- Nothing that was spoken, typed for Zev or copied goes to the server before the user said yes on the page that names Google and Anthropic (`ZevKeyboard.agreed`, `Shared.maySend`, `Config.agreed` in the desktop's `main.rs`).
- What Zev does without the server ("Зэв ээ, буцаа"): `orders.rs`, `Orders.java`, `Orders.swift` change together; `shared/orders.tsv` and `shared/copied.tsv` must pass in all three.
- The name "Зэв ээ" when it is misheard ("Заве", "Zevee"): `called` in `app/spoken.py`. An ordinary sentence ("За, явъя", "Завтай юу") stays as heard; add both sides to `tests/test_spoken.py`.
- Brand: the site leads. Colours come from `site/app/globals.css`, the mark from `site/app/icon.svg` (`icon.png` and `favicon.ico` are the same mark: Google Search reads no SVG); copies live in `ZevUi.java`, `res/drawable/`, `ios/Sources/ZevCore/Brand.swift` and the two Swift palettes. The name is written "Zev Voice", the character "Temuge". Sky and Temuge art (`res/drawable-nodpi/`) and `shared/fonts/` are cut from the site and used by both apps. Motion uses the site's two curves (`ZevUi.OUT`, `ZevUi.VOICE`) and stops when the phone says "no animations". `#179bfc` is for shapes only, never for text or under text.
- New desktop version: `docs/desktop-updates.md`. Installed apps take only files signed with a key that is not in the repository; never print it, commit it or put it on GitHub.
- Changed the keyboard's look? The Robolectric tests write pictures to `android/app/build/screens/`. Look at them.

## Working here

- Smallest change that solves the problem. No new library in the Android keyboard without a strong reason.
- One page, one subject. A tab is a short menu of rows; what is behind a row has its own page with a way back. The same groups, names and order on Android, iPhone and the desktop. No glow, neon or gradients on buttons.
- At most three buttons at a time, shown only when they are of use. Each says in full what it does ("Англиар", not "EN"). A new feature must not make the first screen busier.
- UI text is Mongolian, short and in plain words. Do not name a capability that does not work yet.
- Roles: Nero — API, speech, data, infrastructure, API deploys. Хүслэн — site, mobile design, site deploys. Бат-Очир — hackathon operations.
