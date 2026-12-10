package io.github.skubiak0903.bdengine.command;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.github.skubiak0903.bdengine.BDProjectConverter;
import io.github.skubiak0903.bdengine.BDModelRegistry;
import io.github.skubiak0903.bdengine.editing.BDModelAxis;
import io.github.skubiak0903.bdengine.editing.BDModelEditor;
import io.github.skubiak0903.bdengine.editing.BDModelNodeType;
import io.github.skubiak0903.bdengine.entity.BDBaseModelEntity;
import io.github.skubiak0903.bdengine.entity.DebugEntityType;
import io.github.skubiak0903.bdengine.entity.BDModelEntity;
import io.github.skubiak0903.bdengine.entity.BDModelEntitySchema;
import io.github.skubiak0903.bdengine.utils.VecUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.CommandExecutor;
import net.minestom.server.command.builder.CommandSyntax;
import net.minestom.server.command.builder.arguments.Argument;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.arguments.number.ArgumentFloat;
import net.minestom.server.command.builder.arguments.number.ArgumentInteger;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.Instance;
import net.minestom.server.timer.TaskSchedule;

public class BDModelCMD extends Command {
	public static final String COMMAND_NAME = "model";
	
	public static BDModelEntity lastModelEntity = null;
	public static Entity pivotEntity = null;
	public static float pivotScale = 1;
	public static long pivotRemoveTime = 0;
	private static volatile Consumer<BDModelEntity> spawnHandler = model -> {};
	private static volatile String lastModelIdentifier;
	private static volatile Instance lastModelInstance;
	private static volatile Pos lastModelSpawnPosition;
	private static volatile Path lastScenePath;
	private static volatile String lastSceneEntry;
	private static volatile BDModelEditor lastSceneEditor;
	private static final String SCENE_MODEL_IDENTIFIER = "scene";

	public static void setSpawnHandler(Consumer<BDModelEntity> handler) {
		spawnHandler = handler == null ? model -> {} : handler;
	}

	public static BDModelEntity spawnModel(String identifier, Instance instance, Pos position) {
		BDModelEntity model = BDModelRegistry.get(identifier);
		if (model == null) throw new IllegalArgumentException("Unknown registered model: " + identifier);
		model.setInteractionHandler(interaction -> {});
		spawnHandler.accept(model);
		lastModelEntity = model;
		lastModelIdentifier = identifier;
		lastModelInstance = instance;
		lastModelSpawnPosition = position;
		model.setInstance(instance, position);
		return model;
	}

	public static void registerSceneFile(Path file, String projectEntry) throws IOException {
		Path resolvedFile = resolveSceneFile(file);
		BDModelEditor editor = readSceneEditor(resolvedFile, projectEntry);
		List<BDModelEntitySchema> schemas = editor.toSchemas();
		BDModelRegistry.replace(SCENE_MODEL_IDENTIFIER, schemas);
		lastSceneEditor = editor;
		lastScenePath = resolvedFile;
		lastSceneEntry = projectEntry;
	}

	private static BDModelEntity hotloadScene(Path file, String projectEntry, Instance instance, Pos position) throws IOException {
		Path resolvedFile = resolveSceneFile(file);
		BDModelEditor editor = readSceneEditor(resolvedFile, projectEntry);
		List<BDModelEntitySchema> schemas = editor.toSchemas();
		BDModelEntity candidate = new BDModelEntity(schemas);
		candidate.setInteractionHandler(interaction -> {});
		spawnHandler.accept(candidate);
		try {
			candidate.setInstance(instance, position);
		} catch (RuntimeException exception) {
			candidate.remove();
			throw exception;
		}

		BDModelRegistry.replace(SCENE_MODEL_IDENTIFIER, schemas);
		removeCurrentModel();
		lastModelEntity = candidate;
		lastModelIdentifier = SCENE_MODEL_IDENTIFIER;
		lastModelInstance = instance;
		lastModelSpawnPosition = position;
		lastSceneEditor = editor;
		lastScenePath = resolvedFile;
		lastSceneEntry = projectEntry;
		return candidate;
	}

	private static BDModelEditor readSceneEditor(Path file, String projectEntry) throws IOException {
		return BDModelEditor.fromJson(BDProjectConverter.readProject(file, projectEntry));
	}

	private static void updateEditedScene(Consumer<BDModelEditor> edit) throws IOException {
		if (lastSceneEditor == null || !SCENE_MODEL_IDENTIFIER.equals(lastModelIdentifier)) {
			throw new IllegalStateException("Load and spawn a scene file first with /model load.");
		}
		if (lastModelInstance == null || lastModelSpawnPosition == null) {
			throw new IllegalStateException("The current scene is not spawned.");
		}
		BDModelEditor edited = BDModelEditor.fromJson(lastSceneEditor.toJson());
		edit.accept(edited);
		List<BDModelEntitySchema> schemas = edited.toSchemas();
		if (schemas.isEmpty()) throw new IllegalArgumentException("The edited scene has no supported runtime nodes.");

		BDModelEntity candidate = new BDModelEntity(schemas);
		candidate.setInteractionHandler(interaction -> {});
		spawnHandler.accept(candidate);
		try {
			candidate.setInstance(lastModelInstance, lastModelSpawnPosition);
		} catch (RuntimeException exception) {
			candidate.remove();
			throw exception;
		}

		BDModelRegistry.replace(SCENE_MODEL_IDENTIFIER, schemas);
		removeCurrentModel();
		lastModelEntity = candidate;
		lastModelIdentifier = SCENE_MODEL_IDENTIFIER;
		lastSceneEditor = edited;
	}

