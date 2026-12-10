# BDEngine Model Lib
[Upstream JitPack release](https://jitpack.io/#Skubiak0903/BDEngine-Model-Lib): [![](https://jitpack.io/v/Skubiak0903/BDEngine-Model-Lib.svg)](https://jitpack.io/#Skubiak0903/BDEngine-Model-Lib)

A simple and lightweight library for **Minestom**. It allows for easy importing [BDEngine](https://bdengine.app/) models into Minecraft, without having to worry about incorrect interpolation or other quaternion magic.

This repository is a developing fork of [Skubiak0903/BDEngine-Model-Lib](https://github.com/Skubiak0903/BDEngine-Model-Lib), maintained separately and targeting Minestom 26.2. The release badge above tracks the upstream project; check this fork's build instructions before relying on upstream release coordinates.

For detailed runtime node support, conversion behavior, and development commands, see [BDEngine model import](docs/model-import.md) and [Development](docs/development.md).

Text displays and BDEngine sprite objects are supported on Minestom 26.2.

Experimental BDEngine transform-animation support is available for project JSON
with `animationData` and `listAnim` entries. Playback interpolates position,
rotation, scale, shear, and `mirrorX` keys; it uses two Minecraft ticks per
BDEngine timeline unit, matching generated datapacks. Camera, selection,
command, sound, particle-group, and Bezier-curve tracks are not evaluated.
BDEngine animation sounds are not played by the library yet.

```java
model.playAnimation("jumping", true); // loop the named BDEngine animation
model.stopAnimation();               // freeze at the current pose
```

`model.getAnimationNames()` lists imported transform animations. This support is
experimental; use the datapack export for animations requiring unsupported
tracks, animation sounds, or exact BDEngine curve behavior.

Hitboxes, interaction areas, seats, particles, and markers are imported as
gameplay objects: hitboxes use invisible Shulkers, interactions use native
Interaction entities, seats use mountable invisible Item Displays, and markers
use Marker entities. Particle emitters run once per second by default.
The interval can be set with an `interval` field in ticks. Interaction clicks
respect `activationButton` and `oneTime` and seats mount the clicking player.
By default, pressing Shift dismounts from a seat. Set `"allowDismount": false`
on a seat node or call `model.setSeatDismountAllowed(false)` to disable it.
BDEngine nodes can use `activationButton: "left"`, `"right"`, or `"both"`.
BDEngine command strings are preserved as node data and are not run as server
commands.

```java
model.setInteractionHandler(interaction -> {
    Player player = interaction.player();
    String nodeName = interaction.name();
    boolean leftClick = interaction.attack();
    // Handle your game action here.
});
```

The callback runs for both right-clicks and attacks. Use `interaction.data()` to
read the original node fields, including commands and `oneTime`. The `hand`
value is `null` for attacks.

---
<br>

# Model Creation

To get model JSON see [Exporting model JSON](#exporting-model-json).

<br>

## Registering model

By using `BDModelRegistry` you can easily import big models from BDEngine into Minecraft.

```java
String modelJson = """
  [{"isCollection":true,"name":"Project", "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],"children":[{"isBlockDisplay":true,"name":"spruce_fence_gate","transforms":[1,0,0,-0.5,0,1,0,-0.5,0,0,1,-0.5,0,0,0,1]}]}]
""";

BDModelRegistry.register("model", modelJson);
BDModelEntity model = BDModelRegistry.get("model");
```

<br>

## Extending ModelEntity

Once you have registered a model you can extend BDModelEntity class and use it like a normal entity.

```java
public class CustomModelEntity extends BDModelEntity {

  // retrieve our registered model
	public static final List<BDModelEntitySchema> SCHEMA = BDModelRegistry.getSchema("model");

  public static final Vec INITIAL_SCALE = new Vec(0.2f, 0.2f, 0.2f);
	
	public CustomModelEntity() {
    // init model with initial scale and initial translation
		super(SCHEMA, INITIAL_SCALE, Vec.ZERO); 
	}

	@Override
	public void spawn() {
		super.spawn();
		spawnAnimation();
	}
	
	
	private void spawnAnimation() {
    // schedule growing animation	
		schedule((entity) -> {
			entity.setModelScale(new Vec(0.6f, 0.6f, 0.6f), 3);
		}, TaskSchedule.tick(2));

    // schedule shrinking animation after previous one
		schedule((entity) -> {
			entity.setModelScale(new Vec(0.5f, 0.5f, 0.5f), 1);
		}, TaskSchedule.tick(6));
	}

}
```

<br>
You can also register a model inside an extending class, but be aware that java will register this model, when you try to access this class.
<br><br>

```java
public class CustomModelEntity extends BDModelEntity {
  public static final String modelJson = """
    [{"isCollection":true,"name":"Project", "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],"children":[{"isBlockDisplay":true,"name":"spruce_fence_gate","transforms":[1,0,0,-0.5,0,1,0,-0.5,0,0,1,-0.5,0,0,0,1]}]}]
  """;

  // retrieve our registered model
	public static final List<BDModelEntitySchema> SCHEMA = BDModelRegistry.register("model", modelJson);

	public CustomModelEntity() {
    // init model without any initial values
		super(SCHEMA); 
	}

  ...
}
```

---

<br>

# Model Operations

## Editing project nodes by code

Use `BDModelEditor` to edit BDEngine project JSON before interpretation or registration.
Edits apply to any supported object node—not just blocks—including item/text displays,
sprites, interactions, hitboxes, particle emitters, and markers. Groups can also be
transformed or used as parents when adding nodes. Selectors match either `objectName`
or `name`; this lets you select an item or block by its editor name without changing
the render content ID.

```java
BDModelEditor editor = BDModelEditor.fromJson(modelJson);

editor.edit("minecraft:stone", block -> block
    .setPivot(0.5, 0.5, 0.5)
    .translate(2, 0, 0, BDModelAxis.WORLD)
    .rotateDegrees(0, 45, 0, BDModelAxis.LOCAL)
    .scale(2, 1, 1)
    .shear(0.1, 0, 0));

editor.edit("Armor", group -> group
    .setRotationDegrees(0, 90, 0)
    .setScale(1.5, 1.5, 1.5));

editor.addTo("Armor", """
  {"isBlockDisplay":true,"name":"minecraft:glass",
   "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}
  """);

editor.replace("minecraft:dirt", JsonParser.parseString("""
  {"isBlockDisplay":true,"name":"minecraft:stone",
   "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}
  """).getAsJsonObject());

editor.remove("minecraft:sand");

BDModelEntity model = editor.toEntity();
editor.register("edited_model");
```

Use the typed factory for new nodes; sprite nodes are represented as text displays
with the sprite flag and atlas data, while interaction nodes receive default size:

```java
editor.addTo("Armor", BDModelEditor.createNode(BDModelNodeType.SPRITE,
    "icon", "minecraft:gui/sprites/example"));
editor.edit("weapon", node -> node
    .setType(BDModelNodeType.ITEM)
    .setField("name", "minecraft:diamond_sword"));
```

`BDModelNodeType` supports `BLOCK`, `ITEM`, `TEXT`, `SPRITE`, `INTERACTION`,
`HITBOX`, `PARTICLE`, and `MARKER`. `setType` changes node type flags while keeping
other source fields; adjust type-specific fields such as `name`, `spriteState`,
`width`, or `height` as needed. `add`, `addTo`, `replace`, and `remove` operate on
the project tree; unrecognized source fields are retained unless explicitly edited.

## Translation

Applies translation to an entity. Useful in animation when you don't want to change entity position. Because Minecraft client only renders entity that are on the screen, we recommend using it with small translations (max 10 blocks), because with larger translations entity can sometimes disappear/not render on the client side, which may cause flickering. For large entity offsets, just use teleportation, which also allows for smooth interpolation. 

```java
// relatively translate model 1 block up with 10 ticks of interpolation
model.translateModel(new Vec(0, 1, 0), 10);

// set model translation to vector (0, 1, 0) with 10 ticks of interpolation.
model.setModelTranslation(new Vec(0, 1, 0), 10);
```

https://github.com/user-attachments/assets/6dc30ece-3890-4e12-8d7d-770d8140452d

---

<br>

## Scale

Changes the model scale.

```java
// scale model 2 times with 10 ticks of interpolation
model.scaleModel(new Vec(2, 2, 2), 10);

// set model scale to vector (1, 1, 1) with 10 ticks of interpolation.
model.setModelScale(new Vec(1, 1, 1), 10);
```

https://github.com/user-attachments/assets/f1aaa988-b61e-4b6c-93ea-50d5d1f2cda8

---

<br>

## Display culling

To reduce client-side culling of large models, the library calculates display
entity `width` and `height` from the display parts' transforms when the model is
created. The calculation includes the model's initial scale and translation and
adds a one-block margin. Width is centered on the model's root position, while
height extends upward from it. Display `view_range` defaults to `1`.

If you change the model's scale or position after creation, or if parts extend
below the root or move outside the initial bounds during animation, adjust the
dimensions manually. These settings apply to the root and every display part;
zero is allowed:

```java
model.setDisplayDimensions(12, 10);
model.setDisplayViewRange(1);
```

---

<br>

## Pivot point

Changes the pivot point location used in rotation. By changing it, you can set the point around which the model rotates.

```java
// Change pivot point location
model.setPivotPoint(new Vec(0, 0, 0));

// Change pivot point location, and update model to start from correct location, and avoid weird teleport in the first rotation after change.
model.setPivotPoint(new Vec(0, 0, 0), true);
```

https://github.com/user-attachments/assets/c2f30866-8c06-46ba-8eb2-a312920fe18b

---

<br>

## Rotations (LERP & SLERP)

There are 2 types of rotation: LERP and SLERP. The lerp rotation will go with the shortest path, for example rotating by 180 degrees will look like the model is passing through its center. And the Slerp (Spherical) rotation follows a path on the sphere to get to the target position, rotating in a more natural way. 

```java
// calculate new quaternion rotation from XYZ rotation
Quaternionf newRotation = new Quaternionf().rotationXYZ((float)Math.toRadians(45), (float)Math.toRadians(90), (float)Math.toRadians(45)).normalize();

// Set rotation to `newRotation` with 20 ticks of interpolation, using LERP rotation
model.setModelRotationLerp(newRotation, 20);

// Set rotation to `newRotation` with 20 ticks of interpolation, using SLERP rotation
model.setModelRotationSlerp(newRotation, 20);
```

https://github.com/user-attachments/assets/c9f91789-3e61-45b9-b5d1-15f31bc19d9c

---

<br>

# Model Command (Debug Only)

`⚠️ **Warning**: This command is for testing only. Do not use in production!`

```java
// Register new Model Command
MinecraftServer.getCommandManager().register(new BDModelCMD());
```

---

<br>

# Exporting model JSON

After creating a model in [BDEngine](https://bdengine.app/), save it as a Project (`.bdengine`) file. The CLI converter extracts its PRJ2 JSON without discarding unknown fields, tags, names, UUIDs, or editor-only nodes:

```shell
gradlew.bat run --args="model.bdengine"
```

By default, this writes `model.json` next to the input. Pass a destination explicitly if needed:

```shell
gradlew.bat run --args="model.bdengine exported/model.json"
```

If the container has more than one project JSON, select the archive entry as a third argument:

```shell
gradlew.bat run --args="model.bdengine model.json projects/model.json"
```

The converter also accepts a plain BDEngine project JSON file as input. Run `gradlew.bat installDist` to create a CLI distribution with its runtime dependencies. The published library JAR is intentionally thin and does not bundle Minestom.

## Local test server

Run `gradlew.bat runTestServer` from the project directory to start a Minestom server on port `25565`. It registers `scene.json` by default (or a JSON/`.bdengine` file supplied as the first argument), creates a flat stone platform, spawns the scene at startup, and logs player joins and interaction clicks. Use `/model load <file.json|file.bdengine> [archive-entry.json]` to hotload another scene and `/model reload` to reread the most recently loaded file. Use `/model remove` to remove it and `/model reset` to respawn it at its initial position. Debug auxiliary entities with `/model debug hitbox toggle` (also supports `interaction`, `seat`, `marker`, or `all`; states `on`, `off`, and `toggle`). The server and its code are development-only and are not included in the published JAR.

The test server also supports editing the loaded scene under `/model debug`: `nodes`,
`move`, `set_translation`, `rotate`, `set_rotation`, `scale`, `set_scale`, `shear`,
`pivot`, `rename`, `field`, `remove_field`, `add_block`, `add_group`, `add_node`,
`add_object`, `set_type`, `replace_block`, `replace_node`, `remove_node`, and `save`.
For example, `/model debug rotate armor 0 45 0 world` rotates a named node in world
axes, while `/model debug add_block armor minecraft:glass trim` adds a block to a
group. `add_object armor sprite icon minecraft:gui/sprites/...` creates typed nodes;
`add_object` supports block, item, text, sprite, interaction, hitbox, particle, and
marker. For blocks and items, the optional content is the block/item resource ID;
for sprites it is the sprite key; for text it is the displayed text; and for
particles it is the particle key. `set_type` changes an existing node's type flags.
`add_node` and
`replace_node` accept compact JSON objects for full custom data. Node selectors
match `objectName` or `name`, so item/block render IDs remain unchanged when using
`rename`. Transform axes default to `local`; `/model debug save edited.json` writes
the edited project under the server working directory. Changes rebuild and respawn
the current file-backed scene immediately.

Debug volumes are rendered as translucent glass block displays at the entity's exact position and dimensions; the real hitbox remains invisible. Shulker hitboxes update their server collision dimensions and client `scale` attribute when the model is transformed.
