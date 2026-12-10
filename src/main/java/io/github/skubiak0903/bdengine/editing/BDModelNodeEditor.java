package io.github.skubiak0903.bdengine.editing;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.skubiak0903.bdengine.utils.MatrixUtils;

public final class BDModelNodeEditor {
	private final JsonObject node;
	private final Matrix4f parentTransform;

	BDModelNodeEditor(JsonObject node, Matrix4f parentTransform) {
		this.node = Objects.requireNonNull(node);
		this.parentTransform = new Matrix4f(Objects.requireNonNull(parentTransform));
	}

	public JsonObject source() {
		return node;
	}

	public BDModelNodeEditor setName(String name) {
		node.addProperty(node.has("objectName") ? "objectName" : "name", name);
		return this;
	}

	public BDModelNodeEditor setBlock(String blockName) {
		setType(BDModelNodeType.BLOCK);
		node.addProperty("name", blockName);
		return this;
	}

	public BDModelNodeEditor setType(BDModelNodeType type) {
		Objects.requireNonNull(type, "type");
		node.remove("isBlockDisplay");
		node.remove("isItemDisplay");
		node.remove("isTextDisplay");
		node.remove("isSprite");
		node.remove("isInteraction");
		node.remove("isHitbox");
		node.remove("isParticle");
		node.remove("isMarker");
		switch (type) {
			case BLOCK -> node.addProperty("isBlockDisplay", true);
			case ITEM -> node.addProperty("isItemDisplay", true);
			case TEXT -> {
				node.addProperty("isTextDisplay", true);
				if (!node.has("defaultTextState")) {
					JsonObject state = new JsonObject();
					state.addProperty("text", node.has("name") ? node.get("name").getAsString() : "");
					node.add("defaultTextState", state);
				}
			}
			case SPRITE -> {
				node.addProperty("isTextDisplay", true);
				node.addProperty("isSprite", true);
				if (!node.has("spriteState")) {
					JsonObject state = new JsonObject();
					state.addProperty("atlas", "minecraft:gui");
					state.addProperty("sprite", "minecraft:missingno");
					node.add("spriteState", state);
				}
			}
			case INTERACTION -> {
				node.addProperty("isInteraction", true);
				if (!node.has("width")) node.addProperty("width", 1.0);
				if (!node.has("height")) node.addProperty("height", 1.0);
			}
			case HITBOX -> node.addProperty("isHitbox", true);
			case PARTICLE -> node.addProperty("isParticle", true);
			case MARKER -> node.addProperty("isMarker", true);
		}
		return this;
	}

	public BDModelNodeEditor setField(String name, String value) {
		node.addProperty(name, value);
		return this;
	}

	public BDModelNodeEditor setField(String name, Number value) {
		node.addProperty(name, value);
		return this;
	}

	public BDModelNodeEditor setField(String name, boolean value) {
		node.addProperty(name, value);
		return this;
	}

	public BDModelNodeEditor setField(String name, JsonObject value) {
		return setField(name, (JsonElement) value);
	}

	public BDModelNodeEditor setField(String name, JsonElement value) {
		node.add(name, Objects.requireNonNull(value, "value").deepCopy());
		return this;
	}

	public BDModelNodeEditor removeField(String name) {
		node.remove(name);
		return this;
	}

	public BDModelNodeEditor setPivot(double x, double y, double z) {
		JsonArray pivot = new JsonArray();
		pivot.add(x);
		pivot.add(y);
		pivot.add(z);
		node.add("pivotCustom", pivot);
		return this;
	}

	public BDModelNodeEditor setTransform(Matrix4fc transform) {
		Matrix4fc copy = Objects.requireNonNull(transform);
		JsonArray values = new JsonArray();
		for (int row = 0; row < 4; row++) {
			for (int column = 0; column < 4; column++) {
				values.add(copy.get(column, row));
			}
		}
		node.add("transforms", values);
		return this;
	}

	public BDModelNodeEditor translate(double x, double y, double z) {
		return translate(x, y, z, BDModelAxis.LOCAL);
	}

	public BDModelNodeEditor translate(double x, double y, double z, BDModelAxis axis) {
		Matrix4f delta = new Matrix4f().translation((float) x, (float) y, (float) z);
		return apply(delta, axis);
	}

	public BDModelNodeEditor setTranslation(double x, double y, double z) {
		Matrix4f current = getTransform();
		current.m30((float) x);
		current.m31((float) y);
		current.m32((float) z);
		return setTransform(current);
	}

	public BDModelNodeEditor scale(double x, double y, double z) {
		return scale(x, y, z, BDModelAxis.LOCAL);
	}

	public BDModelNodeEditor scale(double x, double y, double z, BDModelAxis axis) {
		Matrix4f delta = new Matrix4f().scale((float) x, (float) y, (float) z);
		return apply(delta, axis);
	}

	public BDModelNodeEditor setScale(double x, double y, double z) {
		Matrix4f current = getTransform();
		float scaleFactor = 1.0f / current.m33();
		MatrixUtils.SVDDecomposition decomposition =
				MatrixUtils.svdDecompose(new Matrix3f(current).scale(scaleFactor));
		Matrix4f replacement = new Matrix4f()
				.translation(current.getTranslation(new Vector3f()))
				.rotate(decomposition.leftRotation())
				.scale((float) x, (float) y, (float) z)
				.rotate(decomposition.rightRotation());
		return setTransform(keepPivotFixed(current, replacement));
	}

	public BDModelNodeEditor rotate(Quaternionf rotation) {
		return rotate(rotation, BDModelAxis.LOCAL);
	}

