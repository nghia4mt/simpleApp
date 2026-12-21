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

## 1. Execution Mode — 80% DeepSeek / 20% `agy` (Default)

Run the autonomous explore → implement → test → fix loop inside `dsh_agent.py` (`deepseek-flash` / **DeepSeek-V4.1-Flash**) so `agy` spends **0 quota** during execution.

```bash
python3 .agents/skills/simpleapp-workflow/scripts/dsh_agent.py -w . '<scoped task: files/symbols + narrow test command>'
```

- **20% `agy` (Leader & Final Code Reviewer):**
  1. **Upfront scoping** — pinpoint exact files, symbols, and a narrow test command before invoking `dsh_agent.py` so DeepSeek does not waste steps searching.
  2. **Final code review** — inspect `git diff` plus the passing test/build output; only unblock if DeepSeek hits `--max-steps` or the review is not clean.
  3. Never edit implementation code or run build/git commands directly during the implementation loop.
- **80% DeepSeek (`dsh_agent.py`):**
  - Runs with `--max-steps 14`, pruned older tool outputs, and 8000-char command output caps (keeping `Exit code:` + first 1500 + last 6000 chars).
  - Drives internal `parallel_deepseek_tasks` workers when independent read-only analysis is needed.
  - Reads scoped files, implements changes, runs targeted module tests first, then runs `:patches:buildAndroid --no-daemon` before returning.
  - Secrets are never hardcoded; `dsh_agent.py` reads `DEEPSEEK_API_KEY` from the environment only.

## 2. Fallback (Only when `DEEPSEEK_API_KEY` is unavailable)

1. **Prompt the user for `DEEPSEEK_API_KEY`** (or use `dsh` in local Orca) and re-run Section 1.
2. If unavailable, fall back to parallel swarm sub-agents (`deepseek-worker` for read-only lookups, `patch-implementer` for scoped edits, `gradle-verifier` for tests/builds, `ci-git-releaser` for git/CI) using `dsh.py -m deepseek-flash` / `dsh`.

## 3. Verification Gate (Mandatory Before Any Release)

- **Local (`dsh_agent.py`):** run targeted module tests first (e.g. `./gradlew :extensions:gboard:test --no-daemon` or `./gradlew :patches:test --tests '*Facebook*' --no-daemon`) plus `:patches:buildAndroid --no-daemon` (avoids duplicating the full CI run locally).
- **CI (`.github/workflows/build.yml`):** runs the full suite once per commit/tag:
  ```bash
  ./gradlew :extensions:facebook:test :extensions:gboard:test :patches:test :patches:buildAndroid --no-daemon
  ```
- **Windows (local Orca):** use `.\gradlew.bat` with `GITHUB_ACTOR` and `GITHUB_TOKEN` (or `-Pgpr.user=<actor> -Pgpr.key=<token>`).
- No release proceeds without real passing verification output reviewed by `agy`.

## 4. Morphe Manager Release & Merge Rules

Only after `agy` reviews the diff and confirms passing verification:

1. **Bump version:** update `version` in `gradle.properties`, and update `patches-bundle.json` (`version`, `download_url`, `created_at`, `description`).
2. **Commit, tag, push:** commit the version bump, create tag `v<version>`, and push the branch + tag to `origin`.
3. **Merge into `main`:** fast-forward when clean, or push directly without switching branches if `main` is checked out in another worktree:
   ```sh
   git push origin <branch>:main
   ```

**Never** bump the version, tag, push a release, or merge to `main` while verification is failing or unconfirmed.

## 5. GitHub Actions CI Watch & Auto-Fix Loop

After any push/tag/merge, monitor GitHub Actions until green (`build.yml` automatically skips duplicate `main` runs when `HEAD` already has a `v*` tag):

```sh
gh run list -L 5
gh run watch <run-id>
gh run view <run-id> --log-failed
```

- If a run fails, fetch failed logs, `agy` diagnoses root cause and sends a scoped fix back to `dsh_agent.py`, re-verify, push, and repeat until green.
