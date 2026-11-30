package io.github.skubiak0903.bdengine.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

import com.google.gson.JsonObject;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.skubiak0903.bdengine.math.Transformation;
import io.github.skubiak0903.bdengine.utils.VecUtils;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.metadata.display.AbstractDisplayMeta;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;
import net.minestom.server.network.packet.server.play.ParticlePacket;
import net.minestom.server.network.packet.server.play.SetPassengersPacket;
import net.minestom.server.particle.Particle;
import net.kyori.adventure.key.Key;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Vec;

public class MultiEntityModelBehavior extends ModelBehavior {
	private static final Logger LOGGER = LoggerFactory.getLogger(MultiEntityModelBehavior.class);
	
	private final List<BDBaseModelEntity> waitingPassengersList;
	private final ConcurrentLinkedQueue<PassengerEntity> pendingDisplayPassengers = new ConcurrentLinkedQueue<>();
	private final List<AuxiliaryPart> auxiliaryParts = new ArrayList<>();
	private final List<BDModelEntitySchema> particleEmitters = new ArrayList<>();
	private final EnumMap<DebugEntityType, Boolean> debugVisibility = new EnumMap<>(DebugEntityType.class);
	private final java.util.IdentityHashMap<PassengerEntity, Vec> debugDisplaySizes = new java.util.IdentityHashMap<>();
	private final java.util.IdentityHashMap<PassengerEntity, Boolean> debugDisplayStates = new java.util.IdentityHashMap<>();
	private final java.util.IdentityHashMap<PassengerEntity, PassengerEntity> passengerAnchors = new java.util.IdentityHashMap<>();
	private final java.util.IdentityHashMap<PassengerEntity, BDModelEntitySchema> passengerSchemas =
			new java.util.IdentityHashMap<>();
	private final Map<PassengerEntity, Set<Player>> synchronizedPassengerViewers =
			Collections.synchronizedMap(new IdentityHashMap<>());
	
	private final BDBaseModelEntity entity;
	private volatile boolean auxiliaryPartsSpawned;
	
	
	public MultiEntityModelBehavior(BDBaseModelEntity entity, List<BDModelEntitySchema> entitySchemas) {
		this(entity, entitySchemas, Vec.ONE, Vec.ZERO);
	}
		
	public MultiEntityModelBehavior(BDBaseModelEntity entity, List<BDModelEntitySchema> entitySchemas, Vec initialScale, Vec initialTranslation) {
		if (entity		       == null) throw new IllegalArgumentException("entity cannot be null");
		if (entitySchemas      == null) throw new IllegalArgumentException("entitySchemas cannot be null");
		if (initialScale 	   == null) throw new IllegalArgumentException("initialScale cannot be null");
		if (initialTranslation == null) throw new IllegalArgumentException("initialTranslation cannot be null");
				
		
		List<BDBaseModelEntity> tempList = new ArrayList<>();
		for (var schema : entitySchemas) {
			if (schema.getType() == BDModelEntitySchema.DisplayType.PARTICLE) {
				particleEmitters.add(schema);
				continue;
			}
			BDModelEntity model = entity instanceof BDModelEntity bdModel ? bdModel : null;
			PassengerEntity passenger = PassengerEntity.createPassengerEntity(model, schema, initialScale, initialTranslation);
			tempList.add(passenger);
			passengerSchemas.put(passenger, schema);
			PassengerEntity attachmentAnchor = null;
			if (!passenger.isDisplayPart()) {
				DebugEntityType type = debugType(passenger);
				auxiliaryParts.add(new AuxiliaryPart(passenger, schema, type, false, false));
				if (passenger instanceof BDHitboxEntity || passenger instanceof BDInteractionEntity) {
					attachmentAnchor = createAuxiliaryAnchor(schema);
					tempList.add(attachmentAnchor);
					auxiliaryParts.add(new AuxiliaryPart(attachmentAnchor, schema, type, false, true));
					passengerAnchors.put(passenger, attachmentAnchor);
				}
				PassengerEntity debugDisplay = createDebugDisplay(schema, type);
				tempList.add(debugDisplay);
				auxiliaryParts.add(new AuxiliaryPart(debugDisplay, schema, type, true, false));
			}
			if (passenger instanceof BDInteractionEntity interaction && interaction.seatEntity() != null) {
				PassengerEntity seat = interaction.seatEntity();
				tempList.add(seat);
				auxiliaryParts.add(new AuxiliaryPart(seat, schema, DebugEntityType.SEAT, false, false));
				passengerAnchors.put(seat, attachmentAnchor);
				PassengerEntity debugDisplay = createDebugDisplay(schema, DebugEntityType.SEAT);
				tempList.add(debugDisplay);
				auxiliaryParts.add(new AuxiliaryPart(debugDisplay, schema, DebugEntityType.SEAT, true, false));
			}
		}
 		 		
 		
 		this.waitingPassengersList = new ArrayList<>(tempList);

		this.globalScale = initialScale;
		this.globalTranslation = initialTranslation;
		this.entity = entity;
		for (DebugEntityType type : List.of(DebugEntityType.HITBOX, DebugEntityType.INTERACTION,
				DebugEntityType.SEAT, DebugEntityType.MARKER)) {
			debugVisibility.put(type, false);
		}
	}
	

