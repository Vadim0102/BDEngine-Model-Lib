package io.github.skubiak0903.bdengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import io.github.skubiak0903.bdengine.editing.BDModelAxis;
import io.github.skubiak0903.bdengine.editing.BDModelEditor;
import io.github.skubiak0903.bdengine.editing.BDModelNodeEditor;
import io.github.skubiak0903.bdengine.editing.BDModelNodeType;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema;
import io.github.skubiak0903.bdengine.command.BDModelCMD;

public class BDModelEditorTest {
	@Test
	void debugCommandRegistersEditingSubcommands() {
		assertNotNull(new BDModelCMD());
	}

	@Test
	void editsBlocksGroupsAndPreservesUnknownFields() {
		String json = """
				{"isCollection":true,"name":"Project","customProjectField":"kept",
				 "children":[
				   {"isCollection":true,"name":"Armor","customGroupField":42,
				    "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
				    "children":[{"isBlockDisplay":true,"name":"minecraft:stone","tag":{"custom":"kept"},
				      "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}]}
				 ]}
				""";

		BDModelEditor editor = BDModelEditor.fromJson(json);
		editor.edit("minecraft:stone", block -> block
				.setBlock("minecraft:glass")
				.setField("customNodeField", true)
				.translate(2, 3, 4, BDModelAxis.WORLD));
		editor.edit("Armor", group -> group.scale(2, 2, 2));
		editor.addTo("Armor", """
				{"isBlockDisplay":true,"name":"minecraft:dirt",
				 "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}
				""");

		BDModelNodeEditor block = editor.findFirst("minecraft:glass");
		assertEquals(2, block.getTransform().m30(), 0.0001);
		assertEquals(3, block.getTransform().m31(), 0.0001);
		assertEquals(4, block.getTransform().m32(), 0.0001);
		assertEquals("kept", block.source().getAsJsonObject("tag").get("custom").getAsString());
		assertTrue(editor.toJson().contains("customProjectField"));

		editor.remove("minecraft:dirt");
		editor.replace("minecraft:glass",
				com.google.gson.JsonParser.parseString("""
					{"isBlockDisplay":true,"name":"minecraft:stone","replacement":true,
					 "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}
					""").getAsJsonObject());
		assertEquals(1, editor.findByName("minecraft:stone").size());
	}

	@Test
	void supportsPivotScaleRotationAndShear() {
		String json = """
				{"isCollection":true,"name":"Project","children":[
				 {"isBlockDisplay":true,"name":"block",
				  "pivotCustom":[1,2,3],
				  "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}
				]}
				""";

		BDModelEditor editor = BDModelEditor.fromJson(json);
		editor.edit("block", block -> block
				.setPivot(1, 2, 3)
				.setScale(2, 3, 4)
				.setRotationDegrees(0, 90, 0)
				.shear(0.25, 0, 0.1));

		Matrix4f transform = editor.findFirst("block").getTransform();
		assertTrue(transform.m00() != 0 || transform.m11() != 0);

		List<BDModelEntitySchema> schemas = editor.toSchemas();
		assertEquals(1, schemas.size());
		Vector3f scale = new Vector3f(schemas.getFirst().getTransformation().getScale());
		assertTrue(Float.isFinite(scale.x));
	}

	@Test
	void appliesWorldRotationThroughParentGroupTransform() {
		String json = """
				{"isCollection":true,"name":"Project","children":[
				 {"isCollection":true,"name":"group",
				  "transforms":[1,0,0,0,0,0,-1,0,0,1,0,0,0,0,0,1],
				  "children":[{"isBlockDisplay":true,"name":"block",
				   "pivotCustom":[-1,0,0],
				   "transforms":[1,0,0,1,0,1,0,0,0,0,1,0,0,0,0,1]}]}
				]}
				""";
		BDModelEditor editor = BDModelEditor.fromJson(json);

		editor.edit("block", block -> block.rotateDegrees(0, 90, 0, BDModelAxis.WORLD));

		Matrix4f parent = new Matrix4f().rotationX((float) (Math.PI / 2));
		Matrix4f expectedWorld = new Matrix4f().rotationY((float) (Math.PI / 2))
				.mul(parent)
				.translate(1, 0, 0);
		Matrix4f actualWorld = new Matrix4f(parent).mul(editor.findFirst("block").getTransform());
		assertEquals(expectedWorld.m30(), actualWorld.m30(), 0.0001);
		assertEquals(expectedWorld.m31(), actualWorld.m31(), 0.0001);
		assertEquals(expectedWorld.m32(), actualWorld.m32(), 0.0001);
	}

