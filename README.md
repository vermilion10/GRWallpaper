<p align="center">
  <img src="docs/assets/icon.svg" alt="GRWallpaper icon: a phone screen with a sun and mountains, standing in a green landscape" width="112">
</p>

<h1 align="center">GRWallpaper</h1>

<p align="center">
  A 3D live wallpaper for Android that brings the lobby scenes and characters<br>of a certain hack-and-slash action game to your home screen.
</p>

<p align="center">
  <a href="https://github.com/vermilion10/GRWallpaper/releases/latest"><img src="https://img.shields.io/github/v/release/vermilion10/GRWallpaper?color=2F6F8F" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-12%2B-3F7A6C?logo=android&logoColor=white" alt="Android 12 or newer">
  <img src="https://img.shields.io/badge/Kotlin-2.3-E2603F?logo=kotlin&logoColor=white" alt="Kotlin 2.3">
  <a href="https://github.com/google/filament"><img src="https://img.shields.io/badge/Renderer-Filament-16302E" alt="Rendered with Filament"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-4B5D8C" alt="MIT License"></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#requirements">Requirements</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#usage">Usage</a> ·
  <a href="docs/building-packs.md">Building packs</a>
</p>

> [!IMPORTANT]
> Fan-made and unofficial. GRWallpaper ships with no game assets; you build asset packs yourself from a copy of the game you own, for personal use only.

## Features

| | |
| --- | --- |
| **Scenes** | Real-time 3D with the original baked lighting, fog, reflections, color grading, bloom, mist, light shafts, snow and rippling water |
| **Scene states** | Change with a tilt of the device, the time of day or the battery level |
| **Assistants** | Toon-shaded characters with moving hair and clothes, props, particle effects, touch reactions, greetings and lip-synced voice lines |
| **Coatings** | Switch between the outfits of an assistant, each with its own effects and props |
| **Placement** | Drag, pinch and turn the assistant, saved separately for portrait and landscape |
| **Motion** | Home screen parallax and gyroscope camera sway |
| **Music** | Optional scene tracks that make way for other audio |
| **Battery** | Stops rendering when hidden, with a still mode, four detail levels and 30 or 60 fps |

## Requirements

| | Minimum | Recommended |
| --- | --- | --- |
| Android | 12 (API 31) | 12 or newer |
| Graphics | OpenGL ES 3.0 | A mid-range chip from 2021 or newer |
| Memory | 4 GB, with small scenes only | 6 GB or more |
| Storage | About 200 MB for the app, one scene and one assistant | 1 GB or more for a larger library |
| Sensors | None | Gyroscope, for camera sway and tilt switching |

Speed depends mostly on the graphics chip and on the packs you choose, so a device that runs the game well can still be too slow for the most detailed scenes here. Measured with 30 fps selected:

| Device | Small scene, simple assistant | Most detailed scene and assistant |
|---|---|---|
| Galaxy A22 5G (Mali-G57 MC2, 6 GB) | 30 fps on **Light** | About 23 fps on **Light** |
| Redmi Note 8 (Adreno 610, 4 GB) | 30 fps on **Lowest**, 20 to 28 fps on **Light** | About 13 fps on **Lowest**, 2 to 6 fps on **Light** |

A small scene uses about 0.3 GB of memory, and the most detailed combination about 1 GB. If the wallpaper stutters or the device gets warm, choose a lower detail level or a simpler scene. The preview suggests this by itself when it runs slowly.

## Installation

