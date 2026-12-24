# simpleApp

Minimal personal [Morphe](https://morphe.software/) patch bundle for **TikTok** and **Gboard**, focused on privacy/anti-tracker hardening, watermark-free downloads, and customizable text shortcuts.

## Target Apps

- **TikTok**
  - **Package**: `com.zhiliaoapp.musically` (Global TikTok only)
  - **Version**: `48.2.1` (version code `2024802010`, `nodpi`, `arm64-v8a + armeabi-v7a` plain `.apk`)
- **Gboard**
  - **Package**: `com.google.android.inputmethod.latin`
  - **Version**: `18.8.3.1022711984-release-arm64-v8a` (version code `176125038`)
- **Facebook**
  - **Package**: `com.facebook.katana`
  - **Version**: `590.1.0.55.111` (and `589.0.0.103.55`, `.apkm`, Android 11+)
- **Messenger (Minimal)**
  - **Package**: `com.facebook.orca` (keeps default manufacturer package name)
  - **Version**: `590.0.0.61.199` (builds `348023504`, `348023523`, `348023594`, `348023597`, `arm64-v8a` `.apk`, Android 9+)
- **YouTube (Minimal)**
  - **Package**: `com.google.android.youtube` (keeps original Google package name; no GmsCore/MicroG rename)
  - **Versions**: `20.26.46`, `21.23.492`, `21.28.208`, `21.35.448`, `21.46.524`, `21.47.485`, `21.49.128`

## Included Features

### TikTok

- **Privacy**:
  - `Ghost mode` (hides online status, story views, profile visits, typing indicator, LIVE views, and private link tracking; enabled by default)
  - `Disable telemetry` (stops TikTok sending usage statistics and crash reports; enabled by default)
- **Playback**:
  - `Play original audio` (plays videos and mini dramas with their original audio instead of TikTok's AI dub)
  - `Stop video looping` (stops a video at its end instead of playing it again; enabled by default)
- **Interaction**:
  - `Disable the long press repost` (stops a long press on Like from triggering TikTok's repost option; enabled by default)
  - `Double-tap controls` (lets a double tap on a video do nothing or perform a custom action instead of liking; defaults to `Do nothing`)
- **Feed**:
  - `Remove feed ads` (takes sponsored videos — "Được tài trợ" — out of the home feed, plus creator commission posts, paid partnerships, and branded content; enabled by default, toggle in simpleApp settings > Feed filter)
- **Downloads**:
  - `Downloads` (watermark-free video/photo saves; enabled by default)
- **Settings UI**:
  - Minimal `simpleApp` settings menu injected into TikTok Settings & privacy (`Privacy`, `Playback`, `Downloads`, `Feed screen`, `Pause and diagnostics`, `Backup and restore`, and `About simpleApp`)

### Gboard

- **Privacy**:
  - `Disable Google & Gboard trackers` (disables Google/Gboard background telemetry, federated training `:train`, Primes `:primes_lifeboat`, Phenotype background receivers, and periodic WorkManager trackers)
- **Shortcuts**:
  - `Text shortcuts (Gõ tắt)` (customizable text shortcuts such as `ko` → `không` with Space/punctuation auto-expansion, Backspace undo, habit learning, and an in-app `simpleApp Setting` overlay in Gboard Settings)
- **Gestures**:
  - `Swipe down to hide keyboard (Vuốt xuống ẩn bàn phím)` (GBrams-style fast downward swipe anywhere on the keyboard to dismiss Gboard without triggering key presses)
- **Compatibility**:
  - Internal `signatureBypassPatch` (automatically applied dependency that bypasses Gboard's internal APK signing certificate check for repackaged/non-root builds)

### Facebook (Minimal)

- **Ads**:
  - `Remove ads` (removes sponsored & promoted feed posts, story ads, Reels & Watch ads, search ads, profile/Page ads, and Marketplace sponsored listings; enabled by default)
- **Downloads**:
  - `Download any video` (adds `Download to phone` / Download button to Feed, Watch, Reels, comments, and viewer menus; enabled by default)
  - `Download any story` (enables Save on any story, including stories with music; enabled by default)
  - `Download any photo` (enables Save photo in viewer, post menus, and GIF comments; enabled by default)
- **Privacy**:
  - `Block trackers` (blocks ad telemetry, advertising ID reporting, analytics uploads, Papaya on-device learning, camera roll cloud processing, and always-on motion sensors; enabled by default)
  - `View stories anonymously` (un-seen story viewing: stops Facebook telling the server which stories you saw, so you stay off viewer lists, while stories you watched still show as seen on this device; includes an optional `Mark as seen button` eye toggle in `simpleApp Facebook` settings; enabled by default)
- **Settings UI**:
  - Minimal `simpleApp Facebook` dialog (long-press the Facebook logo or title bar to toggle features)

### Messenger (Minimal)

- **Ads**:
  - `Hide ads in chats` (hides ad context banners in business chats, in-chat Quickpromotions, inbox Quickpromotions, and skips ad impression/entry tracking events; enabled by default)
- **Privacy**:
  - `Hide read receipts` (suppresses outgoing “Seen” status when opening a chat and adds a native **Mark as read** button in the chat top bar so you can send “Seen” on demand; enabled by default)
  - `Hide typing indicator` (hides outgoing typing status in both standard and end-to-end encrypted chats; enabled by default)
  - `Hide Meta AI button` (removes the Meta AI button beside the search box at the top of Chats; the search box and your chats with Meta AI still work; enabled by default)
  - `View stories anonymously` (skips Messenger's outgoing story “Seen” report so the people whose stories you open never see you in their viewer list; enabled by default)
- **Original Package Name**: Retains `com.facebook.orca` (no clone/package rename patch).
- **Settings UI**:
  - Minimal `simpleApp Messenger` dialog (long-press the Messenger logo at the top of Chats to toggle features)

### YouTube (Minimal)

- **SponsorBlock**: Skip sponsor, intro, outro, interaction, self-promo, and other segments via SponsorBlock.
- **Hide Shorts components**: Hide Shorts shelves, Shorts navigation tab/button, and Shorts player components.
- **Downloads**: External downloader integration (e.g., YTDLnis, Seal, NewPipe) and download hooks.
- **Hide end screen cards**: Hide suggested video cards at the end of videos.
- **Original Package Name**: Retains `com.google.android.youtube` (does not include `GmsCore support` package renaming).

## Using in Morphe Manager (Android)

1. Add the patch source in Morphe Manager using the repository URL `https://github.com/nghia4mt/simpleApp` (or `patches-bundle.json` directly).
2. Enable **Use embedded VM** in Morphe Manager settings when patching.
3. Release `.mpp` bundles are signed with **MorpheSig1** (Ed25519). The signing public key (`jaYdG5ooQJe2tDVqN8BzqrhGA/jp0izOB2du1vOSGME=`) is published in [morphe-signing.pub](morphe-signing.pub) and [patches-bundle.json](patches-bundle.json).

## Building, Testing & Patching with Morphe CLI

### Build & Test

Requires JDK 21+ and a GitHub token with `read:packages` scope (to resolve `MorpheApp/registry` artifacts):

```bash
./gradlew :extensions:gboard:test :patches:test build :patches:buildAndroid \
  --no-daemon \
  -Pgpr.user="<github-username>" \
  -Pgpr.key="<github-token>"
```

The built bundle is written to `patches/build/libs/patches-*.mpp`. Setting `SIMPLEAPP_BUNDLE_SIGNING_KEY` signs the `.mpp` archive with `MorpheSig1` during `:patches:buildAndroid`. GitHub Actions ([.github/workflows/build.yml](.github/workflows/build.yml)) runs the same tests, verifies DEX payloads, Java 17 bytecode floor, metadata, and signature, and publishes releases on `v*` tags.

### Patching with Morphe CLI

Using [`morphe-desktop`](https://github.com/MorpheApp/morphe-desktop) (`v2.7.0+`, Java 21+):

```bash
# TikTok
java -Xmx2g -jar morphe-desktop-2.7.0-all.jar patch \
  -p patches/build/libs/patches-*.mpp \
  -o TikTok-48.2.1-simpleApp.apk \
  <tiktok-48.2.1.apk>

# Gboard
java -Xmx2g -jar morphe-desktop-2.7.0-all.jar patch \
  -p patches/build/libs/patches-*.mpp \
  -o Gboard-18.8.3-simpleApp.apk \
  <gboard-18.8.3.apk>
```

## License

GPL-3.0 (see [LICENSE](LICENSE) and [NOTICE](NOTICE)).
