---
name: simpleapp-workflow
description: simpleApp project workflow across all modules (facebook, gboard, messenger, tiktok, youtube, shared, shared-youtube, all) and all environments (cloud devbox and local Orca worktrees). Antigravity (agy) acts strictly as Leader & Final Code Reviewer, dispatching small parallel swarm sub-agents split 50/50 between deepseek-flash and openrouter/free, grounded in https://morphe-patches.software/ patch conventions, auto-merging green branches into main and monitoring GitHub Actions until the build is verified green.
---

# simpleApp Workflow

Applies to the **entire** `nghia4mt/simpleApp` project across **all modules** and **all environments**.

## 0. Mandatory Rules (Non-Negotiable — Apply to Every Task)

These four rules are **mandatory** for every patch, feature, fix, or docs task in this repo. They override any conflicting habit in the sections below.

### 0.1 Reference `https://morphe-patches.software/` before designing or implementing

- **Before** designing or implementing any new patch/feature, research and reference the patch patterns, naming, metadata, settings, and conventions from **https://morphe-patches.software/**.
- Mirror upstream structure so our bundle stays consistent with the Morphe ecosystem:
  - One patch per file, file name == class name, class names suffixed with `Patch` (e.g. `HidePeopleYouMayKnowPatch.kt`).
  - Package layout mirrors the reference bundle: `app.morphe.patches.<app>.<category>` (e.g. `app.morphe.patches.messenger.privacy`, `...gboard.clipboard`, `...facebook.ads`); reuse the upstream category names (`ads`, `privacy`, `layout`, `interaction`, `misc`, `shared`, ...).
  - Patch metadata follows the upstream `BytecodePatch` / `ResourcePatch` conventions: `name`, `description`, `dependencies`, `compatibleWith(...)`, `use(...)`, `exclude(...)`, and `extendWith(...)`.
  - Extension hooks live under `extensions/<app>/src/main/java/app/morphe/extension/<app>/...` with settings keys, `StringResource`/`SwitchPreference` and `settingsStatus` patterns named like the reference bundle.
- State the researched upstream reference (URL/section + upstream patch name) in the task notes / commit body whenever a patch or feature is added. If upstream has no equivalent, say so explicitly and follow the closest existing pattern in this repo.
- Never invent a new convention when `https://morphe-patches.software/` already defines one.

### 0.2 Always split into sub-agents and balance 50/50 between DeepSeek and `openrouter/free`

- **Never** run a task as a single monolithic agent session. Break every task into small, manageable sub-agents, typically:
  - **Phase 1 — Explore / Branch:** scoped reads, research `https://morphe-patches.software/`, create/checkout the feature branch, produce the plan.
  - **Phase 2 — per-feature Implement / Test:** one sub-agent per patch/feature (implement + targeted module tests).
  - **Phase 3 — CI / Merge:** commit + push, trigger/monitor GitHub Actions, merge to `main`, final report.
- Distribute the sub-agents **evenly 50/50** between `deepseek` (`deepseek-flash`) and `openrouter` (`openrouter/free`):
  - **Preferred:** `python3 ~/.local/bin/dsh_agent.py --provider auto -w . '<scoped sub-agent task>'` — `--provider auto` alternates runs 50/50 between `deepseek` and `openrouter` and splits `parallel_deepseek_tasks` workers 50/50 across both providers.
  - **Equivalent:** alternate explicitly across sub-agents, e.g. sub-agent 1/3 `--provider deepseek`, sub-agent 2/4 `--provider openrouter`:
    ```sh
    python3 ~/.local/bin/dsh_agent.py --provider deepseek   -w . '<sub-agent 1: explore/branch>'
    python3 ~/.local/bin/dsh_agent.py --provider openrouter -w . '<sub-agent 2: implement + test>'
    ```
  - Each provider remains the automatic fallback for the other on HTTP `401`/`402`/`403`/`404`/`408`/`429`/`5xx` or network/timeout errors.
  - The repo-vendored copy `.agents/skills/simpleapp-workflow/scripts/dsh_agent.py` is the pinned single-provider (DeepSeek-only) copy; sync it from `~/.local/bin/dsh_agent.py` (`cp ~/.local/bin/dsh_agent.py .agents/skills/simpleapp-workflow/scripts/dsh_agent.py`) whenever you want the `--provider` flags from inside the repo.
