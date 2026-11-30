package io.github.skubiak0903.bdengine.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import io.github.skubiak0903.bdengine.math.Transformation;

public final class BDAnimationTransformTrack {
	private final List<Keyframe> keyframes;
	private final Vector3f pivot;
	private final Vector3f parentPivot;
	private final Transformation baselineCorrection;
	private final boolean legacyChannels;

	private BDAnimationTransformTrack(List<Keyframe> keyframes, Vector3f pivot, Vector3f parentPivot,
			Transformation defaultTransform, boolean legacyChannels) {
		this.keyframes = List.copyOf(keyframes);
		this.pivot = new Vector3f(pivot);
		this.parentPivot = new Vector3f(parentPivot);
		this.legacyChannels = legacyChannels;
		Transformation firstFrame = transformation(this.keyframes.getFirst());
		Transformation inverseFirstFrame = firstFrame.inverse();
		if (inverseFirstFrame == null) {
			if (!matches(firstFrame, defaultTransform)) {
				throw new IllegalArgumentException(
						"Cannot rebase a singular first BDEngine animation frame to a different default pose");
			}
			this.baselineCorrection = Transformation.identity();
		} else {
			this.baselineCorrection = defaultTransform.compose(inverseFirstFrame);
		}
	}

	public static BDAnimationTransformTrack from(JsonObject animationData, String clipId,
			Transformation defaultTransform, JsonObject nodeData, Vector3f parentPivot) {
		if (animationData == null || !animationData.has("clips")
				|| !animationData.get("clips").isJsonObject()) return null;
		JsonObject clips = animationData.getAsJsonObject("clips");
		if (!clips.has(clipId) || !clips.get(clipId).isJsonObject()) return null;
		JsonObject clip = clips.getAsJsonObject(clipId);
		if (!clip.has("channels") || !clip.get("channels").isJsonObject()) return null;
		JsonObject channels = clip.getAsJsonObject("channels");
		if (!channels.has("transform") || !channels.get("transform").isJsonObject()) return null;
		JsonObject transform = channels.getAsJsonObject("transform");
		if (!transform.has("keys") || !transform.get("keys").isJsonArray()) return null;

		JsonObject defaultValues = nodeData != null && nodeData.has("defaultTransform")
				&& nodeData.get("defaultTransform").isJsonObject()
				? nodeData.getAsJsonObject("defaultTransform") : null;
		Vector3f pivot = vectorArray(nodeData, "pivotCustom", new Vector3f());
		Vector3f basePosition = vectorArray(defaultValues, "position",
				new Vector3f(defaultTransform.getTranslation()));
		Vector3f baseRotation = new Vector3f();
		defaultTransform.getLeftRotation().getEulerAnglesXYZ(baseRotation);
		if (defaultValues != null) {
			baseRotation = vector(defaultValues, "rotation", baseRotation);
		}
		Vector3f baseScale = vectorArray(defaultValues, "scale", new Vector3f(defaultTransform.getScale()));
		Map<Double, Keyframe> sorted = new TreeMap<>();
		boolean legacyChannels = true;
		for (JsonElement element : transform.getAsJsonArray("keys")) {
			if (!element.isJsonObject()) continue;
			JsonObject key = element.getAsJsonObject();
			if (key.has("channels") && key.get("channels").isJsonObject()) {
				legacyChannels = false;
			}
			if (!key.has("time") || !key.get("time").isJsonPrimitive()) continue;
			double time;
			try {
				time = key.get("time").getAsDouble();
			} catch (RuntimeException exception) {
				continue;
			}
			if (!Double.isFinite(time)) continue;
			JsonObject values = key.has("channels") && key.get("channels").isJsonObject()
					? key.getAsJsonObject("channels") : key;
			Vector3f position = vector(values, "position", basePosition);
			Vector3f rotation = vector(values, "rotation", baseRotation);
			Vector3f scale = vector(values, "scale", baseScale);
			JsonObject baseShear = defaultValues != null && defaultValues.has("shear")
					&& defaultValues.get("shear").isJsonObject()
					? defaultValues.getAsJsonObject("shear") : new JsonObject();
			Vector3f shear = new Vector3f(
					(float) channelValue(values, "shear", "xy", channelValue(baseShear, "xy", 0)),
					(float) channelValue(values, "shear", "xz", channelValue(baseShear, "xz", 0)),
					(float) channelValue(values, "shear", "yz", channelValue(baseShear, "yz", 0)));
			double mirrorX = channelValue(values, "scale", "mirrorX", 0);
			if (mirrorX == 0 && defaultValues != null && defaultValues.has("mirrorX")) {
				mirrorX = value(defaultValues, "mirrorX", 0);
			}
			if (mirrorX != 0) scale.x = -Math.abs(scale.x);
			sorted.put(time, new Keyframe(time, position, rotation, scale, shear));
		}
		if (sorted.isEmpty()) return null;
		return new BDAnimationTransformTrack(new ArrayList<>(sorted.values()), pivot, parentPivot,
				defaultTransform, legacyChannels);
	}