1. Download the APK from the [latest release](https://github.com/vermilion10/GRWallpaper/releases/latest) and open it on your device. Android may ask you to allow installs from your browser or file manager.
2. Build at least one scene pack and one character pack on a computer by following [Building asset packs](docs/building-packs.md). The app has nothing to show without them, and packs are not available for download.

### Updates

The app looks for a new release on GitHub when you open it, at most once a day, and offers to download and install it. Android asks you once to allow GRWallpaper to install apps. Your packs and settings are kept. You can turn the automatic check off, or check yourself, under **Library** > **About**, which also has the changelog and a **Report a problem** button.

### Building the app

You need JDK 21 and the Android SDK (platform 37). Shaders are compiled during the build with a `matc` compiler that Gradle downloads.

```bash
cd android
./gradlew :app:assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
```

The APK is signed with the local debug key, or with your own key if `android/keystore.properties` sets `storeFile`, `keyAlias` and `storePassword`. Android does not install it over a copy signed with a different key, so uninstall the released app first.

Debug builds (`:app:assembleDebug`) also work but use noticeably more CPU.

## Usage

1. Copy your `.grpack` files to the device, for example to the Downloads folder.
2. Open GRWallpaper, tap **Import packs** and select them. You can pick several at once. Importing a newer build of a pack replaces the old one.
3. Tap **Set wallpaper**. The scene, assistant, scene state and position you pick are only previewed in the app until you tap it again.

Tap the assistant, in the app or on an empty spot of the home screen over them, to play a reaction. Several quick taps trigger a different one.

### Settings

Tap **Library** to choose the scene and assistant, remove packs and change settings:

| Setting | What it does |
| --- | --- |
| Coating | Chooses the assistant's outfit. Shown when more than one coating of the assistant is imported |
| Scene state | Keeps one state, or switches by itself. Each scene remembers its own choice. Most scenes switch when you tilt the device sideways and return to the first state after a minute. Scenes with a day and a night version follow the clock: day from 6:00 to 18:00, night otherwise. Scenes with a low-power version follow the battery: they dim at 20% and light up again while charging. The concert scene has a music mode that you turn on here |
| When idle | **Still** holds the picture until something happens and uses the least battery. **Calm** lets the assistant stand and breathe. **Lively** adds a silent random move every 25 to 60 seconds |
| Touch reactions | Responds when you tap the assistant or shake the device |
| Greetings | Reacts when you come back after an hour or more, after a longer absence of eight hours, when you have been around for an hour, and when the home screen stays open untouched for two minutes |
| Device motion | Moves the view and switches scene states as you tilt the device. When off, the motion sensors are not used |
| Voice lines | Plays a voice line with each reaction, at the media volume |
| Music | Plays the scene's own track and continues where it left off. Off by default. Stays quiet while another app plays audio and on the lock screen |
| Detail | **Lowest**, **Light**, **Balanced** (default) or **Sharp**. Lower levels draw fewer pixels and keep the device cooler. Lowest also turns off edge smoothing and simplifies leaves and textures, for older devices |
| Frame rate | 30 or 60 fps. Battery Saver limits the wallpaper to 30 fps |
| Breeze | Stirs hair and clothes while the assistant stands still |
| Bracelet | Shows the awakening bracelet, for character packs that include one |
| Check automatically | Asks GitHub for a new version when you open the app. This is the only time the app goes online by itself |

> [!NOTE]
> Voice lines and music follow the media volume, so they also play while the ringer is on silent. Turn the media volume down or switch them off to keep the wallpaper quiet.

The wallpaper picks up these changes without being set again. It stops rendering while it is hidden or the screen is off.

## How it works

A pipeline on the computer turns the game's bundles into compact packs. The app only reads those packs.

```mermaid
flowchart LR
    subgraph Computer
        A[Game bundles] -->|decrypt| B[Unity bundles]
        B -->|export| C[glTF and lightmaps]
        C -->|compress and bundle| D[.grpack]
    end
    subgraph Device
        D -->|import| E[GRWallpaper app]
        E --> F[Home and lock screen]
    end
```

| Folder | Contents |
| --- | --- |
| `android/app` | The app: preview, library and settings |
| `android/wallpaper` | The live wallpaper service, reactions, sensors and audio |
| `android/render` | The Filament renderer and its materials |
| `android/packs` | Pack format and import |
| `pipeline` | Python scripts that export assets and build packs |

## Disclaimer

This repository contains no game content. All game assets belong to their respective owners; packs built with these tools are for personal use and must not be redistributed.

## License

The code is released under the [MIT License](LICENSE). It does not cover game assets or packs built from them.

The app includes [Filament](https://github.com/google/filament), AndroidX, Jetpack Compose and the Kotlin libraries, all under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
