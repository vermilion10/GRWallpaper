# Changelog

## Unreleased

- A Lowest detail level for older devices, which draws a smaller picture with simpler leaves and textures and no edge smoothing
- Scene packs leave out scenery that can never be seen, which makes them smaller and faster to draw. Rebuild your scene packs to benefit; existing packs keep working
- Characters wear their awakening bracelet, each outfit with its own design. A Bracelet switch in the library hides it. Rebuild your character packs to include it
- A hint in the preview when the chosen packs run slowly, with a button that lowers the detail
- A message that asks for a scene pack when only a character is imported
- About, updates and problem reports can be opened before any pack is imported
- Fixed strongly lit surfaces that were too bright, such as the table in The First Spark
- Fixed missing glows and screen details in The First Spark, and smaller missing effects in Behind the Curtain and A Love Story Across Time. Rebuild these packs to include them
- Fixed gaps in patterned ornaments on some outfits
- Fixed the scale of the patterns in character effects
- Fixed missing glowing layers on some outfits, and missing halos around glowing ornaments. Rebuild your character packs to include them, and update the app before you import the new packs
- Fixed black patches around the torn edges of some outfits. Rebuild your character packs to include this
- Fixed missing veils, skirt linings and coat tails that are seen from the inside
- Fixed sheer and icy layers of outfits that hid what is behind them, second patterns that were placed wrongly on cloth, and shine that covered whole hairstyles. Rebuild your character packs to include all of these
- Fixed a crash that could happen when the device was too busy to draw for a few seconds
- Fixed white and green blocks that could appear on some devices while no scene was imported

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
