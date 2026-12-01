---
description: Run the voice accessibility review on the current branch and turn it into a fix list
---

Run the `voice-ux-reviewer` agent on the current branch (compare with `main`). Then give me:
1. The fixes ranked by risk to a blind user, each as one line I can act on, marked with the lane that owns it
   (prompt wording and the phone = voice lane; flow logic = backend lane).
2. Any prompt rewrites, ready to paste into `voice/prompts_en.properties`.
3. Anything that should go into `docs/test-plan.md` for the blindfolded test.
Don't change files unless I say so.
