# DowCraft Apocalypse

An add-on for the DowCraft mod (Minecraft: Dawn of War, Fabric 1.21.1) that turns it into
Dawn of War: Ultimate Apocalypse: UA's units, vehicles, buildings, research, abilities,
match rules and superweapons, read live from your own Ultimate Apocalypse files.

## You need

- Minecraft 1.21.1 with Fabric Loader and Fabric API
- The DowCraft mod, version 0.19.1
- Your own copy of Warhammer 40,000: Dawn of War
- **The Ultimate Apocalypse mod for Dawn of War. It is required: the game will not let you in without it.**

This project contains no files from Dawn of War or from Ultimate Apocalypse. Everything is
read from the copies on your own computer. If Ultimate Apocalypse is not inside your Dawn of
War folder, write the path of its folder as `ua_dir` in `config/dowcraft-apocalypse.json`.

Tested with Dawn of War: Definitive Edition and the Ultimate Apocalypse THB test build.
Other editions and versions of UA have not been tested.

## Build

1. Put `dowcraft-0.19.1.jar` into `libs/` (it is not part of this repository).
2. `gradle build` (Java 21). The mod jar is in `build/libs/`.
3. `bash launcher/build.sh` builds the launcher with the rules screen.

## History and plans

`CHANGELOG.md` lists what changed in each build. `ROADMAP.md` lists what is planned and what is known to be weak.

## Licence and credits

The code of this add-on is under the MIT licence (see `LICENSE`).
Other people's work keeps its own terms: see `THIRD-PARTY.md`.
