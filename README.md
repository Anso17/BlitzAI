# Blitz AI

Android companion app for Tanks Blitz (Lesta Games), built with Kotlin and Jetpack Compose.

## Current development branch

- Branch: feature/client-tank-catalog
- Client data source: Lesta Tanks Blitz client 26.12.1.189
- Imported records: 739 vehicle-list entries
- Asset: app/src/main/assets/tanks-client-catalog.json (~778 KB)
- Catalog includes internal vehicle identifiers, nation, tier, class tags, hull armor zones, turret armor zones and model/collision-model references where present.
- The Tanks screen and Armor Inspector now read this local asset through ClientTankCatalog.

## Important data limitations

- 739 is the number of records in the client vehicle lists, not a verified count of unique player-available tanks. The list may include special, bot, legacy or otherwise nonstandard entries.
- Internal localization keys are retained; localized display names are not yet resolved.
- Armor values are preserved as client armor_N zones. Their exact physical placement (front/side/rear/roof) is not labeled until collision geometry is parsed.
- YAML model parameters and collision-model references are imported/extracted, but the actual collision meshes are not yet decoded into an app-renderable 3D model.
- The current OpenGL ES 2.0 model remains a generic schematic, not a tank-specific model.
- Penetration results remain engineering estimates, not a server-equivalent ray simulation.

## Build

Run gradle --no-daemon :app:assembleDebug. GitHub Actions workflow Build Blitz AI APK uploads BlitzAI-debug-apk.

## Local AI

The app includes Gemma 4 E2B-it through LiteRT-LM. First use requires downloading the approximately 2.59 GB model to private app storage; after download, inference is intended to run locally.

## Other modules

Tactics and statistics are prototype modules. They do not read live battle state, game accounts, replays or screen capture. Tactical recommendations are scenario rules and curated guide links, not live match analysis.

## Curated learning sources

- MAD MAKS — Baltic Shield: https://www.youtube.com/watch?v=lIMqm1LJIYU
- MAD MAKS — Vineyards: https://www.youtube.com/watch?v=TUEDO4P7Uro
- ProSkillWOTB: https://boosty.to/proskillwotb
- XBaTuT_3_MuHyT: https://boosty.to/xbatut_3_muhyt
- Macieejo — three-caliber rule: https://www.youtube.com/watch?v=KWALBb3VHs4
- Flex1bleee — weak-spot examples: https://rutube.ru/video/1ef2047efc8d54b91ac3ab60559affd6/

Video descriptions and timestamps are metadata, not full transcripts. Mechanics must be checked against Lesta documentation:
- https://lesta.ru/support/ru/products/tb/article/15409/
- https://lesta.ru/support/ru/products/tb/article/15412/
