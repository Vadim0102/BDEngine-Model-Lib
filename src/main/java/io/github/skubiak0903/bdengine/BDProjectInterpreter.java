package io.github.skubiak0903.bdengine;

import java.io.StringReader;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import io.github.skubiak0903.bdengine.entity.BDModelEntity;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema;
import io.github.skubiak0903.bdengine.entity.BDAnimationTransformTrack;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema.DisplayType;
import io.github.skubiak0903.bdengine.exception.InterpretationException;
import io.github.skubiak0903.bdengine.math.Transformation;
import io.github.skubiak0903.bdengine.node.BDNode;
import io.github.skubiak0903.bdengine.node.BDNodeAdapter;
import io.github.skubiak0903.bdengine.node.BDObject;
import io.github.skubiak0903.bdengine.node.BDProject;

/**
 * Interpreter for converting BDEngine JSON into model.
 */
public class BDProjectInterpreter {
	private static final Logger LOGGER = LoggerFactory.getLogger(BDProjectInterpreter.class);
	private static final float SPRITE_SCALE_FACTOR = 5.0f;
	private static final float SPRITE_GLYPH_OFFSET_X = -0.125f;
	private static final float SPRITE_GLYPH_OFFSET_Y = -0.75f;
	
	private static final Gson GSON = new GsonBuilder()
		    .registerTypeAdapter(BDNode.class, new BDNodeAdapter())
		    .setStrictness(Strictness.LENIENT) // allow for comments, keys and values without quotes, etc.
		    .create();
	
	
	/**
	 * Parses BDEngine JSON and creates a {@link BDModelEntity}.
	 * Supports both single project and array of projects, but only first element will be processed.
	 * 
	 * @param jsonStr BDEngine model JSON string
	 * @return BDModelEntity instance
	 * @throws IllegalArgumentException if jsonStr is null or empty
	 * @throws RuntimeException if JSON parsing fails
	 */
	public static BDModelEntity fromJson(String jsonStr) {
		return new BDModelEntity(getSchemaFromJson(jsonStr));
	}
	
	
	/**
	 * Parses BDEngine JSON and creates a List of {@link BDModelEntitySchema}.
	 * Supports both single project and array of projects, but only first element will be processed.
	 * 
	 * @param jsonStr BDEngine model JSON string
	 * @return BDModelEntity instance
	 * @throws IllegalArgumentException if jsonStr is null or empty
	 * @throws RuntimeException if JSON parsing fails
	 */
	public static List<BDModelEntitySchema> getSchemaFromJson(String jsonStr) {
		if (jsonStr == null || jsonStr.trim().isEmpty()) throw new IllegalArgumentException("JSON string cannot be null or empty");
		
		List<BDProject> projectList = parseBDProject(jsonStr);
		if (projectList.isEmpty()) return List.of();
		
		if (projectList.size() > 1) {
		    LOGGER.warn("Model JSON contains {} project objects. Only the first one will be used as multiple projects are currently unsupported. "
		            + "If you have information about BDEngine's data structure, please report it at: "
		            + "https://github.com/Skubiak0903/BDEngine-Model-Lib/issues", projectList.size());
		}
					
		// use just first object. Idk how it looks with more project in a file, but the object is contained in array
		BDProject project = projectList.get(0);
		Map<String, String> animationNames = new LinkedHashMap<>();
		if (project.listAnim != null) {
			for (BDProject.BDAnim animation : project.listAnim) {
				if (animation.name != null && !animation.name.isBlank()) {
					animationNames.put(Integer.toString(animation.id), animation.name);
				}
			}
		}
		collectAnimationNames(project, animationNames);
		boolean nestedAnimationChannels = hasNestedAnimationChannels(project);

		return processNode(project, Transformation.identity(), Map.of(), new Vector3f(), animationNames,
				nestedAnimationChannels);
	}
	
	
	
