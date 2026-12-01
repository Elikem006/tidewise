---
description: Gate, review, update STATUS, push and open the PR for the current branch
---

Ship the current branch:

1. If we're on `main`, stop: work must be on a `<lane>/<topic>` branch.
2. Run the gate for every lane the branch touches (backend `./mvnw -q test`; front end `node --check` on changed `.js`).
3. Run `reviewer` on this branch, and `voice-ux-reviewer` if it touches prompts, the voice flow or the phone.
   Fix NOT READY findings (or tell me why not) and rerun.
4. Update `docs/STATUS.md`. If endpoints or prompt keys changed, check `docs/VOICE.md` matches and use the `[CONTRACT]` prefix.
5. `git push -u origin <branch>` and `gh pr create --base main` with what changed, how it was tested and any demo risk.
6. Give me the PR link and who should review it. Don't merge.
