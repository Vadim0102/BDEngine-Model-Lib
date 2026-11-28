package io.github.skubiak0903.bdengine.entity;

import java.util.List;

import org.joml.Quaternionf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.skubiak0903.bdengine.math.Transformation;
import io.github.skubiak0903.bdengine.utils.MatrixUtils;
import lombok.Getter;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.object.ObjectContents;
import net.minestom.server.component.DataComponents;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.PlayerSkin;
import net.minestom.server.entity.metadata.display.AbstractDisplayMeta;
import net.minestom.server.entity.metadata.display.AbstractDisplayMeta.BillboardConstraints;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.entity.metadata.display.ItemDisplayMeta;
import net.minestom.server.entity.metadata.display.ItemDisplayMeta.DisplayContext;
import net.minestom.server.entity.metadata.display.TextDisplayMeta;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.network.player.ResolvableProfile;
import net.minestom.server.tag.Tag;

@Getter
public class PassengerEntity extends BDBaseModelEntity {
	private static final Logger LOGGER = LoggerFactory.getLogger(PassengerEntity.class);
	public static final Tag<String> SOURCE_JSON_TAG = Tag.String("bdengine:source");
	public static final Tag<String> OBJECT_NAME_TAG = Tag.String("bdengine:object_name");
	public static final Tag<String> CUSTOM_TAG = Tag.String("bdengine:tag");
	
	private final Transformation defTransform;
	private final boolean displayPart;
		
	public PassengerEntity(EntityType entityType) {
		this(entityType, Transformation.identity());
	}
	
	public PassengerEntity(EntityType entityType, Transformation transformation) {
		this(entityType, transformation, true);
	}

	PassengerEntity(EntityType entityType, Transformation transformation, boolean displayPart) {
		super(entityType);
		
		this.defTransform = transformation;
		this.displayPart = displayPart;
		
		setAutoViewable(true);
		setAutoViewEntities(false);
		if (displayPart) {
			editEntityMeta(AbstractDisplayMeta.class, meta -> {
				meta.setWidth(1);
				meta.setHeight(1);
				meta.setViewRange(BDModelEntity.DEFAULT_DISPLAY_VIEW_RANGE);
			});
		}
	}

	public boolean isDisplayPart() {
		return displayPart;
	}

	void synchronizePositionForViewers() {
		synchronizePosition();
	}
	
	
	@Override
	public void tick(long time) {
		// do nothing
	}
	
	
	
	/*
	 *  static
	 */
	
	public static PassengerEntity createPassengerEntity(BDModelEntitySchema schema, Vec initialScale, Vec initialTranslation) {
		return createPassengerEntity(null, schema, initialScale, initialTranslation);
	}

	static PassengerEntity createPassengerEntity(BDModelEntity model, BDModelEntitySchema schema,
			Vec initialScale, Vec initialTranslation) {
		EntityType type = schema.getType().getEntityType();
		Transformation transformation = schema.getTransformation();

		if (schema.getType() == BDModelEntitySchema.DisplayType.PARTICLE) {
			throw new IllegalArgumentException("Particle nodes are emitters, not entities.");
		}
		if (schema.getType() == BDModelEntitySchema.DisplayType.INTERACTION) {
			if (model == null) throw new IllegalArgumentException("Interaction nodes require a model owner.");
			return new BDInteractionEntity(model, schema);
		}
		if (schema.getType() == BDModelEntitySchema.DisplayType.HITBOX) {
			return new BDHitboxEntity(schema);
		}
		if (schema.getType() == BDModelEntitySchema.DisplayType.MARKER) {
			PassengerEntity marker = new PassengerEntity(EntityType.MARKER, transformation, false);
			applySourceTags(marker, schema);
			return marker;
		}

		PassengerEntity entity = new PassengerEntity(type, transformation);
		applySourceTags(entity, schema);

		setupEntity(entity, schema, initialScale, initialTranslation); // manipulates on entity variable

		return entity;		
	}

	static void applySourceTags(PassengerEntity entity, BDModelEntitySchema schema) {
		entity.tagHandler().setTag(SOURCE_JSON_TAG, schema.getSourceData().toString());
		if (schema.getObjectName() != null) {
			entity.tagHandler().setTag(OBJECT_NAME_TAG, schema.getObjectName());
		}
		if (schema.getSourceData().has("tag")) {
			var tag = schema.getSourceData().get("tag");
			entity.tagHandler().setTag(CUSTOM_TAG,
					tag.isJsonPrimitive() ? tag.getAsString() : tag.toString());
		}
		if (schema.getObjectName() != null && !schema.getObjectName().isBlank()) {
			entity.set(DataComponents.CUSTOM_NAME, Component.text(schema.getObjectName()));
		} else if (schema.getType() != BDModelEntitySchema.DisplayType.BLOCK
				&& schema.getType() != BDModelEntitySchema.DisplayType.ITEM
				&& schema.getType() != BDModelEntitySchema.DisplayType.TEXT
				&& schema.getSourceData().has("name")) {
			entity.set(DataComponents.CUSTOM_NAME,
					Component.text(schema.getSourceData().get("name").getAsString()));
		}
	}
	