	@Override
	public CompletableFuture<Void> setInstance(Instance instance, Pos spawnPosition) {
		auxiliaryPartsSpawned = false;
		synchronizedPassengerViewers.clear();
		List<CompletableFuture<Void>> futures = new ArrayList<>();
		for (BDBaseModelEntity passenger : waitingPassengersList) {
			CompletableFuture<Void> future;
			if (passenger instanceof PassengerEntity part && !part.isDisplayPart()) {
				part.setSynchronizationTicks(1);
				AuxiliaryPart auxiliary = auxiliaryParts.stream()
						.filter(candidate -> candidate.entity() == part)
						.findFirst()
						.orElseThrow(() -> new IllegalStateException("Missing schema for auxiliary entity"));
				Pos initialPosition;
				if (auxiliary.debugType() == DebugEntityType.HITBOX) {
					initialPosition = hitboxAnchorPosition(auxiliary.schema());
				} else if (auxiliary.debugType() == DebugEntityType.SEAT
						&& !auxiliary.debugDisplay() && passengerAnchors.containsKey(part)) {
					initialPosition = seatPosition(auxiliary.schema());
				} else if (auxiliary.attachmentAnchor() || passengerAnchors.containsKey(part)) {
					initialPosition = auxiliaryAnchorPosition(auxiliary.schema());
				} else {
					initialPosition = positionFor(auxiliary.schema());
				}
				future = part.setInstance(instance, initialPosition);
			} else {
				future = passenger.setInstance(instance, spawnPosition)
						.thenRun(() -> pendingDisplayPassengers.add((PassengerEntity) passenger));
			}
			futures.add(future);
		}
		return CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
				.thenRun(() -> auxiliaryPartsSpawned = true);
	}

	@Override
	public void teleportCompleted() {
		updateAuxiliaryParts();
	}

	@Override
	public void tick() {
		PassengerEntity passenger;
		while ((passenger = pendingDisplayPassengers.poll()) != null) {
			entity.addPassenger(passenger);
		}
		attachAuxiliaryPassengers();
		for (BDModelEntitySchema emitter : particleEmitters) {
			int interval = Math.max(1, intValue(emitter.getSourceData(), "interval", 20));
			if (entity.getAliveTicks() % interval == 0) emitParticles(emitter);
		}
	}

	@Override
	public void applyAnimationTransforms(
			Map<BDModelEntitySchema, Transformation> transforms, int duration) {
		super.applyAnimationTransforms(transforms, duration);
		for (var entry : passengerSchemas.entrySet()) {
			PassengerEntity passenger = entry.getKey();
			if (passenger.isDisplayPart()) {
				applyDisplayTransformation(passenger, transformationFor(entry.getValue()), duration);
			}
		}
		updateAuxiliaryParts();
	}

	private void attachAuxiliaryPassengers() {
		if (!auxiliaryPartsSpawned || !entity.isActive()) return;
		updateAttachmentAnchorPositions();
		for (var entry : passengerAnchors.entrySet()) {
			PassengerEntity auxiliaryPassenger = entry.getKey();
			PassengerEntity anchor = entry.getValue();
			if (auxiliaryPassenger.isActive() && anchor.isActive() && auxiliaryPassenger.getVehicle() != anchor) {
				anchor.addPassenger(auxiliaryPassenger);
			}
		}
		updateAuxiliaryParts();
		for (var entry : passengerAnchors.entrySet()) {
			PassengerEntity auxiliaryPassenger = entry.getKey();
			PassengerEntity anchor = entry.getValue();
			if (auxiliaryPassenger.isActive() && anchor.isActive() && auxiliaryPassenger.getVehicle() == anchor) {
				synchronizePassengerViewers(auxiliaryPassenger, anchor);
			}
		}
	}

