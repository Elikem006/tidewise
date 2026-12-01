# TideWise Voice on a real button phone (Twilio)

**Prototype: simulated wallet, sample data.** The phone line is real. The money is not.

The stage demo stays the browser phone (`/talk/index.html`). This runbook puts the same call on a real button phone,
as a bonus moment, with the browser phone as the fallback at every step.

Africa's Talking voice doesn't cover Ghana numbers, so the real line is a **Twilio trial account**.

## How it works
- **She gets a ring** (a cash-out approval, money received, a callback): TideWise asks Twilio to ring the real phone.
  When she answers, Twilio fetches the call from our backend through a tunnel, key by key.
- **She calls the Twilio number:** TideWise rejects it, so it's never answered and costs her nothing, then rings her
  back. That's FIN-B's free callback.
- **She hangs up:** Twilio tells us, and a pending cash-out is refused, as on the browser phone.
- **Texts** (receipts, alerts) go by Twilio SMS when `SMS_MODE=twilio`.

## Safety, read once
- **`REAL_PHONES` is the guard.** `REAL_PHONES=0245100001=<your real number>` makes the button phone Zuweira's sample
  wallet. **Nothing else is ever called or texted.** Rabi, Issahaku and every other sample number stay on the screen
  and in the outbox. Their numbers are made up and may belong to real people.
- **Secrets live only in `..\real-phone.local.ps1`**, outside the repo: the Twilio account SID, the auth token, the
  Twilio number and your real number. Never in the repo, a commit, a PR, a chat or a screenshot.
- **Every Twilio webhook is signed** with the auth token. Requests without a valid signature get 403, so nobody who
  finds the tunnel address can press keys on her call.
- **The PIN:** TideWise never logs or speaks it. **Twilio's request logs keep the digits pressed**, including the PIN.
  It's only the sample PIN 1234, but turn on **PCI mode** in the Twilio console (Voice → Settings) to redact them. It
  can't be turned off again, which is fine for a throwaway trial account.

## 1. Sign-ups (Elikem does these)
1. A **Twilio trial** account. Note the **Account SID** and **Auth Token** (Console home).
2. Get the trial's free **Twilio phone number** (Phone Numbers → Buy a number; it's free on a trial).
3. **Verify the button phone:** Phone Numbers → Verified Caller IDs → add it, and enter the code it receives.
   A trial can only call and text verified numbers.
4. **Ghana geo permissions:** Voice → Settings → Geo permissions → tick **Ghana**. Also Messaging → Settings →
   Geo permissions → tick **Ghana**.
5. Optional, recommended: **PCI mode** (see Safety).

## 2. One-time laptop setup
1. Install cloudflared (once): `winget install --id Cloudflare.cloudflared`, then open a new PowerShell window.
2. Fill in `..\real-phone.local.ps1` (it sits next to the `tidewise` folder, not inside it). It sets the variables
   below and starts the backend:

   | Variable | Value |
   |---|---|
   | `VOICE_MODE` | `twilio` |
   | `SMS_MODE` | `twilio` (or `log` to keep texts on screen) |
   | `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN` | from the Twilio console |
   | `TWILIO_NUMBER` | the Twilio number, `+1…` |
   | `REAL_PHONES` | `0245100001=<the button phone's number>` |
   | `PUBLIC_URL` | the tunnel address, given when you start the script |

## 3. Start (in this order)
1. **Window 1, the tunnel:** `cloudflared tunnel --url http://localhost:8080`. Copy the `https://….trycloudflare.com`
   address it prints. It changes every time the tunnel starts.
2. **Window 2, the backend:** `powershell -ExecutionPolicy Bypass -File ..\real-phone.local.ps1 -PublicUrl https://….trycloudflare.com`.
   It's ready at "Started TideWiseApplication". The log says `Voice: Twilio, outbound calls only to the 1 phone(s) in REAL_PHONES`.
3. **Twilio console:** Phone Numbers → your number → Voice → "A call comes in": Webhook,
   `https://….trycloudflare.com/api/voice/twilio`, HTTP POST. Save. **Do this again whenever the tunnel address changes.**