	public static Transformation fromDefaultTransform(
			Transformation fallback, JsonObject nodeData, Vector3f parentPivot,
			boolean nestedAnimationChannels) {
		JsonObject defaults = nodeData != null && nodeData.has("defaultTransform")
				&& nodeData.get("defaultTransform").isJsonObject()
				? nodeData.getAsJsonObject("defaultTransform") : null;
		Vector3f pivot = vectorArray(nodeData, "pivotCustom", new Vector3f());
		if (nestedAnimationChannels && defaults != null) {
			Vector3f position = vectorArray(defaults, "position", new Vector3f(fallback.getTranslation()));
			Vector3f rotation = new Vector3f();
			fallback.getLeftRotation().getEulerAnglesXYZ(rotation);
			rotation = vector(defaults, "rotation", rotation);
			Vector3f scale = vectorArray(defaults, "scale", new Vector3f(fallback.getScale()));
			JsonObject defaultShear = defaults.has("shear") && defaults.get("shear").isJsonObject()
					? defaults.getAsJsonObject("shear") : new JsonObject();
			Vector3f shear = new Vector3f(
					(float) channelValue(defaultShear, "xy", 0),
					(float) channelValue(defaultShear, "xz", 0),
					(float) channelValue(defaultShear, "yz", 0));
			if (value(defaults, "mirrorX", 0) != 0) scale.x = -Math.abs(scale.x);
			return transformation(position, rotation, scale, shear, pivot, parentPivot);
		}

		Matrix4f matrix = fallback.getMatrixCopy();
		Vector3f pivotOffset = matrix.transformDirection(pivot);
		matrix.m30(matrix.m30() + parentPivot.x - pivotOffset.x);
		matrix.m31(matrix.m31() + parentPivot.y - pivotOffset.y);
		matrix.m32(matrix.m32() + parentPivot.z - pivotOffset.z);
		return new Transformation(matrix);
	}

	public double endTime() {
		return keyframes.getLast().time();
	}

	public Transformation sample(double time) {
		Keyframe first = keyframes.getFirst();
		if (time <= first.time()) return sample(first);
		Keyframe last = keyframes.getLast();
		if (time >= last.time()) return sample(last);

		for (int index = 1; index < keyframes.size(); index++) {
			Keyframe right = keyframes.get(index);
			if (time > right.time()) continue;
			Keyframe left = keyframes.get(index - 1);
			float alpha = (float) ((time - left.time()) / (right.time() - left.time()));
			Vector3f position = left.position().lerp(right.position(), alpha, new Vector3f());
			Vector3f rotation = left.rotation().lerp(right.rotation(), alpha, new Vector3f());
			Vector3f scale = left.scale().lerp(right.scale(), alpha, new Vector3f());
			Vector3f shear = left.shear().lerp(right.shear(), alpha, new Vector3f());
			return sample(new Keyframe(time, position, rotation, scale, shear));
		}
		return sample(last);
	}