	private static List<BDProject> parseBDProject(String jsonStr) {
		try (JsonReader reader = GSON.newJsonReader(new StringReader(jsonStr))) {
			JsonToken token = reader.peek();
			
			
			if (token == JsonToken.BEGIN_ARRAY) {
				// list
				Type listType = new TypeToken<List<BDProject>>(){}.getType();
				return GSON.fromJson(jsonStr, listType);
				
			} else if (token == JsonToken.BEGIN_OBJECT) {
				// Singular object
				return List.of(GSON.fromJson(jsonStr, BDProject.class));
				
			} else {
				throw new IllegalArgumentException("Unexpected JSON type: `" + token + "`. Model json should start with `{` or `[`.");
			}
			
		} catch (Exception e) {
			throw new RuntimeException("Failed to parse JSON! ", e);
		}
	}
	
	
	private static List<BDModelEntitySchema> processNode(BDNode node, Transformation parentTransform,
			Map<String, List<BDAnimationTransformTrack.Step>> parentAnimationTracks,
			Vector3f parentPivot, Map<String, String> animationNames, boolean nestedAnimationChannels) {
		List<BDModelEntitySchema> schemas = new ArrayList<>();
		if (node instanceof BDObject objectNode && !isSupportedNode(objectNode)) {
			LOGGER.warn("Skipping unsupported BDEngine node '{}'. Its source JSON remains available in the project file.",
					objectNode.name);
			return schemas;
		}

		Transformation localTransform;
		if (node.transforms != null) {
			localTransform = extractTransformation(node.transforms);
		} else if (node instanceof BDObject objectNode && isSupportedNode(objectNode)) {
			localTransform = new Transformation(new Matrix4f().translation(
					(float) number(objectNode.sourceData, "x", 0),
					(float) number(objectNode.sourceData, "y", 0),
					(float) number(objectNode.sourceData, "z", 0)));
		} else {
			localTransform = Transformation.identity();
		}
		Transformation animationDefaultTransform = localTransform;
		if (!animationNames.isEmpty() && hasAnimationData(node)) {
			animationDefaultTransform = applyAnimationPivot(
					localTransform, node, parentPivot, nestedAnimationChannels);
		}
		Transformation currentTransform = parentTransform.compose(animationDefaultTransform);
		Map<String, List<BDAnimationTransformTrack.Step>> currentAnimationTracks =
				appendAnimationTracks(parentAnimationTracks, node,
						animationDefaultTransform, parentPivot, animationNames);
		Vector3f currentPivot = pivot(node.sourceData);
		if (node instanceof BDObject objectNode && objectNode.isSprite) {
			Matrix4f spriteTransform = currentTransform.getMatrixCopy();
			Vector3f glyphOffset = spriteTransform.transformDirection(
					new Vector3f(SPRITE_GLYPH_OFFSET_X, SPRITE_GLYPH_OFFSET_Y, 0));
			spriteTransform.scale(SPRITE_SCALE_FACTOR);
			spriteTransform.m30(spriteTransform.m30() + glyphOffset.x);
			spriteTransform.m31(spriteTransform.m31() + glyphOffset.y);
			spriteTransform.m32(spriteTransform.m32() + glyphOffset.z);
			currentTransform = new Transformation(spriteTransform);
		}
	    
		switch (node) {
			case BDProject projectNode: {
				for (BDNode child : projectNode.children) {
					var childSchema = processNode(child, currentTransform, currentAnimationTracks,
							currentPivot, animationNames, nestedAnimationChannels);
					schemas.addAll(childSchema);
				}
				break;
			}
			case BDObject objectNode: {
				var schema = convertObjectToSchema(objectNode, currentTransform, currentAnimationTracks);
				if (schema != null) schemas.add(schema);
				return schemas;
			}
			default:
				throw new AssertionError("Unreachable");
		}
	    
	    return schemas;
	}
	
