---
name: simpleapp-workflow
description: Use when working in the nghia4mt/simpleApp Morphe patch bundle repository on patches, extensions, build or CI changes, local verification, pull requests, or an owner-ordered release. Covers the facebook, gboard, messenger, tiktok, youtube, shared and shared-youtube modules, English-only resources, dsh_agent.py sub-agent usage, CI gates and the owner-only release policy.
---

# simpleApp Workflow

Repository: `D:/workSpace/simpleApp` (`nghia4mt/simpleApp`), a minimal Morphe patch bundle for TikTok, Gboard, Facebook, Messenger and YouTube. Current bundle version lives in `gradle.properties` (`version`); current release metadata lives in `patches-bundle.json`.

## When to use

- Any task in this repo: adding, changing or fixing patches/extensions/resources, updating build or workflow files, running local verification, reviewing changes, or monitoring CI.
- Preparing a PR for owner/LEADER review.
- Performing a release **only** when the owner explicitly orders it (see Release policy).
- Not for other repositories. Workers do not merge to `main`, tag, or release unless the task explicitly authorizes it.

## Repo map (verified)

- `patches/src/main/kotlin/app/morphe/patches/{facebook,gboard,messenger,tiktok,youtube,shared,all,util}/` — patch definitions, one patch per file; class name matches the file name and ends in `Patch` (e.g. `.../all/misc/resources/AddResourcesPatch.kt`). `all` is a patch package, not a Gradle module.
- `patches/src/test/kotlin/app/morphe/patches/{facebook,gboard,messenger,youtube}/` — contract tests (`*PatchesContractTest.kt`).
- Gradle projects (verified with `./gradlew projects`): `:patches`, `:patches:stub`, `:extensions:facebook`, `:extensions:gboard`, `:extensions:messenger`, `:extensions:shared` (+ `:extensions:shared:library`), `:extensions:shared-youtube` (+ `:library`, `:stub`), `:extensions:tiktok` (+ `:stub`), `:extensions:youtube` (+ `:stub`).
- Extension sources: `extensions/<app>/src/main/java/app/morphe/extension/<app>/...` for `facebook`, `gboard`, `messenger`, `tiktok`, `youtube`; shared code under `extensions/shared/library/src/main/java/app/morphe/extension/...` and `extensions/shared-youtube/library/src/main/java/app/morphe/extension/...`. Unit tests exist in `extensions/gboard/src/test` and `extensions/messenger/src/test`; `extensions/facebook` has no `src/test` currently even though CI runs `:extensions:facebook:test`.
- Each extension declares its bundle payload in `extensions/<app>/build.gradle.kts` as `name = "extensions/<app>.mpe"` for `facebook`, `gboard`, `messenger`, `shared`, `shared-youtube`, `tiktok`, `youtube`.
- `patches/build.gradle.kts` — bundle metadata (`patches.about`), `:patches:buildAndroid` output, Deflate-9 recompression and MorpheSig1 signing when `SIMPLEAPP_BUNDLE_SIGNING_KEY` is set.
- `patches-bundle.json` — `version`, `download_url`, `public_key`, `description`, `created_at`, `signature_download_url`. Version and `download_url` must match a release tag.
- `morphe-signing.pub` — Ed25519 public key for the bundle signature (must match `patches-bundle.json` `public_key`).
- `.github/workflows/build.yml` — the only CI workflow (PR, push to `main`, `v*` tags, manual dispatch).
- `gradle.properties` — `version`, Gradle settings, `mavenCentralMirrorUrl`; `gradle/libs.versions.toml` — dependency versions; `gradle/verification-metadata.xml` — checksums (do not hand-edit).
- `.agents/skills/simpleapp-workflow/scripts/dsh_agent.py` — repo-vendored sub-agent runner (see below).

## Core workflow

1. **Task:** read the relevant files and name the target module(s) and exact paths/symbols before editing.
2. **Change:** make the smallest scoped change; one patch per change; match existing package/layout/style; keep unrelated comments and files untouched.
3. **Local verify:** run targeted tests first, then `:patches:test :patches:buildAndroid`; run the full CI-equivalent suite for wider changes (see Local verification).
4. **PR:** commit on the task branch and open a pull request against `main`. Do not push to `main` directly or merge.
5. **CI:** monitor GitHub Actions until the PR run is green; fix failures with scoped follow-up changes and re-push.
6. **Owner review/merge:** report the result and wait for owner/LEADER approval and merge. The owner/LEADER merges; workers do not merge, tag, or release unless the task explicitly authorizes it.
7. **Release:** only when the owner explicitly orders a release, follow Release policy.

