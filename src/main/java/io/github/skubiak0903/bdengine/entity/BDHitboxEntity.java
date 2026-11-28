package io.github.skubiak0903.bdengine.entity;

import com.google.gson.JsonObject;

import java.util.concurrent.CompletableFuture;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.attribute.Attribute;
import net.minestom.server.entity.metadata.golem.ShulkerMeta;
import net.minestom.server.instance.Instance;
import net.minestom.server.network.packet.server.play.EntityAttributesPacket;
import net.minestom.server.utils.Direction;

final class BDHitboxEntity extends PassengerEntity {
	private final Map<UUID, Double> sentScales = new HashMap<>();

	BDHitboxEntity(BDModelEntitySchema schema) {
		super(EntityType.SHULKER, schema.getTransformation(), false);
		applySourceTags(this, schema);
		JsonObject data = schema.getSourceData();
		double size = data.has("s") ? data.get("s").getAsDouble() : 1;
		if (size <= 0) throw new IllegalArgumentException("Hitbox size must be greater than zero.");
		setBoundingBox(size, size, size);
		setInvisible(true);
		setNoGravity(true);
		setSilent(true);
		setHasPhysics(false);
		editEntityMeta(ShulkerMeta.class, meta -> meta.setAttachFace(Direction.DOWN));
	}

	@Override
	public CompletableFuture<Void> setInstance(Instance instance, Pos spawnPosition) {
		return super.setInstance(instance, spawnPosition).thenRun(BDInteractionEntity::registerListeners);
	}

	void updateHitbox(double width, double height, double depth, double scale) {
		setBoundingBox(width, height, depth);
		Set<UUID> currentViewers = new HashSet<>();
		for (Player viewer : getViewers()) {
			UUID uuid = viewer.getUuid();
			currentViewers.add(uuid);
			Double previousScale = sentScales.get(uuid);
			if (previousScale == null || Double.compare(previousScale, scale) != 0) {
				viewer.sendPacket(new EntityAttributesPacket(getEntityId(), java.util.List.of(
						new EntityAttributesPacket.Property(Attribute.SCALE, scale, java.util.List.of()))));
				sentScales.put(uuid, scale);
			}
		}
		sentScales.keySet().retainAll(currentViewers);
	}
}