4. Open `http://localhost:8080/talk/index.html` and click **Start demo**. That's the agent screen and the fallback phone.

## 4. The four checks (one at a time)
Before each one, glance at window 2. Every outbound ring logs `Voice: Twilio is ringing 020****xxx`.

On a trial, every call starts with **"You have a trial account…" and asks you to press a key**. Press any key, and then TideWise speaks.

1. **Callback ring.** In a third window:
   `Invoke-RestMethod http://localhost:8080/api/voice/flash -Method Post -ContentType application/json -Body '{"phone":"0245100001"}'`.
   The button phone rings within about 5 s. Answer it, press a key for the trial notice, and you hear "Welcome to
   TideWise, Zuweira…". Press **1**, then **1234**, and you hear "Your balance is …". Hang up.
2. **Call to be called back (flash).** From the button phone, call the Twilio number. It's rejected (busy), and within
   about 5 s the phone rings back. Answer it to hear the menu. *Check your Telecel airtime before and after: a rejected
   call is normally free, but it's an international number. If it costs you, don't use this on stage.*
3. **Stage cash-out of 50.** On the agent screen, enter `0245100001` and `50`, then **Request cash-out**. The button
   phone rings. Answer, press a key for the trial notice, and you hear "Kofi at Aboabo Market wants to give you 50
   cedis cash. You will get one 50-cedi note…". Press **1**, then **1234**: "Approved, 50 cedis withdrawn…". The agent
   screen turns **Approved**.
4. **SMS receipt** (with `SMS_MODE=twilio`): within a minute the phone gets "TideWise: You withdrew GHS50 …". A trial
   adds "Sent from your Twilio trial account" in front.

## 5. Fallback drill (do it once before the stage)
1. Start a cash-out, then **stop the tunnel** (Ctrl+C in window 1) before answering. The button phone may ring and
   fail, or not ring at all. **Answer the ring on the browser phone** instead: the cash-out works there as usual.
2. Stop the backend, and start it the normal way (`tw.ps1 start`, without the script). The log says
   `Voice: browser phone`, and the offline demo works with no internet.

## If something goes wrong
Read window 2 first. The left column is what the log says.

| The log says | What it means | Fix |
|---|---|---|
| `VOICE_MODE=twilio but TWILIO_… or PUBLIC_URL is missing` | A setting is empty | Fill it in `..\real-phone.local.ps1`; start with `-PublicUrl` |
| `not calling 024****…: not in REAL_PHONES` | That number isn't listed (as intended for Rabi and Issahaku) | For Zuweira: check `REAL_PHONES` is `0245100001=<real number>` |
| `Twilio call to 020****… failed: HTTP 400` | Twilio refused the call: usually the number isn't verified (trial), or Ghana isn't allowed | Verify the phone; tick Ghana in Voice geo permissions |
| `Twilio call … failed: HTTP 401` | Wrong account SID or auth token | Copy them again from the console |
| `refused a Twilio webhook with a missing or wrong signature` | `PUBLIC_URL` isn't exactly the tunnel address, or the token is wrong | Restart with the exact `https://….trycloudflare.com` (no trailing path) |
| The phone answers with "An application error has occurred" | Twilio can't reach us: the tunnel is down, or the number's webhook has an old address | Restart the tunnel; update the webhook in the console |
| `Twilio SMS to 020****… failed: HTTP 400 code 21608` / `21408` | Trial: the number isn't verified / Ghana SMS isn't allowed | Verify the phone; tick Ghana in Messaging geo permissions |
| The phone never rings, but the browser phone does | The outbound call failed (see the lines above) | Answer on the browser phone; the demo goes on |
| The agent says "already has a cash-out waiting" | A call was left hanging | `tw.ps1 clear` |

## What this line doesn't do
- **`#` alone while typing a number, an amount or the PIN** counts as silence on Twilio (the prompt repeats). On menus,
  `#` is "back" as usual. The stage journey only uses a menu and the PIN.
- **Dagbani:** recordings play when the voice lane has them; until then, the line falls back to English.
- **The trial notice** adds about 5 s and a key press before each call. A paid Twilio account removes it.
