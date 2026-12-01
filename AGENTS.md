# TideWise Voice: team rulebook (for people and every AI tool)

Every AI tool on this team reads this file first: Claude Code (Elikem, Joey) and Codex (Paa Akwasi).
Then read `docs/BRIEF.md` (what we're building and the agreed facts), `docs/STATUS.md` (who's doing what today)
and `docs/VOICE.md` (the contract between the backend and the talking phone).

**Northern Ghana Innovation Hackathon 2026, challenge FIN-B:** accessible, safe mobile money for blind and
partially sighted people on basic phones. Final pitch and live demo: **Wed 2 Dec, 9:45 a.m.** Feature freeze: **Tue 1 Dec, evening.**
It is a prototype with a simulated wallet and sample data. Label it that way everywhere.

## Lanes: who owns what

| Lane | Owner | Tool | Folders | Branch prefix | Gate before a PR |
|---|---|---|---|---|---|
| backend | Elikem | Claude Code | `backend/src/main/java/**`, `backend/src/test/**`, `backend/pom.xml`, `render.yaml` | `backend/` | `cd backend && ./mvnw -q test` passes |
| voice + front end | Joey (Joseph) | Claude Code | `backend/src/main/resources/static/**`, `backend/src/main/resources/voice/**` | `voice/` | `node --check` passes on every changed `.js`; the page loads with the backend running and the console shows no errors; voice-ux review READY |
| testing | Paa Akwasi | Codex | `docs/test-plan.md`, `docs/test-findings.md`, `tests/manual/**` | `test/` | every finding has steps to reproduce |
| pitch + business | Joey (deck), Rahinatu (business model, interviews) | any | `pitch/**` | `pitch/` | every figure has a source; nothing invented |

**Shared contract files** (`docs/VOICE.md`, `docs/BRIEF.md`): change them only when Elikem and Joey both agree.
The PR title starts with `[CONTRACT]`. `docs/STATUS.md` anyone may update in their own PR.

Stay in your lane. If you need a change in another lane, add it to "Requests" in `docs/STATUS.md`
and tell the owner, instead of making it yourself.

## How every change ships

1. Branch from an up-to-date `main`: `git switch main && git pull && git switch -c <lane>/<topic>`.
2. Small PRs into `main`, one topic each. The PR body says what changed, how you tested it, and any demo risk.
3. Someone else reviews before merge. Nobody merges their own PR without a teammate's OK.
4. Update `docs/STATUS.md` in the same PR.

## Rules that protect the user (non-negotiable, they are the point of FIN-B)

- **The PIN is never spoken, shown, logged or returned** by any API, page, prompt, log line or test output.
  PIN digits are entered as `secret` input: the phone plays a beep per digit and nothing else.
- **Read-back before money moves.** Every send and cash-out reads the recipient's or agent's name and the amount,
  then asks "Press 1 to confirm, 2 to cancel." No money moves without that 1 and a correct PIN.
- **The agent never handles her phone.** Cash-out is approved on her own phone, by voice prompt and PIN, and she hears
  which notes to expect. The agent never sees her PIN or her balance.
- **Every confirmation is spoken.** SMS is a backup only, never the only confirmation.
- Every step (FIN-B): **\* repeats** the prompt, **0 gives help** on menus, **# alone goes back**. No prompt longer
  than about two short sentences. A wrong key gets a gentle re-prompt, never a hang-up. Silence: the prompt again,
  then the help, then a polite goodbye.
- Wrong PIN 3 times locks voice payments for 15 minutes and says so plainly.
- Local-language prompts (Dagbani) are **recorded by native speakers**. Never machine-translate them, never
  use text-to-speech for them. Until a recording exists, fall back to English.

## Rules that protect the demo

- The demo must run with **no internet**: H2 database, `SMS_MODE=log`, `MOMO_MODE=simulated`, browser speech only.
- `/demo.html` (the talking basic phone) is the stage demo. Never break it. Keep it working at every merge.
- The old susu features (collector app in `mobile/`, score, lender page, USSD susu menu) are **parked**:
  don't extend them, don't delete them, and keep their tests green.
- All people, numbers and amounts are sample data. Never use a real person's name or number.
- Never commit `.env`, API keys, passwords or connection strings.

## Ask a human first before

deploying anything; merging into or pushing to `main`; force-pushing or deleting branches; adding a dependency;
calling a real phone number, SMS or MoMo account; changing the shared contract files.

## Run it

```bash
cd backend
./mvnw spring-boot:run      # Windows: mvnw.cmd spring-boot:run
```
Then open http://localhost:8080/demo.html. Java 21 is the only requirement.
