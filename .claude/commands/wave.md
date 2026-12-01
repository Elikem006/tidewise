---
description: Plan a goal, run agents in parallel where it's safe, review their work and open PRs
argument-hint: <goal, e.g. "build the talking phone and the agent screen">
---

Goal for this wave: $ARGUMENTS

Follow AGENTS.md and the orchestration loop in CLAUDE.md:

1. `git switch main && git pull`. Read `docs/BRIEF.md`, `docs/STATUS.md` and `docs/VOICE.md`. Confirm my lane if unsure.
2. Write a short plan: tasks, which agent does each, the files each may touch, how we'll know it's done, and which
   can run in parallel (different files only, at most 3 agents). If a task needs a `docs/VOICE.md` change, a new
   dependency, or another lane's files, stop and ask me first. Otherwise start.
3. For each code task: `git worktree add ../tw-<task> -b <lane>/<task>` from `main`, then launch the builder with a
   self-contained brief (worktree path, files, acceptance check, the PIN and read-back rules).
4. When each agent reports: read its diff and run the gate yourself. Run `reviewer`, plus `voice-ux-reviewer`
   for anything a user hears or presses. Fix or send back anything NOT READY.
5. For each READY branch: update `docs/STATUS.md`, `git push -u origin <branch>`, `gh pr create --base main`
   (what changed, how tested, demo risk; `[CONTRACT]` prefix if the contract changed).
6. Remove finished worktrees. End with: PR links, what's left, and anything you need from me or another lane.
