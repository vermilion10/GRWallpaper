# Building asset packs

Packs are built on a computer from a copy of the game you own, then imported into the app. Run the commands below from the root of this repository.

You need:

- Python 3.11 or newer with [uv](https://docs.astral.sh/uv/)
- [Blender](https://www.blender.org/) 4.2 or newer, for the previews
- A native [gltfpack](https://github.com/zeux/meshoptimizer/releases) build
- ffmpeg

An asset pack (`.grpack`) is a zip file holding a GLB model, KTX2 textures, Opus audio and a `manifest.json`.

## List the scenes

List the scenes available in your extracted game tables:

```bash
python pipeline/recon.py path/to/extracted/tables
```

## Export a scene

Export a scene prefab from a folder of decrypted bundles to glTF. The output keeps the scene hierarchy, PBR materials, both texture UV sets, per-object lightmap scale/offset for every lightmap set, camera, gyroscope and UV-scroll settings, scene states with the material changes and objects that belong to each one, and particle effects as glTF extras:

```bash
uv run pipeline/export_scene.py path/to/decrypted uimain3dalpha01.prefab --output out/scene
```

Render a preview from the lobby camera with the baked lighting applied (`--set` picks the lightmap set, i.e. the scene state):

```bash
blender -b --factory-startup -P pipeline/blender/preview_scene.py -- out/scene/scene.gltf preview.png --set 0
```

## Export a character

Export a character with its skeleton, skin weights, facial blendshapes, animation clips and spring-bone settings for hair and cloth. `--clips` selects clips by a substring of their asset path and can be repeated:

```bash
uv run pipeline/export_character.py path/to/decrypted r1luxiyamd010021.prefab --clips r1luxiyamdcommondisplay --output out/character
```

Some animations use an object that the game keeps in a separate effect prefab, such as an instrument. `--effects-from` adds a folder of decrypted effect bundles, and `--effect CLIP=PREFAB` attaches a prefab to one animation (`CLIP@NODE=PREFAB` attaches it to a specific node). Both can be repeated. The object appears only while that animation plays. `--bracelet NODE=PREFAB` attaches the awakening bracelet, which stays on during every animation and can be hidden in the app. `coatings.py` finds the right bracelet for each outfit in the game tables.

Render the character posed at a frame of one of its clips:

```bash
blender -b --factory-startup -P pipeline/blender/preview_character.py -- out/character/character.gltf preview.png --clip UiStand1 --frame 40
```

## Export the stage

Export the stage: the camera that frames the character and the point it stands on, taken from the UI model prefab the game pairs with the scene:

```bash
uv run pipeline/export_stage.py path/to/decrypted uimodelphotograph.prefab --output out/stage.json
```

## Bundle a pack

Bundle an export into a `.grpack`. Scene objects are merged by material with their lightmap placement baked in, and hidden objects are left out. Character parts that the game hides in its lobby are left out too. Scenes that rotate their surroundings between states get a turn animation, defined in `pipeline/turntable.py`. Meshes are compressed with [gltfpack](https://github.com/zeux/meshoptimizer). Names, states, subtitles, voice cues, scene music and per-character camera and position adjustments come from the game tables:

```bash
uv run pipeline/build_pack.py scene --export out/scene --tables path/to/tables --scene-id 14000018 --audio path/to/music/wavs --stage out/stage.json --thumb preview.png --gltfpack path/to/gltfpack --compress-textures --output packs
uv run pipeline/build_pack.py character --export out/character --tables path/to/tables --character-id 1021001 --voices path/to/voice/wavs --gltfpack path/to/gltfpack --compress-textures --output packs
```

`--compress-textures` encodes textures as KTX2 and needs a native gltfpack build.

The scene camera turns but never moves, so fixed scenery that it can never see is left out of scene packs. This makes them smaller and faster to draw. The check covers every tilt, screens up to 21:9, floor reflections and swaying plants, and needs a graphics driver with OpenGL 4.3. Without one, or with `--keep-hidden`, all scenery is kept.

## Build all coatings of a character

Build the coatings of a character in one step. The script finds the bundles, clips and effects of each coating, decrypts them with the asset tool, exports them and writes one pack per coating. The app groups the packs under one assistant:

```bash
uv run --with numpy --with Pillow --with UnityPy python pipeline/coatings.py --character-id 1021001 --pgrasset path/to/asset-tool --game-dir path/to/game --tables path/to/tables --names path/to/names.txt --asset-index path/to/assets.tsv --voices path/to/voice/wavs --gltfpack path/to/gltfpack --output packs
```

`--list` shows the coatings without building them, coating ids can be given instead of a character id, and `--texture-size 512` makes smaller packs for devices short on memory.