- Keep each sub-agent prompt narrow (exact files/symbols + one narrow test command) so the sub-agents stay cheap, parallelizable, and reviewable.
- Report the provider split (`[provider-summary] ...`) in the final report so the 50/50 balance is auditable; `agy` reviews the combined diff plus green test/CI output.

### 0.3 Auto-merge to `main` when all checks pass

- Once implementation, tests, and verification are **all green** (targeted module tests + `:patches:test` + `:patches:buildAndroid`, plus any CI checks), **automatically merge the feature branch into `main` and push `main`** — no extra confirmation round-trip:
  ```sh
  git push origin <branch>:main                     # safe even if main is checked out in another worktree
  # or: git checkout main && git merge --ff-only <branch> && git push origin main
  ```
- **Do not** bump `version` in `gradle.properties`, update `patches-bundle.json`, or create a `v*` tag during an auto-merge. Version bumps, tags, and releases happen **only** when the user explicitly requests a release (see Section 5.2).
- Never merge to `main` (or push `main`) while any verification step is failing or unconfirmed.

### 0.4 Monitor CI and report back when the build is green

- After any push, monitor GitHub Actions until the run is green:
  ```sh
  gh run list -L 5
  gh run watch <run-id> --exit-status
  gh run view <run-id> --log-failed
  ```
- If the pushed ref does **not** auto-trigger CI — `build.yml` only auto-runs on `main`, `v*` tags, and pull requests, and `paths-ignore` skips `.agents/**`, `README.md`, `NOTICE`, `.gitignore` — trigger it explicitly:
  ```sh
  gh workflow run build.yml --ref <branch>
  ```
- If any job fails: fetch the failed logs, diagnose the root cause, dispatch a scoped fix sub-agent (Section 0.2), re-verify locally, re-push, and repeat until the run is green.
- **Always report back** with the green CI run URL/status (e.g. `gh run view <run-id>` → `success`) as part of the final report.

## 1. Scope: Modules & Environments

### Modules
All modules under the repo are in scope: `facebook`, `gboard`, `messenger`, `tiktok`, `youtube`, `shared`, `shared-youtube`, and `all` (aggregate). Every task must name its target module(s) explicitly; never assume a single module.

### Environments
- **Cloud devbox (Linux)** — repo and tooling under `/home/antigravity` (e.g. `/home/antigravity/nghia4mt/simpleApp`); DeepSeek/OpenRouter harness invoked via `python3 /home/antigravity/.local/bin/dsh_agent.py --provider auto -w . '<task>'` (or the repo-vendored `python3 .agents/skills/simpleapp-workflow/scripts/dsh_agent.py -m deepseek-flash`); Gradle via `./gradlew`.
- **Local Orca worktrees (Windows)** — repo root `D:/workSpace/simpleApp` (branch `main`), plus feature worktrees such as `C:/Users/nghiamt/orca/workspaces/simpleApp/Youtube` (`nghia4mt/Youtube`), `.../Facebook` (`nghia4mt/Facebook`), `.../Gboard` (`nghia4mt/Gboard`), `.../dieu-phoi` (`nghia4mt/dieu-phoi`); harness invoked via `dsh` (and Orca orchestration); Gradle via `.\gradlew.bat`.

## 2. Execution Mode — 80% DeepSeek-family / 20% `agy` (Default)

Run the autonomous explore → implement → test → fix loop inside `dsh_agent.py` (`deepseek-flash` / **DeepSeek-V4.1-Flash** on one half of the sub-agents, `openrouter/free` on the other half per Section 0.2) so `agy` spends **0 quota** during execution.

```bash
python3 ~/.local/bin/dsh_agent.py --provider auto -w . '<scoped task: files/symbols + narrow test command>'
```

- **20% `agy` (Leader & Final Code Reviewer):**
  1. **Upfront scoping** — pinpoint exact files, symbols, and a narrow test command before invoking `dsh_agent.py` so sub-agents do not waste steps searching.
  2. **Final code review** — inspect `git diff` plus the passing test/build output; only unblock if a sub-agent hits `--max-steps` or the review is not clean.
  3. Never edit implementation code or run build/git commands directly during the implementation loop.
