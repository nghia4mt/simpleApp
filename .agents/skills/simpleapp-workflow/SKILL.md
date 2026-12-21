---
name: simpleapp-workflow
description: simpleApp project workflow. Use when working in any simpleApp worktree (Youtube, Facebook, Gboard, dieu-phoi): Antigravity (agy) acts strictly as leader and code reviewer—issuing commands and delegating all exploration, coding, testing, git operations, and CI monitoring to worker agents.
---

# simpleApp Workflow

Applies to all simpleApp worktrees of `nghia4mt/simpleApp`:

- Repo root (main worktree): `D:/workSpace/simpleApp` — branch `main`
- `C:/Users/nghiamt/orca/workspaces/simpleApp/Youtube` — branch `nghia4mt/Youtube`
- `C:/Users/nghiamt/orca/workspaces/simpleApp/Facebook` — branch `nghia4mt/Facebook`
- `C:/Users/nghiamt/orca/workspaces/simpleApp/Gboard` — branch `nghia4mt/Gboard`
- `C:/Users/nghiamt/orca/workspaces/simpleApp/dieu-phoi` — branch `nghia4mt/dieu-phoi`

## 1. AGY Leader & Multi-Agent Delegation Workflow

Use **Antigravity (`agy`) strictly as the leader and code reviewer** — `agy` only plans, issues commands, and reviews code/outputs; it does **not** edit implementation files or run build/git commands directly. Delegate all execution to Orca worker agents (**prioritize `dsh` (DeepSeek Harness) to offload `opencode`**, alongside `opencode` / `opencode2`, via `orca orchestration worker-start`, never wait to be asked):

1. **Plan & Split Tasks (`agy` leader)**
   - Break the request into self-contained tasks (target, constraints, deliverable, verification command, output limit) and dispatch them to workers.
2. **Delegate Exploration, Implementation, Verification & Monitoring (`dsh` / `opencode` workers)**
   - **Codebase search / exploration** — finding files, symbols, call sites, mapping a module or feature area (prefer `dsh` to reduce `opencode` load).
   - **Scoped implementation & review fixes** — writing/editing code according to `agy`'s spec or review feedback (split across `dsh` and `opencode` as needed).
   - **Test & build execution** — running verification commands on workers:
     ```powershell
     $env:GITHUB_ACTOR = "nghia4mt"; $env:GITHUB_TOKEN = (gh auth token); .\gradlew.bat :patches:test :patches:buildAndroid
     ```
   - **Repetitive lookups & CI monitoring** — scanning files or watching GitHub Actions runs (`gh run list` / `gh run watch` / `gh run view --log-failed`) (prefer `dsh`).
3. **Code Review & Approval (`agy` leader)**
   - Review all worker diffs (correctness, edge cases, memory/lifecycle safety, code quality) and verify the actual test/build output returned by the worker.
   - Never apply fixes directly as `agy`: if issues are found, issue a fix command back to a worker and re-review until clean.
   - A child simply reporting "done" is never proof — `agy` must inspect the worker's actual passing `:patches:test` and `:patches:buildAndroid` output before approving release.
4. **Delegate Commit, Push & Release (`dsh` / `opencode` workers)**
   - Only after `agy` reviews the diff and approves the passing test + `:patches:buildAndroid` output, command a worker agent (prefer `dsh` to offload `opencode`) to bump version, commit, tag, push, and merge to `main`.
5. **Monitor GitHub Actions Until Green & Auto-Fix Loop**
   - After pushing/tagging/merging to `main`, delegate a worker (prefer `dsh`) to check GitHub Actions (`gh run list` / `gh run watch`) until all triggered workflows complete **green** (`success`).
   - Once all runs are green, `agy` notifies the user with the run status/links.
   - If any GitHub Actions run fails, delegate fetching the failed logs (`gh run view <id> --log-failed`) to a worker, `agy` diagnoses the root cause and commands a worker to apply the fix & re-verify, then pushes again and monitors until green.

## 2. Release & merge to `main` for Morphe Manager

Whenever a feature branch (e.g. `nghia4mt/Facebook`, `nghia4mt/Gboard`, `nghia4mt/dieu-phoi`) has passed its Gradle tests **and** `:patches:buildAndroid` verification:

1. **Bump the version**
   - Update `version` in `gradle.properties` (e.g. `version = 1.0.5`).
   - Update `patches-bundle.json`: `version`, `download_url` (`https://github.com/nghia4mt/simpleApp/releases/download/v<version>/patches-<version>.mpp`), `created_at` (current local timestamp), and `description`.
2. **Commit, tag, push**
   - Commit the version bump (delegate the git mechanics per §1).
   - Create tag `v<version>`.
   - Push the feature branch **and** the tag to `origin`.
3. **Merge into `main`**
   - Merge fast-forward if clean. When `main` is checked out in another worktree (it is, at `D:/workSpace/simpleApp`), merge without switching branches:
     ```sh
     git push origin <branch>:main
     ```
   - This puts the release on `main` immediately so the user can update right away in Morphe Manager (which reads the `main` branch / latest release), without waiting for a manual merge.

Do not release/merge until tests and `:patches:buildAndroid` have actually passed. If verification fails, fix first — never bump the version, tag, or merge a failing build.

## 3. Leader workflow (user-mandated, always follow)

1. Antigravity (`agy`) is strictly the **leader and code reviewer**: plan the work, issue commands, and delegate all exploration, implementation, testing, and git/CI tasks to worker agents (`dsh`, `opencode`, `opencode2`).
2. `agy` does **not** directly edit implementation code or run build/git commands itself. When workers report back, `agy` performs the **code review**; if fixes are needed, `agy` issues fix instructions back to workers and re-reviews.
3. Once `agy` reviews the final diff and verifies the passing test/build output from workers, `agy` commands a worker to handle the **commit, push, and release/merge** in section 2, and monitors CI until green.
