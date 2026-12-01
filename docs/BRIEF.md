# TideWise Voice: the brief (repo copy for AI tools)

The full team brief is the shared doc "TideWise Voice: FIN-B project brief". This copy holds what every AI tool
needs. If the two disagree, the shared doc wins, and whoever notices updates this file in a `[CONTRACT]` PR.

## Challenge (FIN-B, challenge owner Nerth Consult)
How might we enable blind and partially sighted people in Northern Ghana to send, receive and check money on
their phones independently and safely, without sharing their PIN with anyone?

**Problems named in the brief:** USSD on basic phones has no audio, times out fast and confirms only as text.
Users ask relatives or agents to read menus or type their PIN (fraud, no privacy, dependence). Screen readers
don't work with USSD. Agents are rarely trained to serve blind customers. Transactions can't be confirmed by sound.

**Users:** blind and partially sighted MoMo users (mostly basic phones, some with low literacy); also agents,
family members who help, and MoMo providers.

## Must respect
1. Works on basic phones (voice/IVR, SMS, USSD), not only smartphones.
2. Audio guidance in English AND local languages such as Dagbani.
3. Protects the PIN and privacy: nobody ever needs her PIN.
4. Little or no extra cost to the user; demonstrable without live payment systems.

## Expected output (what we're judged on)
A working prototype of an accessible **send, receive and balance** journey, tested with at least one blind or
partially sighted user or stand-in; a simple business model (who pays: provider, agent network or partner;
how it scales); a five-minute pitch with live demo.
Judged on: problem understanding, innovation, feasibility, impact and inclusion, prototype quality, pitch.

## What we build
**TideWise Voice**, a talking wallet on any phone (working name). She calls a number, or flashes it and is called
back free. She hears every menu spoken, answers with her keypad, and hears every name and amount read back before
she confirms. Her PIN is typed only on her own keypad.

One-line pitch: "Mobile money you can hear, on any phone, and your PIN never leaves your hands."

## Design rules (from the brief)
- Every confirmation is **spoken**. SMS is a backup only, never the only confirmation.
- PIN: keypad only, never spoken or read back, never entered by an agent; locks after wrong attempts; stored hashed.
- Every step: **\* repeats** the prompt, **0 gives help**. Generous timeouts. A wrong key gets a gentle re-prompt,
  never a hang-up.
- Every prompt has a key with English and Dagbani audio. The language is chosen at the start of her first call and
  remembered. Dagbani is recorded by native speakers: never machine-translated, never text-to-speech.
- Zero cost to the user: missed-call (flash) callback.
- Everything is sample data and labelled as a prototype. No live payment calls during the demo.

## Journeys
- **Balance** by voice.
- **Send**: recipient's name read back ("You are sending 200 cedis to Abdul Rahman. Press 1 to confirm, 2 to cancel"),
  PIN, spoken confirmation. Amounts over a set threshold wait a short cooling-off time, during which she can cancel.
- **Receive**: her phone rings and tells her who sent how much.
- **Receipts**: press 9 to hear her last transactions.
- **Agent cash-out (live demo)**: the agent enters her number and amount; her phone rings; she hears the agent's
  name, the amount and **which notes to expect** ("two 50-cedi notes and one 20"), presses 1 and types her PIN on
  her own phone. The agent screen shows the same notes, so she can't be short-changed.
- Later, if there's time: a trusted helper who gets alerts on large amounts and never sees the PIN.

## Agreed facts (use exactly these)
- PIN: typed only on her own keypad. Never spoken, read aloud, or given to an agent or helper.
- Money: simulated wallet in the prototype; in production it connects through a mobile money provider. We never
  claim to be a licensed wallet.
- Figures (from the challenge brief): about 8% of Ghanaians aged 5+ (about 2.1 million) have a disability
  (2021 Census); 67% of people with visual impairments have a mobile money account vs 87% of non-disabled people
  (GSMA, 2022); only 7% own a smartphone.
- All demo data is sample data and labelled as a prototype.

## Team
Elikem (lead, backend, live demo) · Joey/Joseph (voice script, talking phone, agent screen, pitch deck) ·
Paa Akwasi (coordination, test plan, blindfolded test) · Rahinatu (business model, interviews, consent,
agent training plan, Dagbani recordings).
