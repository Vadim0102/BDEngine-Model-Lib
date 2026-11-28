package io.github.skubiak0903.bdengine;

import static io.github.skubiak0903.bdengine.utils.VecAssert.assertEquals;
import static io.github.skubiak0903.bdengine.utils.QuaternionAssert.assertEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;

import org.joml.Quaternionf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import io.github.skubiak0903.bdengine.entity.BDModelEntity;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema.DisplayType;
import io.github.skubiak0903.bdengine.entity.DebugEntityType;
import io.github.skubiak0903.bdengine.entity.PassengerEntity;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.metadata.display.AbstractDisplayMeta;
import net.minestom.server.entity.metadata.display.TextDisplayMeta;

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