### Sub-agent execution (`dsh_agent.py`)

- Optional runner from repo root (use `python3` on Linux):
  ```bash
  python .agents/skills/simpleapp-workflow/scripts/dsh_agent.py --provider auto --task-name "<label>" -w . '<scoped task>'
  ```
- `--provider auto` is the default (env `DSH_PROVIDER`): it alternates 50/50 between `deepseek:deepseek-flash` and `openrouter:openrouter/free`; parallel workers split 50/50. Pass `--task-name` for attribution (otherwise the label is the first 40 prompt chars).
- Escalation: `--hard` starts DeepSeek hard (`effort=high`); automatic after `--hard-after-steps` (default 15). `--code` starts `openrouter/auto-code`; automatic after `--code-after-steps` (default 30), with DeepSeek fallback. `--max-steps` defaults to 0 (unlimited). Keys come only from `DEEPSEEK_API_KEY` / `OPENROUTER_API_KEY` in the environment; never hardcode or echo them.
- When `dsh_agent.py` is used, collect each run's closing `[provider-summary] [task=<label>] ...` line and include per-task provider attribution (and any fallback) in the report.

## Coding conventions

- Commit messages: `feat(<app>): ...`, `fix(<app>): ...`, `refactor(<app>): ...`, `chore(<app>): ...`, `build(deps): ...`, `docs(workflow): ...`; release bumps: `chore(release): bump version to v<version>`. Use the affected module/app as `<app>`.
- One patch per feature/fix: one patch file and class, named `*Patch`, in the matching `app.morphe.patches.<app>.<category>` package; reuse existing category names.
- Minimal scope: do not refactor unrelated code, rename modules, or change other apps' behavior.
- English UI strings and default English resources only. `processResources` in `patches/build.gradle.kts` excludes every `values-*` locale under `addresources/`; keep English under `values/`.
- Never bump `version`, edit `patches-bundle.json`, tag, or publish in a feature change unless the task is an owner-ordered release.
- Never print, commit, or log tokens, API keys, or signing private keys.

## Local verification

- **Environment:** JDK 21+ (CI uses Temurin 21), Android SDK with platform `android-37.0` exposed via `ANDROID_HOME` (`compileSdk = 37`), and the checked-in Gradle wrapper.
- **Fast check (patch-focused):**
  ```bash
  ./gradlew :patches:test :patches:buildAndroid --no-daemon
  ```
  On Windows use `.\gradlew.bat` with the same tasks and flags.
- **Full CI-equivalent check:**
  ```bash
  ./gradlew :extensions:facebook:test :extensions:gboard:test :extensions:messenger:test :patches:test :patches:buildAndroid --no-daemon
  ```
- **Token note:** GitHub Packages resolution may require credentials via `-Pgpr.user=<user> -Pgpr.key=<token>` or `GITHUB_ACTOR`/`GITHUB_TOKEN` (token with `read:packages`). Reuse existing `gh` auth where available and never echo the token. `mavenCentralMirrorUrl` in `gradle.properties` puts the Aliyun Central mirror first to avoid Maven Central HTTP 429; override with `-PmavenCentralMirrorUrl=` if needed.
- **Bundle output:** `patches/build/libs/patches-<version>.mpp`. Setting `SIMPLEAPP_BUNDLE_SIGNING_KEY` makes `:patches:buildAndroid` recompress and sign it with `MorpheSig1`; without the key the bundle is unsigned.
- **Manual Morphe patch check** (morphe-desktop 2.7.0+, Java 21+):
  ```bash
  java -Xmx2g -jar morphe-desktop-2.7.0-all.jar patch \
    -p patches/build/libs/patches-*.mpp \
    -o <out>.apk <input>.apk
  ```

## CI gates (`.github/workflows/build.yml`)

