# simpleApp

Minimal personal [Morphe](https://morphe.software/) patch bundle for TikTok, focused on privacy/anti-tracker hardening and watermark-free downloads.

## Target App

- **Package**: `com.zhiliaoapp.musically` (Global TikTok only)
- **Version**: `48.2.1` (`2024802010`, `nodpi`, `arm64-v8a + armeabi-v7a` plain `.apk`)

## Included Features

- **Privacy & Anti-Tracker** (core toggles enabled by default):
  - `Disable telemetry`
  - `Device privacy guard` (blocks clipboard reads, advertising ID, VPN/root signals)
  - `Block contact list access` & `Block installed app scanning`
  - `Block P2P video relay` (strips P2P relay native libs/assets at patch time)
  - `In-app browser privacy guard`, `Location access governor`, `Resource and battery governor`
  - `Stop on-device AI profiling`, `Stop recording watch history`, `Stop saving search history`
  - `Ghost mode`, `Hide read receipts`, `Sanitize sharing links`, `Open external links directly`
  - `Use non-personalized search`, `Limit background traffic`, `Skip the splash ad`, `Feed filter` (ad removal)
  - `Disable screen capture detection`
- **Downloads**:
  - `Downloads` (watermark-free video/photo saves, enabled by default)
  - `Advanced downloads` (quality/codec selection, audio-only, full-resolution photos, story/cover saves)
- **Settings UI**:
  - Minimal `simpleApp` settings menu injected into TikTok Settings & privacy

## Building the `.mpp` Bundle

Requires JDK 21+ and a GitHub token with `read:packages` scope (to resolve `MorpheApp/registry` artifacts):

```bash
./gradlew build --no-daemon -Pgpr.user="<github-username>" -Pgpr.key="<github-token>"
```

The built bundle is written to `patches/build/libs/*.mpp`. GitHub Actions (`.github/workflows/build.yml`) also builds the bundle automatically on push/tags using `GITHUB_TOKEN`.

## Patching TikTok with Morphe CLI

Using [`morphe-desktop`](https://github.com/MorpheApp/morphe-desktop) (`v2.7.0+`, Java 21+):

```bash
java -Xmx2g -jar morphe-desktop-2.7.0-all.jar patch \
  -p patches/build/libs/patches-*.mpp \
  -e "Block P2P video relay" \
  -o TikTok-48.2.1-simpleApp.apk \
  <tiktok-48.2.1.apk>
```

## License

GPL-3.0 (see [LICENSE](LICENSE) and [NOTICE](NOTICE)).
