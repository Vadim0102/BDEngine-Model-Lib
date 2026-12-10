# BDEngine model import

## Two separate workflows

1. **Convert the project file to JSON.** The CLI extracts a project from a `.bdengine` PRJ2 container or accepts plain project JSON. It preserves the selected JSON data, including fields that the runtime does not interpret.
2. **Load the JSON at runtime.** `BDProjectInterpreter` converts supported nodes to `BDModelEntitySchema` entries. Unsupported/editor-only nodes are skipped. Therefore, a node being present in converted JSON does not mean it is rendered or active in Minestom.

See [Exporting model JSON](../README.md#exporting-model-json) for CLI arguments.

## Runtime node mapping

| BDEngine node | Runtime representation |
|---|---|
| Block display | Minestom Block Display |
| Item display | Minestom Item Display; head texture data is applied when provided |
| Text display | Minestom Text Display with supported text styling |
| Sprite object | Text Display sprite content using its atlas and sprite key |
| Interaction | Native Interaction entity; clicks are delivered through the model callback |
| Hitbox | Invisible Shulker entity |
| Interaction with `"seat": true` | Interaction entity plus an invisible mountable Item Display |
| Particle | Emitter packet sent to model viewers; no persistent particle entity is created |
| Marker | Minestom Marker entity |

Supported display node transforms are read from their 16-number `transforms` matrix. Gameplay nodes without that matrix may specify local `x`, `y`, and `z` coordinates. Parent and local transforms are composed before runtime schemas are created.

The same transform matrix is used by block, item, text, and sprite displays and by
interaction, hitbox, particle, and marker nodes that include `transforms`. The
`BDModelEditor` API can edit the source project tree before interpretation, including
these node types and collection/group transforms. Transform edits preserve unrelated
source fields; edits to groups affect descendants through normal parent/local
transform composition. `BDModelNodeType.SPRITE` is encoded as `isTextDisplay` plus
`isSprite`, with `spriteState` holding the atlas and sprite key. Interactions and
other gameplay nodes keep their type-specific source properties (for example
interaction `width`, `height`, and `seat`, or particle emitter fields).

Use `BDModelEditor.createNode(type, objectName, content)` to create a node with
type-appropriate defaults, then adjust its source fields as needed. For block and
item nodes, `content` is the resource ID; for text, it is the displayed string; for
sprites, the sprite key; and for particles, the particle key. `BDModelEditor` edits
the project JSON, not an already spawned entity: interpret the edited JSON to build
new schemas/model instances. The development server's `/model debug` editor performs
that rebuild-and-respawn step automatically for its loaded file-backed scene.

Sprite objects use BDEngine's 5x sprite-size multiplier and a glyph offset transformed in the sprite's local plane, matching the generated datapack even when the sprite is rotated. Sprite text metadata uses the exporter's 8-pixel line width and transparent background; its alpha option is applied to text opacity. Display width and height are calculated from the display transforms with a one-block margin; view range defaults to `1`. Override the root and all display parts with `model.setDisplayDimensions(width, height)` and `model.setDisplayViewRange(viewRange)`; zero dimensions are allowed. Interaction width and height are taken from the source node (and scaled by model-level scale operations); their vertical anchor is centered using half the interaction height.

## Source data, names, and tags

The parser deep-copies each node's original JSON into `sourceData`. Runtime entities expose the serialized source using the `bdengine:source` tag. Where present, `objectName` is available as `bdengine:object_name` and as the entity custom name; a primitive or object `tag` is also retained in `bdengine:tag`. Interaction callbacks receive a deep copy of the original node JSON through `interaction.data()`.

The editor uses `objectName` and `name` as selectors but does not equate render
content with the editor node name: block/item resource IDs and text/sprite content
are kept in their corresponding fields. Renaming a node whose `objectName` is set
changes that editor-facing name and preserves the rendered content.

The JSON converter preserves the original selected project data rather than serializing runtime schemas. Use converted JSON when you need fields, editor data, names, UUIDs, or tags that do not have a runtime interpretation.

## Interaction and seat behavior

Install a handler with `BDModelEntity.setInteractionHandler(...)`. Callbacks are invoked for both right-click interactions and attacks and include the player, node name, source data, hand, and whether the event was an attack. For attacks, `hand` is `null`.

Interaction nodes support:

- `activationButton`: `"right"` by default; `"left"` for attacks; `"both"` for either input.
- `oneTime`: after the first accepted event, subsequent events on that interaction are ignored.
- `seat`: mount the clicking player on a seat entity after a right-click.
- `allowDismount`: defaults to `true`; set to `false` to prevent Shift dismounting for that seat. `model.setSeatDismountAllowed(false)` also disables dismounting for the model.

BDEngine command fields remain source data and are not executed as server commands. The application is responsible for defining safe game behavior in the interaction callback.

## Particle emitter fields

Emitters run every 20 ticks by default. `interval` sets the tick interval and is clamped to at least one tick. The implementation reads `particle`, `count`, `speed`, `force`, and `mode`; for `"mode": "area"`, the `sx`, `sy`, and `sz` fields define the spread and are scaled with the model.

## Current limitation

Transform animations are imported experimentally from each node's
`animationData.clips[id].channels.transform.keys` track and associated with the
project's `listAnim` name. Position, Euler rotation, scale, shear, and `mirrorX`
are evaluated with linear interpolation through the node hierarchy. Animated
collections honor BDEngine's `pivotCustom` and parent-pivot offsets so nested
parts stay attached while their parent rotates. Projects with nested
`channels` key records reconstruct animated defaults from `defaultTransform`;
legacy direct-channel projects retain their matrix-based pivot adjustment.
Animation tracks apply each frame's delta from the first key onto the imported
default pose, avoiding a start jump. Legacy direct-channel keys preserve the
custom-pivot offset already baked into the static transform; nested `channels`
keys retain their pivot-relative animation transform. This also covers nodes
with empty transform tracks. Shear
angles (`xy`, `xz`, `yz`) are converted to matrix factors with tangent, matching
BDEngine's exported transforms. One BDEngine
timeline unit maps to two Minecraft ticks, matching the generated datapack
frame cadence. `BDModelEntity.playAnimation(name)` plays once;
`playAnimation(name, true)` loops; `stopAnimation()` freezes the current pose.
`getAnimationNames()` lists clips with transform keys.
Because animation motion can extend beyond the model's initial bounds, use
`setDisplayDimensions(width, height)` if an animated model is culled.

Camera, selection, command, particle-group, and sound tracks are not
interpreted; in particular, animation sounds do not play. Bezier/easing curves
are not evaluated, so motion can differ from the BDEngine editor/datapack. For
those features or exact exported behavior, use the generated datapack instead.