	private void synchronizePassengerViewers(PassengerEntity passenger, PassengerEntity anchor) {
		Set<Player> synchronizedViewers = synchronizedPassengerViewers.computeIfAbsent(passenger,
				_ -> Collections.newSetFromMap(new IdentityHashMap<>()));
		Set<Player> currentViewers = Collections.newSetFromMap(new IdentityHashMap<>());
		List<Player> viewersToSynchronize = new ArrayList<>();
		for (Player viewer : anchor.getViewers()) {
			if (passenger.isViewer(viewer)) {
				currentViewers.add(viewer);
				if (synchronizedViewers.add(viewer)) viewersToSynchronize.add(viewer);
			}
		}
		synchronizedViewers.retainAll(currentViewers);
		if (viewersToSynchronize.isEmpty()) return;

		SetPassengersPacket packet = new SetPassengersPacket(anchor.getEntityId(),
				anchor.getPassengers().stream().map(Entity::getEntityId).toList());
		for (Player viewer : viewersToSynchronize) viewer.sendPacket(packet);
		passenger.synchronizePositionForViewers();
	}

	@Override
	public void setDebugEntitiesVisible(DebugEntityType type, boolean visible) {
		if (type == DebugEntityType.ALL) {
			for (DebugEntityType debugType : List.of(DebugEntityType.HITBOX, DebugEntityType.INTERACTION,
					DebugEntityType.SEAT, DebugEntityType.MARKER)) {
				debugVisibility.put(debugType, visible);
			}
		} else {
			debugVisibility.put(type, visible);
		}
		for (AuxiliaryPart part : auxiliaryParts) {
			if (part.debugDisplay() && (type == DebugEntityType.ALL || part.debugType() == type)) {
				debugDisplayStates.remove(part.entity());
				setDebugVisibility(part, visible);
			}
		}
	}

	@Override
	public boolean areDebugEntitiesVisible(DebugEntityType type) {
		if (type == DebugEntityType.ALL) {
			return List.of(DebugEntityType.HITBOX, DebugEntityType.INTERACTION,
					DebugEntityType.SEAT, DebugEntityType.MARKER)
					.stream().allMatch(debugType -> debugVisibility.getOrDefault(debugType, false));
		}
		return debugVisibility.getOrDefault(type, false);
	}

	@Override
	public void setDisplayDimensions(float width, float height) {
		forEachModelDisplay(display -> display.editEntityMeta(AbstractDisplayMeta.class, meta -> {
			meta.setWidth(width);
			meta.setHeight(height);
		}));
	}

	@Override
	public void setDisplayViewRange(float viewRange) {
		forEachModelDisplay(display -> display.editEntityMeta(AbstractDisplayMeta.class,
				meta -> meta.setViewRange(viewRange)));
	}

	
	@Override
	public void remove(boolean permanent) {
		waitingPassengersList.forEach(BDBaseModelEntity::remove);
	}
	
	@Override
	public void setView(float yaw, float pitch) {
		forEachPassenger((passenger) -> {
			passenger.setView(yaw, pitch);
		});
		updateAuxiliaryParts();
	}
	

	/*@Override
	public void teleport(Pos position) {
		// do nothing -> teleporting this entity will cause all passengers to also teleport
	}*/
	
	
	/*
	 *  INTERPOLATION DURATION
	 */
	
	@Override
	public void setTransformationInterpolationDuration(int duration, boolean force) {
		if (!force && globalTransformationDuration == duration) return;
		
		globalTransformationDuration = duration;
		forEachPassengerAndSelf((target) -> {
			setEntityTransformationInterpolationDuration(target, duration);
		});
	}
	
	
	@Override
	public void setPosRotInterpolationDuration(int duration, boolean force) {
		if (!force && globalPosRotDuration == duration) return;
		
		globalPosRotDuration = duration;
		forEachPassengerAndSelf((target) -> {
			setEntityPosRotInterpolationDuration(target, duration);
		});
	}
	
	
	
	/*
	 * 	 SCALE
	 */
	