	private Transformation sample(Keyframe keyframe) {
		Transformation frame = transformation(keyframe);
		Matrix4f matrix = baselineCorrection.compose(frame).getMatrixCopy();
		if (legacyChannels) {
			Vector3f firstPivotOffset = transformation(keyframes.getFirst()).getMatrixCopy()
					.transformDirection(pivot, new Vector3f());
			Vector3f framePivotOffset = frame.getMatrixCopy().transformDirection(pivot, new Vector3f());
			matrix.m30(matrix.m30() - framePivotOffset.x + firstPivotOffset.x);
			matrix.m31(matrix.m31() - framePivotOffset.y + firstPivotOffset.y);
			matrix.m32(matrix.m32() - framePivotOffset.z + firstPivotOffset.z);
		}
		return new Transformation(matrix);
	}

	private static Vector3f vector(JsonObject channels, String channel, Vector3f fallback) {
		Vector3f result = new Vector3f(fallback);
		if (!channels.has(channel) || !channels.get(channel).isJsonObject()) return result;
		JsonObject vector = channels.getAsJsonObject(channel);
		result.x = (float) channelValue(vector, "x", result.x);
		result.y = (float) channelValue(vector, "y", result.y);
		result.z = (float) channelValue(vector, "z", result.z);
		return result;
	}

	private static Vector3f vectorArray(JsonObject values, String channel, Vector3f fallback) {
		if (values == null || !values.has(channel) || !values.get(channel).isJsonArray()) return fallback;
		var array = values.getAsJsonArray(channel);
		if (array.size() < 3) return fallback;
		try {
			return new Vector3f(array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat());
		} catch (RuntimeException exception) {
			return fallback;
		}
	}

	private static double channelValue(JsonObject channels, String channel, double fallback) {
		return value(channels, channel, fallback);
	}

	private static double channelValue(JsonObject channels, String parent, String channel, double fallback) {
		JsonObject values = channels;
		if (parent != null) {
			if (!channels.has(parent) || !channels.get(parent).isJsonObject()) return fallback;
			values = channels.getAsJsonObject(parent);
		}
		return value(values, channel, fallback);
	}

	private static double value(JsonObject values, String channel, double fallback) {
		if (!values.has(channel)) return fallback;
		JsonElement element = values.get(channel);
		if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();
			if (!object.has("value")) return fallback;
			element = object.get("value");
		}
		if (!element.isJsonPrimitive()) return fallback;
		try {
			if (element.getAsJsonPrimitive().isBoolean()) return element.getAsBoolean() ? 1 : 0;
			double parsed = element.getAsDouble();
			return Double.isFinite(parsed) ? parsed : fallback;
		} catch (RuntimeException exception) {
			return fallback;
		}
	}

	private static Transformation transformation(Vector3f position, Vector3f rotation, Vector3f scale,
			Vector3f shear, Vector3f pivot, Vector3f parentPivot) {
		Matrix4f shearMatrix = new Matrix4f().identity()
				.m10((float) Math.tan(shear.x))
				.m20((float) Math.tan(shear.y))
				.m21((float) Math.tan(shear.z));
		return new Transformation(new Matrix4f().translation(new Vector3f(position).add(parentPivot))
				.rotateXYZ(rotation.x, rotation.y, rotation.z).mul(shearMatrix).scale(scale)
				.translate(-pivot.x, -pivot.y, -pivot.z));
	}

	private static boolean matches(Transformation first, Transformation second) {
		float[] firstValues = first.getMatrixCopy().get(new float[16]);
		float[] secondValues = second.getMatrixCopy().get(new float[16]);
		for (int index = 0; index < firstValues.length; index++) {
			if (Math.abs(firstValues[index] - secondValues[index]) > 1.0e-5f) return false;
		}
		return true;
	}

	private Transformation transformation(Keyframe keyframe) {
		return transformation(keyframe.position(), keyframe.rotation(), keyframe.scale(), keyframe.shear(),
				pivot, parentPivot);
	}

	private Transformation transformation(Vector3f position, Vector3f rotation, Vector3f scale, Vector3f shear) {
		return transformation(position, rotation, scale, shear, pivot, parentPivot);
	}

	private record Keyframe(double time, Vector3f position, Vector3f rotation, Vector3f scale, Vector3f shear) {}

	public record Step(Transformation defaultTransform, BDAnimationTransformTrack track) {
		public Transformation sample(double time) {
			return track == null ? defaultTransform : track.sample(time);
		}
	}
}
