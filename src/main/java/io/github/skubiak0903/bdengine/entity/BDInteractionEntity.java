package io.github.skubiak0903.bdengine.entity;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonObject;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.entity.metadata.other.InteractionMeta;
import net.minestom.server.event.entity.EntityAttackEvent;
import net.minestom.server.event.player.PlayerEntityInteractEvent;
import net.minestom.server.event.player.PlayerInputEvent;
import net.minestom.server.instance.Instance;

final class BDInteractionEntity extends PassengerEntity {
	private static boolean listenersRegistered;
	private static final ConcurrentHashMap<PassengerEntity, BDInteractionEntity> SEAT_INTERACTIONS = new ConcurrentHashMap<>();

	private final BDModelEntity model;
	private final BDModelEntitySchema schema;
	private final AtomicBoolean consumed = new AtomicBoolean();
	private final boolean oneTime;
	private final boolean seat;
	private final String activationButton;
	private final float width;
	private final float height;
	private final PassengerEntity seatEntity;
	private final boolean allowDismount;

	BDInteractionEntity(BDModelEntity model, BDModelEntitySchema schema) {
		super(EntityType.INTERACTION, schema.getTransformation(), false);
		this.model = model;
		this.schema = schema;
		JsonObject data = schema.getSourceData();
		this.oneTime = data.has("oneTime") && data.get("oneTime").getAsBoolean();
		this.seat = data.has("seat") && data.get("seat").getAsBoolean();
		this.allowDismount = !data.has("allowDismount") || data.get("allowDismount").getAsBoolean();
		this.activationButton = data.has("activationButton")
				? data.get("activationButton").getAsString().toLowerCase() : "right";
		this.width = data.has("width") ? data.get("width").getAsFloat() : 1;
		this.height = data.has("height") ? data.get("height").getAsFloat() : 1;
		this.seatEntity = seat ? createSeatEntity(schema) : null;
		if (seatEntity != null) SEAT_INTERACTIONS.put(seatEntity, this);

		applySourceTags(this, schema);
		setHasPhysics(false);
		setNoGravity(true);
		setSilent(true);
		editEntityMeta(InteractionMeta.class, meta -> {
			meta.setWidth(width);
			meta.setHeight(height);
			meta.setResponse(true);
		});
	}

	PassengerEntity seatEntity() {
		return seatEntity;
	}

	@Override
	public CompletableFuture<Void> setInstance(Instance instance, Pos spawnPosition) {
		return super.setInstance(instance, spawnPosition).thenRun(BDInteractionEntity::registerListeners);
	}

	private void interact(Player player, PlayerHand hand, boolean attack) {
		if (!("both".equals(activationButton) || activationButton.equals(attack ? "left" : "right"))) return;
		if (oneTime && !consumed.compareAndSet(false, true)) return;

		model.handleInteraction(new BDModelInteraction(player, schema.getObjectName() == null
				? schema.getDisplayContent() : schema.getObjectName(), schema.getSourceData().deepCopy(), hand, attack));

		if (seat && !attack && player.getVehicle() == null && seatEntity != null) {
			seatEntity.addPassenger(player);
		}
	}

	static synchronized void registerListeners() {
		if (listenersRegistered) return;
		MinecraftServer.getGlobalEventHandler().addListener(PlayerEntityInteractEvent.class, event -> {
			if (event.getTarget() instanceof BDInteractionEntity interaction) {
				interaction.interact(event.getPlayer(), event.getHand(), false);
			}
		});
		MinecraftServer.getGlobalEventHandler().addListener(EntityAttackEvent.class, event -> {
			if (event.getEntity() instanceof Player player && event.getTarget() instanceof BDInteractionEntity interaction) {
				interaction.interact(player, null, true);
			}
		});
		MinecraftServer.getGlobalEventHandler().addListener(PlayerInputEvent.class, event -> {
			if (!event.hasPressedShiftKey()) return;
			Player player = event.getPlayer();
			Entity vehicle = player.getVehicle();
			if (vehicle == null) return;
			BDInteractionEntity interaction = SEAT_INTERACTIONS.get(vehicle);
			if (interaction == null || !interaction.allowDismount || !interaction.model.isSeatDismountAllowed()) return;
			interaction.seatEntity.removePassenger(player);
		});
		listenersRegistered = true;
	}

	private static PassengerEntity createSeatEntity(BDModelEntitySchema schema) {
		PassengerEntity seat = new PassengerEntity(EntityType.ITEM_DISPLAY, schema.getTransformation(), false);
		seat.editEntityMeta(net.minestom.server.entity.metadata.display.ItemDisplayMeta.class, meta -> {
			meta.setItemStack(net.minestom.server.item.ItemStack.of(net.minestom.server.item.Material.AIR));
			meta.setDisplayContext(net.minestom.server.entity.metadata.display.ItemDisplayMeta.DisplayContext.NONE);
		});
		seat.setHasPhysics(false);
		seat.setNoGravity(true);
		return seat;
	}
}
