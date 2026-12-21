---
name: simpleapp-workflow
description: simpleApp project workflow across all modules (facebook, gboard, tiktok, youtube, shared, shared-youtube, all) and all environments (cloud devbox and local Orca worktrees). Antigravity (agy) acts strictly as Leader & Final Code Reviewer, dispatching parallel swarm-style sub-agents powered by deepseek-flash via dsh.py/dsh.
---

# simpleApp Workflow

Applies to the **entire** `nghia4mt/simpleApp` project across **all modules** and **all environments**.

## 0. Scope: Modules & Environments

### Modules
All modules under the repo are in scope: `facebook`, `gboard`, `tiktok`, `youtube`, `shared`, `shared-youtube`, and `all` (aggregate). Every task must name its target module(s) explicitly; never assume a single module.

### Environments
- **Cloud devbox (Linux)** — repo and tooling under `/home/antigravity` (e.g. `/home/antigravity/nghia4mt/simpleApp`); DeepSeek harness invoked via `python3 /home/antigravity/.local/bin/dsh.py -m deepseek-flash`; Gradle via `./gradlew`.
- **Local Orca worktrees (Windows)** — repo root `D:/workSpace/simpleApp` (branch `main`), plus feature worktrees such as `C:/Users/nghiamt/orca/workspaces/simpleApp/Youtube` (`nghia4mt/Youtube`), `.../Facebook` (`nghia4mt/Facebook`), `.../Gboard` (`nghia4mt/Gboard`), `.../dieu-phoi` (`nghia4mt/dieu-phoi`); DeepSeek harness invoked via `dsh` (and Orca orchestration); Gradle via `.\gradlew.bat`.

## 0.5 Execution Mode — Priority 1: Minimal `agy` Quota Mode (Default)

**Priority 1 (default for every task):** run the whole autonomous explore → implement → test → fix loop inside a single offloaded DeepSeek process so `agy` spends **0 quota** during execution.

**Quota split: 80% DeepSeek / 20% `agy`.**

- **20% `agy` (Leader & Final Code Reviewer):**
  - **(a) Upfront scoping** — before invoking `dsh_agent.py`, pinpoint the exact files, symbols, and a narrow test command (e.g. `./gradlew :extensions:gboard:test --tests '...' --no-daemon`) so DeepSeek does not waste steps searching.
  - **(b) Final code review** — inspect the `git diff` plus the real passing test/build output; only unblock (e.g. extend `--max-steps` or issue a scoped follow-up) if DeepSeek hits `--max-steps` or the review is not clean.
- **80% DeepSeek (`dsh_agent.py`)** — runs with default `--max-steps 14` and pruned context (older oversized tool outputs are summarized, recent ~3 tool turns kept verbatim):
  - Read the scoped files, implement the change.
  - Run targeted module tests first (e.g. `./gradlew :extensions:gboard:test --no-daemon`, `./gradlew :patches:test --tests '<pattern>' --no-daemon`).
  - Run the full **Verification Gate (Section 4)** once before returning, then report.

```bash
python3 .agents/skills/simpleapp-workflow/scripts/dsh_agent.py -w . '<scoped task: files/symbols + narrow test command>'
```

- Runs on `deepseek-flash` (**DeepSeek-V4.1-Flash**) using the vendored copy `.agents/skills/simpleapp-workflow/scripts/dsh_agent.py`.
- The agent executes the full loop autonomously: explore → plan → implement → targeted module tests → Verification Gate (Section 4) → fix failures until green → final report.
- Output is capped at 8000 chars per tool result; `run_command` keeps the exit code plus the first 1500 and last 6000 chars (where Gradle `FAILURE`/stacktraces live).
- It also drives **internal `parallel_deepseek_tasks`** workers for independent read-only analysis/drafting in parallel, replacing the need for `agy` to dispatch the swarm itself.
- Useful flags: `-w <dir>` (workspace root), `--max-steps <n>` (default 14, raise for larger tasks), `-q` (quiet step logs), or pipe the task via `stdin`.
- `agy` only: (1) scopes the task upfront, (2) launches the script, (3) reviews `git diff` and the raw passing gate output, (4) issues a scoped follow-up command if the review is not clean or DeepSeek hit `--max-steps`. No extra swarm dispatch, no manual `agy` build/git runs during the loop.
- Secrets are **never** hardcoded in the script; it reads `DEEPSEEK_API_KEY` from the environment only.