	public BDModelNodeEditor rotate(Quaternionf rotation, BDModelAxis axis) {
		return apply(new Matrix4f().rotate(Objects.requireNonNull(rotation)), axis);
	}

	public BDModelNodeEditor setRotation(Quaternionf rotation) {
		Objects.requireNonNull(rotation);
		Matrix4f current = getTransform();
		float scaleFactor = 1.0f / current.m33();
		MatrixUtils.SVDDecomposition decomposition =
				MatrixUtils.svdDecompose(new Matrix3f(current).scale(scaleFactor));
		Matrix4f replacement = new Matrix4f()
				.translation(current.getTranslation(new Vector3f()))
				.rotate(rotation)
				.scale(decomposition.scale())
				.rotate(decomposition.rightRotation());
		return setTransform(keepPivotFixed(current, replacement));
	}

	public BDModelNodeEditor setRotationDegrees(double x, double y, double z) {
		return setRotation(new Quaternionf().rotationXYZ(
				(float) Math.toRadians(x),
				(float) Math.toRadians(y),
				(float) Math.toRadians(z)));
	}

	public BDModelNodeEditor rotateDegrees(double x, double y, double z) {
		return rotateDegrees(x, y, z, BDModelAxis.LOCAL);
	}

	public BDModelNodeEditor rotateDegrees(double x, double y, double z, BDModelAxis axis) {
		Quaternionf rotation = new Quaternionf().rotationXYZ(
				(float) Math.toRadians(x),
				(float) Math.toRadians(y),
				(float) Math.toRadians(z));
		return rotate(rotation, axis);
	}

	public BDModelNodeEditor rotateRadians(double x, double y, double z) {
		return rotateRadians(x, y, z, BDModelAxis.LOCAL);
	}

	public BDModelNodeEditor rotateRadians(double x, double y, double z, BDModelAxis axis) {
		Quaternionf rotation = new Quaternionf().rotationXYZ((float) x, (float) y, (float) z);
		return rotate(rotation, axis);
	}

	public BDModelNodeEditor shear(double xy, double xz, double yz) {
		return shear(xy, xz, yz, BDModelAxis.LOCAL);
	}

	public BDModelNodeEditor shear(double xy, double xz, double yz, BDModelAxis axis) {
		Matrix4f delta = new Matrix4f()
				.setColumn(1, new org.joml.Vector4f((float) xy, 1, 0, 0))
				.setColumn(2, new org.joml.Vector4f((float) xz, (float) yz, 1, 0));
		return apply(delta, axis);
	}

	public BDModelNodeEditor replaceWith(JsonObject replacement) {
		List<String> keys = new ArrayList<>(node.keySet());
		keys.forEach(node::remove);
		replacement.entrySet().forEach(entry -> node.add(entry.getKey(), entry.getValue().deepCopy()));
		return this;
	}

	public Matrix4f getTransform() {
		if (!node.has("transforms") || !node.get("transforms").isJsonArray()) {
			return new Matrix4f();
		}
		JsonArray values = node.getAsJsonArray("transforms");
		if (values.size() != 16) return new Matrix4f();
		Matrix4f result = new Matrix4f();
		for (int row = 0; row < 4; row++) {
			for (int column = 0; column < 4; column++) {
				result.set(column, row, values.get(row * 4 + column).getAsFloat());
			}
		}
		return result;
	}

	private BDModelNodeEditor apply(Matrix4f delta, BDModelAxis axis) {
		Objects.requireNonNull(axis, "axis");
		Matrix4f current = getTransform();
		Vector3f pivot = getPivot();
		if (axis == BDModelAxis.WORLD) {
			Matrix4f world = new Matrix4f(parentTransform).mul(current);
			Vector3f worldPivot = world.transformPosition(new Vector3f(pivot));
			Matrix4f pivotedDelta = new Matrix4f()
					.translate(worldPivot)
					.mul(delta)
					.translate(-worldPivot.x, -worldPivot.y, -worldPivot.z);
			Matrix4f inverseParent = new Matrix4f(parentTransform).invert();
			if (!inverseParent.isFinite()) {
				throw new IllegalStateException("Cannot apply world-axis transform below a singular parent transform.");
			}
			current = inverseParent.mul(pivotedDelta.mul(world));
		} else {
			Matrix4f pivotedDelta = new Matrix4f()
					.translate(pivot)
					.mul(delta)
					.translate(-pivot.x, -pivot.y, -pivot.z);
			current.mul(pivotedDelta);
		}
		return setTransform(current);
	}

	private Vector3f getPivot() {
		if (!node.has("pivotCustom") || !node.get("pivotCustom").isJsonArray()) return new Vector3f();
		JsonArray pivot = node.getAsJsonArray("pivotCustom");
		if (pivot.size() < 3) return new Vector3f();
		try {
			return new Vector3f(pivot.get(0).getAsFloat(), pivot.get(1).getAsFloat(), pivot.get(2).getAsFloat());
		} catch (RuntimeException exception) {
			return new Vector3f();
		}
	}

	private Matrix4f keepPivotFixed(Matrix4f current, Matrix4f replacement) {
		Vector3f pivot = getPivot();
		Vector3f originalPivotPosition = current.transformPosition(new Vector3f(pivot));
		Vector3f replacementPivotOffset = replacement.transformDirection(new Vector3f(pivot));
		Vector3f translation = originalPivotPosition.sub(replacementPivotOffset);
		replacement.m30(translation.x);
		replacement.m31(translation.y);
		replacement.m32(translation.z);
		return replacement;
	}
}