	private static BDModelEntitySchema convertObjectToSchema(BDObject node, Transformation transformation,
			Map<String, List<BDAnimationTransformTrack.Step>> animationTracks) {
        String nbt = node.nbt != null ? node.nbt : "";
        float width  = Float.valueOf(getNbtValue(nbt, "width", "1.0f"));
        float height = Float.valueOf(getNbtValue(nbt, "height", "1.0f"));
        
        
        int brightnessBlock = 0;
        int brightnessSky   = 15;
        
        if (node.brightness != null) {
        	brightnessBlock = node.brightness.block;
        	brightnessSky   = node.brightness.sky;
        }
        
        
        String headTexture = node.tagHead != null ?
        		node.tagHead.Value : null;
        
		JsonObject sourceData = node.sourceData != null ? node.sourceData.deepCopy() : new JsonObject();
		if (node.isSprite && sourceData.has("spriteState")
				&& sourceData.get("spriteState").isJsonObject()) {
			JsonObject spriteState = sourceData.getAsJsonObject("spriteState");
			if (spriteState.has("sprite")) {
				nbt = spriteState.get("sprite").getAsString();
			}
		} else if (node.isTextDisplay) {
			JsonObject textState = sourceData.has("defaultTextState")
					&& sourceData.get("defaultTextState").isJsonObject()
					? sourceData.getAsJsonObject("defaultTextState") : null;
			if (textState != null && textState.has("text") && textState.get("text").isJsonPrimitive()) {
				nbt = textState.get("text").getAsString();
			} else if (node.name != null) {
				nbt = node.name;
			}
		}
        
        // Type
        List<DisplayType> matches = new ArrayList<>();
        if (node.isBlockDisplay) matches.add(DisplayType.BLOCK);
        if (node.isItemDisplay)  matches.add(DisplayType.ITEM);
        if (node.isTextDisplay)  matches.add(DisplayType.TEXT);
		if (node.isInteraction)  matches.add(DisplayType.INTERACTION);
		if (node.isHitbox)       matches.add(DisplayType.HITBOX);
		if (node.isMarker)       matches.add(DisplayType.MARKER);
		if (node.isParticle)     matches.add(DisplayType.PARTICLE);

        if (matches.size() != 1) {
            throw new InterpretationException("Error in node '" + node.name + "': Found " + matches.size() + " types " + matches + ", but exactly 1 is required.");
        }

        DisplayType type = matches.get(0);
        
        

        return new BDModelEntitySchema(
        		type, 
        		transformation,
        		brightnessBlock, brightnessSky, width, height,
				node.isTextDisplay ? nbt : node.name, headTexture, node.objectName, sourceData, animationTracks);
  	}

	private static Map<String, List<BDAnimationTransformTrack.Step>> appendAnimationTracks(
			Map<String, List<BDAnimationTransformTrack.Step>> parentTracks, BDNode node,
			Transformation animationDefaultTransform,
			Vector3f parentPivot, Map<String, String> animationNames) {
		Map<String, List<BDAnimationTransformTrack.Step>> result = new LinkedHashMap<>();
		for (Map.Entry<String, String> animation : animationNames.entrySet()) {
			List<BDAnimationTransformTrack.Step> path = new ArrayList<>(
					parentTracks.getOrDefault(animation.getValue(), List.of()));
			BDAnimationTransformTrack track = node.sourceData != null
					&& node.sourceData.has("animationData")
					&& node.sourceData.get("animationData").isJsonObject()
					? BDAnimationTransformTrack.from(node.sourceData.getAsJsonObject("animationData"),
							animation.getKey(), animationDefaultTransform, node.sourceData, parentPivot) : null;
			path.add(new BDAnimationTransformTrack.Step(animationDefaultTransform, track));
			result.put(animation.getValue(), List.copyOf(path));
		}
		return Map.copyOf(result);
	}

	private static boolean hasAnimationData(BDNode node) {
		return node.sourceData != null && node.sourceData.has("animationData")
				&& node.sourceData.get("animationData").isJsonObject();
	}

	private static Transformation applyAnimationPivot(
			Transformation localTransform, BDNode node, Vector3f parentPivot,
			boolean nestedAnimationChannels) {
		return BDAnimationTransformTrack.fromDefaultTransform(
				localTransform, node.sourceData, parentPivot, nestedAnimationChannels);
	}