	@Override
	public void setModelScale(Vec newScale, int duration, boolean force) {
		if (!force && VecUtils.isSimilar(globalScale, newScale)) return; // skip if scale is similar
		
		this.globalScale = newScale;
	    this.globalTransformationDuration = duration; // no need to check if duration is the same
	    forEachPassenger((passenger) -> {
			applyDisplayTransformation(passenger, transformationFor(schemaFor(passenger)), duration);
	    });
		updateAuxiliaryParts();
	}
	
	
	/*
	 *  TRANSLATIONS
	 */

	@Override
	public void setModelTranslation(Vec newTranslation, int duration, boolean force) {
		if (!force && VecUtils.isSimilar(globalTranslation, newTranslation)) return;
		
		this.globalTranslation = newTranslation;
		this.globalTransformationDuration = duration;
		forEachPassenger((passenger) -> {
			applyDisplayTransformation(passenger, transformationFor(schemaFor(passenger)), duration);
	    });
		updateAuxiliaryParts();
	}
	
	
	
	
	/*
	 *  LERP ROTATIONS
	 */
	
	@Override
	public void setModelRotationLerp(Quaternionf newRotation, int duration, boolean force) {					
		if (!force && globalRotation.equals(newRotation, ROTATION_EPSILON)) return;
		
		cancelRotationTasks(globalRotation, false);
		
		this.globalRotation.set(newRotation);
		this.globalTransformationDuration = duration;
		
		applyRotationToAll(newRotation, duration);
		updateAuxiliaryParts();
	}
	
	
	
	
	
	/*
	 *  SLERP ROTATIONS
	 */
	
	@Override
	public void setModelRotationSlerp(Quaternionf newRotation, int duration, float stepFactor, boolean force) {
		internalSlerpRotation((nextRotation, stepDuration) -> {
			applyRotationToAll(nextRotation, stepDuration);
		}, newRotation, duration, stepFactor, force);
	}
	
	
	private void applyRotationToAll(Quaternionf rot, int dur) {
	    forEachPassenger(p -> setPassengerRotation(p, rot, dur));
	}
	
	
	private void setPassengerRotation(PassengerEntity entity, Quaternionf newRotation, int duration) {
		Transformation transform = transformationFor(schemaFor(entity));
		Vector3f baseTranslation = VecUtils.pointToJomlVec3(transform.getTranslationAsVec().mul(globalScale).add(globalTranslation));
		Quaternionf defLeftRot = new Quaternionf(transform.getLeftRotation());
		Quaternionf defRightRot = new Quaternionf(transform.getRightRotation());
		
		setEntityRotation(
				entity,
				baseTranslation, 
				defLeftRot, 
				defRightRot,
				newRotation, 
				duration
			);
	}
	
	
	
	@Override
	@Deprecated
	public void setLeftRotation(Quaternionf leftQuat, int duration) {
		forEachPassenger((passenger) -> {
			setEntityLeftRotation(passenger, leftQuat, duration);
		});
	}

	@Override
	@Deprecated
	public void setRightRotation(Quaternionf rightQuat, int duration) {
		forEachPassenger((passenger) -> {
			setEntityRightRotation(passenger, rightQuat, duration);
		});
	}
	
	
	
	
	
	
	/*
	 * Private methods
	 */
	
	private void forEachPassenger(Consumer<PassengerEntity> action) {
	    for (Entity entity : entity.getPassengers()) {
	        if (entity instanceof PassengerEntity passenger) {
	            if (passenger.isDisplayPart()) action.accept(passenger);
	        } else {
	        	LOGGER.warn("Unexpected passenger type: {}", entity.getClass().getSimpleName());
	        }
	    }
	}
	
	private void forEachPassengerAndSelf(Consumer<BDBaseModelEntity> action) {
		action.accept(entity);
	    forEachPassenger((passenger) -> action.accept(passenger));
	}

	private void forEachModelDisplay(Consumer<BDBaseModelEntity> action) {
		action.accept(entity);
		for (BDBaseModelEntity part : waitingPassengersList) {
			if (part instanceof PassengerEntity passenger && passenger.isDisplayPart()) action.accept(part);
		}
	}