### Fallback (when `DEEPSEEK_API_KEY` is unavailable)

If `DEEPSEEK_API_KEY` is **not** present in the environment (and not injected by local Orca `dsh`):

1. **Prompt the user for `DEEPSEEK_API_KEY`** (and export it, e.g. `export DEEPSEEK_API_KEY=...` on Linux or `$env:DEEPSEEK_API_KEY = "..."` on Windows/orca) and then re-run Priority 1.
2. If the user cannot provide it, **fall back to the swarm sub-agent path** (Sections 2–3): `agy` dispatches `deepseek-worker`, `patch-implementer`, `gradle-verifier`, and `ci-git-releaser` as before.

## 1. Worker Agent Harness (Always DeepSeek-Flash)

All worker agents **always** use `deepseek-flash` (**DeepSeek-V4.1-Flash**) via `dsh.py` / `dsh`:

- **Cloud devbox:** `python3 /home/antigravity/.local/bin/dsh.py -m deepseek-flash [-f <file>] "<prompt>"`
- **Local Orca:** `dsh -m deepseek-flash [-f <file>] "<prompt>"` (or equivalent wrapper on `PATH`)

Every worker prompt must include: **role**, **target module(s)**, **environment**, **constraints**, **deliverable**, **verification command**, and **output limit**.

## 2. AGY Leader & Final Code Reviewer

Antigravity (`agy`) is strictly the **Leader & Final Code Reviewer**:

- `agy` **plans**, **splits tasks**, **dispatches parallel swarm-style sub-agents**, **reviews every diff**, **verifies actual test/build output**, and **issues fix commands** back to workers.
- `agy` **never** directly edits implementation code and **never** runs build/git commands itself.
- A worker reporting "done" is **never** proof. `agy` must inspect the real passing output of the verification gate (Section 4) and the actual diff before approving release.
- If issues are found, `agy` re-issues a scoped fix command to `patch-implementer` / `ci-git-releaser` and re-reviews until clean.

## 3. Parallel Swarm-Style Sub-Agent Roles

Prioritize spawning workers **in parallel** whenever tasks are independent, for maintainability and throughput. Each role has a single clear responsibility:

| Role | Responsibility | Typical Actions |
| --- | --- | --- |
| **deepseek-worker** | Exploration, codebase mapping, symbol search, call-site discovery, repetitive file lookups, log scanning, CI status polling. | `rg`/`grep`, file reads, tree scans, `gh run list/view` |
| **patch-implementer** | Scoped module implementation and review-driven fixes — edits only the files in its assigned module/scope. | `dsh.py` drafting + scoped file edits in target module(s) |
| **gradle-verifier** | Runs the verification gate (Section 4) and reports the **actual raw command output** (pass/fail, failing tests, stack traces). | Gradle command from Section 4 |
| **ci-git-releaser** | Version bump, `patches-bundle.json` update, commit, tag, push, merge to `main`, and the GitHub Actions CI watch & auto-fix loop. | `git`, `gh`, `gh run watch`, `gh run view --log-failed` |

### Swarm Dispatch Rules
1. `agy` decomposes the request into self-contained tasks and dispatches them **in parallel** to the appropriate roles (e.g. `deepseek-worker` maps the module while `patch-implementer` prepares changes; `gradle-verifier` runs independently of `deepseek-worker` lookups).
2. Only `patch-implementer` may edit implementation files, and only within its assigned module scope. Fixes from `agy` review always go back to `patch-implementer`, never applied directly by `agy`.
3. Only `gradle-verifier` runs the verification gate; `ci-git-releaser` does not release until `agy` has confirmed the passing gate output from `gradle-verifier`.
4. `deepseek-worker` handles all read-only lookups (module mapping, symbol search, CI log fetches) to keep the workflow fast and modular.
5. `ci-git-releaser` owns all git/CI mechanics **after** `agy` approves the diff and the passing verification output.