	private static boolean hasNestedAnimationChannels(BDNode node) {
		if (node.sourceData != null && node.sourceData.has("animationData")
				&& node.sourceData.get("animationData").isJsonObject()) {
			JsonObject animationData = node.sourceData.getAsJsonObject("animationData");
			if (animationData.has("clips") && animationData.get("clips").isJsonObject()) {
				for (var clipElement : animationData.getAsJsonObject("clips").entrySet()) {
					if (!clipElement.getValue().isJsonObject()) continue;
					JsonObject clip = clipElement.getValue().getAsJsonObject();
					if (!clip.has("channels") || !clip.get("channels").isJsonObject()) continue;
					JsonObject channels = clip.getAsJsonObject("channels");
					if (!channels.has("transform") || !channels.get("transform").isJsonObject()) continue;
					JsonObject transform = channels.getAsJsonObject("transform");
					if (!transform.has("keys") || !transform.get("keys").isJsonArray()) continue;
					for (var key : transform.getAsJsonArray("keys")) {
						if (key.isJsonObject() && key.getAsJsonObject().has("channels")
								&& key.getAsJsonObject().get("channels").isJsonObject()) return true;
					}
				}
			}
		}
		if (node instanceof BDProject project && project.children != null) {
			for (BDNode child : project.children) {
				if (hasNestedAnimationChannels(child)) return true;
			}
		}
		return false;
	}

	private static Vector3f pivot(JsonObject sourceData) {
		if (sourceData == null || !sourceData.has("pivotCustom")
				|| !sourceData.get("pivotCustom").isJsonArray()) return new Vector3f();
		var values = sourceData.getAsJsonArray("pivotCustom");
		if (values.size() < 3) return new Vector3f();
		try {
			return new Vector3f(values.get(0).getAsFloat(), values.get(1).getAsFloat(), values.get(2).getAsFloat());
		} catch (RuntimeException exception) {
			LOGGER.warn("Ignoring invalid pivotCustom in BDEngine node");
			return new Vector3f();
		}
	}

	private static void collectAnimationNames(BDNode node, Map<String, String> animationNames) {
		if (node.sourceData != null && node.sourceData.has("animationData")
				&& node.sourceData.get("animationData").isJsonObject()) {
			JsonObject animationData = node.sourceData.getAsJsonObject("animationData");
			if (animationData.has("clips") && animationData.get("clips").isJsonObject()) {
				for (String clipId : animationData.getAsJsonObject("clips").keySet()) {
					animationNames.putIfAbsent(clipId, clipId);
				}
			}
		}
		if (node instanceof BDProject project && project.children != null) {
			for (BDNode child : project.children) collectAnimationNames(child, animationNames);
		}
	}

	private static boolean isSupportedNode(BDObject node) {
		return node.isBlockDisplay || node.isItemDisplay || node.isTextDisplay
				|| node.isInteraction || node.isHitbox || node.isMarker || node.isParticle;
	}

	private static double number(JsonObject json, String key, double defaultValue) {
		if (json == null || !json.has(key) || !json.get(key).isJsonPrimitive()) return defaultValue;
		try {
			return json.get(key).getAsDouble();
		} catch (RuntimeException exception) {
			LOGGER.warn("Ignoring invalid numeric field '{}' in BDEngine node", key);
			return defaultValue;
		}
	}
	
	
	
	
	private static String getNbtValue(String input, String key, String def) {
        Pattern pattern = Pattern.compile(Pattern.quote(key) + ":([-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?)");
        Matcher matcher = pattern.matcher(input);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return def;
    }
	
	private static float[] listToFloatArray(List<Double> list) {
		if (list == null) return new float[0];
		
	    float[] result = new float[list.size()];
	    for (int i = 0; i < list.size(); i++) {
	    	Double value = list.get(i);
	        result[i] = value != null ? value.floatValue() : 0.0f;
	    }
	    return result;
	}
		
	private static Transformation extractTransformation(List<Double> list) {
		if (list == null) 	   throw new AssertionError("Transformation list cannot be null");
		if (list.size() != 16) throw new AssertionError("Transformation list size must be 16!");
		
		float[] rowMajor = listToFloatArray(list);
//		Matrix4f matrix = new Matrix4f().set(floatMatrix);
		
		Matrix4f colMajor = new Matrix4f();
		
		for (int row = 0; row < 4; row++) {
		    for (int col = 0; col < 4; col++) {
		        colMajor.set(col, row, rowMajor[row * 4 + col]);
		    }
		}
		
		return new Transformation(colMajor);
	}
	
	
}
