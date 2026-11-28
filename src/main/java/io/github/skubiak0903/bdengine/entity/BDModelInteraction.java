package io.github.skubiak0903.bdengine.entity;

import com.google.gson.JsonObject;

import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;

/**
 * A click on a BDEngine interaction node.
 */
public record BDModelInteraction(
		Player player,
		String name,
		JsonObject data,
		PlayerHand hand,
		boolean attack) {
}
