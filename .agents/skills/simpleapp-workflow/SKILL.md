---
name: simpleapp-workflow
description: simpleApp project workflow across all modules (facebook, gboard, messenger, tiktok, youtube, shared, shared-youtube, all) and all environments (cloud devbox and local Orca worktrees). Antigravity (agy) acts strictly as Leader & Final Code Reviewer, dispatching small parallel swarm sub-agents split 50/50 between deepseek-flash and openrouter/free by default (`--provider auto`), escalating harder tasks to DeepSeek hard (`effort=high`, `--hard` or automatic `--hard-after-steps 15`) and stuck tasks to openrouter/auto-code (`--code` or `--code-after-steps 30`), grounded in https://morphe-patches.software/ patch conventions, auto-merging green branches into main, monitoring GitHub Actions until the build is verified green, and auto-releasing (version bump + patches-bundle.json + v* tag + GitHub Release) so the bundle is immediately updatable in Morphe Manager.
---

# simpleApp Workflow

Applies to the **entire** `nghia4mt/simpleApp` project across **all modules** and **all environments**.

## 0. Mandatory Rules (Non-Negotiable — Apply to Every Task)

These five rules are **mandatory** for every patch, feature, fix, or docs task in this repo. They override any conflicting habit in the sections below.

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

- **Default mode is always 50/50** — `--provider auto` is the **default** in `dsh_agent.py` (`DSH_PROVIDER` defaults to `auto`), so every run alternates **50% `deepseek:deepseek-flash`** and **50% `openrouter:openrouter/free`** (and splits `parallel_deepseek_tasks` workers 50/50 across both providers). Do not override it unless a hard task requires escalation (see below).
- **3-tier escalation (canonical: https://github.com/nghia4mt/skills)** — handled inside `dsh_agent.py`:
  1. **Tier 1 (default):** 50/50 `deepseek:deepseek-flash` (effort=low) ↔ `openrouter:openrouter/free`.
  2. **Tier 2 (hard):** **DeepSeek hard** = `deepseek-flash` with `effort=high`. Start there with `--hard`, or let it auto-escalate after `--hard-after-steps` (**default `15`**, `DSH_HARD_AFTER_STEPS`), logging `[hard-switch] [task=<label>] step <n> -> deepseek:deepseek-flash effort=high`:
    ```sh
    python3 ~/.local/bin/dsh_agent.py --hard --task-name "Sub-agent C: Hard task" -w . '<hard sub-agent task>'
    ```
  3. **Tier 3 (cannot solve):** `openrouter/auto-code` (env `OPENROUTER_CODE_MODEL`; `openrouter/code` is **not** a valid model ID). Start there with `--code`, or auto-escalate after `--code-after-steps` (**default `30`**, `DSH_CODE_AFTER_STEPS`), logging `[code-switch]`. DeepSeek is the automatic fallback.
  - `max_tokens`: DeepSeek 2048 (`DEEPSEEK_MAX_TOKENS`), `openrouter/free` 2048 (`OPENROUTER_FREE_MAX_TOKENS`), `openrouter/auto-code` 8192 (`OPENROUTER_CODE_MAX_TOKENS`).
- **Never** run a task as a single monolithic agent session. Break every task into small, manageable sub-agents, typically:
  - **Phase 1 — Explore / Branch:** scoped reads, research `https://morphe-patches.software/`, create/checkout the feature branch, produce the plan.
  - **Phase 2 — per-feature Implement / Test:** one sub-agent per patch/feature (implement + targeted module tests).
  - **Phase 3 — CI / Merge:** commit + push, trigger/monitor GitHub Actions, merge to `main`, final report.
- Distribute the sub-agents **evenly 50/50** between `deepseek` (`deepseek-flash`) and `openrouter` (`openrouter/free`) — this **is the default 50/50 mode**:
  - **Preferred (default):** `python3 ~/.local/bin/dsh_agent.py --provider auto -w . '<scoped sub-agent task>'` — `--provider auto` is the default of `dsh_agent.py`, so it alternates runs 50/50 between `deepseek:deepseek-flash` and `openrouter:openrouter/free` and splits `parallel_deepseek_tasks` workers 50/50 across both providers.
  - **Harder tasks → DeepSeek hard, stuck → `openrouter/auto-code`:** add `--hard` / `--code`, or rely on the default `--hard-after-steps 15` / `--code-after-steps 30` automatic escalation (see the bullets above).
  - **Equivalent:** alternate explicitly across sub-agents, e.g. sub-agent 1/3 `--provider deepseek`, sub-agent 2/4 `--provider openrouter`:
    ```sh
    python3 ~/.local/bin/dsh_agent.py --provider deepseek   -w . '<sub-agent 1: explore/branch>'
    python3 ~/.local/bin/dsh_agent.py --provider openrouter -w . '<sub-agent 2: implement + test>'
    ```
  - **Always pass `--task-name "<sub-agent/task>"`** so every provider line in the logs, the step traces, and the final `[provider-summary]` can be attributed back to a specific sub-agent/task. Pick a short, stable, human-readable label (sub-agent id + purpose):
    ```sh
    python3 ~/.local/bin/dsh_agent.py --provider auto --task-name "Sub-agent A: Explore" -w . '<scoped sub-agent task>'
    python3 ~/.local/bin/dsh_agent.py --provider auto --task-name "Sub-agent B: Implement + test" -w . '<scoped sub-agent task>'
    ```
    The label shows up everywhere as `[task=<label>]` — in the stderr progress lines, the log events, and the closing line `[provider-summary] [task=<label>] deepseek: N calls, openrouter: M calls [workers: w1=deepseek(1) ...]`. Without `--task-name` the script silently falls back to the first 40 characters of the prompt, which makes per-task attribution ambiguous in the report.
  - Each provider remains the automatic fallback for the other on HTTP `401`/`402`/`403`/`404`/`408`/`429`/`5xx` or network/timeout errors.
  - The repo-vendored copy `.agents/skills/simpleapp-workflow/scripts/dsh_agent.py` is a synced copy of the canonical script from https://github.com/nghia4mt/skills (`deepseek-leader-workflow/scripts/dsh_agent.py`), supporting `--provider`/`--task-name`/`--hard`/`--code`; refresh it with `cp ~/nghia4mt/skills/deepseek-leader-workflow/scripts/dsh_agent.py .agents/skills/simpleapp-workflow/scripts/dsh_agent.py` after `git pull` in the skills repo.
- Keep each sub-agent prompt narrow (exact files/symbols + one narrow test command) so the sub-agents stay cheap, parallelizable, and reviewable.
- **Always surface provider attribution** — collect each run's `[provider-summary] [task=<label>] ...` line and report it as a per-task table (Section 0.4) in every progress and final report, so the user immediately sees which sub-agent/task/worker ran on `deepseek:deepseek-flash` vs `openrouter:openrouter/free` and whether any fallback kicked in. `agy` reviews the combined diff plus green test/CI output.

### 0.3 Auto-merge to `main` when all checks pass

- Once implementation, tests, and verification are **all green** (targeted module tests + `:patches:test` + `:patches:buildAndroid`, plus any CI checks), **automatically merge the feature branch into `main` and push `main`** — no extra confirmation round-trip:
  ```sh
  git push origin <branch>:main                     # safe even if main is checked out in another worktree
  # or: git checkout main && git merge --ff-only <branch> && git push origin main
  ```
- The merge commit itself stays **non-release**: no `version` bump in `gradle.properties`, no `patches-bundle.json` update, and no `v*` tag inside the merge. The version bump, `patches-bundle.json` update, and `v*` tag follow **automatically once the merged `main` CI run is green** (Section 0.5, Section 5.2).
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
- **Always include the per-task provider attribution table** (from the `[provider-summary] [task=<label>] ...` lines of every `dsh_agent.py` run — see Section 0.2) in **every progress report and the final report**, so the user immediately sees which sub-agent/task/worker ran on `deepseek:deepseek-flash` vs `openrouter:openrouter/free` and whether any automatic fallback occurred. Use this exact shape (one row per `--task-name`):

  | Task (`--task-name`) | Primary provider | Workers / calls | Fallback? |
  | --- | --- | --- | --- |
  | `Sub-agent A: Explore` | `deepseek:deepseek-flash` | `w1=deepseek(1)` | no |
  | `Sub-agent B: Implement + test` | `openrouter:openrouter/free` | `w1=openrouter(1), w2=openrouter(1)` | no |
  | **Total** | 50/50 balanced | `deepseek: 1 call` / `openrouter: 3 calls` | — |

  - Add a row for every `dsh_agent.py` invocation and for every parallel worker inside `parallel_deepseek_tasks`; if a run fell back (e.g. `deepseek` HTTP 429 → `openrouter`), mark it explicitly (`yes — deepseek 429 → openrouter`) rather than hiding it.
  - If a task was run by `agy` directly (no `dsh_agent.py`) or by the nested DeepSeek sub-agent tool instead of `dsh_agent.py`, still list it in the same table with the provider actually used, so attribution is never ambiguous.
  - The table is required even for tiny/single-sub-agent tasks and even when everything ran on one provider.

### 0.5 Auto-release on green CI for Morphe Manager

Auto-release is the **mandatory default** follow-up to every green merge into `main`: the user must be able to update in **Morphe Manager** immediately, with no extra confirmation round-trip.

- **Trigger:** the branch is merged/pushed to `main` (Section 0.3) **and** that `main` CI run is confirmed **green** (Section 0.4). Never bump, tag, or publish while any check is red or unconfirmed.
- **Steps (run in this exact order):**
  1. **Bump `version`** in `gradle.properties` (e.g. `1.0.25` → `1.0.26`).
  2. **Update `patches-bundle.json`** — `version`, `download_url` (`https://github.com/nghia4mt/simpleApp/releases/download/v<version>/patches-<version>.mpp`), `created_at` (UTC ISO-8601), and `description` (summarize the changes shipped in this version). `version` and `download_url` must match the tag exactly or the release job's metadata assertion fails.
  3. **Commit** the bump: `chore(release): bump version to v<version>`.
  4. **Create tag** `v<version>` on that commit.
  5. **Push** `main` **and** the tag:
     ```sh
     git push origin main && git push origin v<version>
     ```
  6. **Monitor the release CI run** until the `Create GitHub Release` step (`softprops/action-gh-release`) **succeeds** and the `patches-<version>.mpp` asset is attached:
     ```sh
     gh run list -L 5
     gh run watch <run-id> --exit-status
     gh run view <run-id> --log-failed
     ```
- **On failure:** diagnose from the failed logs, dispatch a scoped fix sub-agent (Section 0.2), re-verify locally (Section 4), then re-push / re-tag and repeat until `Create GitHub Release` succeeds.
- **Always report** the released version, the tag, and the green release run URL in the final report so the user can update in Morphe Manager right away.

## 1. Scope: Modules & Environments

### Modules
All modules under the repo are in scope: `facebook`, `gboard`, `messenger`, `tiktok`, `youtube`, `shared`, `shared-youtube`, and `all` (aggregate). Every task must name its target module(s) explicitly; never assume a single module.

### Environments
- **Cloud devbox (Linux)** — repo and tooling under `/home/antigravity` (e.g. `/home/antigravity/nghia4mt/simpleApp`); DeepSeek/OpenRouter harness invoked via `python3 /home/antigravity/.local/bin/dsh_agent.py --provider auto -w . '<task>'` (or the repo-vendored `python3 .agents/skills/simpleapp-workflow/scripts/dsh_agent.py -m deepseek-flash`); Gradle via `./gradlew`.
  - **Default mode is 50/50:** `--provider auto` is the default in `dsh_agent.py`, giving 50% `deepseek:deepseek-flash` + 50% `openrouter:openrouter/free`.
  - **Harder tasks:** use DeepSeek hard (`effort=high`) via `--hard` or the automatic `--hard-after-steps 15`; stuck tasks escalate to `openrouter/auto-code` via `--code` or `--code-after-steps 30`.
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
  - Split into small sub-agents (Phase 1/2/3) and balanced **50/50** between `deepseek` (`deepseek-flash`) and `openrouter` (`openrouter/free`) — Section 0.2. This is the **default mode** (`--provider auto` is the default of `dsh_agent.py`).
  - **Harder tasks → DeepSeek hard → `openrouter/auto-code`:** pass `--hard` (`python3 ~/.local/bin/dsh_agent.py --hard --task-name "<label>" -w . '<hard task>'`) or `--code`, or leave the defaults so the run auto-escalates to DeepSeek `effort=high` after step 15 and to `openrouter:openrouter/auto-code` after step 30.
  - Canonical script defaults: `--max-steps 0` (unlimited; pass `--max-steps N` to cap), pruned older tool outputs, and 8000-char command output caps (keeping `Exit code:` + first 1500 + last 6000 chars).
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
- No merge to `main` and no release proceeds without real passing verification output reviewed by `agy`. Once the merged `main` run is green, the auto-release in Section 0.5 runs immediately.

## 5. Merge & Release Rules

### 5.1 Auto-merge to `main` (default, non-release)

- After the verification gate in Section 4 is green, merge the feature branch into `main` and push `main` automatically (Section 0.3), then monitor CI until green (Section 0.4).
- Keep the merge **non-release**: no `gradle.properties` version bump, no `patches-bundle.json` update, no `v*` tag. The release bump/tag follows automatically once that `main` run is green (Section 0.5, Section 5.2).

### 5.2 Morphe Manager release (automatic on green CI — Section 0.5)

Releases are **automatic**, not gated on an explicit user request: after merging to `main` and confirming the `main` CI run is green (Section 4, Section 0.4), `agy` reviews the diff and then executes the release so the user can update in Morphe Manager immediately:

1. **Bump version:** update `version` in `gradle.properties`, and update `patches-bundle.json` (`version`, `download_url`, `created_at`, `description`).
2. **Commit, tag, push:** commit `chore(release): bump version to v<version>`, create tag `v<version>`, and push `main` + the tag to `origin`.
3. **Monitor the release CI run** until the `Create GitHub Release` step succeeds and the `.mpp` asset is published (Section 0.5, Section 6).

If `main` is checked out in another worktree, push directly without switching branches (feature-branch flow):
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
