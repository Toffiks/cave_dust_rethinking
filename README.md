<p align="center">
  <img src="fabric/26.2/src/main/resources/assets/cavedust/icon.png" width="128" height="128" alt="Cave Dust Rethinking icon">
</p>

<h1 align="center">Cave Dust Rethinking</h1>

<p align="center">
  Atmospheric cave dust for Minecraft.
</p>

<p align="center">
  <a href="LICENSE"><img alt="MPL-2.0" src="https://img.shields.io/badge/license-MPL--2.0-blue.svg"></a>
  <img alt="Fabric, Forge and NeoForge" src="https://img.shields.io/badge/Fabric%20%7C%20Forge%20%7C%20NeoForge-8a6d3b">
  <img alt="Version 3.5.0" src="https://img.shields.io/badge/version-3.5.0-62b47a">
</p>

Cave Dust Rethinking adds subtle dust particles to underground spaces. Dust becomes denser with depth, reacts to nearby player movement, and rises around heat sources such as lava, magma blocks, campfires, and torches.

The effect is limited to suitable underground areas and fades in smoothly when entering a cave. Particle amount, spawn radius, height range, and particle type can be configured.

This is an unofficial rework of [Cave Dust by LizIsTired](https://github.com/LizIsTired/cave_dust), maintained for newer Minecraft versions and multiple mod loaders.

## Features

- Depth-based dust density.
- Movement response around the player.
- Upward air movement near heat sources.
- Smooth density changes when entering or leaving caves.
- Configurable amount, radius, height range, and particle type.
- English and Russian translations.
- Client-side only; friends joining your world do not need to install the mod.

## Current build matrix (3.5.0)

| Target ID | Minecraft | Loader | Build JDK |
|---|---|---|---|
| `forge-1.20.1` | 1.20.1 | Forge | 17 |
| `neoforge-1.21.1` | 1.21.1 | NeoForge | 21 |
| `fabric-1.21.11` | 1.21.11 | Fabric | 21 |
| `neoforge-26.2` | 26.2 | NeoForge | 25 |
| `fabric-26.3` | 26.3 | Fabric | 25 |
| `fabric-26.4.x` | **26.4 and 26.4.1 only** | Fabric | 25 |

Install **one** JAR for the matching loader and Minecraft version. Fabric
builds also require a compatible Fabric API; do not install Fabric API for the
Forge or NeoForge builds. `26.4.x` is a short file label, not a promise of
support for future patches. The 26.3 and 26.4.x files in this update are not
dual-loader JARs. Unselected and previous loader projects remain in the tree
for reference; they are not shipped or tested by this release matrix.

## Keybinds

- `Numpad +` — toggle cave dust.
- `Numpad Enter` — reload the configuration file.

Keybinds can be changed in Minecraft's Controls menu.

## Building

Use Python 3.11+ and the JDK shown above (including `javac`). The first build
downloads Gradle, the mod-development tools and Minecraft dependencies.
The wrappers are versioned independently. From the repository root:

```sh
python3 tools/release.py --list
python3 tools/release.py --target fabric-26.4.x
```

On Windows use `py -3.11` or `python` instead of `python3`. Set `JAVA_HOME` to
the appropriate JDK for a single target. To build the complete matrix, set
`JAVA17_HOME`, `JAVA21_HOME` and `JAVA25_HOME` and run `python3 tools/release.py`
(or `./gradlew build` / `gradlew.bat build` from the root). You can select one
target with `./gradlew build -Ptarget=fabric-26.4.x`. If needed, set `PYTHON` to
your Python 3.11+ executable for the root Gradle tasks.

The release tool runs each target's own clean build, validates its production
JAR (identity, loader, allowed Minecraft version(s), resource files, bytecode)
and then stages it in `build/release/`. Sources/dev artifacts are not
distributed as playable mods. Failed builds do not replace staged artifacts.
Run `python3 tools/release.py --verify TARGET path/to/mod.jar` to check a JAR
without rebuilding. CI uploads build artifacts only; it does not publish to any
mod platform. A passing build is not a substitute for actually testing the JAR
in a client, especially on both 26.4 versions.

Each active target also exposes `dustSharedRegression` (included in its
`check`/ `build`). For example, from `forge/1.20.1/` run
`./gradlew dustSharedRegression` with JDK 17. These shared checks do not replace
world, screenshot or multiplayer tests.

**Appearance and limits.** A mote or plume fades in, then fades out near the
end of its lifetime. Motion follows player displacement, so turning with A/D
or going from walking to sprinting changes the wake without snapping to a new
heading. The mod limits its own emissions; it does not reserve or evict
Minecraft's other particles. The game's Reduced/Minimal particle settings
lower mod dust density by default (All leaves it unchanged). To opt out, set
`respectVanillaParticleSetting` to `false` in `config/cavedust.json` and reload
the mod configuration.
Translations, the icon, and the original license are shared by all six targets.

Code layout: `shared/src` holds loader-independent simulation, config,
tests and assets. `shared/fabric-all` holds Minecraft-facing classes shared by
all three Fabric builds, and `shared/fabric-26` holds code shared only across
the 26.x Fabric APIs. Loader registration and version-specific code stay under
each target. The two older Forge-family projects share their compatible
particle implementation under `shared/legacy`.