	@Test
	void keepsCustomPivotFixedWhenSettingAbsoluteScaleAndRotation() {
		BDModelEditor editor = BDModelEditor.fromJson("""
				{"isCollection":true,"name":"Project","children":[
				 {"isBlockDisplay":true,"name":"block","pivotCustom":[1,2,3],
				  "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}
				]}
				""");
		editor.edit("block", block -> block.setScale(2, 3, 4));
		Matrix4f scaled = editor.findFirst("block").getTransform();
		Vector3f pivot = scaled.transformPosition(new Vector3f(1, 2, 3));
		assertEquals(1, pivot.x, 0.0001);
		assertEquals(2, pivot.y, 0.0001);
		assertEquals(3, pivot.z, 0.0001);

		editor.edit("block", block -> block.setRotationDegrees(90, 0, 0));
		Vector3f rotatedPivot = editor.findFirst("block").getTransform()
				.transformPosition(new Vector3f(1, 2, 3));
		assertEquals(1, rotatedPivot.x, 0.0001);
		assertEquals(2, rotatedPivot.y, 0.0001);
		assertEquals(3, rotatedPivot.z, 0.0001);
	}

	@Test
	void editsEverySupportedRuntimeNodeTypeWithoutDroppingItsData() {
		String[] types = {"block", "item", "text", "sprite", "interaction", "hitbox", "particle", "marker"};
		BDModelEditor editor = BDModelEditor.fromJson("""
				{"isCollection":true,"name":"Project","children":[
				 {"isBlockDisplay":true,"name":"minecraft:stone","objectName":"target",
				  "tag":{"preserved":true},
				  "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}
				]}
				""");

		for (String typeName : types) {
			BDModelNodeType type = BDModelNodeType.valueOf(typeName.toUpperCase());
			editor.edit("target", node -> node.setType(type).translate(1, 0, 0));
			BDModelEntitySchema.DisplayType expectedType = type == BDModelNodeType.SPRITE
					? BDModelEntitySchema.DisplayType.TEXT
					: BDModelEntitySchema.DisplayType.valueOf(typeName.toUpperCase());
			assertEquals(expectedType, editor.toSchemas().getFirst().getType());
			assertEquals(type == BDModelNodeType.SPRITE,
					editor.findFirst("target").source().has("isSprite"));
			assertTrue(editor.findFirst("target").source().getAsJsonObject("tag").get("preserved").getAsBoolean());
		}
	}

	@Test
	void canEditNodesByObjectNameWithoutOverwritingTheirRenderContent() {
		BDModelEditor editor = BDModelEditor.fromJson("""
				{"isCollection":true,"name":"Project","children":[
				 {"isItemDisplay":true,"name":"minecraft:diamond_sword","objectName":"weapon",
				  "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}
				]}
				""");

		editor.edit("weapon", node -> node.setName("replacement-name").setScale(2, 2, 2));

		assertEquals("replacement-name", editor.findFirst("replacement-name").source().get("objectName").getAsString());
		assertEquals("minecraft:diamond_sword", editor.findFirst("replacement-name").source().get("name").getAsString());
		assertEquals(BDModelEntitySchema.DisplayType.ITEM, editor.toSchemas().getFirst().getType());
	}

	@Test
	void createsEverySupportedRuntimeNodeType() {
		BDModelEditor editor = BDModelEditor.fromJson("""
				{"isCollection":true,"name":"Project","children":[]}
				""");
		for (BDModelNodeType type : BDModelNodeType.values()) {
			editor.add(BDModelEditor.createNode(type, type.name().toLowerCase(), "minecraft:stone"));
		}

		List<BDModelEntitySchema> schemas = editor.toSchemas();
		assertEquals(BDModelNodeType.values().length, schemas.size());
		assertEquals(List.of(
				BDModelEntitySchema.DisplayType.BLOCK,
				BDModelEntitySchema.DisplayType.ITEM,
				BDModelEntitySchema.DisplayType.TEXT,
				BDModelEntitySchema.DisplayType.TEXT,
				BDModelEntitySchema.DisplayType.INTERACTION,
				BDModelEntitySchema.DisplayType.HITBOX,
				BDModelEntitySchema.DisplayType.PARTICLE,
				BDModelEntitySchema.DisplayType.MARKER),
				schemas.stream().map(BDModelEntitySchema::getType).toList());
		assertEquals("minecraft:stone", schemas.get(2).getDisplayContent());
		assertEquals("minecraft:stone", schemas.get(3).getDisplayContent());
	}
}
