# simpleApp

Minimal personal [Morphe](https://morphe.software/) patch bundle for TikTok, focused on privacy/anti-tracker hardening and watermark-free downloads.

## Target App

- **Package**: `com.zhiliaoapp.musically` (Global TikTok only)
- **Version**: `48.2.1` (`2024802010`, `nodpi`, `arm64-v8a + armeabi-v7a` plain `.apk`)

## Included Features

- **Privacy**:
  - `Ghost mode` (hides online status, story views, profile visits, typing indicator, LIVE views, and private link tracking; enabled by default)
  - `Disable telemetry` (stops TikTok sending usage statistics and crash reports; enabled by default)
- **Playback**:
  - `Play original audio` (plays videos and mini dramas with their original audio instead of TikTok's AI dub)
  - `Stop video looping` (stops a video at its end instead of playing it again; enabled by default)
- **Downloads**:
  - `Downloads` (watermark-free video/photo saves; enabled by default)
- **Settings UI**:
  - Minimal `simpleApp` settings menu injected into TikTok Settings & privacy (`Privacy`, `Playback`, `Downloads`, `Pause and diagnostics`, `Backup and restore`, and `About simpleApp`)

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
  -o TikTok-48.2.1-simpleApp.apk \
  <tiktok-48.2.1.apk>
```

## License

GPL-3.0 (see [LICENSE](LICENSE) and [NOTICE](NOTICE)).
