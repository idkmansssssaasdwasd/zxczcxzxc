# Overlay Deck

Floating image, GIF and **video** overlays for your Minecraft screen, managed from an in-game deck (default key: `` ` ``).
Client-side Fabric mod. Requires Fabric API.

| Folder     | Minecraft | Java |
|------------|-----------|------|
| `1.21.11/` | 1.21.11   | 21+  |
| `26.2/`    | 26.2      | 25+  |

## Videos

Video is decoded with FFmpeg (bundled through JavaCV), so **any MP4 works** - H.264, H.265/HEVC, VP8/VP9, MPEG-4,
10-bit, 4K ... - and so do MOV, MKV, WebM, AVI, WMV, FLV, TS, 3GP. Videos over 1280 px are downscaled while decoding.
Audio is not played.

## Building with GitHub (no local setup)

1. Create a new GitHub repository and upload everything in this folder (or `git push` it).
2. Open the **Actions** tab. The `build` workflow runs automatically (or press *Run workflow*).
3. When it is green, open the run and download `overlay-deck-mc1.21.11` / `overlay-deck-mc26.2` under **Artifacts**.
   Unzip it and drop the `.jar` in your `mods` folder.
4. To publish a Release with both jars: `git tag v1.1.0 && git push --tags`.

If one version fails, the other still builds - open the failed job for the compiler message.

## Smaller jar

The jar bundles FFmpeg for Windows, Linux and both Mac CPU types (~100+ MB). To only bundle what you use, change
add a line such as `nativePlatforms=windows-x86_64` to `gradle.properties` in each version folder.
Valid values: `windows-x86_64`, `linux-x86_64`, `macosx-arm64`, `macosx-x86_64`.

## Making the next version (e.g. 26.3)

Copy the `26.2/` folder to `26.3/`, then in `gradle.properties` change `minecraft_version` and `fabric_api_version`
(look them up at https://fabricmc.net/develop), in `src/main/resources/fabric.mod.json` change the `minecraft` range, and add
`'26.3'` to the matrix in `.github/workflows/build.yml`.