	private void updateAuxiliaryParts() {
		if (!entity.isActive()) return;
		updateAttachmentAnchorPositions();
		for (AuxiliaryPart part : auxiliaryParts) {
			if (!part.entity().isActive()) continue;
			boolean anchoredPassenger = !part.debugDisplay() && passengerAnchors.containsKey(part.entity());
			if (part.attachmentAnchor()) continue;
			if (anchoredPassenger) {
				Pos passengerPosition = switch (part.debugType()) {
					case HITBOX -> hitboxAnchorPosition(part.schema());
					case SEAT -> seatPosition(part.schema());
					default -> auxiliaryAnchorPosition(part.schema());
				};
				part.entity().refreshPosition(passengerPosition);
			} else if (!anchoredPassenger) {
				part.entity().refreshPosition(positionFor(part.schema()));
			}
			if (part.debugDisplay()) {
				setDebugVisibility(part, debugVisibility.getOrDefault(part.debugType(), false));
				Vec size = debugSize(part);
				if (!size.equals(debugDisplaySizes.get(part.entity()))) {
					part.entity().editEntityMeta(BlockDisplayMeta.class, meta -> {
						meta.setScale(size);
						meta.setTranslation(new Vec(-size.x() * 0.5, -size.y() * 0.5, -size.z() * 0.5));
					});
					debugDisplaySizes.put(part.entity(), size);
				}
			} else if (part.entity() instanceof BDHitboxEntity hitbox) {
				Vec size = hitboxSize(part.schema());
				hitbox.updateHitbox(size.x(), size.y(), size.z(), size.x());
			} else if (part.entity() instanceof BDInteractionEntity interaction) {
				JsonObject data = part.schema().getSourceData();
				float width = (float) number(data, "width", 1)
						* (float) Math.max(Math.abs(globalScale.x()), Math.abs(globalScale.z()));
				float height = (float) number(data, "height", 1) * (float) Math.abs(globalScale.y());
				interaction.editEntityMeta(net.minestom.server.entity.metadata.other.InteractionMeta.class, meta -> {
					meta.setWidth(width);
					meta.setHeight(height);
				});
			}
		}
	}

	private void updateAttachmentAnchorPositions() {
		if (!entity.isActive()) return;
		for (AuxiliaryPart part : auxiliaryParts) {
			if (!part.attachmentAnchor() || !part.entity().isActive()) continue;
			Pos anchorPosition = part.debugType() == DebugEntityType.HITBOX
					? hitboxAnchorPosition(part.schema())
					: auxiliaryAnchorPosition(part.schema());
			part.entity().refreshPosition(anchorPosition);
		}
	}

	private void setDebugVisibility(AuxiliaryPart part, boolean visible) {
		if (java.util.Objects.equals(debugDisplayStates.get(part.entity()), visible)) return;
		part.entity().editEntityMeta(BlockDisplayMeta.class, meta -> {
			meta.setBlockState(visible ? debugBlock(part.debugType()) : Block.AIR);
			meta.setHasGlowingEffect(visible);
		});
		part.entity().setInvisible(!visible);
		debugDisplayStates.put(part.entity(), visible);
	}

	private static PassengerEntity createDebugDisplay(BDModelEntitySchema schema, DebugEntityType type) {
		PassengerEntity display = new PassengerEntity(EntityType.BLOCK_DISPLAY, schema.getTransformation(), false);
		display.editEntityMeta(BlockDisplayMeta.class, meta -> {
			meta.setBlockState(Block.AIR);
			meta.setHasGlowingEffect(false);
			meta.setTransformationInterpolationDuration(0);
		});
		display.setNoGravity(true);
		display.setHasPhysics(false);
		display.setInvisible(true);
		return display;
	}

	private static Block debugBlock(DebugEntityType type) {
		return switch (type) {
			case HITBOX -> Block.RED_STAINED_GLASS;
			case INTERACTION -> Block.LIME_STAINED_GLASS;
			case SEAT -> Block.BLUE_STAINED_GLASS;
			case MARKER, ALL -> Block.YELLOW_STAINED_GLASS;
		};
	}

	private static PassengerEntity createAuxiliaryAnchor(BDModelEntitySchema schema) {
		PassengerEntity anchor = new PassengerEntity(EntityType.BLOCK_DISPLAY, schema.getTransformation(), false);
		anchor.editEntityMeta(BlockDisplayMeta.class, meta -> meta.setBlockState(Block.AIR));
		anchor.setNoGravity(true);
		anchor.setHasPhysics(false);
		anchor.setInvisible(true);
		return anchor;
	}

	private Vec debugSize(AuxiliaryPart part) {
		if (part.debugType() == DebugEntityType.HITBOX) return hitboxSize(part.schema());
		JsonObject data = part.schema().getSourceData();
		if (part.debugType() == DebugEntityType.INTERACTION || part.debugType() == DebugEntityType.SEAT) {
			double width = number(data, "width", 1) * Math.max(
					Math.abs(globalScale.x()), Math.abs(globalScale.z()));
			double height = number(data, "height", 1) * Math.abs(globalScale.y());
			return new Vec(width, height, width);
		}
		return new Vec(0.25);
	}

