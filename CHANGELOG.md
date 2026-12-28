# Changelog

## 0.3.2

Update the app first, then rebuild and import your character packs. Existing packs keep working, but the changes marked with * only show with rebuilt packs.

### Fixed

- Weapons that were missing from the animations that use them, such as drawing and sheathing a sword *
- Bracelets that stopped turning after they appeared *
- Bracelets that glowed too faintly
- Bracelets that carry a light now shine on the arm that wears them *
- Flickering glow around thin bright edges

### Building packs

- Run `prepare.py` again before rebuilding character packs. It now also reads the weapon tables

## 0.3.1

Update the app first, then rebuild and import your character packs. Existing packs keep working, but the changes marked with * only show with rebuilt packs.

### Fixed

- Newer awakening bracelets that vanished a few seconds after they appeared *
- Metal and crystal bracelets that were drawn flat now have their proper shading *
- Blender previews that failed when given a relative path

### Building packs

- Building packs takes three commands: one reads the installed game, one builds scenes and one builds characters. Music, voice lines and thumbnails are included automatically
- The pack guide covers every step from an installed game to finished packs

## 0.3.0

Update the app first, then rebuild and import your packs. Existing packs keep working, but the changes marked with * only show with rebuilt packs.

### New

- Characters wear their awakening bracelet, each outfit with its own design. A Bracelet switch in the library hides it *
- A Lowest detail level for older devices, which draws a smaller picture with simpler leaves and textures and no edge smoothing
- A hint in the preview when the chosen packs run slowly, with a button that lowers the detail
- A message that asks for a scene pack when only a character is imported

### Improved

- Scene packs leave out scenery that can never be seen, which makes them smaller and faster to draw *
- About, updates and problem reports can be opened before any pack is imported

### Fixed outfits

- Missing glowing layers, and missing halos around glowing ornaments *
- Missing veils, skirt linings and coat tails that are seen from the inside *
- Sheer and icy layers that hid what is behind them *
- Cloth patterns in the wrong place, and shine that covered whole hairstyles *
- Black patches around the torn edges of cloth *
- Gaps in patterned ornaments, and the wrong pattern scale in character effects

### Fixed scenes

- Strongly lit surfaces that were too bright, such as the table in The First Spark
- Missing glows and screen details in The First Spark, and smaller missing effects in Behind the Curtain and A Love Story Across Time *

### Fixed in the app

- A crash that could happen when the device was too busy to draw for a few seconds
- White and green blocks that could appear on some devices while no scene was imported

### Known limitations

- Trails, screen distortion and some fixed glows around characters are not shown
- Outfits with many sheer layers run below 30 fps on mid-range phones in the most detailed scenes

### Installing

Android 12 or newer is required. From version 0.2.0 you can update inside the app, under Library > About. Otherwise download the APK below and open it on your device. Your packs and settings are kept.

## 0.2.0

### New

- Particle effects during character reactions and poses, such as sparks, feathers, petals and glows. Character packs need to be rebuilt to include them; existing packs keep working without them
- An About section in the library with the changelog, a link to GitHub and a button to report a problem
- Updates from inside the app. It looks for a new release when you open it, at most once a day, and you can turn this off

### Improved

- Detailed scenes and characters use less memory, by about a fifth in the heaviest combination tested
- Light and Balanced detail load smaller character textures on phones, with no visible difference

### Known limitations

- Trails, screen distortion and some fixed glows around characters are not shown
- The most detailed scenes can run below 30 fps on mid-range phones
- Some surfaces can look brighter than in the game

### Installing

Android 12 or newer is required. Version 0.1.0 cannot update itself, so download the APK below and open it on your device. Your packs and settings are kept.

## 0.1.0

The first release, with real-time 3D scenes, scene states, characters with voice lines and reactions, several outfits per character, position controls and battery options.
