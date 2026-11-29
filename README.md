# TideWise

**The susu card, without the paper.** A digital susu for market traders in Ghana, built for the
Northern Ghana Innovation Hackathon 2026 (Digital Finance and Inclusive Markets track).

Team: Elikem Dzontoh (lead, build and data), Paa Akwasi Asiedu Addo (coordination and user research),
Joseph Ghartey (design, front end and pitch).

> **Prototype with sample data.** Every collector, trader and amount in the demo is made up.

## The problem

Market traders, mostly women selling yam, maize, onions and shea, save every day with a susu collector who
marks a paper card. Cards get lost, records are disputed, and some collectors disappear with the money. Even
when it works, years of saving leave no record a bank can see, so traders borrow informally at high interest.

## What TideWise does

| Who | On what | What they do |
|---|---|---|
| **Collector** | Smartphone app | Records each day's payment (cash or MTN MoMo) in two taps; sees who hasn't paid; pays out at cycle end minus her fee |
| **Trader** | **Any phone** (SMS + USSD `*384*7788#`) | Gets an SMS receipt within seconds; checks her balance, last payments and receipt codes; sees her score; creates or stops a share code with her PIN |
| **Lender** (rural bank / MFI) | Web page | Opens a trader's verified record with the share code she gave them: a digital susu card, monthly history, cycles and the TideWise score |

Trust features: a receipt code on every payment that the trader can check herself on USSD; the same day can't be
recorded twice by mistake; lenders only see a record with the trader's own PIN-protected consent; she gets an SMS
each time it is opened and can stop sharing at any time.

### The TideWise score (0–100)

Rule-based and explainable, so a loan officer can check every point. It uses the last 6 months:

| Factor | Points | Measures |
|---|---|---|
| Consistency | 45 | Share of market days (Mon–Sat) she saved |
| Regularity | 20 | How steady her weekly totals are |
| History length | 15 | Months saving (full marks at 6) |
| Trend | 10 | Saving as much as, or more than, before |
| Completed cycles | 10 | Cycles paid out (full marks at 4) |

Bands: A Strong saver (85+), B Reliable (70–84), C Building (55–69), D Irregular (<55), or *New saver* with under ~4 weeks of history.
It describes saving behaviour; it is not a credit decision.

## Run it

Needs Java 21. No database or API keys required.

```bash
cd backend
./mvnw spring-boot:run      # Windows: mvnw.cmd spring-boot:run
```

Open:
- http://localhost:8080 for the landing page
- http://localhost:8080/demo.html for the **demo console**: basic-phone USSD simulator, live SMS inbox and a collector panel
- http://localhost:8080/lender.html for the **lender view** (sample share code `482913`)

Sample logins (all passwords `tidewise123`):

| Collector | Phone | Market | Fee |
|---|---|---|---|
| Hajia Amina Iddrisu | 0244000001 | Tamale Central Market | one day per cycle |
| Mariama Alhassan | 0244000002 | Aboabo Market, Tamale | 3.33% |
| Adwoa Serwaa | 0244000003 | Kejetia Market, Kumasi | one day per cycle |

Demo traders (with Hajia Amina): **Fatima** 0241000101 (steady saver, USSD PIN 1234), **Rahinatu** 0241000103 (irregular),
**Sanatu** 0241000105 (new), **Rukaya** 0241001000 (MoMo always declines), **Hawa** 0241000106 (payout due).

Run the tests: `mvn test`. They cover the score rules, phone formats and the whole demo story: collector → SMS → USSD → share code → lender → stop sharing → payout.

## Going live with real SMS, USSD and MoMo

Everything runs offline by default (`SMS_MODE=log`, `MOMO_MODE=simulated`) so the demo never depends on venue Wi-Fi.
See `backend/.env.example` to switch on:
- **Africa's Talking** (SMS and USSD, sandbox is free). Point the USSD callback at `https://<host>/api/ussd`.
- **MTN MoMo sandbox** (collections and disbursements), ported from the Tally app. Note the sandbox only accepts EUR.
- **Postgres** via `DB_URL`, `DB_USER` and `DB_PASSWORD` (Neon or Railway).

Deploy: `backend/Dockerfile`. The hackathon deploy runs on **Render (free)** with **Neon** Postgres, set up from `render.yaml` (Render → New → Blueprint). The free plan sleeps after 15 idle minutes, so open `/api/health` a few minutes before a demo.

## API (collector app)

All under `/api`, with `Authorization: Bearer <token>` except where noted.

| Method | Path | |
|---|---|---|
| POST | `/auth/register`, `/auth/login` | public; returns a token |
| GET | `/me` | collector profile |
| GET, POST | `/traders` | list (with today's status, cycle and score) / register a trader (sends welcome SMS) |
| GET, PATCH | `/traders/{id}` | detail with recent payments, due cycles and score |
| POST | `/traders/{id}/payout` | `{method: CASH\|MOMO}`; pays out the due cycle or closes the current one early |
| GET | `/traders/{id}/statement` | what a lender would see |
| POST | `/contributions` | `{traderId, amount?, method: CASH\|MOMO, confirmExtra?}`; 409 `ALREADY_PAID_TODAY` guards double entry |
| GET | `/contributions/{id}` | poll a MoMo payment until COMPLETED/FAILED |
| GET | `/contributions/{id}/receipt` | the full receipt (cycle totals and SMS text), e.g. once MoMo completes |
| GET | `/contributions?date=`, `/day-summary?date=` | the day's list and cash reconciliation |
| POST | `/ussd` | public; Africa's Talking USSD callback (form fields) |
| POST | `/lender/statement` | public; `{code, lenderName}`, rate-limited |
| POST | `/momo/callback` | public; MTN callback (status is re-checked with MTN, never trusted from the body) |
| GET | `/health`, `/demo/sms?phone=` | public; the demo outbox is only on when `DEMO_ENABLED=true` |

## Project layout

```
backend/   Spring Boot 3.5 service (Java 21): API, USSD, SMS, MoMo, score, web pages in src/main/resources/static
mobile/    Collector app (Expo SDK 57, Expo Go): see mobile/README.md
```

Built on lessons and code from **Tally** (our earlier student expense app): the MTN MoMo client, JWT auth, the
transaction status model and error handling were carried over; everything else is new for TideWise's users.