	private Vec hitboxSize(BDModelEntitySchema schema) {
		double side = number(schema.getSourceData(), "s", 1);
		Vec scale = transformationFor(schema).getScaleAsVec();
		double uniformScale = Math.max(Math.abs(globalScale.x() * scale.x()),
				Math.max(Math.abs(globalScale.y() * scale.y()), Math.abs(globalScale.z() * scale.z())));
		double scaledSide = side * uniformScale;
		return new Vec(scaledSide, scaledSide, scaledSide);
	}

	private static DebugEntityType debugType(PassengerEntity passenger) {
		if (passenger instanceof BDHitboxEntity) return DebugEntityType.HITBOX;
		if (passenger instanceof BDInteractionEntity) return DebugEntityType.INTERACTION;
		return DebugEntityType.MARKER;
	}

	private Pos positionFor(BDModelEntitySchema schema) {
		return positionFor(schema, Vec.ZERO);
	}

	private Pos positionFor(BDModelEntitySchema schema, Vec localOffset) {
		Vector3f local = VecUtils.pointToJomlVec3(transformationFor(schema).getTranslationAsVec()
				.mul(globalScale).add(globalTranslation));
		local.sub(pivotPoint).rotate(globalRotation).add(pivotPoint);
		local.add(VecUtils.pointToJomlVec3(localOffset).rotate(globalRotation));
		Pos rootPosition = entity.getPosition();
		local.rotateY((float) Math.toRadians(-rootPosition.yaw()));
		return rootPosition.add(local.x, local.y, local.z);
	}

	private BDModelEntitySchema schemaFor(PassengerEntity passenger) {
		BDModelEntitySchema schema = passengerSchemas.get(passenger);
		if (schema == null) throw new IllegalStateException("Missing schema for display passenger");
		return schema;
	}

	private Pos auxiliaryAnchorPosition(BDModelEntitySchema schema) {
		double height = number(schema.getSourceData(), "height", 1) * Math.abs(globalScale.y());
		return positionFor(schema).add(0, -height * 0.5, 0);
	}

	private Pos seatPosition(BDModelEntitySchema schema) {
		return positionFor(schema);
	}

	private Pos hitboxAnchorPosition(BDModelEntitySchema schema) {
		double side = hitboxSize(schema).x();
		return positionFor(schema, new Vec(-0.5, -0.5 - side * 0.5, -0.5)).add(0.5, 0.5, 0.5);
	}

	private void emitParticles(BDModelEntitySchema schema) {
		JsonObject data = schema.getSourceData();
		String particleKey = data.has("particle") ? data.get("particle").getAsString() : "";
		Particle particle = Particle.fromKey(Key.key(particleKey));
		if (particle == null) throw new IllegalArgumentException("Unknown BDEngine particle: " + particleKey);
		Point position = positionFor(schema);

		boolean area = "area".equalsIgnoreCase(data.has("mode") ? data.get("mode").getAsString() : "");
		Point spread = area
				? new Vec(number(data, "sx", 0) * Math.abs(globalScale.x()) * 0.5,
						number(data, "sy", 0) * Math.abs(globalScale.y()) * 0.5,
						number(data, "sz", 0) * Math.abs(globalScale.z()) * 0.5)
				: Vec.ZERO;
		boolean force = data.has("force") && data.get("force").getAsBoolean();
		ParticlePacket packet = new ParticlePacket(particle, false, force, position, spread,
				(float) number(data, "speed", 0), intValue(data, "count", 1));
		for (Player viewer : entity.getViewers()) viewer.sendPacket(packet);
	}

	private static double number(JsonObject data, String key, double fallback) {
		return data != null && data.has(key) && data.get(key).isJsonPrimitive()
				? data.get(key).getAsDouble() : fallback;
	}

	private static int intValue(JsonObject data, String key, int fallback) {
		return data != null && data.has(key) && data.get(key).isJsonPrimitive()
				? data.get(key).getAsInt() : fallback;
	}

	private record AuxiliaryPart(PassengerEntity entity, BDModelEntitySchema schema, DebugEntityType debugType,
								 boolean debugDisplay, boolean attachmentAnchor) {}
}
