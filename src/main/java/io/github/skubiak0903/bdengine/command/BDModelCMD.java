package io.github.skubiak0903.bdengine.command;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import io.github.skubiak0903.bdengine.BDProjectConverter;
import io.github.skubiak0903.bdengine.BDProjectInterpreter;
import io.github.skubiak0903.bdengine.BDModelRegistry;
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
		List<BDModelEntitySchema> schemas = readSceneSchemas(resolvedFile, projectEntry);
		BDModelRegistry.replace(SCENE_MODEL_IDENTIFIER, schemas);
		lastScenePath = resolvedFile;
		lastSceneEntry = projectEntry;
	}

	private static BDModelEntity hotloadScene(Path file, String projectEntry, Instance instance, Pos position) throws IOException {
		Path resolvedFile = resolveSceneFile(file);
		List<BDModelEntitySchema> schemas = readSceneSchemas(resolvedFile, projectEntry);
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
		lastScenePath = resolvedFile;
		lastSceneEntry = projectEntry;
		return candidate;
	}

	private static List<BDModelEntitySchema> readSceneSchemas(Path file, String projectEntry) throws IOException {
		return BDProjectInterpreter.getSchemaFromJson(BDProjectConverter.readProject(file, projectEntry));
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
			super("debug", "<type> [on|off|toggle]");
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