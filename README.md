# GRWallpaper

A 3D live wallpaper for Android that brings the lobby scenes and characters of a certain hack-and-slash action game to your home screen. Pick a scene and an assistant, tune the camera and effects, and tap the assistant to hear a voice line.

> Fan-made and unofficial. GRWallpaper ships with no game assets; you build asset packs yourself from a copy of the game you own, for personal use only.

## Features

- Real-time 3D scenes with their baked lighting, rendered natively with [Filament](https://github.com/google/filament)
- Atmosphere from the original scene data: sky, distance and height fog, reflections, color grading, bloom, drifting mist, light shafts, waterfalls, rippling water with mirrored scenery, snow and moss, scenery that turns between seasons, leaves and birds
- 3D assistant characters with toon shading, metal and sparkle effects, idle animations, touch reactions, voice lines, and hair and clothes that move with them
- Scene states switched by tilting the phone, day and night versions that follow the clock, and optional scene music
- Home-screen parallax and gyroscope camera sway
- Assistant placement: drag to move, pinch to resize, and turn, saved for each assistant in portrait and landscape
- Material 3 Expressive app for browsing, previewing and customizing scenes and assistants
- Battery-aware rendering: stops when hidden, with 30/60 fps caps and a battery saver mode

## Status

Early development. The asset pipeline builds scene and character packs. The app imports and manages packs, previews them in 3D and sets the live wallpaper, which has atmosphere effects, scene states switched by tilt or time of day, gyroscope sway, page parallax, tap reactions, voice lines, scene music, and hair and cloth movement. The assistant can be moved, resized and turned.

## How it works

```mermaid
flowchart LR
    A[Game bundles] -->|decrypt| B[Plain Unity bundles]
    B -->|export_scene.py| C[glTF + lightmaps]
    C -->|optimize| D[GLB + KTX2]
    D -->|build_pack.py| E[.grpack]
    E -->|import| F[GRWallpaper app]
```

Asset packs (`.grpack`) are zip files holding GLB models, KTX2 textures, Opus audio and a `manifest.json`. The app imports them from device storage.

## Requirements

- Android 12 (API 31) or newer, with OpenGL ES 3.0
- To build packs: Python 3.11+ with [uv](https://docs.astral.sh/uv/), [Blender](https://www.blender.org/) 4.2 or newer, a native [gltfpack](https://github.com/zeux/meshoptimizer/releases) and ffmpeg

## Building packs

List the scenes available in your extracted game tables:

```bash
python pipeline/recon.py path/to/extracted/tables
```

Export a scene prefab from a folder of decrypted bundles to glTF. The output keeps the scene hierarchy, PBR materials, both texture UV sets, per-object lightmap scale/offset for every lightmap set, camera, gyroscope and UV-scroll settings, scene states with the material changes and objects that belong to each one, and particle effects as glTF extras:

```bash
uv run pipeline/export_scene.py path/to/decrypted uimain3dalpha01.prefab --output out/scene
```

Render a preview from the lobby camera with the baked lighting applied (`--set` picks the lightmap set, i.e. the scene state):

```bash
blender -b --factory-startup -P pipeline/blender/preview_scene.py -- out/scene/scene.gltf preview.png --set 0
```

Export a character with its skeleton, skin weights, facial blendshapes, animation clips and spring-bone settings for hair and cloth. `--clips` selects clips by a substring of their asset path and can be repeated:

```bash
uv run pipeline/export_character.py path/to/decrypted r1luxiyamd010021.prefab --clips r1luxiyamdcommondisplay --output out/character
```

Render the character posed at a frame of one of its clips:

```bash
blender -b --factory-startup -P pipeline/blender/preview_character.py -- out/character/character.gltf preview.png --clip UiStand1 --frame 40
```

Export the stage: the camera that frames the character and the point it stands on, taken from the UI model prefab the game pairs with the scene:

```bash
uv run pipeline/export_stage.py path/to/decrypted uimodelphotograph.prefab --output out/stage.json
```

Bundle an export into a `.grpack`. Scene objects are merged by material with their lightmap placement baked in, and hidden objects are left out. Character parts that the game hides in its lobby are left out too. Scenes that rotate their surroundings between states get a turn animation, defined in `pipeline/turntable.py`. Meshes are compressed with [gltfpack](https://github.com/zeux/meshoptimizer). Names, states, subtitles, voice cues, scene music and per-character camera and position adjustments come from the game tables:

```bash
uv run pipeline/build_pack.py scene --export out/scene --tables path/to/tables --scene-id 14000018 --audio path/to/music/wavs --stage out/stage.json --thumb preview.png --gltfpack path/to/gltfpack --compress-textures --output packs
uv run pipeline/build_pack.py character --export out/character --tables path/to/tables --character-id 1021001 --voices path/to/voice/wavs --gltfpack path/to/gltfpack --compress-textures --output packs
```

`--compress-textures` encodes textures as KTX2 and needs a native gltfpack build.

## Building the app

Building needs JDK 21 and the Android SDK (platform 37). Shaders are compiled during the build with a `matc` compiler that Gradle downloads.

```bash
cd android
./gradlew :app:assembleDebug
```

Install the APK:

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Using the app

1. Copy your `.grpack` files to the device, for example to the Downloads folder.
2. Open GRWallpaper, tap **Import packs** and select them. You can pick several at once. Importing a newer build of a pack replaces the old one.
3. Tap **Set wallpaper**.

Tap **Library** to choose the scene and assistant, remove packs and change settings:

| Setting | What it does |
| --- | --- |
| Scene state | Keeps one state, or switches by itself. Most scenes switch when you tilt the device sideways and return to the first state after a minute. Scenes with a day and a night version follow the clock: day from 6:00 to 18:00, night otherwise |
| Frame rate | 30 or 60 fps. Battery Saver limits the wallpaper to 30 fps |
| Music | Plays the scene's own track and continues where it left off. Off by default. Stays quiet while another app plays audio, on the lock screen, and while the device is on silent or vibrate |
| Voice lines | Plays a voice line with each reaction. Always quiet while the device is on silent or vibrate |
| Camera sway | Moves the view as you tilt the device |
| Breeze | Stirs hair and clothes while the assistant stands still |

The wallpaper picks up these changes without being set again. It stops rendering while it is hidden or the screen is off.

Tap the assistant, in the app or on an empty spot of the home screen over them, to play a reaction. Several quick taps trigger a different one.

## Disclaimer

This repository contains no game content. All game assets belong to their respective owners; packs built with these tools are for personal use and must not be redistributed.
