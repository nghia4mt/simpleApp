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

## 1. Auto-delegation to reduce Gemini load

Automatically delegate the following to `opencode` (or other Orca worker agents) without waiting to be asked:

- **Codebase search / exploration** — finding files, symbols, call sites, "where is X implemented", mapping a module or feature area.
- **Git operations** — commit, tag, push, merge/fast-forward, branch/worktree inspection, `git status`/`git log` checks.
- **Repetitive or parallel file lookups** — scanning many files for the same pattern, collecting the same fact from several modules/worktrees, summarising many small results.

Keep the primary (Gemini) session focused on:

- Architecture and cross-cutting decisions
- Writing/editing code
- Code review
- Test verification and interpreting failures

Delegation briefs must state: goal, exact paths/files, what "done" means, the verification command, and an output limit (≤ 15 lines + `file:line`). A child reporting "done" is not proof — the primary session runs the final verification itself.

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
