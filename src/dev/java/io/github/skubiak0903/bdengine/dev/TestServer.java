package io.github.skubiak0903.bdengine.dev;

import io.github.skubiak0903.bdengine.command.BDModelCMD;
import io.github.skubiak0903.bdengine.BDModelRegistry;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.block.Block;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

public final class TestServer {
    private static final Logger LOGGER = LoggerFactory.getLogger(TestServer.class);
    private static final Pos INITIAL_SCENE_POSITION = new Pos(0, 63, 0);

    private TestServer() {
    }

    public static void main(String[] args) throws Exception {
        Path scenePath = Path.of(args.length == 0 ? "scene.json" : args[0]);
        if (!Files.isRegularFile(scenePath)) {
            throw new IllegalArgumentException("Scene JSON not found: " + scenePath.toAbsolutePath());
        }

        MinecraftServer minecraftServer = MinecraftServer.init();
        InstanceContainer instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        instance.setGenerator(unit -> unit.modifier().fillHeight(0, 63, Block.STONE));
        MinecraftServer.getGlobalEventHandler().addListener(AsyncPlayerConfigurationEvent.class, event -> {
            event.setSpawningInstance(instance);
            event.getPlayer().setRespawnPoint(new Pos(0.5, 64, 4.5));
            LOGGER.info("Configured {} to spawn in the test scene", event.getPlayer().getUsername());
        });

        String sceneJson = Files.readString(scenePath);
        BDModelRegistry.register("scene", sceneJson);
        BDModelCMD.setSpawnHandler(model -> model.setInteractionHandler(interaction -> LOGGER.info(
                "{} interacted with model node {} ({})",
                interaction.player().getUsername(),
                interaction.name(),
                interaction.hand() + (interaction.attack() ? " attack" : " interact")
        )));

        minecraftServer.start("0.0.0.0", 25565);
        LOGGER.info("Test server started on 0.0.0.0:25565; scene registered from {}", scenePath.toAbsolutePath());
        MinecraftServer.getCommandManager().register(new BDModelCMD());
        BDModelCMD.spawnModel("scene", instance, INITIAL_SCENE_POSITION);
        LOGGER.info("Initial scene spawned at {}; /model remove, /model reset, and /model debug hitbox toggle are available",
                INITIAL_SCENE_POSITION);
    }
}
