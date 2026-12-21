---
name: simpleapp-workflow
description: simpleApp project workflow. Use when working in any simpleApp worktree (Youtube, Facebook, Gboard, dieu-phoi): Antigravity acts as leader and delegates tasks to other agents, reviews the final code, and delegates commit/push + release/merge to main after tests pass so Morphe Manager can update immediately.
---

# simpleApp Workflow

Applies to all simpleApp worktrees of `nghia4mt/simpleApp`:

- Repo root (main worktree): `D:/workSpace/simpleApp` — branch `main`
- `C:/Users/nghiamt/orca/workspaces/simpleApp/Youtube` — branch `nghia4mt/Youtube`
- `C:/Users/nghiamt/orca/workspaces/simpleApp/Facebook` — branch `nghia4mt/Facebook`
- `C:/Users/nghiamt/orca/workspaces/simpleApp/Gboard` — branch `nghia4mt/Gboard`
- `C:/Users/nghiamt/orca/workspaces/simpleApp/dieu-phoi` — branch `nghia4mt/dieu-phoi`

## 1. AGY Leader & Multi-Agent Delegation Workflow

Use **Antigravity (`agy`) as the leader** and delegate execution to Orca worker agents (`opencode`, `opencode2`, `dsh`) via `orca orchestration worker-start` (never wait to be asked):

1. **Plan & Split Tasks (`agy` leader)**
   - Break the request into self-contained tasks (target, constraints, deliverable, verification command, output limit).
2. **Delegate Exploration & Implementation (`opencode` / `dsh` workers)**
   - **Codebase search / exploration** — finding files, symbols, call sites, mapping a module or feature area.
   - **Scoped implementation** — writing/editing code according to the leader's spec.
   - **Repetitive or parallel file lookups** — scanning many files for the same pattern or collecting facts across modules/worktrees.
3. **Code Review & Test Verification (`agy` leader)**
   - Review all worker diffs (correctness, edge cases, memory/lifecycle safety, code quality) and apply any review fixes.
   - Run final verification itself:
     ```powershell
     $env:GITHUB_ACTOR = "nghia4mt"; $env:GITHUB_TOKEN = (gh auth token); .\gradlew.bat :patches:test :patches:buildAndroid
     ```
   - A child reporting "done" is never proof — `agy` must observe the passing test and `:patches:buildAndroid` result.
4. **Delegate Commit, Push & Release (other agents)**
   - Only after `agy` confirms tests and `:patches:buildAndroid` pass, delegate **git operations** (version bump if releasing, commit, tag, push, and merge to `main`) to an Orca worker agent.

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

1. Antigravity is the **leader**: plan the work and delegate implementation/research tasks to other agents (subagents or Orca workers).
2. When agents report back, Antigravity does the **final code review**. If it finds bugs, it delegates the fixes to agents again and re-reviews.
3. Once all tests pass, Antigravity delegates the **commit and push** (and the release/merge in section 2) to other agents. Antigravity then verifies the result on the remote.
