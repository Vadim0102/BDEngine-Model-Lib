# Development

## Build and tests

The project uses the Gradle wrapper, Java 25, Minestom `2026.10.07-26.2`, and JUnit 5. On Windows PowerShell:

```powershell
.\gradlew.bat test
.\gradlew.bat compileJava compileDevJava
.\gradlew.bat test --tests "io.github.skubiak0903.bdengine.BDProjectConverterTest"
.\gradlew.bat test --tests "io.github.skubiak0903.bdengine.BDProjectConverterTest.convertsPrj2AndKeepsUnknownModelData"
```

`--tests` accepts a fully qualified test class or a test method selector. There is no dedicated lint task configured in the Gradle build.

## Local Minestom server

Run `.\gradlew.bat runTestServer` to start the development server on `0.0.0.0:25565`. It loads `scene.json` by default; pass a JSON or `.bdengine` path with `--args="path/to/scene.bdengine"` to select another scene at startup. Paths used by the server must resolve inside its working directory.

The server creates a flat stone platform and spawns the scene at a fixed initial position. Use `/model load <file.json|file.bdengine> [archive-entry.json]` to load and spawn another scene without restarting; `/model reload` rereads the most recently loaded file after it changes. Archive-entry selection is needed only when a `.bdengine` container contains multiple projects. Failed loads leave the current scene running. `/model remove` removes it, `/model reset` respawns it, and `/model debug hitbox toggle` toggles hitbox debug displays. Use `/model animation list` to see imported transform clips, `/model animation jumping` to play one once, `/model animation jumping true` to loop it, and `/model animation stop` to freeze its current pose. Debug types include `hitbox`, `interaction`, `seat`, `marker`, and `all`; `on`, `off`, and `toggle` are supported states.

To try the sample animated scene, start the server with `.\gradlew.bat runTestServer` and run `/model load s.json`, then `/model animation list` and `/model animation jumping`. You can also pass the path at startup; a Minecraft client is required only to view the debug server.

The `/model debug` command includes scene-node editing for the currently loaded
file-backed scene (load it with `/model load` first): `nodes`; `move`, `set_translation`,
`rotate`, `set_rotation`, `scale`, `set_scale`, `shear`, and `pivot`; `rename`,
`field`, and `remove_field`; `add_block`, `add_group`, `add_object`, and `add_node`;
`set_type`, `replace_block`, `replace_node`, `remove_node`; and `save`. `add_object`
creates block, item, text, sprite, interaction, hitbox, particle, or marker nodes
with type-appropriate defaults. Selectors match `objectName` or `name`, preserving
block/item render IDs when renaming. Edits rebuild and respawn the scene immediately.
Transform commands accept optional `local` or `world` axes (default `local`); custom
pivots are stored as `pivotCustom`. `add_node` and `replace_node` take a compact JSON
object. `save` writes the edited JSON beneath the server working directory.

`TestServer` and the `dev` source set are development-only. They are not included in the published library JAR.

## Runtime structure

- The converter and runtime importer are separate paths: conversion preserves the source JSON, while interpretation selects supported nodes and builds runtime schemas.
- Experimental animation import stores transform tracks along each node's hierarchy. Playback samples transform keys at the datapack's two-ticks-per-timeline-unit cadence and updates display metadata and gameplay-part positions. Non-transform tracks, including sounds, and curve interpolation remain unsupported; animation sounds are not played.
- `BDModelEntity` delegates to a single-entity behavior for one display and a multi-entity behavior for composite or gameplay models.
- In multi-entity models, display passengers, auxiliary gameplay entities, anchors, and debug displays have distinct roles. Auxiliary passengers are attached after all parts finish spawning, then kept aligned during ticks and teleports. Passenger links are also synchronized once both entities are visible to a player, since their automatic tracking can expose them in either order.
- The datapack in `datapacks` is a reference for how BDEngine gameplay objects are represented in Minecraft. Compare entity relationships and source data, not only visual/debug positions.

When investigating a placement or lifecycle issue, compare initial `setInstance` placement with later tick/attachment updates and teleport completion. Verify the actual gameplay entity and its anchor separately from the debug display.

## Relevant tests

- `BDProjectInterpreterTest`: node mapping, source data retention, matrix transforms, and gameplay-node parsing.
- `BDProjectConverterTest`: PRJ2 decoding, archive entry selection, and preservation of unknown project fields.
- `BDModelRegistryTest`: model registration and concurrent access.
- `VecUtilsTest`: vector conversion helpers.
