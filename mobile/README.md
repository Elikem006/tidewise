# TideWise Collector app

The susu collector's phone app: see who has paid today, record a payment (cash or MTN MoMo) in two taps,
show the receipt the trader just got by SMS, check a trader's savings and score, and pay out at cycle end.

Expo SDK 57, expo-router, TypeScript. Runs in **Expo Go** on iPhone and Android.

> **iPhone:** Expo Go on iOS only runs the newest SDK. Keep App Store auto-updates off on the demo phone
> until after the pitch; if Expo Go jumps to a newer SDK, the app needs upgrading (`npx expo install expo@^<sdk> --fix`).

> Prototype with sample data. Demo login: **0244000001** / **tidewise123**.

## Run it on your phone (same Wi-Fi or hotspot as the laptop)

1. Start the backend on the laptop (see the root README): `cd backend` then `mvnw.cmd spring-boot:run`.
2. In `mobile/`, point the app at the laptop:
   ```powershell
   npm install
   npm run update-ip      # writes EXPO_PUBLIC_API_URL=http://<laptop-ip>:8080 to .env.local
   npx expo start --clear
   ```
3. Open **Expo Go** on the phone and scan the QR code.

If the phone can't reach the server: open `http://<laptop-ip>:8080/api/health` in the phone's browser.
If that fails, allow Java through Windows Firewall (private networks), or run `npm run update-ip` again after
reconnecting, because hotspots hand out a new address.

To use the deployed backend instead, put its URL in `.env.local`
(`EXPO_PUBLIC_API_URL=https://<your-app>.up.railway.app`) and restart with `--clear`.

## Screens

| Screen | What it does | API |
|---|---|---|
| Log in | Phone + password, one-tap demo login | `POST /api/auth/login` |
| Today | "12 of 14 paid", cash and MoMo totals, trader list (unpaid first) with search | `GET /api/day-summary`, `GET /api/traders` |
| Record payment | Amount prefilled with her daily amount, Cash/MoMo, one big button. Same-day double entry asks first (409 `ALREADY_PAID_TODAY`). MoMo waits for her approval (polls every 2 s, up to 2 min); on failure, "Take cash instead" | `POST /api/contributions`, `GET /api/contributions/{id}`, `GET /api/contributions/{id}/receipt` |
| Receipt | Receipt code, cycle total, days, and the exact SMS she received | |
| Trader | Current cycle (saved, fee, payout, days left), payout due or "Pay out early" with a confirm step, score with factors, recent payments | `GET /api/traders/{id}`, `POST /api/traders/{id}/payout` |
| Add trader | Name, phone, goods, daily amount (409 `PHONE_TAKEN` shown on the phone field) | `POST /api/traders` |

No internet shows a red strip on every screen; a 401 anywhere returns to Log in with a short note; server
errors show the server's own plain message.

## Checks

```powershell
npx tsc --noEmit
npx expo-doctor
```

Built for a collector in a busy market: big type, 60dp main buttons, high contrast in sunlight, colour + icon +
word for every status. Look and font (Bricolage Grotesque) match the TideWise web pages. The API client, token
storage, press-scale buttons and success animation are adapted from our earlier app, Tally.
