package io.github.skubiak0903.bdengine;

import static io.github.skubiak0903.bdengine.utils.VecAssert.assertEquals;
import static io.github.skubiak0903.bdengine.utils.QuaternionAssert.assertEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Set;

import com.google.gson.JsonParser;
import io.github.skubiak0903.bdengine.entity.BDAnimationTransformTrack;
import io.github.skubiak0903.bdengine.entity.BDModelEntity;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema.DisplayType;
import io.github.skubiak0903.bdengine.entity.DebugEntityType;
import io.github.skubiak0903.bdengine.entity.PassengerEntity;
import io.github.skubiak0903.bdengine.math.Transformation;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.metadata.display.AbstractDisplayMeta;
import net.minestom.server.entity.metadata.display.TextDisplayMeta;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class BDProjectInterpreterTest {
	@Nested
    @DisplayName("Parsing single project")
    class SingleProjectTests {

		@Test
		@DisplayName("Retains supported display metadata and skips editor-only nodes")
		void retainsMetadataAndSkipsEditorOnlyNodes() {
			String json = """
					[{"isCollection":true,"name":"Project","transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
					"children":[
					  {"isTextDisplay":true,"name":"Hello","objectName":"label","defaultTextState":{"text":"Hello","options":{"color":"#ff0000"}},
					   "tag":{"custom":"preserved"},"transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]},
					  {"isTextDisplay":true,"isSprite":true,"name":"","spriteState":{"atlas":"minecraft:gui","sprite":"minecraft:container/beacon/confirm"},
					   "defaultTextureValue":{"type":"textureValue","value":"preserved"},
					   "transforms":[1,0,0,1,0,1,0,0,0,0,1,0,0,0,0,1]},
					  {"isHitbox":true,"name":"Collision","x":1,"y":2,"z":3,"s":1}
					]}]
					""";

			List<BDModelEntitySchema> schemas = BDProjectInterpreter.getSchemaFromJson(json);

			assertEquals(3, schemas.size());
			assertEquals("Hello", schemas.getFirst().getDisplayContent());
			assertEquals("label", schemas.getFirst().getObjectName());
			assertEquals("preserved", schemas.getFirst().getSourceData()
					.getAsJsonObject("tag").get("custom").getAsString());
			assertEquals("minecraft:container/beacon/confirm", schemas.get(1).getDisplayContent());
			assertEquals("preserved", schemas.get(1).getSourceData()
					.getAsJsonObject("defaultTextureValue").get("value").getAsString());
			assertEquals(DisplayType.HITBOX, schemas.get(2).getType());
			assertNotNull(new BDModelEntity(schemas));
		}

		@Test
		@DisplayName("Plays hierarchical BDEngine transform keys at datapack timing")
		void playsBDEngineTransformAnimation() {
			String json = """
					{"isCollection":true,"name":"Project","listAnim":[{"id":1,"name":"jumping"}],
					 "children":[{"isCollection":true,"name":"model",
					   "transforms":[1,0,0,-0.5,0,1,0,0,0,0,1,-0.5,0,0,0,1],
					   "animationData":{"version":1,"clips":{"1":{"channels":{"transform":{"keys":[
					     {"time":0,"channels":{"position":{"x":{"value":-0.5},"y":{"value":0},"z":{"value":-0.5}},
					       "rotation":{"x":{"value":0},"y":{"value":0},"z":{"value":0}},
					       "scale":{"x":{"value":1},"y":{"value":1},"z":{"value":1}}}},
					     {"time":5,"channels":{"position":{"x":{"value":-0.5},"y":{"value":0.5},"z":{"value":0.5}},
					       "rotation":{"x":{"value":0},"y":{"value":1.5707963267948966},"z":{"value":0}},
					       "scale":{"x":{"value":1},"y":{"value":1},"z":{"value":1}}}}
					   ]}}}}},
					   "children":[{"isBlockDisplay":true,"name":"minecraft:stone",
					     "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}]}]}
					""";

			BDModelEntity model = BDProjectInterpreter.fromJson(json);
			assertEquals(Set.of("jumping"), model.getAnimationNames());
			model.playAnimation("jumping");
			assertEquals(new Vec(-0.5, 0, -0.5),
					((AbstractDisplayMeta) model.getEntityMeta()).getTranslation());

			model.tick(1);
			model.tick(2);
			AbstractDisplayMeta metadata = (AbstractDisplayMeta) model.getEntityMeta();
			assertEquals(-0.5, metadata.getTranslation().x(), 0.0001);
			assertEquals(0.1, metadata.getTranslation().y(), 0.0001);
			assertEquals(-0.3, metadata.getTranslation().z(), 0.0001);
			assertEquals(Vec.ONE, metadata.getScale());
			float[] rotation = metadata.getLeftRotation();
			assertEquals(0, rotation[0], 0.0001);
			assertEquals((float) Math.sin(Math.PI / 20), rotation[1], 0.0001);
			assertEquals(0, rotation[2], 0.0001);
			assertEquals((float) Math.cos(Math.PI / 20), rotation[3], 0.0001);
			assertTrue(model.isAnimationPlaying());
			assertThrows(IllegalArgumentException.class, () -> model.playAnimation("missing"));

			model.stopAnimation();
			assertFalse(model.isAnimationPlaying());
			model.playAnimation("jumping");
			for (int tick = 7; tick <= 16; tick++) model.tick(tick);
			assertEquals(new Vec(-0.5, 0.5, 0.5), metadata.getTranslation());
			assertFalse(model.isAnimationPlaying());

			model.playAnimation("jumping", true);
			for (int tick = 17; tick <= 26; tick++) model.tick(tick);
			assertEquals(new Vec(-0.5, 0, -0.5), metadata.getTranslation());
			assertTrue(model.isAnimationPlaying());
		}

		@Test
		@DisplayName("Reads exported transform keys with direct numeric channels")
		void readsExportedDirectTransformKeys() {
			String json = """
					{"isCollection":true,"name":"Project","listAnim":[{"id":2,"name":"rotor_spin"}],
					 "children":[{"isCollection":true,"name":"main_rotor",
					   "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
					   "animationData":{"version":1,"clips":{"2":{"channels":{"transform":{"keys":[
					     {"time":0,"position":{"x":0,"y":0,"z":0},
					      "rotation":{"x":0,"y":0,"z":0},"scale":{"x":1,"y":1,"z":1}},
					     {"time":2,"position":{"x":0,"y":2,"z":0},
					      "rotation":{"x":0,"y":1.5707963267948966,"z":0},"scale":{"x":1,"y":1,"z":1}}
					   ]}}}}},
					   "children":[{"isBlockDisplay":true,"name":"minecraft:stone",
					     "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}]}]}
					""";

			BDModelEntity model = BDProjectInterpreter.fromJson(json);
			assertEquals(Set.of("rotor_spin"), model.getAnimationNames());
			model.playAnimation("rotor_spin");
			model.tick(1);
			model.tick(2);

			AbstractDisplayMeta metadata = (AbstractDisplayMeta) model.getEntityMeta();
			assertEquals(1, metadata.getTranslation().y(), 0.0001);
			float[] rotation = metadata.getLeftRotation();
			assertEquals((float) Math.sin(Math.PI / 8), rotation[1], 0.0001);
			assertEquals((float) Math.cos(Math.PI / 8), rotation[3], 0.0001);
		}

		@Test
		@DisplayName("Preserves legacy pivot offsets while animating")
		void preservesLegacyPivotOffsetsWhileAnimating() {
			var animationData = JsonParser.parseString("""
					{"clips":{"1":{"channels":{"transform":{"keys":[
					  {"time":0,"position":{"x":0,"y":0,"z":0},"rotation":{"x":0,"y":0,"z":0},"scale":{"x":1,"y":1,"z":1}},
					  {"time":1,"position":{"x":0,"y":0,"z":0},"rotation":{"x":0,"y":0,"z":1.5707963267948966},"scale":{"x":1,"y":1,"z":1}}
					]}}}}}
					""").getAsJsonObject();
			var nodeData = JsonParser.parseString("""
					{"pivotCustom":[1,0,0]}
					""").getAsJsonObject();
			var track = BDAnimationTransformTrack.from(
					animationData, "1", new Transformation(new Matrix4f()), nodeData, new Vector3f());

			var frame = track.sample(1).getMatrix();
			assertEquals(2, frame.m30(), 0.0001);
			assertEquals(-2, frame.m31(), 0.0001);
		}

		@Test
		@DisplayName("Matches the datapack frame for a legacy custom-pivot hand")
		void matchesDatapackFrameForLegacyCustomPivotHand() {
			float[] sourceTransform = {
					0.90204397f, -0.4275505f, -0.059306372f, 0.29955477f,
					0.42753935f, 0.866089f, 0.25903657f, 0.2630784f,
					-0.059386615f, -0.25901818f, 0.96404505f, 0.0032262643f,
					0, 0, 0, 1
			};
			Matrix4f defaultMatrix = new Matrix4f();
			for (int row = 0; row < 4; row++) {
				for (int column = 0; column < 4; column++) {
					defaultMatrix.set(column, row, sourceTransform[row * 4 + column]);
				}
			}
			Vector3f pivot = new Vector3f(0.003203125f, 0.11915794f, 0.14645313f);
			Vector3f parentPivot = new Vector3f(0.1328125f, 0.28871094f, 0.116484374f);
			Vector3f pivotOffset = defaultMatrix.transformDirection(pivot, new Vector3f());
			defaultMatrix.m30(defaultMatrix.m30() + parentPivot.x - pivotOffset.x);
			defaultMatrix.m31(defaultMatrix.m31() + parentPivot.y - pivotOffset.y);
			defaultMatrix.m32(defaultMatrix.m32() + parentPivot.z - pivotOffset.z);

			var animationData = JsonParser.parseString("""
					{"clips":{"1":{"channels":{"transform":{"keys":[
					  {"time":0,"position":{"x":0.11,"y":0.117,"z":-0.003},
					   "rotation":{"x":-0.2625025,"y":-0.05939715,"z":0.44270132},
					   "scale":{"x":1,"y":1,"z":1}},
					  {"time":1,"position":{"x":0.11,"y":0.117,"z":-0.003},
					   "rotation":{"x":-0.46768485,"y":0.46104293,"z":0.44957405},
					   "scale":{"x":1,"y":1,"z":1}}
					]}}}}}
					""").getAsJsonObject();
			var nodeData = JsonParser.parseString("""
					{"pivotCustom":[0.003203125,0.11915794,0.14645313],
					 "defaultTransform":{"position":[0.11,0.116875,-0.003125],
					  "rotation":{"x":-0.26249752,"y":-0.05934119,"z":0.4426155},
					  "scale":[1,1,1]}}
					""").getAsJsonObject();
			var track = BDAnimationTransformTrack.from(
					animationData, "1", new Transformation(defaultMatrix), nodeData, parentPivot);

			Matrix4f frame = track.sample(1).getMatrixCopy();
			assertEquals(0.33288516f, frame.m30(), 0.0001f);
			assertEquals(0.36234125f, frame.m31(), 0.0001f);
			assertEquals(0.05489137f, frame.m32(), 0.0001f);
			assertEquals(0.80655825f, frame.m00(), 0.0001f);
			assertEquals(-0.38921106f, frame.m10(), 0.0001f);
			assertEquals(0.4449478f, frame.m20(), 0.0001f);
		}

		@Test
		@DisplayName("Keeps nested animated collections connected around custom pivots")
		void keepsNestedCollectionsConnectedAroundCustomPivots() {
			String json = """
					{"isCollection":true,"name":"Project","listAnim":[{"id":1,"name":"dance"}],
					 "children":[{"isCollection":true,"name":"Body",
					   "transforms":[1,0,0,0.1,0,1,0,0.1,0,0,1,0.1,0,0,0,1],
					   "pivotCustom":[0.1,0.2,0.3],
					   "defaultTransform":{"position":[0.2,0.3,0.4],"rotation":{"x":0,"y":0,"z":0},"scale":[1,1,1]},
					   "animationData":{"clips":{"1":{"channels":{"transform":{"keys":[
					     {"time":0,"position":{"x":0.2,"y":0.3,"z":0.4},"rotation":{"x":0,"y":0,"z":0},"scale":{"x":1,"y":1,"z":1}},
					     {"time":2,"position":{"x":0.2,"y":0.5,"z":0.4},"rotation":{"x":0.5,"y":0,"z":0},"scale":{"x":1,"y":1,"z":1}}
					   ]}}}}},
					   "children":[{"isCollection":true,"name":"Head",
					     "transforms":[1,0,0,0.04,0,1,0,0.18,0,0,1,0,0,0,0,1],
					     "pivotCustom":[0.01,0.02,0.03],
					     "defaultTransform":{"position":[0.05,0.2,0.03],"rotation":{"x":0,"y":0,"z":0},"scale":[1,1,1]},
					     "animationData":{"clips":{"1":{"channels":{"transform":{"keys":[
					       {"time":0,"position":{"x":0.05,"y":0.2,"z":0.03},"rotation":{"x":0,"y":0,"z":0},"scale":{"x":1,"y":1,"z":1}},
					       {"time":2,"position":{"x":0.05,"y":0.2,"z":0.03},"rotation":{"x":0,"y":0,"z":0},"scale":{"x":1,"y":1,"z":1}}
					     ]}}}}},
					     "children":[{"isBlockDisplay":true,"name":"minecraft:stone",
					       "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}]}]}]}
					""";

			BDModelEntity model = BDProjectInterpreter.fromJson(json);
			AbstractDisplayMeta metadata = (AbstractDisplayMeta) model.getEntityMeta();
			assertEquals(0.13, metadata.getTranslation().x(), 0.0001);
			assertEquals(0.26, metadata.getTranslation().y(), 0.0001);
			assertEquals(0.07, metadata.getTranslation().z(), 0.0001);

			model.playAnimation("dance");
			assertEquals(0.13, metadata.getTranslation().x(), 0.0001);
			assertEquals(0.26, metadata.getTranslation().y(), 0.0001);
			assertEquals(0.07, metadata.getTranslation().z(), 0.0001);
			for (int tick = 1; tick <= 4; tick++) model.tick(tick);
			assertEquals(0.13, metadata.getTranslation().x(), 0.0001);
			float[] animatedRotation = metadata.getLeftRotation();
			assertEquals((float) Math.sin(0.25), animatedRotation[0], 0.0001);
			assertEquals((float) Math.cos(0.25), animatedRotation[3], 0.0001);
		}

		@Test
		@DisplayName("Matches datapack rest pose for nested custom-pivot groups")
		void matchesDatapackRestPoseForNestedCustomPivots() {
			String json = """
					{"isCollection":true,"name":"Project","listAnim":[{"id":1,"name":"walk"}],
					 "children":[
					   {"isCollection":true,"name":"Head","pivotCustom":[0,0.5,0.5],
					    "defaultTransform":{"position":[0,0.5,0.5],"rotation":{"x":0,"y":0,"z":0},"scale":[1,1,1]},
					    "animationData":{"clips":{"1":{"channels":{"transform":{"keys":[
					      {"time":0,"channels":{"position":{"x":{"value":0},"y":{"value":0.5},"z":{"value":0.5}},
					        "rotation":{"x":{"value":0},"y":{"value":0},"z":{"value":0}},
					        "scale":{"x":{"value":1},"y":{"value":1},"z":{"value":1}}}},
					      {"time":1,"channels":{"position":{"x":{"value":0},"y":{"value":0.5},"z":{"value":0.5}},
					        "rotation":{"x":{"value":0},"y":{"value":-0.2617993878},"z":{"value":0}},
					        "scale":{"x":{"value":1},"y":{"value":1},"z":{"value":1}}}}
					    ]}}}}},
					    "children":[{"isBlockDisplay":true,"name":"minecraft:green_wool",
					      "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}]},
					   {"isCollection":true,"name":"Body","pivotCustom":[4,0.5,0.5],
					    "transforms":[1,0,0,-4,0,1,0,0,0,0,1,0,0,0,0,1],
					    "defaultTransform":{"position":[0,0.5,0.5],"rotation":{"x":0,"y":0,"z":0},"scale":[1,1,1]},
					    "animationData":{"clips":{"1":{"channels":{"transform":{"keys":[
					      {"time":0,"channels":{"position":{"x":{"value":0},"y":{"value":0.5},"z":{"value":0.5}},
					        "rotation":{"x":{"value":0},"y":{"value":0},"z":{"value":0}},
					        "scale":{"x":{"value":1},"y":{"value":1},"z":{"value":1}}}},
					      {"time":1,"channels":{"position":{"x":{"value":0},"y":{"value":0.5},"z":{"value":0.5}},
					        "rotation":{"x":{"value":0},"y":{"value":0},"z":{"value":-0.5235987756}},
					        "scale":{"x":{"value":1},"y":{"value":1},"z":{"value":1}}}}
					    ]}}}}},
					    "children":[{"isCollection":true,"name":"Segment","pivotCustom":[1,0.5,0.5],
					      "transforms":[1,0,0,3,0,1,0,0,0,0,1,0,0,0,0,1],
					      "defaultTransform":{"position":[0,0,0],"rotation":{"x":0,"y":0,"z":0},"scale":[1,1,1]},
					      "animationData":{"clips":{"1":{"channels":{"transform":{"keys":[]}}}}},
					      "children":[{"isBlockDisplay":true,"name":"minecraft:green_wool",
					        "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}]}]}
					   ]}
					""";

			List<BDModelEntitySchema> schemas = BDProjectInterpreter.getSchemaFromJson(json);
			assertEquals(2, schemas.size());
			assertEquals(0, schemas.get(0).getTransformation().getTranslationAsVec().x(), 0.0001);
			assertEquals(-1, schemas.get(1).getTransformation().getTranslationAsVec().x(), 0.0001);
			assertEquals(0, schemas.get(1).getTransformation().getTranslationAsVec().y(), 0.0001);
			assertEquals(0, schemas.get(1).getTransformation().getTranslationAsVec().z(), 0.0001);

			BDModelEntity model = new BDModelEntity(schemas);
			model.playAnimation("walk");
			var animated = model.getAnimationTransforms();
			assertEquals(0, animated.get(schemas.get(0)).getTranslationAsVec().x(), 0.0001);
			assertEquals(-1, animated.get(schemas.get(1)).getTranslationAsVec().x(), 0.0001);
			assertEquals(0, animated.get(schemas.get(1)).getTranslationAsVec().y(), 0.0001);
			assertEquals(0, animated.get(schemas.get(1)).getTranslationAsVec().z(), 0.0001);

			model.tick(1);
			model.tick(2);
			var frameTwo = model.getAnimationTransforms().get(schemas.get(1)).getMatrix();
			assertEquals(-1.1160254, frameTwo.m30(), 0.0001);
			assertEquals(0.5669873, frameTwo.m31(), 0.0001);
			assertEquals(0, frameTwo.m32(), 0.0001);
			assertEquals(0.8660254, frameTwo.m00(), 0.0001);
			assertEquals(-0.5, frameTwo.m01(), 0.0001);
			assertEquals(0.5, frameTwo.m10(), 0.0001);
		}

		@Test
		@DisplayName("Interpolates BDEngine shear channels as transform skews")
		void interpolatesAnimationShearChannels() {
			String json = """
					{"isCollection":true,"name":"Project","listAnim":[{"id":2,"name":"throwing"}],
					 "children":[{"isCollection":true,"name":"model",
					   "animationData":{"clips":{"2":{"channels":{"transform":{"keys":[
					     {"time":0,"channels":{"shear":{"xy":{"value":0},"xz":{"value":0},"yz":{"value":0}}}},
					     {"time":2,"channels":{"shear":{"xy":{"value":-0.5235987755982988},
					       "xz":{"value":0.17453292519943295},"yz":{"value":0.3490658503988659}}}}
					   ]}}}}},
					   "children":[{"isBlockDisplay":true,"name":"minecraft:stone",
					     "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}]}]}
					""";

			BDModelEntitySchema schema = BDProjectInterpreter.getSchemaFromJson(json).getFirst();
			var track = schema.getAnimationTracks().get("throwing").stream()
					.map(step -> step.track()).filter(java.util.Objects::nonNull).findFirst().orElseThrow();
			var halfway = track.sample(1).getMatrix();
			assertEquals((float) Math.tan(-Math.PI / 12), halfway.m10(), 0.0001f);
			assertEquals((float) Math.tan(Math.PI / 36), halfway.m20(), 0.0001f);
			assertEquals((float) Math.tan(Math.PI / 18), halfway.m21(), 0.0001f);

			BDModelEntity model = new BDModelEntity(schema);
			model.playAnimation("throwing");
			model.tick(1);
			model.tick(2);
			AbstractDisplayMeta metadata = (AbstractDisplayMeta) model.getEntityMeta();
			float[] left = metadata.getLeftRotation();
			float[] right = metadata.getRightRotation();
			var actual = new org.joml.Matrix4f()
					.translation((float) metadata.getTranslation().x(), (float) metadata.getTranslation().y(),
							(float) metadata.getTranslation().z())
					.rotate(new Quaternionf(left[0], left[1], left[2], left[3]))
					.scale((float) metadata.getScale().x(), (float) metadata.getScale().y(),
							(float) metadata.getScale().z())
					.rotate(new Quaternionf(right[0], right[1], right[2], right[3]));
			assertEquals(halfway.m10(), actual.m10(), 0.0001f);
			assertEquals(halfway.m20(), actual.m20(), 0.0001f);
			assertEquals(halfway.m21(), actual.m21(), 0.0001f);
		}

		@Test
		@DisplayName("Matches exported sprite transforms, including rotated sprites")
		void matchesExportedSpriteTransforms() {
			String json = """
					{"isCollection":true,"children":[
					  {"isTextDisplay":true,"isSprite":true,
					   "spriteState":{"atlas":"minecraft:gui","sprite":"minecraft:container/beacon/confirm"},
					   "transforms":[1,0,0,2.5,0,1,0,0.5,0,0,1,0,0,0,0,1]},
					  {"isTextDisplay":true,"isSprite":true,
					   "spriteState":{"atlas":"minecraft:blocks","sprite":"minecraft:block/water_still"},
					   "transforms":[1,0,0,3.5,0,0,1,0.0625,0,-1,0,-5.5,0,0,0,1]}
					]}
					""";

			List<BDModelEntitySchema> schemas = BDProjectInterpreter.getSchemaFromJson(json);

			assertEquals(new Vec(5, 5, 5), schemas.get(0).getTransformation().getScaleAsVec());
			assertEquals(new Vec(2.375, -0.25, 0), schemas.get(0).getTransformation().getTranslationAsVec());
			assertEquals(new Vec(5, 5, 5), schemas.get(1).getTransformation().getScaleAsVec());
			assertEquals(new Vec(3.375, 0.0625, -4.75), schemas.get(1).getTransformation().getTranslationAsVec());

			PassengerEntity sprite = PassengerEntity.createPassengerEntity(schemas.getFirst(), Vec.ONE, Vec.ZERO);
			TextDisplayMeta spriteMeta = (TextDisplayMeta) sprite.getEntityMeta();
			assertEquals(8, spriteMeta.getLineWidth());
			assertEquals(0, spriteMeta.getBackgroundColor());
			assertFalse(spriteMeta.isUseDefaultBackground());
			assertEquals((byte) 255, spriteMeta.getTextOpacity());
		}

		@Test
		@DisplayName("Calculates display culling bounds and allows manual overrides")
		void calculatesDisplayCullingBounds() {
			String json = """
					{"isCollection":true,"children":[
					  {"isBlockDisplay":true,"name":"minecraft:stone",
					   "nbt":"minecraft:stone",
					   "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]},
					  {"isBlockDisplay":true,"name":"minecraft:stone",
					   "nbt":"minecraft:stone",
					   "transforms":[1,0,0,10,0,1,0,4,0,0,1,0,0,0,0,1]}]}
					""";
			List<BDModelEntitySchema> schemas = BDProjectInterpreter.getSchemaFromJson(json);
			BDModelEntity model = new BDModelEntity(schemas);
			PassengerEntity display = PassengerEntity.createPassengerEntity(schemas.getFirst(), Vec.ONE, Vec.ZERO);

			assertEquals(1.0f, ((AbstractDisplayMeta) model.getEntityMeta()).getViewRange());
			assertEquals(1.0f, ((AbstractDisplayMeta) display.getEntityMeta()).getViewRange());
			assertEquals(23.0f, ((AbstractDisplayMeta) model.getEntityMeta()).getWidth());
			assertEquals(5.5f, ((AbstractDisplayMeta) model.getEntityMeta()).getHeight());

			model.setDisplayDimensions(0, 0.5f);
			model.setDisplayViewRange(2.5f);

			assertEquals(0.0f, ((AbstractDisplayMeta) model.getEntityMeta()).getWidth());
			assertEquals(0.5f, ((AbstractDisplayMeta) model.getEntityMeta()).getHeight());
			assertEquals(2.5f, ((AbstractDisplayMeta) model.getEntityMeta()).getViewRange());
		}

		@Test
		@DisplayName("Parses interaction, seat, particle, and marker nodes without display transforms")
		void parsesGameplayNodes() {
			String json = """
					{"isCollection":true,"name":"Project","children":[
					  {"isInteraction":true,"name":"Button","x":1,"y":2,"z":3,"width":2,"height":1,"oneTime":true,"activationButton":"left"},
					  {"isInteraction":true,"name":"Seat","x":4,"y":0,"z":0,"width":1,"height":1,"seat":true,"allowDismount":false},
					  {"isParticle":true,"name":"Fire","particle":"minecraft:flame","mode":"area","count":4,"speed":0.2,"x":5,"y":1,"z":0,"sx":2,"sy":2,"sz":2},
					  {"isMarker":true,"name":"Target","tag":"target","x":6,"y":0,"z":0}
					]}
					""";

			List<BDModelEntitySchema> schemas = BDProjectInterpreter.getSchemaFromJson(json);

			assertEquals(4, schemas.size());
			assertEquals(DisplayType.INTERACTION, schemas.get(0).getType());
			assertEquals(1, schemas.get(0).getTransformation().getTranslationAsVec().x());
			assertEquals(DisplayType.INTERACTION, schemas.get(1).getType());
			assertTrue(schemas.get(1).getSourceData().get("seat").getAsBoolean());
			assertFalse(schemas.get(1).getSourceData().get("allowDismount").getAsBoolean());
			assertEquals(DisplayType.PARTICLE, schemas.get(2).getType());
			assertEquals("minecraft:flame", schemas.get(2).getSourceData().get("particle").getAsString());
			assertEquals(DisplayType.MARKER, schemas.get(3).getType());
			assertEquals("target", schemas.get(3).getSourceData().get("tag").getAsString());
			BDModelEntity model = new BDModelEntity(schemas);
			assertNotNull(model);
			assertFalse(model.areDebugEntitiesVisible(DebugEntityType.HITBOX));
			assertFalse(model.areDebugEntitiesVisible(DebugEntityType.INTERACTION));
			assertFalse(model.areDebugEntitiesVisible(DebugEntityType.SEAT));
			assertFalse(model.areDebugEntitiesVisible(DebugEntityType.MARKER));
			assertFalse(model.areDebugEntitiesVisible(DebugEntityType.ALL));
			model.setDebugEntitiesVisible(DebugEntityType.HITBOX, true);
			assertTrue(model.areDebugEntitiesVisible(DebugEntityType.HITBOX));
		}
    	
        @Test
        @DisplayName("Should parse valid JSON with single project")
        void shouldParseSingleProject() {
           /*String json = """
                {
	                "isCollection":true,
	                "name":"Project",
	                "nbt":"",
	                "settings":
	                {
	                "defaultBrightness":false
	                },
	                "mainNBT":"",
	                "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
	                "children":[
            		{
		                "isBlockDisplay":true,
		                "name":"oak_log[axis=y]",
		                "brightness":{"sky":10,"block":5},
		                "emissiveIntensity":0,
		                "nbt":"",
		                "transforms":[0.9998476951563913,0,-0.01745240643728351,1,0,1,0,1,0.01745240643728351,0,0.9998476951563913,0,0,0,0,1]
	                },

	                {
		                "isTextDisplay":true,
		                "name":"abcd",
		                "options":
		                {
			                "color":"#FFFFFF",
			                "alpha":1,
			                "backgroundColor":"#000000",
			                "backgroundAlpha":1,
			                "bold":false,
			                "italic":false,
			                "underline":false,
			                "strikeThrough":false,
			                "obfuscated":false,
			                "lineLength":50,
			                "align":"center"
		                },
	            		"brightness":{"sky":15,"block":0},
	            		"nbt":"",
	            		"transforms":[0.8018452279175363,-0.5010485079004179,0.32556815445715676,-1.125,0.5699398868988617,0.4776670774922973,-0.6685825965441223,1,0.17947912354250867,0.7216540416368031,0.6685825965441221,0,0,0,0,1]
	                }],
	                "listAnim": [{
		                "id":1,
		                "name":"Default"
	                }],
            		"listSound": [{
		                "id":1,
		                "name":"Default",
		                "tick":2,
		                "tracks":[]
	                }]
                }
                """;*/
        	
            String json = """
                    {
    	                "isCollection":true,
    	                "name":"Project",
    	                "nbt":"",
    	                "settings":
    	                {
    	                "defaultBrightness":false
    	                },
    	                "mainNBT":"",
    	                "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
    	                "children":[
                		{
    		                "isBlockDisplay":true,
    		                "name":"oak_log[axis=y]",
    		                "brightness":{"sky":10,"block":5},
    		                "emissiveIntensity":0,
    		                "nbt":"",
    		                "transforms":[0.9998476951563913,0,-0.01745240643728351,1,0,1,0,1,0.01745240643728351,0,0.9998476951563913,0,0,0,0,1]
    	                },
        	            {
			                "isItemDisplay":true,
			                "name":"torchflower[display=none]",
			                "brightness":{"sky":15,"block":0},
			                "emissiveIntensity":0,
			                "nbt":"",
			                "tagHead":{"Value":""},
			                "textureValueList":[],
			                "transforms":[2.3,0,0,0.0625,0,5,0,0.5,0,0,0.5,0.5,0,0,0,1]
		                }
    	                ],
    	                "listAnim": [{
    		                "id":1,
    		                "name":"Default"
    	                }],
                		"listSound": [{
    		                "id":1,
    		                "name":"Default",
    		                "tick":2,
    		                "tracks":[]
    	                }]
                    }
                    """;
            
            List<BDModelEntitySchema> schemas = BDProjectInterpreter.getSchemaFromJson(json);
            assertNotNull(schemas, "Schemas should not be null");
            assertEquals(schemas.size(), 2, "Should have 2 schema (2 children)");
            
            BDModelEntitySchema schema0 = schemas.get(0);
            assertNotNull(schema0, "First Schema should not be null");
            assertTrue(schema0.getType() == DisplayType.BLOCK,  "First object should be block display");
            assertEquals(5, schema0.getBlockLight(), "Block light should be 5");
            assertEquals(10, schema0.getSkyLight(), "Sky light should be 10");
            assertEquals("oak_log[axis=y]", schema0.getDisplayContent(), "Name should match");
            assertEquals(null, schema0.getHeadTexture(), "Head texture should be null");
            assertEquals(1.0f, schema0.getWidth(), "Width should be 1.0f");
            assertEquals(1.0f, schema0.getHeight(), "Height should be 1.0f");
            assertEquals(new Vec(1.0f, 1.0f, 0.0f), schema0.getTransformation().getTranslationAsVec(), "Translation should match");
            assertEquals(new Quaternionf().rotateY((float) Math.toRadians(-1)), schema0.getTransformation().getLeftRotation(), "Left Rotation should match");
            assertEquals(new Vec(1.0f, 1.0f, 1.0f), schema0.getTransformation().getScaleAsVec(), "Scale should match");
            assertEquals(new Quaternionf().identity(), schema0.getTransformation().getRightRotation(), "Right Rotation should match");
            
            BDModelEntitySchema schema1 = schemas.get(1);
            assertNotNull(schema1, "Second Schema should not be null");
            assertTrue(schema1.getType() == DisplayType.ITEM, "Second object should be item display");
            assertEquals(0, schema1.getBlockLight(), "Block light should be 5");
            assertEquals(15, schema1.getSkyLight(), "Sky light should be 10");
            assertEquals("torchflower[display=none]", schema1.getDisplayContent(), "Name should match");
            assertEquals("", schema1.getHeadTexture(), "Head texture should be null");
            assertEquals(1.0f, schema1.getWidth(), "Width should be 1.0f");
            assertEquals(1.0f, schema1.getHeight(), "Height should be 1.0f");
            assertEquals(new Vec(0.0625f, 0.5f, 0.5f), schema1.getTransformation().getTranslationAsVec(), "Translation should match");
            assertEquals(new Quaternionf().identity(), schema1.getTransformation().getLeftRotation(), "Left Rotation should match");
            assertEquals(new Vec(2.3f, 5.0f, 0.5f), schema1.getTransformation().getScaleAsVec(), "Scale should match");
            assertEquals(new Quaternionf().identity(), schema1.getTransformation().getRightRotation(), "Right Rotation should match");
        }
        
        @Test
        @DisplayName("Should parse block display")
        void shouldParseBlockDisplay() {
        	
            String json = """
                    {
    	                "isCollection":true,
    	                "name":"Project",
    	                "nbt":"",
    	                "settings":
    	                {
    	                "defaultBrightness":false
    	                },
    	                "mainNBT":"",
    	                "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
    	                "children":[
                		{
    		                "isBlockDisplay":true,
    		                "name":"oak_log[axis=y]",
    		                "brightness":{"sky":10,"block":5},
    		                "emissiveIntensity":0,
    		                "nbt":"",
    		                "transforms":[0.9998476951563913,0,-0.01745240643728351,1,0,1,0,1,0.01745240643728351,0,0.9998476951563913,0,0,0,0,1]
    	                }
    	                ],
    	                "listAnim": [{
    		                "id":1,
    		                "name":"Default"
    	                }],
                		"listSound": [{
    		                "id":1,
    		                "name":"Default",
    		                "tick":2,
    		                "tracks":[]
    	                }]
                    }
                    """;
            
            List<BDModelEntitySchema> schemas = BDProjectInterpreter.getSchemaFromJson(json);
            assertNotNull(schemas, "Schemas should not be null");
            assertEquals(schemas.size(), 1, "Should have 1 schema (1 children)");
            
            BDModelEntitySchema schema0 = schemas.get(0);
            assertNotNull(schema0, "First Schema should not be null");
            assertTrue(schema0.getType() == DisplayType.BLOCK,  "Object should be block display");
            assertEquals(5, schema0.getBlockLight(), "Block light should be 5");
            assertEquals(10, schema0.getSkyLight(), "Sky light should be 10");
            assertEquals("oak_log[axis=y]", schema0.getDisplayContent(), "Name should match");
            assertEquals(null, schema0.getHeadTexture(), "Head texture should be null");
            assertEquals(1.0f, schema0.getWidth(), "Width should be 1.0f");
            assertEquals(1.0f, schema0.getHeight(), "Height should be 1.0f");
            assertEquals(new Vec(1, 1, 0), schema0.getTransformation().getTranslationAsVec(), "Translation should match");
            assertEquals(new Quaternionf().rotateY((float) Math.toRadians(-1)).normalize(), schema0.getTransformation().getLeftRotation(), "Left Rotation should match");
            assertEquals(new Vec(1, 1, 1), schema0.getTransformation().getScaleAsVec(), "Scale should match");
            assertEquals(new Quaternionf().identity(), schema0.getTransformation().getRightRotation(), "Right Rotation should match");
        }
        
        @Test
        @DisplayName("Should parse item display")
        void shouldParseItemDisplay() {
        	
            String json = """
                    {
    	                "isCollection":true,
    	                "name":"Project",
    	                "nbt":"",
    	                "settings":
    	                {
    	                "defaultBrightness":false
    	                },
    	                "mainNBT":"",
    	                "transforms":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],
    	                "children":[
		                {
			                "isItemDisplay":true,
			                "name":"torchflower[display=none]",
			                "brightness":{"sky":15,"block":0},
			                "emissiveIntensity":0,
			                "nbt":"",
			                "tagHead":{"Value":""},
			                "textureValueList":[],
			                "transforms":[2.3,0,0,0.0625,0,5,0,0.5,0,0,0.5,0.5,0,0,0,1]
		                }
    	                ],
    	                "listAnim": [{
    		                "id":1,
    		                "name":"Default"
    	                }],
                		"listSound": [{
    		                "id":1,
    		                "name":"Default",
    		                "tick":2,
    		                "tracks":[]
    	                }]
                    }
                    """;
            
            List<BDModelEntitySchema> schemas = BDProjectInterpreter.getSchemaFromJson(json);
            assertNotNull(schemas, "Schemas should not be null");
            assertEquals(schemas.size(), 1, "Should have 1 schema (1 children)");
            
            BDModelEntitySchema schema0 = schemas.get(0);
            assertNotNull(schema0, "Second Schema should not be null");
            assertTrue(schema0.getType() == DisplayType.ITEM, "Object should be item display");
            assertEquals(0, schema0.getBlockLight(), "Block light should be 5");
            assertEquals(15, schema0.getSkyLight(), "Sky light should be 10");
            assertEquals("torchflower[display=none]", schema0.getDisplayContent(), "Name should match");
            assertEquals("", schema0.getHeadTexture(), "Head texture should be null");
            assertEquals(1.0f, schema0.getWidth(), "Width should be 1.0f");
            assertEquals(1.0f, schema0.getHeight(), "Height should be 1.0f");
            assertEquals(new Vec(0.0625, 0.5, 0.5), schema0.getTransformation().getTranslationAsVec(), "Translation should match");
            assertEquals(new Quaternionf().identity(), schema0.getTransformation().getLeftRotation(), "Left Rotation should match");
            assertEquals(new Vec(2.3, 5, 0.5), schema0.getTransformation().getScaleAsVec(), "Scale should match");
            assertEquals(new Quaternionf().identity(), schema0.getTransformation().getRightRotation(), "Right Rotation should match");
        }
	}
	
	

}
