package io.github.skubiak0903.bdengine.editing;

import com.google.gson.JsonObject;

/**
 * Backwards-compatible descriptive name for editing BDEngine project JSON.
 */
public final class BDProjectEditor {
	private BDProjectEditor() {}

	public static BDModelEditor fromJson(String json) {
		return BDModelEditor.fromJson(json);
	}

	public static BDModelEditor fromProject(JsonObject project) {
		return BDModelEditor.fromProject(project);
	}
}