- **80% DeepSeek-family sub-agents (`dsh_agent.py`):**
  - Split into small sub-agents (Phase 1/2/3) and balanced **50/50** between `deepseek` (`deepseek-flash`) and `openrouter` (`openrouter/free`) — Section 0.2.
  - When using the repo-vendored copy: runs with `--max-steps 14`, pruned older tool outputs, and 8000-char command output caps (keeping `Exit code:` + first 1500 + last 6000 chars).
  - Drives internal `parallel_deepseek_tasks` workers when independent read-only analysis is needed.
  - Reads scoped files, implements changes, runs targeted module tests first, then runs `:patches:buildAndroid --no-daemon` before returning.
  - Secrets are never hardcoded; `dsh_agent.py` reads `DEEPSEEK_API_KEY` / `OPENROUTER_API_KEY` from the environment only.

## 3. Fallback (Only when API keys are unavailable)

1. **Prompt the user for `DEEPSEEK_API_KEY`** (or use `dsh` in local Orca) and re-run Section 2.
2. If `DEEPSEEK_API_KEY` is missing or errors, `dsh_agent.py` automatically falls back to `OPENROUTER_API_KEY` (`openrouter/free`); if neither key is available, fall back to parallel swarm sub-agents (`deepseek-worker` for read-only lookups, `patch-implementer` for scoped edits, `gradle-verifier` for tests/builds, `ci-git-releaser` for git/CI) using `dsh.py -m deepseek-flash` / `dsh`.

## 4. Verification Gate (Mandatory Before Any Merge or Release)

- **Local (`dsh_agent.py`):** run targeted module tests first (e.g. `./gradlew :extensions:gboard:test --no-daemon` or `./gradlew :patches:test --tests '*Facebook*' --no-daemon`) plus `:patches:buildAndroid --no-daemon` (avoids duplicating the full CI run locally).
- **CI (`.github/workflows/build.yml`):** runs the full suite once per commit/tag:
  ```bash
  ./gradlew :extensions:facebook:test :extensions:gboard:test :extensions:messenger:test :patches:test :patches:buildAndroid --no-daemon
  ```
- **Windows (local Orca):** use `.\gradlew.bat` with `GITHUB_ACTOR` and `GITHUB_TOKEN` (or `-Pgpr.user=<actor> -Pgpr.key=<token>`).
- No merge to `main` and no release proceeds without real passing verification output reviewed by `agy`.

## 5. Merge & Release Rules

### 5.1 Auto-merge to `main` (default, non-release)

- After the verification gate in Section 4 is green, merge the feature branch into `main` and push `main` automatically (Section 0.3), then monitor CI until green (Section 0.4).
- Keep the merge **non-release**: no `gradle.properties` version bump, no `patches-bundle.json` update, no `v*` tag.

### 5.2 Morphe Manager release (explicit release requests only)

Only after `agy` reviews the diff and confirms passing verification, **and** the user explicitly asks for a release:

1. **Bump version:** update `version` in `gradle.properties`, and update `patches-bundle.json` (`version`, `download_url`, `created_at`, `description`).
2. **Commit, tag, push:** commit the version bump, create tag `v<version>`, and push the branch + tag to `origin`.
3. **Merge into `main`:** fast-forward when clean, or push directly without switching branches if `main` is checked out in another worktree:
   ```sh
   git push origin <branch>:main
   ```

**Never** bump the version, tag, push a release, or merge to `main` while verification is failing or unconfirmed.

## 6. GitHub Actions CI Watch & Auto-Fix Loop

After any push/tag/merge, monitor GitHub Actions until green (`build.yml` automatically skips duplicate `main` runs when `HEAD` already has a `v*` tag):

```sh
gh run list -L 5
gh run watch <run-id> --exit-status
gh run view <run-id> --log-failed
gh workflow run build.yml --ref <branch>   # only when the push does not auto-trigger CI
```

- If a run fails, fetch failed logs, `agy` diagnoses root cause and sends a scoped fix back to a sub-agent (`dsh_agent.py`, Section 0.2), re-verify, push, and repeat until green.
- Finish by reporting the green run URL/status (Section 0.4).
