# Status

Update this in every PR. Keep it short. Last updated: Tue 1 Dec, evening (data-sharing consent built).

## Deadlines
- **Tue 1 Dec midday:** core flow works end to end; blindfolded test.
- **Tue 1 Dec evening:** feature freeze.
- **Wed 2 Dec 9:45 a.m.:** five-minute pitch with live demo.

## Backend (Elikem): all priorities built, waiting for review
| # | Task | State |
|---|---|---|
| 1 | PIN + call session: * repeat, 0 help, # back, silence ladder, lockout | Built (#5, #7, #9, #15) |
| 2 | Balance by voice, behind her PIN once per call | Built (#6) |
| 3 | Send: full-name read-back, spoken confirmation, cooling-off over 200 cedis | Built (#8) |
| 4 | Receive: her phone rings with who sent how much | Built (#10) |
| 5 | Receipt replay: 9 = last transactions | Built (#5) |
| 6 | English / Dagbani, chosen on the first call, remembered | Built (#5); Dagbani recordings to come |
| 7 | Agent cash-out with note breakdown on the call and the agent screen | Built (#4, #11) |
| 8 | Trusted helper alerts (SMS and voice), never the PIN | Built (#2, #14) |
| — | Keypad practice on the first call; stray-# fix; prompts-file check; demo resets | Built (#9, #12) |
| — | Review fixes (PIN lock under parallel guesses, privacy before the PIN, …) | Built (#15) |
| — | Africa's Talking voice adapter (real phone line; not tried live) | Built (#16) |
| — | USSD error safety | Built (#13, independent) |
| — | Demo `clear`; safety alert beats a money ring; practice offer 15 s | Merged (#19, #20) |
| — | Data-sharing consent: asked once after her first send, a yes needs her PIN, menu 8 stops it, only the choice is stored | Built, `[CONTRACT]` PR open (`docs/VOICE.md` "Data sharing") |
| — | Real SMS receipts on the button phone from a spare Android phone (`SMS_MODE=android`), and a Twilio voice line (paid only in Ghana), both guarded by `REAL_PHONES` | PR #21 open, needs a teammate's OK (`docs/REAL-PHONE.md`) |

**Merge order:** #2 → #3 → … → #12 → #14 → #15 → #16 (each one's base moves to `main` as the one below merges).
#13 goes into `main` any time. Fastest review: one pass over the compare view `main...backend/at-voice`.

## Today
| Who | Lane | Task |
|---|---|---|
| Elikem + Joey | contract | Agree and freeze `docs/VOICE.md` (this PR) |
| Joey | voice | **Done and tested by hand (cash-out + notes, send, receive ring, first call, wrong PIN, `#` back):** `static/talk/` on current backend; `notes` on the agent screen; `?phone=`; prompts file (7 keys, `PromptsFileTest` passes); female offline voice with a picker; restyled page. **Still open:** Dagbani recordings (recording sheet ready, no speaker yet) |
| Elikem + Joey | demo | One branch with both the backend and `static/talk/`; rehearse on the demo laptop with Wi-Fi off (`DEMO-RUNBOOK`, `stage-check.ps1`) |
| Paa Akwasi | testing | Blindfolded test at midday; `first-call` reset before each tester; findings in `docs/test-findings.md` |
| Rahinatu | business | Business model, interviews, consent, agent training plan; Dagbani recordings (incl. `lang.first` in both languages) |

**Afternoon:** fix only what the blindfolded test finds. **Evening:** feature freeze, then a full five-minute rehearsal.

## Roadmap (pitch only, don't build)
- **Duress PIN:** a second PIN that blocks money moving and quietly alerts her trusted contact.
- **Accessible-agent badge** and a voice agent locator (Rahinatu's agent training plan).
- **Spoken commands in Dagbani and Twi**, trained first on open data (Common Voice Dagbani, UGSpeechData, Financial Inclusion Speech Dataset) and then on donated clips, only from users who chose `VOICE` sharing.
- **Fraud checks** on transaction patterns (new receiver, large amount, odd hour). No audio needed.
- **Menu drop-off stats:** where callers hang up or keep pressing star, only from users who chose sharing.
- **DPC registration** under the Data Protection Act 2012 (Act 843) before any real user data.

## Done
- Susu build (parked): collector app, SMS receipts, USSD, score, lender page, disputes. Its backend, PIN hashing, rate limits, SMS outbox and demo console are reused.

## Requests (one lane asking another)
- Backend → voice: record every key in `docs/VOICE.md` ("Prompt keys and English text"); `lang.first` needs both languages.
- Backend → voice: the agent screen should show `notes` from the cash-out response.
- Backend → voice (Joey): OK the `[CONTRACT]` "Data sharing" section; optionally a small consent panel that reads `GET /api/demo/consents`. The 14 `data.*` keys have built-in English, so the page works as it is.
- Backend → business (Rahinatu): check the `data.*` wording with a native speaker; Dagbani recordings of them (never machine-translated or text-to-speech; English until a recording exists).
- Backend → testing (Paa Akwasi): silence never means yes; a yes needs her PIN; a wrong PIN saves nothing; menu 8 then 1 stops without a PIN; never asked on a first call or a call we rang.

- Voice → backend (done on `backend/elikem-fallback`, for Elikem to review): press 5 on the main menu to practise the keypad again; `practice.later` no longer promises it. The talk page button stays for demo resets.

## Open questions
- Twi: in the code, not offered (the brief asks for English and Dagbani). Keep it out of the menu?
- 1 cedi spoken as a coin, 2 cedis as a note: OK?
- Real Africa's Talking number on stage, or browser phone only? Default: browser phone only.
- Data-sharing question on stage? It comes after a send, which isn't in the stage script. `VOICE_DATA_OFFER=false` turns it off.
- Real phone on stage? Africa's Talking voice doesn't cover Ghana, and Twilio has no trial in Ghana. Plan: the browser phone for the calls, and real SMS receipts on the button phone from a spare Android phone.
- Known and left until after the freeze: anyone can look up a cash-out by its id (`GET /api/agent/cashouts/{id}`).