## 4. Verification Gate (Mandatory Before Any Release)

The gate is identical across modules and environments:

```bash
./gradlew :extensions:gboard:test :patches:test :patches:buildAndroid --no-daemon
```

- **Windows (local Orca):** use `.\gradlew.bat :extensions:gboard:test :patches:test :patches:buildAndroid --no-daemon`.
- **GitHub credentials** are required for dependency resolution. Provide credentials via environment or Gradle properties:
  - Environment: `GITHUB_ACTOR` and `GITHUB_TOKEN` (e.g. `$env:GITHUB_ACTOR = "nghia4mt"; $env:GITHUB_TOKEN = (gh auth token)` on Windows, or `export GITHUB_ACTOR=... GITHUB_TOKEN=...` on Linux), **or**
  - Gradle properties: `-Pgpr.user=<actor> -Pgpr.key=<token>`.
- `gradle-verifier` must return the **actual command and raw output**. `agy` reviews that output; no release proceeds without a real green run.

## 5. Morphe Manager Release & Merge Rules

Only after `agy` reviews the diff **and** confirms the passing verification gate (Section 4), `ci-git-releaser` performs the release:

1. **Bump the version**
   - Update `version` in `gradle.properties` (e.g. `version = 1.0.5`).
   - Update `patches-bundle.json`:
     - `version` — new version.
     - `download_url` — `https://github.com/nghia4mt/simpleApp/releases/download/v<version>/patches-<version>.mpp`.
     - `created_at` — current local timestamp.
     - `description` — short description of the release.
2. **Commit, tag, push**
   - Commit the version bump.
   - Create tag `v<version>`.
   - Push the feature branch **and** the tag to `origin`.
3. **Merge into `main`**
   - Merge fast-forward when clean.
   - When `main` is checked out in another worktree (e.g. `D:/workSpace/simpleApp`), merge without switching branches:
     ```sh
     git push origin <branch>:main
     ```
   - This publishes the release to `main` immediately so the user can update right away in Morphe Manager (which reads `main` / the latest release).

**Never** bump the version, tag, push a release, or merge to `main` while verification is failing or unconfirmed.

## 6. GitHub Actions CI Watch & Auto-Fix Loop

After any push/tag/merge, `ci-git-releaser` monitors GitHub Actions until **all** triggered workflows complete **green** (`success`):

```sh
gh run list
gh run watch <run-id>
gh run view <run-id> --log-failed
```

- If any run fails: `ci-git-releaser` (or `deepseek-worker`) fetches the failed logs via `gh run view <id> --log-failed`, `agy` diagnoses the root cause and issues a fix command to `patch-implementer`, then `gradle-verifier` re-runs the gate, `ci-git-releaser` pushes again, and the loop repeats until green.
- When all runs are green, `agy` reports the final run status/links to the user.

## 7. End-to-End Checklist (Leader View)

1. **Plan** — `agy` splits the request into per-module/per-role tasks and dispatches parallel swarm workers (`deepseek-worker`, `patch-implementer`, `gradle-verifier`, `ci-git-releaser`), all using `deepseek-flash`.
2. **Explore** — `deepseek-worker` maps the relevant module(s) and symbols.
3. **Implement** — `patch-implementer` applies scoped changes per module.
4. **Verify** — `gradle-verifier` runs the Section 4 gate and returns raw output.
5. **Review** — `agy` inspects the diff and the real gate output; issues fix commands if needed and re-reviews.
6. **Release** — `ci-git-releaser` performs Section 5 (version bump, `patches-bundle.json`, commit, tag, push, merge to `main`).
7. **CI Watch** — `ci-git-releaser` runs Section 6 until all GitHub Actions are green; `agy` reports status/links to the user.
