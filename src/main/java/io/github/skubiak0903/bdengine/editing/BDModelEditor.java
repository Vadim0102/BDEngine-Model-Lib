package io.github.skubiak0903.bdengine.editing;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4f;

import io.github.skubiak0903.bdengine.BDModelRegistry;
import io.github.skubiak0903.bdengine.BDProjectInterpreter;
import io.github.skubiak0903.bdengine.entity.BDModelEntity;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema;

public final class BDModelEditor {
	private final JsonArray root;

	private BDModelEditor(JsonArray root) {
		this.root = root;
	}

	public static JsonObject createNode(BDModelNodeType type, String nodeName, String content) {
		Objects.requireNonNull(type, "type");
		Objects.requireNonNull(nodeName, "nodeName");
		JsonObject node = new JsonObject();
		node.addProperty("objectName", nodeName);
		switch (type) {
			case BLOCK -> {
				node.addProperty("isBlockDisplay", true);
				node.addProperty("name", content == null ? "minecraft:stone" : content);
			}
			case ITEM -> {
				node.addProperty("isItemDisplay", true);
				node.addProperty("name", content == null ? "minecraft:stone" : content);
			}
			case TEXT -> {
				node.addProperty("isTextDisplay", true);
				node.addProperty("name", nodeName);
				JsonObject textState = new JsonObject();
				textState.addProperty("text", content == null ? nodeName : content);
				node.add("defaultTextState", textState);
			}
			case SPRITE -> {
				node.addProperty("isTextDisplay", true);
				node.addProperty("isSprite", true);
				node.addProperty("name", "");
				JsonObject spriteState = new JsonObject();
				spriteState.addProperty("atlas", "minecraft:gui");
				spriteState.addProperty("sprite", content == null ? "minecraft:missingno" : content);
				node.add("spriteState", spriteState);
			}
			case INTERACTION -> {
				node.addProperty("isInteraction", true);
				node.addProperty("name", nodeName);
				node.addProperty("width", 1.0);
				node.addProperty("height", 1.0);
			}
			case HITBOX -> {
				node.addProperty("isHitbox", true);
				node.addProperty("name", nodeName);
			}
			case PARTICLE -> {
				node.addProperty("isParticle", true);
				node.addProperty("name", nodeName);
				if (content != null) node.addProperty("particle", content);
			}
			case MARKER -> {
				node.addProperty("isMarker", true);
				node.addProperty("name", nodeName);
			}
		}
		JsonArray transforms = new JsonArray();
		for (int index = 0; index < 16; index++) transforms.add(index % 5 == 0 ? 1 : 0);
		node.add("transforms", transforms);
		return node;
	}

	public static BDModelEditor fromJson(String json) {
		if (json == null || json.isBlank()) throw new IllegalArgumentException("JSON cannot be null or empty");
		JsonElement parsed = JsonParser.parseString(json);
		JsonArray array;
		if (parsed.isJsonArray()) {
			array = parsed.getAsJsonArray();
		} else if (parsed.isJsonObject()) {
			array = new JsonArray();
			array.add(parsed.getAsJsonObject());
		} else {
			throw new IllegalArgumentException("Model JSON must contain an object or array");
		}
		return new BDModelEditor(array);
	}

	public static BDModelEditor fromProject(JsonObject project) {
		Objects.requireNonNull(project, "project");
		JsonArray array = new JsonArray();
		array.add(project.deepCopy());
		return new BDModelEditor(array);
	}

	public String toJson() {
		return root.toString();
	}

	public JsonObject getProject() {
		if (root.isEmpty()) return new JsonObject();
		return root.get(0).getAsJsonObject().deepCopy();
	}

	public JsonArray getRoot() {
		return root.deepCopy();
	}

	public List<BDModelNodeEditor> findByName(String name) {
		List<BDModelNodeEditor> matches = new ArrayList<>();
		for (JsonElement element : root) visit(element, new Matrix4f(), (node, parentTransform) -> {
			if (matchesName(node, name)) {
				matches.add(new BDModelNodeEditor(node, parentTransform));
			}
		});
		return matches;
	}

	public BDModelNodeEditor findFirst(String name) {
		for (JsonElement element : root) {
			BDModelNodeEditor match = findFirst(element, name, new Matrix4f());
			if (match != null) return match;
		}
		return null;
	}

	public List<BDModelNodeEditor> findAll(Predicate<JsonObject> predicate) {
		List<BDModelNodeEditor> matches = new ArrayList<>();
		for (JsonElement element : root) visit(element, new Matrix4f(), (node, parentTransform) -> {
			if (predicate.test(node)) matches.add(new BDModelNodeEditor(node, parentTransform));
		});
		return matches;
	}

	public BDModelEditor edit(String name, Consumer<BDModelNodeEditor> action) {
		for (BDModelNodeEditor node : findByName(name)) action.accept(node);
		return this;
	}

	public BDModelEditor editAll(Predicate<JsonObject> predicate, Consumer<BDModelNodeEditor> action) {
		for (BDModelNodeEditor node : findAll(predicate)) action.accept(node);
		return this;
	}

	public BDModelEditor replace(String name, JsonObject replacement) {
		return replaceNode(match -> matchesName(match, name), replacement);
	}

	public BDModelEditor replaceNode(Predicate<JsonObject> predicate, JsonObject replacement) {
		Objects.requireNonNull(replacement, "replacement");
		for (JsonElement element : root) replaceFirst(element, predicate, replacement);
		return this;
	}