	private static Path resolveSceneOutput(String file) throws IOException {
		Path root = Path.of("").toRealPath();
		Path requested = Path.of(file);
		Path resolved = (requested.isAbsolute() ? requested : root.resolve(requested)).normalize();
		if (!resolved.startsWith(root)) {
			throw new IOException("Output files must be inside the server working directory.");
		}
		if (!resolved.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json")) {
			throw new IOException("Edited scenes must be saved as .json files.");
		}
		Path existing = resolved;
		while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
			existing = existing.getParent();
		}
		if (existing != null && !existing.toRealPath().startsWith(root)) {
			throw new IOException("Output files must be inside the server working directory.");
		}
		Files.createDirectories(resolved.getParent());
		Path realParent = resolved.getParent().toRealPath();
		if (!realParent.startsWith(root)) {
			throw new IOException("Output files must be inside the server working directory.");
		}
		Path output = realParent.resolve(resolved.getFileName());
		if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
			Path realOutput = output.toRealPath();
			if (!realOutput.startsWith(root)) {
				throw new IOException("Output files must be inside the server working directory.");
			}
			return realOutput;
		}
		return output;
	}

	private static Path resolveSceneFile(Path file) throws IOException {
		Path root = Path.of("").toRealPath();
		Path requested = file.isAbsolute() ? file : root.resolve(file);
		Path resolved = requested.toRealPath();
		if (!resolved.startsWith(root)) {
			throw new IOException("Scene files must be inside the server working directory.");
		}
		if (!Files.isRegularFile(resolved)) {
			throw new IOException("Scene file does not exist: " + file);
		}
		String name = resolved.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
		if (!name.endsWith(".json") && !name.endsWith(".bdengine")) {
			throw new IOException("Scene file must have a .json or .bdengine extension.");
		}
		return resolved;
	}

	private static void removeCurrentModel() {
		if (lastModelEntity != null) {
			lastModelEntity.remove();
			lastModelEntity = null;
		}
		if (pivotEntity != null) {
			pivotEntity.remove();
			pivotEntity = null;
		}
	}
	
	// shared arguments
	private static final ArgumentFloat X_ARG = ArgumentType.Float("x");
    private static final ArgumentFloat Y_ARG = ArgumentType.Float("y");
    private static final ArgumentFloat Z_ARG = ArgumentType.Float("z");
    private static final ArgumentInteger DUR_ARG = ArgumentType.Integer("duration");
    
    static {
    	DUR_ARG.setDefaultValue(0);
    }
	
	
	public BDModelCMD() {
        super(COMMAND_NAME);
        
        setDefaultExecutor((sender, _) -> {
        	Component msg = Component.text("Correct usage: /%s <operation> ...".formatted(COMMAND_NAME), NamedTextColor.RED);
        	sender.sendMessage(msg);
        });
        
		addSubcommands(
				new SpawnSubCommand(),
				new LoadSubCommand(),
				new ReloadSubCommand(),
				new RemoveSubCommand(),
				new ResetSubCommand(),
				new AnimationSubCommand(),
				new DebugVisibilitySubCommand(),
				new SetViewSubCommand(),
				new TeleportSubCommand(),
				new TranslateSubCommand(),
				new SetTranslationSubCommand(),
				new ScaleSubCommand(),
				new SetScaleSubCommand(),
				new RotateLerpSubCommand(),
				new SetRotationLerpSubCommand(),
				new RotateSlerpSubCommand(),
				new SetRotationSlerpSubCommand(),
				new SetPivotPointSubCommand(),
				new VisualizePivotPointSubCommand(),
				new GetInfoSubCommand()
			);
        
    }
	
	private abstract static class ModelSub extends Command {
        public ModelSub(String name, String args) {
            super(name);
            
            setDefaultExecutor((sender, _) -> {
	        	Component msg = Component.text("Correct usage: /%s %s %s".formatted(COMMAND_NAME, name, args), NamedTextColor.RED);
	        	sender.sendMessage(msg);
			});
			
        }

        @Override
        public Collection<CommandSyntax> addSyntax(CommandExecutor executor, Argument<?>... args) {
        	return super.addSyntax((sender, context) -> {
        		if (!(sender instanceof Player player)) {
                	sender.sendMessage(Component.text("Only player can use this command!", NamedTextColor.RED));
                	return;
                }
        		
        		if (lastModelEntity == null) {
                    Component msg = Component.text("Spawn model first: /%s spawn <identifier>".formatted(COMMAND_NAME), NamedTextColor.RED);
                    player.sendMessage(msg);
                    return;		
                }
        		
        		executor.apply(sender, context);
        	}, args);
        }
    }
	
	private static class SpawnSubCommand extends ModelSub {		
		public SpawnSubCommand() {
			super("spawn", "<identifier>");
			
			var identArg = ArgumentType.String("identifier");
			
			
			identArg.setSuggestionCallback((_, _, suggestion) -> {
				for (String id : BDModelRegistry.getRegisteredModels()) {
					suggestion.addEntry(new SuggestionEntry(id));
				}
			});
			
			
			addConditionalSyntax(null, (sender, context) -> { // redirect to conditional syntax to avoid lastModel == null check
        		if (!(sender instanceof Player player)) {
                	sender.sendMessage(Component.text("Only player can use this command!", NamedTextColor.RED));
                	return;
                }
	            
	            final String ident = context.get(identArg);
	            var model = BDModelRegistry.get(ident);
	            
	    		if (model == null) {
	    			Component msg = Component.text("Model with identifier `%s`, deosn't exist!".formatted(ident), NamedTextColor.GRAY);
	    			player.sendMessage(msg);
	    			return;
	    		}
	            
				spawnModel(ident, player.getInstance(), player.getPosition().withView(0, 0));
				Component msg = Component.text("%s model has been spawned.".formatted(ident), NamedTextColor.GREEN);
	            sender.sendMessage(msg);
			}, identArg);
		}
    }

	private abstract static class LifecycleSubCommand extends Command {
		LifecycleSubCommand(String name, String usage) {
			super(name);
			setDefaultExecutor((sender, _) -> sender.sendMessage(
					Component.text("Correct usage: /%s %s %s".formatted(COMMAND_NAME, name, usage), NamedTextColor.RED)));
		}

		void addPlayerSyntax(CommandExecutor executor) {
			addSyntax((sender, context) -> {
				if (!(sender instanceof Player)) {
					sender.sendMessage(Component.text("Only players can use this command.", NamedTextColor.RED));
					return;
				}
				executor.apply(sender, context);
			});
		}
	}

	private static class LoadSubCommand extends LifecycleSubCommand {
		LoadSubCommand() {
			super("load", "<file.json|file.bdengine> [archive-entry.json]");
			var fileArg = ArgumentType.String("file");
			var entryArg = ArgumentType.String("archive-entry");
			addLoadSyntax(fileArg, entryArg, true);
			addLoadSyntax(fileArg, entryArg, false);
		}

		private void addLoadSyntax(Argument<String> fileArg, Argument<String> entryArg, boolean hasArchiveEntry) {
			CommandExecutor executor = (sender, context) -> {
				if (!(sender instanceof Player player)) {
					sender.sendMessage(Component.text("Only players can use this command.", NamedTextColor.RED));
					return;
				}
				String file = context.get(fileArg);
				String entry = hasArchiveEntry ? context.get(entryArg) : null;
				Instance instance = lastModelInstance != null ? lastModelInstance : player.getInstance();
				Pos position = lastModelSpawnPosition != null
						? lastModelSpawnPosition
						: player.getPosition().withView(0, 0);
				try {
					hotloadScene(Path.of(file), entry, instance, position);
					sender.sendMessage(Component.text("Loaded scene from " + lastScenePath
							+ (lastSceneEntry == null ? "" : " (" + lastSceneEntry + ")") + ".", NamedTextColor.GREEN));
				} catch (IOException | RuntimeException exception) {
					sender.sendMessage(Component.text("Could not load scene: " + exception.getMessage(), NamedTextColor.RED));
				}
			};
			if (hasArchiveEntry) addSyntax(executor, fileArg, entryArg);
			else addSyntax(executor, fileArg);
		}
	}

	private static class ReloadSubCommand extends LifecycleSubCommand {
		ReloadSubCommand() {
			super("reload", "");
			addPlayerSyntax((sender, _) -> {
				if (lastScenePath == null) {
					sender.sendMessage(Component.text("No scene file has been loaded yet.", NamedTextColor.RED));
					return;
				}
				Instance instance = lastModelInstance != null
						? lastModelInstance
						: ((Player) sender).getInstance();
				Pos position = lastModelSpawnPosition != null
						? lastModelSpawnPosition
						: ((Player) sender).getPosition().withView(0, 0);
				try {
					hotloadScene(lastScenePath, lastSceneEntry, instance, position);
					sender.sendMessage(Component.text("Reloaded scene from " + lastScenePath + ".", NamedTextColor.GREEN));
				} catch (IOException | RuntimeException exception) {
					sender.sendMessage(Component.text("Could not reload scene: " + exception.getMessage(), NamedTextColor.RED));
				}
			});
		}
	}

	private static class RemoveSubCommand extends LifecycleSubCommand {
		RemoveSubCommand() {
			super("remove", "");
			addPlayerSyntax((sender, _) -> {
				if (lastModelEntity == null) {
					sender.sendMessage(Component.text("No model is currently spawned.", NamedTextColor.GRAY));
					return;
				}
				removeCurrentModel();
				sender.sendMessage(Component.text("Model removed.", NamedTextColor.GREEN));
			});
		}
	}

	private static class ResetSubCommand extends LifecycleSubCommand {
		ResetSubCommand() {
			super("reset", "");
			addPlayerSyntax((sender, _) -> {
				if (lastModelIdentifier == null || lastModelInstance == null || lastModelSpawnPosition == null) {
					sender.sendMessage(Component.text("No model is available to reset.", NamedTextColor.GRAY));
					return;
				}
				String identifier = lastModelIdentifier;
				Instance instance = lastModelInstance;
				Pos position = lastModelSpawnPosition;
				removeCurrentModel();
				spawnModel(identifier, instance, position);
				sender.sendMessage(Component.text("Model '%s' reset.".formatted(identifier), NamedTextColor.GREEN));
			});
		}
	}

	private static class AnimationSubCommand extends ModelSub {
		AnimationSubCommand() {
			super("animation", "<name|stop|list> [loop]");
			var nameArg = ArgumentType.String("name");
			nameArg.setSuggestionCallback((_, _, suggestion) -> {
				suggestion.addEntry(new SuggestionEntry("list"));
				suggestion.addEntry(new SuggestionEntry("stop"));
				if (lastModelEntity != null) {
					for (String name : lastModelEntity.getAnimationNames()) {
						suggestion.addEntry(new SuggestionEntry(name));
					}
				}
			});
			var loopArg = ArgumentType.Boolean("loop").setDefaultValue(false);
			addSyntax((sender, context) -> {
				String name = context.get(nameArg);
				if (name.equalsIgnoreCase("list")) {
					Set<String> names = lastModelEntity.getAnimationNames();
					sender.sendMessage(Component.text(names.isEmpty()
							? "The current model has no imported transform animations."
							: "Available animations: " + String.join(", ", names), NamedTextColor.GRAY));
					return;
				}
				if (name.equalsIgnoreCase("stop")) {
					lastModelEntity.stopAnimation();
					sender.sendMessage(Component.text("Animation stopped at the current pose.", NamedTextColor.GREEN));
					return;
				}
				try {
					boolean loop = context.get(loopArg);
					lastModelEntity.playAnimation(name, loop);
					sender.sendMessage(Component.text("Playing animation '%s'%s."
							.formatted(name, loop ? " in a loop" : ""), NamedTextColor.GREEN));
				} catch (IllegalArgumentException exception) {
					sender.sendMessage(Component.text("Unknown transform animation '%s'. Use /model animation list."
							.formatted(name), NamedTextColor.RED));
				}
			}, nameArg, loopArg);
		}
	}

	private static class DebugVisibilitySubCommand extends ModelSub {
		DebugVisibilitySubCommand() {
			super("debug", "<type> [on|off|toggle] | <edit operation>");
			addSubcommands(
					new DebugNodesSubCommand(),
					new DebugTransformSubCommand("move", TransformEdit.MOVE),
					new DebugTransformSubCommand("rotate", TransformEdit.ROTATE),
					new DebugTransformSubCommand("set_rotation", TransformEdit.SET_ROTATION),
					new DebugTransformSubCommand("scale", TransformEdit.SCALE),
					new DebugTransformSubCommand("set_scale", TransformEdit.SET_SCALE),
					new DebugTransformSubCommand("shear", TransformEdit.SHEAR),
					new DebugTransformSubCommand("pivot", TransformEdit.PIVOT),
					new DebugTransformSubCommand("set_translation", TransformEdit.SET_TRANSLATION),
					new DebugRenameSubCommand(),
					new DebugFieldSubCommand(),
					new DebugRemoveFieldSubCommand(),
					new DebugAddBlockSubCommand(),
					new DebugAddGroupSubCommand(),
					new DebugAddNodeSubCommand(),
					new DebugAddTypedNodeSubCommand(),
					new DebugReplaceBlockSubCommand(),
					new DebugReplaceNodeSubCommand(),
					new DebugSetTypeSubCommand(),
					new DebugRemoveNodeSubCommand(),
					new DebugSaveSubCommand());
			var typeArg = ArgumentType.String("type");
			typeArg.setSuggestionCallback((_, _, suggestion) -> {
				for (String type : new String[] {"hitbox", "interaction", "seat", "marker", "all"}) {
					suggestion.addEntry(new SuggestionEntry(type));
				}
			});
			var stateArg = ArgumentType.String("state").setDefaultValue("toggle");
			stateArg.setSuggestionCallback((_, _, suggestion) -> {
				for (String state : new String[] {"on", "off", "toggle"}) {
					suggestion.addEntry(new SuggestionEntry(state));
				}
			});
			addSyntax((sender, context) -> {
				DebugEntityType type;
				try {
					type = switch (context.get(typeArg).toLowerCase()) {
						case "hitbox", "hitboxes" -> DebugEntityType.HITBOX;
						case "interaction", "interactions" -> DebugEntityType.INTERACTION;
						case "seat", "seats" -> DebugEntityType.SEAT;
						case "marker", "markers" -> DebugEntityType.MARKER;
						case "all" -> DebugEntityType.ALL;
						default -> throw new IllegalArgumentException();
					};
				} catch (IllegalArgumentException exception) {
					sender.sendMessage(Component.text("Type must be hitbox, interaction, seat, marker, or all.", NamedTextColor.RED));
					return;
				}
				String state = context.get(stateArg).toLowerCase();
				boolean visible = switch (state) {
					case "on", "true", "show" -> true;
					case "off", "false", "hide" -> false;
					case "toggle" -> !lastModelEntity.areDebugEntitiesVisible(type);
					default -> {
						sender.sendMessage(Component.text("State must be on, off, or toggle.", NamedTextColor.RED));
						yield lastModelEntity.areDebugEntitiesVisible(type);
					}
				};
				if (!state.equals("on") && !state.equals("true") && !state.equals("show")
						&& !state.equals("off") && !state.equals("false") && !state.equals("hide")
						&& !state.equals("toggle")) return;
				lastModelEntity.setDebugEntitiesVisible(type, visible);
				sender.sendMessage(Component.text("%s debug entities are now %s."
						.formatted(type.name().toLowerCase(), visible ? "visible" : "hidden"), NamedTextColor.GREEN));
			}, typeArg, stateArg);
		}
	}

	private enum TransformEdit {
		MOVE, ROTATE, SET_ROTATION, SCALE, SET_SCALE, SHEAR, PIVOT, SET_TRANSLATION
	}

	private static void applyDebugEdit(Player player, String successMessage, Consumer<BDModelEditor> action) {
		try {
			updateEditedScene(action);
			player.sendMessage(Component.text(successMessage, NamedTextColor.GREEN));
		} catch (IOException | RuntimeException exception) {
			player.sendMessage(Component.text("Could not edit scene: " + exception.getMessage(), NamedTextColor.RED));
		}
	}

	private static void requireNode(BDModelEditor editor, String name) {
		if (editor.findByName(name).isEmpty()) throw new IllegalArgumentException("Node not found: " + name);
	}

	private static BDModelAxis parseAxis(String value) {
		return switch (value.toLowerCase(java.util.Locale.ROOT)) {
			case "local" -> BDModelAxis.LOCAL;
			case "world" -> BDModelAxis.WORLD;
			default -> throw new IllegalArgumentException("Axis must be local or world.");
		};
	}

	private static JsonElement parseFieldValue(String value) {
		if (value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false")) {
			return new JsonPrimitive(Boolean.parseBoolean(value));
		}
		try {
			return new JsonPrimitive(Double.parseDouble(value));
		} catch (NumberFormatException ignored) {
			return new JsonPrimitive(value);
		}
	}

	private static JsonObject parseNodeJson(String json) {
		JsonElement parsed = JsonParser.parseString(json);
		if (!parsed.isJsonObject()) throw new IllegalArgumentException("Node JSON must be an object.");
		return parsed.getAsJsonObject();
	}

	private static class DebugNodesSubCommand extends ModelSub {
		DebugNodesSubCommand() {
			super("nodes", "");
			addSyntax((sender, _) -> {
				if (lastSceneEditor == null || !SCENE_MODEL_IDENTIFIER.equals(lastModelIdentifier)) {
					sender.sendMessage(Component.text("Load and spawn a scene file first with /model load.", NamedTextColor.RED));
					return;
				}
				List<String> names = lastSceneEditor.findAll(node -> node.has("name"))
						.stream()
						.map(node -> node.source().has("objectName")
								? node.source().get("objectName").getAsString()
								: node.source().get("name").getAsString())
						.toList();
				sender.sendMessage(Component.text(names.isEmpty()
						? "The current scene contains no named nodes."
						: "Scene nodes: " + String.join(", ", names), NamedTextColor.GRAY));
			});
		}
	}

	private static class DebugTransformSubCommand extends ModelSub {
		DebugTransformSubCommand(String name, TransformEdit operation) {
			super(name, "<node> <x> <y> <z>"
					+ (usesAxis(operation) ? " [local|world]" : ""));
			var nodeArg = ArgumentType.String("node");
			var xArg = ArgumentType.Float("x");
			var yArg = ArgumentType.Float("y");
			var zArg = ArgumentType.Float("z");
			var axisArg = ArgumentType.String("axis").setDefaultValue("local");
			CommandExecutor executor = (sender, context) -> {
				Player player = (Player) sender;
				String node = context.get(nodeArg);
				float x = context.get(xArg);
				float y = context.get(yArg);
				float z = context.get(zArg);
				String axisValue = usesAxis(operation) ? context.get(axisArg) : "local";
				try {
					BDModelAxis axis = parseAxis(axisValue);
					applyDebugEdit(player, "Updated node '" + node + "' (" + operation.name().toLowerCase() + ").", editor -> {
						requireNode(editor, node);
						editor.edit(node, target -> {
							switch (operation) {
								case MOVE -> target.translate(x, y, z, axis);
								case ROTATE -> target.rotateDegrees(x, y, z, axis);
								case SET_ROTATION -> target.setRotationDegrees(x, y, z);
								case SCALE -> target.scale(x, y, z, axis);
								case SET_SCALE -> target.setScale(x, y, z);
								case SHEAR -> target.shear(x, y, z, axis);
								case PIVOT -> target.setPivot(x, y, z);
								case SET_TRANSLATION -> target.setTranslation(x, y, z);
							}
						});
					});
				} catch (IllegalArgumentException exception) {
					player.sendMessage(Component.text(exception.getMessage(), NamedTextColor.RED));
				}

			};
			if (usesAxis(operation)) addSyntax(executor, nodeArg, xArg, yArg, zArg, axisArg);
			else addSyntax(executor, nodeArg, xArg, yArg, zArg);
		}

		private static boolean usesAxis(TransformEdit operation) {
			return operation == TransformEdit.MOVE || operation == TransformEdit.ROTATE
					|| operation == TransformEdit.SCALE || operation == TransformEdit.SHEAR;
		}
	}

	private static class DebugRenameSubCommand extends ModelSub {
		DebugRenameSubCommand() {
			super("rename", "<node> <new-name>");
			var nodeArg = ArgumentType.String("node");
			var nameArg = ArgumentType.String("new-name");
			addSyntax((sender, context) -> {
				String node = context.get(nodeArg);
				String name = context.get(nameArg);
				applyDebugEdit((Player) sender, "Renamed '" + node + "' to '" + name + "'.", editor -> {
					requireNode(editor, node);
					editor.edit(node, target -> target.setName(name));
				});
			}, nodeArg, nameArg);
		}
	}

	private static class DebugFieldSubCommand extends ModelSub {
		DebugFieldSubCommand() {
			super("field", "<node> <field> <value>");
			var nodeArg = ArgumentType.String("node");
			var fieldArg = ArgumentType.String("field");
			var valueArg = ArgumentType.String("value");
			addSyntax((sender, context) -> {
				String node = context.get(nodeArg);
				String field = context.get(fieldArg);
				String value = context.get(valueArg);
				applyDebugEdit((Player) sender, "Updated field '" + field + "' on '" + node + "'.", editor -> {
					requireNode(editor, node);
					JsonElement parsedValue;
					try {
						parsedValue = JsonParser.parseString(value);
					} catch (com.google.gson.JsonParseException exception) {
						parsedValue = parseFieldValue(value);
					}
					JsonElement fieldValue = parsedValue;
					editor.edit(node, target -> target.setField(field, fieldValue));
				});
			}, nodeArg, fieldArg, valueArg);
		}
	}

	private static class DebugRemoveFieldSubCommand extends ModelSub {
		DebugRemoveFieldSubCommand() {
			super("remove_field", "<node> <field>");
			var nodeArg = ArgumentType.String("node");
			var fieldArg = ArgumentType.String("field");
			addSyntax((sender, context) -> {
				String node = context.get(nodeArg);
				String field = context.get(fieldArg);
				applyDebugEdit((Player) sender, "Removed field '" + field + "' from '" + node + "'.", editor -> {
					requireNode(editor, node);
					editor.edit(node, target -> target.removeField(field));
				});
			}, nodeArg, fieldArg);
		}
	}

	private static class DebugAddBlockSubCommand extends ModelSub {
		DebugAddBlockSubCommand() {
			super("add_block", "<group|root> <block-id> <node-name>");
			var groupArg = ArgumentType.String("group");
			var blockArg = ArgumentType.String("block-id");
			var nameArg = ArgumentType.String("node-name");
			addSyntax((sender, context) -> {
				String group = context.get(groupArg);
				String block = context.get(blockArg);
				String name = context.get(nameArg);
				applyDebugEdit((Player) sender, "Added block '" + name + "'.", editor -> {
					JsonObject node = new JsonObject();
					node.addProperty("isBlockDisplay", true);
					node.addProperty("name", block);
					node.addProperty("objectName", name);
					node.add("transforms", new JsonArray());
					for (int index = 0; index < 16; index++) {
						node.getAsJsonArray("transforms").add(index % 5 == 0 ? 1 : 0);
					}
					if (group.equalsIgnoreCase("root")) editor.add(node);
					else editor.addTo(group, node);
				});
			}, groupArg, blockArg, nameArg);
		}
	}

	private static class DebugAddGroupSubCommand extends ModelSub {
		DebugAddGroupSubCommand() {
			super("add_group", "<parent-group|root> <group-name>");
			var parentArg = ArgumentType.String("parent-group");
			var nameArg = ArgumentType.String("group-name");
			addSyntax((sender, context) -> {
				String parent = context.get(parentArg);
				String name = context.get(nameArg);
				applyDebugEdit((Player) sender, "Added group '" + name + "'.", editor -> {
					JsonObject group = new JsonObject();
					group.addProperty("isCollection", true);
					group.addProperty("name", name);
					group.add("children", new JsonArray());
					if (parent.equalsIgnoreCase("root")) editor.add(group);
					else editor.addTo(parent, group);
				});
			}, parentArg, nameArg);
		}
	}

	private static class DebugReplaceBlockSubCommand extends ModelSub {
		DebugReplaceBlockSubCommand() {
			super("replace_block", "<node> <block-id>");
			var nodeArg = ArgumentType.String("node");
			var blockArg = ArgumentType.String("block-id");
			addSyntax((sender, context) -> {
				String node = context.get(nodeArg);
				String block = context.get(blockArg);
				applyDebugEdit((Player) sender, "Replaced '" + node + "' with '" + block + "'.", editor -> {
					requireNode(editor, node);
					editor.edit(node, target -> target.setBlock(block));
				});
			}, nodeArg, blockArg);
		}
	}

	private static class DebugAddNodeSubCommand extends ModelSub {
		DebugAddNodeSubCommand() {
			super("add_node", "<group|root> <compact-json>");
			var groupArg = ArgumentType.String("group");
			var jsonArg = ArgumentType.String("compact-json");
			addSyntax((sender, context) -> {
				String group = context.get(groupArg);
				try {
					JsonObject node = parseNodeJson(context.get(jsonArg));
					applyDebugEdit((Player) sender, "Added node to '" + group + "'.", editor -> {
						if (group.equalsIgnoreCase("root")) editor.add(node);
						else editor.addTo(group, node);
					});
				} catch (RuntimeException exception) {
					sender.sendMessage(Component.text("Could not parse node JSON: " + exception.getMessage(), NamedTextColor.RED));
				}
			}, groupArg, jsonArg);
		}
	}

	private static class DebugReplaceNodeSubCommand extends ModelSub {
		DebugReplaceNodeSubCommand() {
			super("replace_node", "<node> <compact-json>");
			var nodeArg = ArgumentType.String("node");
			var jsonArg = ArgumentType.String("compact-json");
			addSyntax((sender, context) -> {
				String node = context.get(nodeArg);
				try {
					JsonObject replacement = parseNodeJson(context.get(jsonArg));
					applyDebugEdit((Player) sender, "Replaced node '" + node + "'.", editor -> {
						requireNode(editor, node);
						editor.replace(node, replacement);
					});
				} catch (RuntimeException exception) {
					sender.sendMessage(Component.text("Could not replace node: " + exception.getMessage(), NamedTextColor.RED));
				}
			}, nodeArg, jsonArg);
		}
	}

	private static class DebugSetTypeSubCommand extends ModelSub {
		DebugSetTypeSubCommand() {
			super("set_type", "<node> <block|item|text|sprite|interaction|hitbox|particle|marker>");
			var nodeArg = ArgumentType.String("node");
			var typeArg = ArgumentType.String("type");
			typeArg.setSuggestionCallback((_, _, suggestion) -> {
				for (BDModelNodeType type : BDModelNodeType.values()) {
					suggestion.addEntry(new SuggestionEntry(type.name().toLowerCase(java.util.Locale.ROOT)));
				}
			});
			addSyntax((sender, context) -> {
				String node = context.get(nodeArg);
				String typeName = context.get(typeArg);
				try {
					BDModelNodeType type = BDModelNodeType.valueOf(typeName.toUpperCase(java.util.Locale.ROOT));
					applyDebugEdit((Player) sender, "Changed '" + node + "' to " + typeName + ".", editor -> {
						requireNode(editor, node);
						editor.edit(node, target -> target.setType(type));
					});
				} catch (IllegalArgumentException exception) {
					sender.sendMessage(Component.text("Unknown node type: " + typeName, NamedTextColor.RED));
				}
			}, nodeArg, typeArg);
		}
	}

	private static class DebugAddTypedNodeSubCommand extends ModelSub {
		DebugAddTypedNodeSubCommand() {
			super("add_object", "<group|root> <type> <name> [content]");
			var groupArg = ArgumentType.String("group");
			var typeArg = ArgumentType.String("type");
			var nameArg = ArgumentType.String("name");
			var contentArg = ArgumentType.String("content").setDefaultValue("");
			typeArg.setSuggestionCallback((_, _, suggestion) -> {
				for (BDModelNodeType type : BDModelNodeType.values()) {
					suggestion.addEntry(new SuggestionEntry(type.name().toLowerCase(java.util.Locale.ROOT)));
				}
			});
			CommandExecutor executor = (sender, context) -> {
				String group = context.get(groupArg);
				String typeName = context.get(typeArg);
				String name = context.get(nameArg);
				String contentValue = context.get(contentArg);
				String content = contentValue.isBlank() ? null : contentValue;
				try {
					BDModelNodeType type = BDModelNodeType.valueOf(typeName.toUpperCase(java.util.Locale.ROOT));
					JsonObject node = BDModelEditor.createNode(type, name, content);
					applyDebugEdit((Player) sender, "Added " + typeName + " node '" + name + "'.", editor -> {
						if (group.equalsIgnoreCase("root")) editor.add(node);
						else editor.addTo(group, node);
					});
				} catch (IllegalArgumentException exception) {
					sender.sendMessage(Component.text("Unknown node type: " + typeName, NamedTextColor.RED));
				}
			};
			addSyntax(executor, groupArg, typeArg, nameArg);
		}
	}

	private static class DebugRemoveNodeSubCommand extends ModelSub {
		DebugRemoveNodeSubCommand() {
			super("remove_node", "<node>");
			var nodeArg = ArgumentType.String("node");
			addSyntax((sender, context) -> {
				String node = context.get(nodeArg);
				applyDebugEdit((Player) sender, "Removed node '" + node + "'.", editor -> {
					requireNode(editor, node);
					editor.remove(node);
				});
			}, nodeArg);
		}
	}

	private static class DebugSaveSubCommand extends ModelSub {
		DebugSaveSubCommand() {
			super("save", "<output.json>");
			var fileArg = ArgumentType.String("output");
			addSyntax((sender, context) -> {
				Player player = (Player) sender;
				if (lastSceneEditor == null || !SCENE_MODEL_IDENTIFIER.equals(lastModelIdentifier)) {
					player.sendMessage(Component.text("Load and spawn a scene file first with /model load.", NamedTextColor.RED));
					return;
				}
				try {
					Path output = resolveSceneOutput(context.get(fileArg));
					Files.writeString(output, lastSceneEditor.toJson());
					player.sendMessage(Component.text("Saved edited scene to " + output + ".", NamedTextColor.GREEN));
				} catch (IOException | RuntimeException exception) {
					player.sendMessage(Component.text("Could not save edited scene: " + exception.getMessage(), NamedTextColor.RED));
				}
			}, fileArg);
		}
	}
    
	private static class SetViewSubCommand extends ModelSub {
		public SetViewSubCommand() {
			super("set_view", "<yaw> <pitch> [duration]");
			
			var yawArg = ArgumentType.Float("yaw");
			var pitchArg = ArgumentType.Float("pitch");
			
			
			addSyntax((sender, context) -> {
	        	float yaw = context.get(yawArg);
	        	float pitch = context.get(pitchArg);
	        	int duration = context.get(DUR_ARG);
	        	
	        	Component msg = Component.text("New view: [%.2f, %.2f]".formatted(yaw, pitch), NamedTextColor.GRAY);
	        	sender.sendMessage(msg);
	        	
	        	lastModelEntity.setView(yaw, pitch, duration);
	        	updatePivotPoint(false);
			}, yawArg, pitchArg, DUR_ARG);
		}
    }
    
	private static class TeleportSubCommand extends ModelSub {    	
		public TeleportSubCommand() {
			super("teleport", "<x> <y> <z> [duration]");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(X_ARG);
	        	float y = context.get(Y_ARG);
	        	float z = context.get(Z_ARG);
	        	int duration = context.get(DUR_ARG);
	        	
	        	Component msg = Component.text("Teleported to: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY);
	        	sender.sendMessage(msg);
	        	
	        	lastModelEntity.teleport(new Pos(x,y,z), duration);
	        	
	        	updatePivotPoint(false);
			}, X_ARG, Y_ARG, Z_ARG, DUR_ARG);
		}
    }
    
	private static class TranslateSubCommand extends ModelSub {
		public TranslateSubCommand() {
			super("translate", "<x> <y> <z> [duration]");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(X_ARG);
	        	float y = context.get(Y_ARG);
	        	float z = context.get(Z_ARG);
	        	int duration = context.get(DUR_ARG);
	        	
	        	lastModelEntity.translateModel(new Vec(x,y,z), duration);
	        	Vec n = lastModelEntity.getGlobalTranslation();
	        	
	        	Component msg = Component.text("Translated by: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY).appendNewline()
	        			.append(Component.text("New translation: [%.2f, %.2f, %.2f]".formatted(n.x(), n.y(), n.z())));
	        	sender.sendMessage(msg);
	        	
			}, X_ARG, Y_ARG, Z_ARG, DUR_ARG);
		}
    }
    
	private static class SetTranslationSubCommand extends ModelSub {
		public SetTranslationSubCommand() {
			super("set_translation", "<x> <y> <z> [duration]");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(X_ARG);
	        	float y = context.get(Y_ARG);
	        	float z = context.get(Z_ARG);
	        	int duration = context.get(DUR_ARG);
	        		        	
	        	Component msg = Component.text("Set translation to: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY);
	        	sender.sendMessage(msg);
	        	
	        	lastModelEntity.setModelTranslation(new Vec(x,y,z), duration);
			}, X_ARG, Y_ARG, Z_ARG, DUR_ARG);
		}
    }
    
	private static class ScaleSubCommand extends ModelSub {
		public ScaleSubCommand() {
			super("scale", "<x> <y> <z> [duration]");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(X_ARG);
	        	float y = context.get(Y_ARG);
	        	float z = context.get(Z_ARG);
	        	int duration = context.get(DUR_ARG);
	        	
	        	lastModelEntity.scaleModel(new Vec(x,y,z), duration);
	        	Vec n = lastModelEntity.getGlobalScale();
	        	
	        	Component msg = Component.text("Scaled by: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY).appendNewline()
	        			.append(Component.text("New scale: [%.2f, %.2f, %.2f]".formatted(n.x(), n.y(), n.z())));
	        	sender.sendMessage(msg);
	        	
			}, X_ARG, Y_ARG, Z_ARG, DUR_ARG);
		}
    }
    
	private static class SetScaleSubCommand extends ModelSub {
		public SetScaleSubCommand() {
			super("set_scale", "<x> <y> <z> [duration]");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(X_ARG);
	        	float y = context.get(Y_ARG);
	        	float z = context.get(Z_ARG);
	        	int duration = context.get(DUR_ARG);
	        		        	
	        	Component msg = Component.text("Set scale to: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY);
	        	sender.sendMessage(msg);
	        	
	        	lastModelEntity.setModelScale(new Vec(x,y,z), duration);
			}, X_ARG, Y_ARG, Z_ARG, DUR_ARG);
		}
    }
    
	private static class RotateLerpSubCommand extends ModelSub {
		public RotateLerpSubCommand() {
			super("rotate_lerp", "<x-axis> <y-axis> <z-axis> [duration]");
			
			var xArg = ArgumentType.Float("x-axis");
			var yArg = ArgumentType.Float("y-axis");
			var zArg = ArgumentType.Float("z-axis");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(xArg);
	        	float y = context.get(yArg);
	        	float z = context.get(zArg);
	        	int duration = context.get(DUR_ARG);
	        	
	        	Quaternionf delta = new Quaternionf().rotationXYZ((float)Math.toRadians(x), (float)Math.toRadians(y), (float)Math.toRadians(z)).normalize();
	        	lastModelEntity.rotateModelLerp(delta, duration);
	        	Vec n = VecUtils.vec3ToMinestomVec(lastModelEntity.getGlobalRotation().getEulerAnglesXYZ(new Vector3f()));
	        	
	        	Component msg = Component.text("Rotated by: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY).appendNewline()
	        			.append(Component.text("New rotation: [%.2f, %.2f, %.2f]".formatted(Math.toDegrees(n.x()), Math.toDegrees(n.y()), Math.toDegrees(n.z()))));
	        	sender.sendMessage(msg);
	        	
			}, xArg, yArg, zArg, DUR_ARG);
		}
    }
    
	private static class SetRotationLerpSubCommand extends ModelSub {
		public SetRotationLerpSubCommand() {
			super("set_rotation_lerp", "<x-axis> <y-axis> <z-axis> [duration]");
			
			var xArg = ArgumentType.Float("x-axis");
			var yArg = ArgumentType.Float("y-axis");
			var zArg = ArgumentType.Float("z-axis");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(xArg);
	        	float y = context.get(yArg);
	        	float z = context.get(zArg);
	        	int duration = context.get(DUR_ARG);
	        	
	        	Quaternionf delta = new Quaternionf().rotationXYZ((float)Math.toRadians(x), (float)Math.toRadians(y), (float)Math.toRadians(z)).normalize();;
	        	
	        	Component msg = Component.text("Set rotation to: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY);
	        	sender.sendMessage(msg);
	        	
	        	lastModelEntity.setModelRotationLerp(delta, duration);
			}, xArg, yArg, zArg, DUR_ARG);
		}
    }
    
	private static class RotateSlerpSubCommand extends ModelSub {
		public RotateSlerpSubCommand() {
			super("rotate_slerp", "<x-axis> <y-axis> <z-axis> [duration]");
			
			var xArg = ArgumentType.Float("x-axis");
			var yArg = ArgumentType.Float("y-axis");
			var zArg = ArgumentType.Float("z-axis");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(xArg);
	        	float y = context.get(yArg);
	        	float z = context.get(zArg);
	        	int duration = context.get(DUR_ARG);
	        	
	        	Quaternionf delta = new Quaternionf().rotationXYZ((float)Math.toRadians(x), (float)Math.toRadians(y), (float)Math.toRadians(z)).normalize();
	        	lastModelEntity.rotateModelSlerp(delta, duration);
	        	Vec n = VecUtils.vec3ToMinestomVec(lastModelEntity.getGlobalRotation().getEulerAnglesXYZ(new Vector3f()));
	        	
	        	Component msg = Component.text("Rotated by: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY).appendNewline()
	        			.append(Component.text("New rotation: [%.2f, %.2f, %.2f]".formatted(Math.toDegrees(n.x()), Math.toDegrees(n.y()), Math.toDegrees(n.z()))));
	        	sender.sendMessage(msg);
	        	
			}, xArg, yArg, zArg, DUR_ARG);
		}
    }
    
	private static class SetRotationSlerpSubCommand extends ModelSub {
		public SetRotationSlerpSubCommand() {
			super("set_rotation_slerp", "<x-axis> <y-axis> <z-axis> [duration]");
			
			var xArg = ArgumentType.Float("x-axis");
			var yArg = ArgumentType.Float("y-axis");
			var zArg = ArgumentType.Float("z-axis");
			
			addSyntax((sender, context) -> {
	        	float x = context.get(xArg);
	        	float y = context.get(yArg);
	        	float z = context.get(zArg);
	        	int duration = context.get(DUR_ARG);
	        	
	        	Quaternionf delta = new Quaternionf().rotationXYZ((float)Math.toRadians(x), (float)Math.toRadians(y), (float)Math.toRadians(z)).normalize();
	        	
	        	Component msg = Component.text("Set rotation to: [%.2f, %.2f, %.2f]".formatted(x, y, z), NamedTextColor.GRAY);
	        	sender.sendMessage(msg);
	        	
	        	lastModelEntity.setModelRotationSlerp(delta, duration);
			}, xArg, yArg, zArg, DUR_ARG);
		}
    }
    
	private static class SetPivotPointSubCommand extends ModelSub {
		public SetPivotPointSubCommand() {
			super("set_pivot_point", "<x> <y> <z>");
			
			var updateArg = ArgumentType.Boolean("update").setDefaultValue(false);
			
			addSyntax((sender, context) -> {
	        	float x = context.get(X_ARG);
	        	float y = context.get(Y_ARG);
	        	float z = context.get(Z_ARG);
	        	boolean update = context.get(updateArg);
	        	
	        	String updateMsg = update ? ", and refreshed model translation." : "";	        	
	        	Component msg = Component.text("Set pivot point to: [%.2f, %.2f, %.2f]".formatted(x, y, z) + updateMsg, NamedTextColor.GRAY);
	        	sender.sendMessage(msg);
	        	
	        	lastModelEntity.setPivotPoint(new Vec(x,y,z), update);
	        	
	        	updatePivotPoint(false);
			}, X_ARG, Y_ARG, Z_ARG, updateArg);
		}
    }
    
	private static class VisualizePivotPointSubCommand extends ModelSub {
		public VisualizePivotPointSubCommand() {
			super("visualize_pivot_point", "[duration] [scale]");
			
			var durationArg = ArgumentType.Integer("duration").setDefaultValue(200);
			var scaleArg = ArgumentType.Float("scale").setDefaultValue(1f);
			
			
			addSyntax((sender, context) -> {
				int duration = context.get(durationArg);
	        	float scale = context.get(scaleArg);
	        	
	        	Vector3f pivot = lastModelEntity.getPivotPoint();
	        	pivotScale = scale;
	        	pivotRemoveTime = System.currentTimeMillis() + duration * 20;
	        	
	        	Component msg = Component.text("Visualizing pivot point for %d seconds, with scale %.2f".formatted(duration / 20, scale), NamedTextColor.GRAY).appendNewline()
	        			.append(Component.text("Pivot point location: [%.2f, %.2f, %.2f]".formatted(pivot.x, pivot.y, pivot.z)));
	        	sender.sendMessage(msg);
	        	
	        	updatePivotPoint(true);
	        	
			}, durationArg, scaleArg);
		}
    }
	
	private static void updatePivotPoint(boolean spawn) {
    	if (pivotEntity == null && !spawn) return;
		
		if (pivotEntity != null) {
    		pivotEntity.remove();
    	}

    	int leftTicks = (int) ((pivotRemoveTime - System.currentTimeMillis()) / 20);
    	if (leftTicks <= 0) return;
    	
    	Vector3f pivot = lastModelEntity.getPivotPoint();
    	
    	Vec scaleVec = new Vec(0.5f * pivotScale);
    	Vec translationVec = new Vec(-0.25f * pivotScale); // half of a scale
    	
    	pivotEntity = new BDBaseModelEntity(EntityType.BLOCK_DISPLAY);
    	pivotEntity.editEntityMeta(BlockDisplayMeta.class, (meta) -> {
    		meta.setBlockState(Block.BLUE_STAINED_GLASS);
    		meta.setHasGlowingEffect(true);
    		meta.setGlowColorOverride(0x0000FF); // blue
    		meta.setScale(scaleVec);
    		meta.setTranslation(translationVec); 
    	});
    	

    	
    	Pos spawnPos = lastModelEntity.getPosition().add(VecUtils.vec3ToMinestomVec(pivot));
    	pivotEntity.setInstance(lastModelEntity.getInstance(), spawnPos);
    	
    	
    	// schedule removal
    	pivotEntity.scheduler().buildTask(() -> {  // needs to be parent, passengers doesnt tick scheduler
    		pivotEntity.acquirable().sync((entity) -> {
    			entity.remove();
    		});
    	}).delay(TaskSchedule.tick(leftTicks)).schedule();
    	
    	
	}
	
	private static class GetInfoSubCommand extends ModelSub {
		public GetInfoSubCommand() {
			super("info", "");
			
			addSyntax((sender, _) -> {
				Pos pos =  lastModelEntity.getPosition();
				Vector3f pivot = lastModelEntity.getPivotPoint();
				
	        	Vec scale = lastModelEntity.getGlobalScale();
	        	Vec translation = lastModelEntity.getGlobalTranslation();
	        	Quaternionf rotation = lastModelEntity.getGlobalRotation();
	        		        	
	        	int displayCount = lastModelEntity.getPassengers().size();
	        	int objCount = displayCount + 1;
	        	int rootCount = 1;
	        	
	        	Component headerPart = Component.text("=-----=", NamedTextColor.DARK_GRAY);
	        	Component header = headerPart.append(Component.text(" MODEL ENTITY INFO ", NamedTextColor.GOLD)).append(headerPart);
	        	
	        	Component msg = header.appendNewline()
	        			.appendNewline()
	        			.append(Component.text("Model: ", NamedTextColor.GRAY)).appendNewline()
	        			.append(Component.text("- Pos: [%.2f, %.2f, %.2f] (%.2f, %.2f)".formatted(pos.x(), pos.y(), pos.z(), pos.yaw(), pos.pitch()), NamedTextColor.GRAY)).appendNewline()
	        			.append(Component.text("- Pivot: [%.2f, %.2f, %.2f]".formatted(pivot.x, pivot.y, pivot.z), NamedTextColor.GRAY)).appendNewline()
	        			.append(Component.text("- Scale: [%.2f, %.2f, %.2f]".formatted(scale.x(), scale.y(), scale.z()), NamedTextColor.GRAY)).appendNewline()
	        			.append(Component.text("- Translation: [%.2f, %.2f, %.2f]".formatted(translation.x(), translation.y(), translation.z()), NamedTextColor.GRAY)).appendNewline()
	        			.append(Component.text("- Rotation: [%.2f, %.2f, %.2f]".formatted(Math.toDegrees(rotation.x()), Math.toDegrees(rotation.y()), Math.toDegrees(rotation.z())), NamedTextColor.GRAY)).appendNewline()
	        			.append(Component.text("- Rotation (Quaternion): %s".formatted(rotation.toString()), NamedTextColor.GRAY)).appendNewline()
	        			.appendNewline()
	        			.append(Component.text("Object count: %d".formatted(objCount), NamedTextColor.GRAY)).appendNewline()
	        			.append(Component.text("- root: %d".formatted(rootCount), NamedTextColor.GRAY)).appendNewline()
	        			.append(Component.text("- displays: %d".formatted(displayCount), NamedTextColor.GRAY)).appendNewline()
	        			.appendNewline()
	        			.append(header);
	        	
	        	sender.sendMessage(msg);
			});
		}
    }
}