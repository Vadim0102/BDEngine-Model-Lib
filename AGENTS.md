# Repository guide for coding agents

These instructions apply to coding agents working anywhere in this repository. Read `README.md` for the public API and usage, `docs/model-import.md` for import behavior, and `docs/development.md` for architecture and local commands.

## Project baseline

- This is a developing fork of [Skubiak0903/BDEngine-Model-Lib](https://github.com/Skubiak0903/BDEngine-Model-Lib), targeting Minestom `2026.10.07-26.2` and Java 25. Check this fork's build and documentation rather than assuming upstream behavior or release artifacts.
- The published library JAR is intentionally thin. The CLI uses the Gradle application distribution; the local server is compiled from the separate `dev` source set and is not included in the library artifact.
- There is no configured lint task. Run relevant compilation and JUnit tests for code changes.

## Build and test (Windows)

```powershell
.\gradlew.bat test
.\gradlew.bat compileJava compileDevJava
.\gradlew.bat test --tests "io.github.skubiak0903.bdengine.BDProjectInterpreterTest"
.\gradlew.bat test --tests 'io.github.skubiak0903.bdengine.BDProjectInterpreterTest$SingleProjectTests.retainsMetadataAndSkipsEditorOnlyNodes'
.\gradlew.bat run --args="model.bdengine exported/model.json"
.\gradlew.bat installDist
.\gradlew.bat runTestServer --args="scene.json"
```

The test filter can target a class or a test method; method names are Java identifiers, not JUnit display names. Use `.\gradlew.bat tasks --all` to inspect available Gradle tasks.

## Architecture and data contracts

- `BDProjectConverter` handles plain BDEngine project JSON and compressed PRJ2 `.bdengine` containers. It selects a project JSON entry and writes the parsed JSON without applying runtime node filtering.
- Runtime parsing starts in `BDProjectInterpreter`. `BDNodeAdapter` distinguishes project collections from object nodes and deep-copies each node's raw JSON into `sourceData`; recursive interpretation composes 16-value transform matrices into `BDModelEntitySchema` instances.
- The runtime schema is intentionally narrower than the project document. Unsupported/editor-only nodes may be skipped at runtime, while the converter's output must retain original fields and hierarchy data. Do not conflate successful conversion with runtime support.
- `BDModelEntity` chooses single-entity or multi-entity behavior. `SingleEntityModelBehavior` handles one display; `MultiEntityModelBehavior` coordinates display passengers, gameplay entities, anchors, particle emitters, debug displays, transforms, ticking, and attachment lifecycle.
- `PassengerEntity` applies display metadata and common source tags. Interactions and hitboxes have specialized behavior; interaction/seat event handling is in `BDInteractionEntity`. Keep model callbacks and original node data available to callers.
- Gameplay entity placement depends on spawn, tick/attachment updates, transforms, teleport completion, and passenger relationships. Treat these as one lifecycle when changing placement. Debug displays visualize auxiliary positions; they are not substitutes for the gameplay entities.

## Change-sensitive conventions

- Preserve the deep-copied source JSON when changing parser or schema paths. It carries arbitrary BDEngine fields needed by conversion, tags, names, UUIDs, commands, and interaction consumers.
- Keep matrix layout and parent-transform composition aligned with `BDProjectInterpreter` and `Transformation`; a local-position-only change can break nested models.
- Particle nodes are emitters, not spawned passenger entities. Interaction nodes can represent either hit areas or seats; a seat also creates a mountable entity.
- Parser/runtime expectations are tested in `BDProjectInterpreterTest`; PRJ2 archive selection and exact JSON preservation are tested in `BDProjectConverterTest`. For entity lifecycle changes, also use the dev test server and verify fresh spawn and subsequent transform/update behavior.