	public BDModelEditor add(JsonObject node) {
		JsonObject project = getProject();
		JsonArray children = project.has("children") && project.get("children").isJsonArray()
				? project.getAsJsonArray("children") : new JsonArray();
		if (!project.has("children")) project.add("children", children);
		children.add(node.deepCopy());
		root.set(0, project);
		return this;
	}

	public BDModelEditor add(String json) {
		JsonElement parsed = JsonParser.parseString(json);
		if (!parsed.isJsonObject()) throw new IllegalArgumentException("Node JSON must be an object");
		return add(parsed.getAsJsonObject());
	}

	public BDModelEditor addTo(String groupName, JsonObject node) {
		BDModelNodeEditor group = findFirst(groupName);
		if (group == null) throw new IllegalArgumentException("Group not found: " + groupName);
		JsonObject source = group.source();
		JsonArray children = source.has("children") && source.get("children").isJsonArray()
				? source.getAsJsonArray("children") : new JsonArray();
		if (!source.has("children")) source.add("children", children);
		children.add(node.deepCopy());
		return this;
	}

	public BDModelEditor addTo(String groupName, String json) {
		JsonElement parsed = JsonParser.parseString(json);
		if (!parsed.isJsonObject()) throw new IllegalArgumentException("Node JSON must be an object");
		return addTo(groupName, parsed.getAsJsonObject());
	}

	public BDModelEditor remove(String name) {
		removeNodes(node -> matchesName(node, name));
		return this;
	}

	public BDModelEditor removeAll(Predicate<JsonObject> predicate) {
		removeNodes(predicate);
		return this;
	}

	public List<BDModelEntitySchema> toSchemas() {
		return BDProjectInterpreter.getSchemaFromJson(toJson());
	}

	public BDModelEntity toEntity() {
		return new BDModelEntity(toSchemas());
	}

	public void register(String identifier) {
		BDModelRegistry.register(identifier, toSchemas());
	}

	public void replaceRegistered(String identifier) {
		BDModelRegistry.replace(identifier, toSchemas());
	}

	private void visit(JsonElement element, Matrix4f parentTransform,
			java.util.function.BiConsumer<JsonObject, Matrix4f> visitor) {
		if (!element.isJsonObject()) return;
		JsonObject object = element.getAsJsonObject();
		visitor.accept(object, parentTransform);
		if (object.has("children") && object.get("children").isJsonArray()) {
			Matrix4f childParentTransform = new Matrix4f(parentTransform).mul(transformFrom(object));
			for (JsonElement child : object.getAsJsonArray("children")) {
				visit(child, childParentTransform, visitor);
			}
		}
	}

	private BDModelNodeEditor findFirst(JsonElement element, String name, Matrix4f parentTransform) {
		if (!element.isJsonObject()) return null;
		JsonObject object = element.getAsJsonObject();
		if (matchesName(object, name)) {
			return new BDModelNodeEditor(object, parentTransform);
		}
		if (object.has("children") && object.get("children").isJsonArray()) {
			Matrix4f childParentTransform = new Matrix4f(parentTransform).mul(transformFrom(object));
			for (JsonElement child : object.getAsJsonArray("children")) {
				BDModelNodeEditor match = findFirst(child, name, childParentTransform);
				if (match != null) return match;
			}
		}
		return null;
	}

	private static Matrix4f transformFrom(JsonObject node) {
		if (!node.has("transforms") || !node.get("transforms").isJsonArray()) return new Matrix4f();
		var values = node.getAsJsonArray("transforms");
		if (values.size() != 16) return new Matrix4f();
		Matrix4f transform = new Matrix4f();
		try {
			for (int row = 0; row < 4; row++) {
				for (int column = 0; column < 4; column++) {
					transform.set(column, row, values.get(row * 4 + column).getAsFloat());
				}
			}
			return transform;
		} catch (RuntimeException exception) {
			return new Matrix4f();
		}
	}

		private static boolean matchesName(JsonObject node, String name) {
			return (node.has("objectName") && name.equals(node.get("objectName").getAsString()))
					|| (node.has("name") && name.equals(node.get("name").getAsString()));
		}

	private void replaceFirst(JsonElement element, Predicate<JsonObject> predicate, JsonObject replacement) {
		if (!element.isJsonObject()) return;
		JsonObject object = element.getAsJsonObject();
		if (object.has("children") && object.get("children").isJsonArray()) {
			JsonArray children = object.getAsJsonArray("children");
			for (int i = 0; i < children.size(); i++) {
				if (children.get(i).isJsonObject()
						&& predicate.test(children.get(i).getAsJsonObject())) {
					children.set(i, replacement.deepCopy());
				} else {
					replaceFirst(children.get(i), predicate, replacement);
				}
			}
		}
	}

	private void removeNodes(Predicate<JsonObject> predicate) {
		for (JsonElement element : root) removeFrom(element, predicate);
	}

	private void removeFrom(JsonElement element, Predicate<JsonObject> predicate) {
		if (!element.isJsonObject()) return;
		JsonObject object = element.getAsJsonObject();
		if (!object.has("children") || !object.get("children").isJsonArray()) return;
		JsonArray children = object.getAsJsonArray("children");
		for (int i = children.size() - 1; i >= 0; i--) {
			if (!children.get(i).isJsonObject()) continue;
			JsonObject child = children.get(i).getAsJsonObject();
			if (predicate.test(child)) {
				children.remove(i);
			} else {
				removeFrom(child, predicate);
			}
		}
	}
}