- Triggers: `push` to `main` or `v*` tags, `pull_request`, and `workflow_dispatch`. `paths-ignore` skips `README.md`, `NOTICE`, `.gitignore`, and `.agents/**`. Concurrency cancels superseded PR/branch runs but not tag runs.
- **`gate` job** ("Deduplicate Tag & Main Runs"): on `main`, checks whether `HEAD` already has a `v*` tag; if so, skips the duplicate run (`should_run=false`).
- **`test-worker` job** ("Pre-publish Test & Verification Worker", needs `gate`): checkout, set up JDK 21 (Temurin), set up Gradle, `chmod +x gradlew`, run the full Gradle suite above with up to 3 attempts (20s backoff; passes `GITHUB_ACTOR`, `GITHUB_TOKEN`, `SIMPLEAPP_BUNDLE_SIGNING_KEY`, `-Pgpr.user`, `-Pgpr.key`).
- **Bundle verification script:** exactly one `patches/build/libs/patches-*.mpp` (excluding `-javadoc.mpp`/`-sources.mpp`); required DEX payloads present, with valid `dex\n` header and >0 class defs: `classes.dex` and `extensions/{tiktok,gboard,facebook,messenger,shared,shared-youtube,youtube}.mpe`; every `.class` entry has bytecode major <= 61 (Java 17); if `SIMPLEAPP_BUNDLE_SIGNING_KEY` is set, the zip comment starts with `MorpheSig1 `; `patches-bundle.json` has non-empty `version`, `download_url`, `public_key`, `description`; on `refs/tags/v*`, `version` equals the tag version and `download_url` contains `/v<version>/`.
- **Artifact:** uploads `patches/build/libs/*.mpp` as `simpleApp-patches` (`actions/upload-artifact@v7`, `if-no-files-found: error`).
- **Release job step:** on `refs/tags/v*` only, `softprops/action-gh-release@v3` publishes the `.mpp` with generated release notes. Job permissions: `contents: write`, `packages: read`.

## Release policy: ONLY when the owner explicitly orders it

- **Hard rule:** releases happen **only** when the owner explicitly orders a release. Never auto-release after a green merge or CI run, never treat a release bump/tag as a mandatory follow-up, and never release without an explicit order.
- When ordered, execute in order from a green `main` (or the ref the owner names):
  1. Bump `version` in `gradle.properties` (e.g. `1.0.34` -> `1.0.35`).
  2. Update `patches-bundle.json`: `version`, `download_url` (`https://github.com/nghia4mt/simpleApp/releases/download/v<version>/patches-<version>.mpp`), `created_at` (UTC ISO-8601), and `description` (summary of the release). Keep `public_key` matching `morphe-signing.pub`; `signature_download_url` is currently empty.
  3. Commit `chore(release): bump version to v<version>`.
  4. Tag `v<version>` on that commit.
  5. Push `main` and the tag:
     ```bash
     git push origin main && git push origin v<version>
     ```
  6. Monitor the tag CI run until green and `Create GitHub Release` succeeds:
     ```bash
     gh run list -L 5
     gh run watch <run-id> --exit-status
     gh run view <run-id> --log-failed
     ```
  7. Verify the GitHub Release has the `patches-<version>.mpp` asset and report the tag, run URL, and asset name/size.
- Signing uses the repository secret `SIMPLEAPP_BUNDLE_SIGNING_KEY` (Ed25519 base64 private key whose public counterpart is `morphe-signing.pub`). Never print or commit its value. If the secret is unset, the bundle is unsigned and CI skips the `MorpheSig1 ` check.
- Never bump, tag, or publish while any check is red or unconfirmed.

## PR/merge policy

- Workers open a PR and wait for **CI green + owner/LEADER approval**.
- Do **not** merge to `main`, tag, or release unless the task explicitly authorizes it. No auto-merge and no auto-release.
- A merge commit is non-release: no `gradle.properties` bump, no `patches-bundle.json` edit, and no `v*` tag.
- If a push does not trigger CI (for example only `paths-ignore` files changed), trigger it explicitly with `gh workflow run build.yml --ref <branch>` and then monitor it.

## Reporting format (definition of done)

Report: branch/worktree, files changed, exact commands run with pass/fail, test counts if shown, bundle path and size, commit hash/PR link if pushed, CI run URL/status, and any blocker or unverified point. Do not paste full logs (at most ~10 key error lines). If `dsh_agent.py` ran, include the per-task provider attribution from `[provider-summary]` lines (provider/model, workers/calls, fallbacks). For an owner-ordered release, also report version, tag, release run URL, asset name/size, and signing status.

## Do / Don't checklist

**Do**
- Read the actual files and name target module(s)/paths before editing.
- Keep one patch per change, minimal scope, English UI strings and English-only resources.
- Run targeted tests first, then `:patches:test :patches:buildAndroid` (full CI suite for wider changes).
- Follow commit conventions, open a PR, and wait for green CI plus owner/LEADER approval.
- Pass `--task-name` and report provider attribution when using `dsh_agent.py`.
- Release only on an explicit owner order, using the exact version/bundle/tag steps.

**Don't**
- Don't auto-merge, auto-tag, auto-release, or bump versions in a feature PR.
- Don't hand-edit `gradle/verification-metadata.xml` or change unrelated modules/files.
- Don't print, commit, or log tokens, API keys, or signing secrets.
- Don't add non-English locale resources or invent tasks/scripts.
- Don't commit, push, merge, tag, or release beyond what the task authorizes.
