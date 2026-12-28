# Building asset packs

The app shows nothing until you import packs, and packs are not available for download. You build them on a computer from your own copy of the game, for personal use only. This page takes you from an installed game to finished `.grpack` files.

## What you need

- The PC version of the game, fully downloaded. Phone installs are not supported by these steps
- About 2 GB of free disk space for a few packs
- [Python](https://www.python.org/) 3.11 or newer with [uv](https://docs.astral.sh/uv/), which installs the Python packages by itself
- [ffmpeg](https://ffmpeg.org/download.html) on your `PATH`
- A native [gltfpack](https://github.com/zeux/meshoptimizer/releases) build. The version from npm cannot compress textures
- An asset tool that reads the game's files. These steps use [nugget-dl](https://github.com/vermilion10/nugget-dl), which needs the [.NET 8 SDK](https://dotnet.microsoft.com/download/dotnet/8.0) or newer
- For music and voice lines, also [Git](https://git-scm.com/) and a C++ compiler. On Windows, that is the "Desktop development with C++" workload of the Visual Studio Build Tools. You can do without them by adding `--no-audio` to the commands that build packs

> [!IMPORTANT]
> The asset tool does not include the game's decryption keys, and neither does this project. You have to supply them yourself in the tool's `client.json`, as its [Setup section](https://github.com/vermilion10/nugget-dl#setup) explains. These steps only use `dataFolder`, `bundleKeys` and, for sound, `audioKey`; the other values can stay empty. Without the first two no pack can be built.

## 1. Get the project and the asset tool

```bash
git clone https://github.com/vermilion10/GRWallpaper.git
git clone https://github.com/vermilion10/nugget-dl.git
dotnet build nugget-dl/NuggetDl.sln
cd GRWallpaper
```

Then fill in `client.json`. Run all commands below from the `GRWallpaper` folder.

## 2. Read the installed game

This lists what the game contains and extracts the tables that name its scenes and characters. It takes about five minutes. Run it once, and again after each game update:

```bash
uv run pipeline/prepare.py --asset-tool ../nugget-dl/src/NuggetDl.Cli/bin/Debug/net8.0/NuggetDl.Cli.exe --game-dir "D:/Games/game folder" --gltfpack path/to/gltfpack.exe
```

The game folder is the one that holds the game's `.exe` file. The results and these three paths are kept in `work/game`, so the next commands don't need them.

## 3. Build a scene

List the scenes, then build one or more by id:

```bash
uv run pipeline/scenes.py --list
uv run pipeline/scenes.py 14000018
```

Most packs take a minute or two. The first pack with sound takes longer, because the asset tool builds its audio decoder.

## 4. Build a character

List the characters, then the coatings of the one you want:

```bash
uv run pipeline/coatings.py --list
uv run pipeline/coatings.py --character-id 1021001 --list
```

Build a single coating by its id, or all coatings of the character:

```bash
uv run pipeline/coatings.py 6210102
uv run pipeline/coatings.py --character-id 1021001
```

The app groups the coatings under one assistant.

## 5. Import the packs

The finished packs are in `work/packs`. Copy them to your device and import them as described under [Usage](../README.md#usage).

You can delete `work/scenes` and `work/coatings` afterwards. Keep `work/game` to build more packs later.

## Options

These work with both `scenes.py` and `coatings.py`:

| Option | What it does |
| --- | --- |
| `--texture-size 512` | Makes smaller packs for devices short on memory |
| `--no-audio` | Leaves out music and voice lines |
| `--thumb path/{id}.png` | Uses your own thumbnail instead of the picture in the game |
| `--output folder` | Writes the packs somewhere else |

`coatings.py` also has `--lang` with `ja` (default), `zh`, `ca` or `en` for the language of voice lines and subtitles.

Scene packs leave out fixed scenery that the camera can never see, which makes them smaller and faster to draw. The check needs a graphics driver with OpenGL 4.3. Without one, or with `--keep-hidden`, all scenery is kept.

## Troubleshooting

| Message | What to do |
| --- | --- |
| The asset tool reports that `client.json` is missing | Create it as described in the tool's Setup section |
| `No bundle holds …` | The installed game does not have that scene or character yet. Update the game, then run `prepare.py` again |
| `no sound from …` | The pack is built without that sound. Check `audioKey` and the C++ compiler, then build the pack again |
| `File unity default resources not found` | Nothing. A few invisible helper shapes are left out |
| `The tables link no music to this scene` | Nothing. Not every scene has its own music |
| `gltfpack not found` | Pass the path of a native build with `--gltfpack` |

## Working with single steps

The scripts above call these, which are useful for development. Each one explains its options with `--help`.

| Script | What it does |
| --- | --- |
| `export_scene.py` | Exports a scene prefab from a folder of decrypted bundles to glTF, with its materials, lightmaps, camera, states and particle effects |
| `export_stage.py` | Exports the camera that frames the character and the point it stands on |
| `export_character.py` | Exports a character with its skeleton, blendshapes, animations, spring-bone settings and props |
| `build_pack.py` | Bundles an export into a `.grpack`, a zip file holding a GLB model, KTX2 textures, Opus audio and a `manifest.json` |

With [Blender](https://www.blender.org/) 4.2 or newer you can render an export without a device:

```bash
blender -b --factory-startup -P pipeline/blender/preview_scene.py -- work/scenes/exported/14000018/scene.gltf preview.png --set 0
blender -b --factory-startup -P pipeline/blender/preview_character.py -- work/coatings/exported/6210102/character.gltf preview.png --clip UiStand1 --frame 40
```
