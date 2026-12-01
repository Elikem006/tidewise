@AGENTS.md

# Claude Code: how to orchestrate in this repo

The rulebook above is shared with the whole team. This part is only for Claude Code (Elikem and Joey).

At the start of a session: read `docs/BRIEF.md`, `docs/STATUS.md` and `docs/VOICE.md`, and confirm which lane
the person owns if you don't know. Elikem = backend. Joey = voice + front end, and the pitch deck.

## When to use agents, and when not to

- **Do it yourself** when it takes a few tool calls, or when the pieces depend on each other step by step.
- **Use agents** when the goal splits into pieces that touch **different files** and can run at the same time,
  or for a read-only check (review, accessibility pass, research) where a fresh pair of eyes helps.
- At most **3 agents at once** (Pro plan limits). Use Sonnet builders; keep your own context for review.

## The loop (`/wave` runs it for you)

1. **Plan.** Tasks with: goal, files each may touch, how we'll know it's done, what's out of scope.
2. **Split only what's independent.** Parallel only if files don't overlap. Linked work goes to one agent, in order.
3. **Isolate writers.** Each code-writing agent gets its own worktree and branch:
   `git worktree add ../tw-<task> -b <lane>/<task>` from an up-to-date `main`. Read-only agents share the checkout.
4. **Brief agents fully.** They start with none of your context: give the worktree path, the files, the acceptance check,
   and the relevant rules from AGENTS.md (especially the PIN and read-back rules).
5. **Check their work yourself.** Read the diff, run the lane's gate, then run `reviewer`
   (and `voice-ux-reviewer` for anything a user hears or presses).
6. **Ship.** Push, open the PR with `gh pr create`, update `docs/STATUS.md`. Don't merge without the human.
7. **Clean up** with `git worktree remove ../tw-<task>`.

## Agents in `.claude/agents/`

| Agent | Writes code? | Use it for |
|---|---|---|
| `backend-builder` | yes, Java in its worktree | wallet, voice flow engine, agent cash-out API, limits, alerts, tests |
| `frontend-builder` | yes, HTML/CSS/JS in its worktree | the talking phone in `demo.html`, the agent screen, prompt files |
| `voice-ux-reviewer` | no | checks every prompt and key press against the FIN-B rules; finds where a blind user gets lost |
| `reviewer` | no | bugs, contract drift from `docs/VOICE.md`, PIN leaks, missing tests, demo risk |
| `pitch-researcher` | writes `pitch/*.md` only | sourced facts, pitch script, judge Q&A |

## Commands

- `/wave <goal>`: plan, run agents in parallel where it's safe, review, open PRs.
- `/ship`: gate, reviews, STATUS, push, PR for the current branch.
- `/voice-check`: run `voice-ux-reviewer` on the current branch and summarise what to fix.
