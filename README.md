# GRWallpaper

A 3D live wallpaper for Android that brings the lobby scenes and characters of a certain hack-and-slash action game to your home screen. Pick a scene and an assistant, tune the camera and effects, and tap the assistant to hear a voice line.

> Fan-made and unofficial. GRWallpaper ships with no game assets; you build asset packs yourself from a copy of the game you own, for personal use only.

## Features

- Real-time 3D scenes with their baked lighting, rendered natively with [Filament](https://github.com/google/filament)
- A 3D assistant character with idle animations, touch reactions and voice lines
- Scene states switched by tilting the phone, day/night variants and optional scene music
- Home-screen parallax and gyroscope camera sway
- Material 3 Expressive app for browsing, previewing and customizing scenes and assistants
- Battery-aware rendering: stops when hidden, with 30/60 fps caps and a battery saver mode

## Status

Early development. The asset pipeline is being built first; the Android app follows.

## How it works

```mermaid
flowchart LR
    A[Game bundles] -->|decrypt| B[Plain Unity bundles]
    B -->|AssetRipper| C[Meshes, textures, animations]
    C -->|Blender scripts| D[GLB + KTX2]
    D -->|build_pack.py| E[.grpack]
    E -->|import| F[GRWallpaper app]
```

Asset packs (`.grpack`) are zip files holding GLB models, KTX2 textures, Opus audio and a `manifest.json`. The app imports them from device storage.

## Requirements

- Android 12 (API 31) or newer, with OpenGL ES 3.0
- To build packs: Python 3.11+ with [uv](https://docs.astral.sh/uv/), [Blender](https://www.blender.org/) 4.x, [AssetRipper](https://github.com/AssetRipper/AssetRipper), [KTX-Software](https://github.com/KhronosGroup/KTX-Software) and ffmpeg

## Building packs

List the scenes available in your extracted game tables:

```bash
python pipeline/recon.py path/to/extracted/tables
```

The conversion scripts (`pipeline/blender/`) and the pack builder (`pipeline/build_pack.py`) are in progress.

## Building the app

The Android project (`android/`) is in progress.

## Disclaimer

This repository contains no game content. All game assets belong to their respective owners; packs built with these tools are for personal use and must not be redistributed.