	public static void setupEntity(BDBaseModelEntity entity, BDModelEntitySchema schema, Vec initialScale, Vec initialTranslation) {
		EntityType type = schema.getType().getEntityType();
		if (entity.getEntityType() != type) throw new AssertionError("Unexpected entity type! Got " + entity.getEntityType() + ", but expected "  + type);
		
		Transformation transform = schema.getTransformation();
		
		// operating with initial scale, must be done here because defafaultScale and
		// translation must be unaffected by it;
		Vec scale = transform.getScaleAsVec().mul(initialScale);
		Vec translation = transform.getTranslationAsVec().mul(initialScale).add(initialTranslation);

		entity.editEntityMeta(AbstractDisplayMeta.class, (meta) -> {
			meta.setScale(scale);
			meta.setTranslation(translation);

			meta.setRightRotation(MatrixUtils.toArray((Quaternionf) transform.getRightRotation()));
			meta.setLeftRotation( MatrixUtils.toArray((Quaternionf) transform.getLeftRotation()));

			meta.setBillboardRenderConstraints(BillboardConstraints.FIXED);
			meta.setBrightness(schema.getBlockLight(), schema.getSkyLight());

			meta.setWidth(schema.getWidth());
			meta.setHeight(schema.getHeight());

			meta.setPosRotInterpolationDuration(0);
			meta.setTransformationInterpolationDuration(0);
			meta.setTransformationInterpolationStartDelta(0);
		});
		switch (schema.getType()) {
		case BLOCK: {
			Block block = getBlockFromState(schema.getDisplayContent(), schema.getHeadTexture());

			entity.editEntityMeta(BlockDisplayMeta.class, (meta) -> {
				meta.setBlockState(block);
			});
			break;
		}

		case ITEM: {
			String itemSchema = schema.getDisplayContent();
			int splitIndex = itemSchema.lastIndexOf('['); // find first '[' and extract: name and properties, from the
															// blockName

			String itemName;
			String propertyString = "";

			if (splitIndex != -1) {
				itemName = itemSchema.substring(0, splitIndex).trim().toLowerCase();
				propertyString = itemSchema.substring(splitIndex + 1, itemSchema.length() - 1).trim(); // remove
																										// brackets from
																										// start & end
			} else {
				itemName = itemSchema.trim().toLowerCase();
			}

			ItemStack item = getItemFromSchema(itemName, schema.getHeadTexture());
			DisplayContext context = propertyString.isBlank() ? DisplayContext.NONE
					: extractDisplayContext(propertyString);

			entity.editEntityMeta(ItemDisplayMeta.class, (meta) -> {
				meta.setItemStack(item);
				meta.setDisplayContext(context);
			});

			break;
		}

		case TEXT: {
			setupText(entity, schema);
			break;
		}

		default:
			throw new AssertionError("Unreachable");
		}
	}

	private static void setupText(BDBaseModelEntity entity, BDModelEntitySchema schema) {
			var source = schema.getSourceData() == null ? new com.google.gson.JsonObject() : schema.getSourceData();
			var options = source.has("defaultTextState") && source.getAsJsonObject("defaultTextState").has("options")
					? source.getAsJsonObject("defaultTextState").getAsJsonObject("options")
					: source.has("options") && source.get("options").isJsonObject()
							? source.getAsJsonObject("options") : null;
			if (source.has("isSprite") && source.get("isSprite").getAsBoolean()) {
				String atlas = source.has("spriteState") && source.getAsJsonObject("spriteState").has("atlas")
						? source.getAsJsonObject("spriteState").get("atlas").getAsString() : "minecraft:blocks";
				entity.editEntityMeta(TextDisplayMeta.class, meta -> {
					meta.setText(Component.object(ObjectContents.sprite(
							Key.key(atlas), Key.key(schema.getDisplayContent()))).color(TextColor.color(0xFFFFFF)));
					meta.setAlignment(TextDisplayMeta.Alignment.CENTER);
					meta.setLineWidth(8);
					meta.setBackgroundColor(0);
					meta.setUseDefaultBackground(false);
					meta.setShadow(false);
					meta.setSeeThrough(false);
					if (options != null && options.has("alpha")) {
						meta.setTextOpacity((byte) Math.round(options.get("alpha").getAsFloat() * 255));
					}
				});
				return;
			}

			String text = schema.getDisplayContent() == null ? "" : schema.getDisplayContent();
			Component component = Component.text(text);
			if (options != null) {
				if (options.has("color") && options.get("color").isJsonPrimitive()) {
					TextColor color = TextColor.fromHexString(options.get("color").getAsString());
					if (color != null) component = component.color(color);
				}
				if (options.has("bold") && options.get("bold").getAsBoolean()) {
					component = component.decorate(net.kyori.adventure.text.format.TextDecoration.BOLD);
				}
				if (options.has("italic") && options.get("italic").getAsBoolean()) {
					component = component.decorate(net.kyori.adventure.text.format.TextDecoration.ITALIC);
				}
				if (options.has("underline") && options.get("underline").getAsBoolean()) {
					component = component.decorate(net.kyori.adventure.text.format.TextDecoration.UNDERLINED);
				}
				if (options.has("strikeThrough") && options.get("strikeThrough").getAsBoolean()) {
					component = component.decorate(net.kyori.adventure.text.format.TextDecoration.STRIKETHROUGH);
				}
				if (options.has("obfuscated") && options.get("obfuscated").getAsBoolean()) {
					component = component.decorate(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED);
				}
				if (options.has("font") && options.get("font").isJsonPrimitive()) {
					component = component.font(Key.key(options.get("font").getAsString()));
				}
			}

			Component finalComponent = component;
			entity.editEntityMeta(TextDisplayMeta.class, meta -> {
				meta.setText(finalComponent);
				if (options != null) {
					if (options.has("lineLength")) meta.setLineWidth(options.get("lineLength").getAsInt());
					if (options.has("alpha")) meta.setTextOpacity((byte) Math.round(options.get("alpha").getAsFloat() * 255));
					if (options.has("backgroundAlpha")) {
						int alpha = Math.round(options.get("backgroundAlpha").getAsFloat() * 255);
						int rgb = parseColor(options.has("backgroundColor")
								? options.get("backgroundColor").getAsString() : "#000000");
						meta.setBackgroundColor((alpha << 24) | rgb);
					}
					if (options.has("align")) {
						switch (options.get("align").getAsString().toLowerCase()) {
							case "left" -> meta.setAlignment(TextDisplayMeta.Alignment.LEFT);
							case "right" -> meta.setAlignment(TextDisplayMeta.Alignment.RIGHT);
							default -> meta.setAlignment(TextDisplayMeta.Alignment.CENTER);
						}
					}
				}
			});
		}

	private static int parseColor(String hex) {
		String value = hex.startsWith("#") ? hex.substring(1) : hex;
		return Integer.parseInt(value, 16) & 0x00ffffff;
	}

	
	private static ItemStack getItemFromSchema(String itemName, String headTexture) {
		Material mat = Material.fromKey(itemName);
		ItemStack item = ItemStack.of(mat);
		
		if (headTexture == null) return item;
		
		return item.with(DataComponents.PROFILE, new ResolvableProfile(new PlayerSkin(headTexture, null)));
	}
	
	
	private static DisplayContext extractDisplayContext(String propertyString) {
		if (propertyString == null || propertyString.isBlank()) return DisplayContext.NONE;
	    
		String[] properties = propertyString.split(",");
		for(String property : properties) {
			String[] kv = property.split("=");
			if (kv.length != 2) {
				LOGGER.warn("Failed to decode property: " + property);
				continue;
			}
			
			String propKey = kv[0].trim();
			String propVal = kv[1].trim();
			
			if (!propKey.equals("display")) continue; //  for now we only care about display
			
			return DisplayContext.valueOf(propVal.toUpperCase());
		}
		
		return DisplayContext.NONE;
	}
	
	private static Block getBlockFromState(String blockState, String headTexture) {
		Block block = Block.fromState(blockState.toLowerCase());
		if (block == null) {
			throw new IllegalArgumentException("Unsupported block state in BDEngine model: " + blockState);
		}
		if (headTexture == null) return block;
		
		var nbt = getHeadTextureNbt(headTexture);
		
		return block.withNbt(nbt);
	}
	
	private static CompoundBinaryTag getHeadTextureNbt(String headTexture) {
		//minecraft:player_head{"profile":{"properties":{"value":"12322143=="}}}
		CompoundBinaryTag propertiesNbt = CompoundBinaryTag.builder()
				.putString("name", "textures")
				.putString("value", headTexture)
				.build();
		
		CompoundBinaryTag profileNbt = CompoundBinaryTag.builder()
				.put("properties", propertiesNbt)
				.build();
		
		CompoundBinaryTag nbt = CompoundBinaryTag.builder()
				.put("profile", profileNbt)
				.build();
		
		return nbt;
	}
	
}
