package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxSetup;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * A scene's file as the stage a prefab is simulated on (doc 65 §10.22): a sandbox made of its background, blocks and
 * objects as its edit level is made of them, played as a world it is put into has it — its stand-ins and the objects
 * kept for later left out, its placement noted, so what plays it finds its objects and anchors as it would there.
 */
public final class SceneStage {

    private SceneStage() {}

    /** Whether the scene {@code id} has a file: whether it reads is known once it is read. */
    public static boolean exists(ResourceLocation id) {
        try {
            return SceneLoader.fileFor(SceneLoader.checkId(id)).isFile();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * The sandbox the scene {@code id} makes, read from its file.
     *
     * @throws IllegalArgumentException when the scene cannot be read
     */
    public static SimulationStage.Ground setUp(MinecraftServer server, ResourceLocation id) {
        CompoundTag file = SceneFile.read(SceneLoader.fileFor(SceneLoader.checkId(id)));
        if (file == null) {
            throw new IllegalArgumentException("the server cannot read scene " + id);
        }
        RegistryAccess registries = server.registryAccess();
        SceneSettings settings = SceneFile.settings(file);
        SceneTerrain terrain = SceneTerrain.read(SceneFile.terrain(file), registries);
        SceneObjects objects = SceneObjects.read(SceneFile.objects(file));
        ChunkGenerator background = settings.background().generator(registries);
        SceneEditing.Spot start = start(settings, terrain, objects, background, registries);
        SandboxSetup setup = new SandboxSetup(
                SandboxPurpose.SIMULATION,
                SceneBackground.type(registries),
                new SceneChunkGenerator(background, terrain, objects.forPlay()),
                null,
                true,
                start.pos(),
                start.yaw(),
                start.pitch(),
                settings.dayTime());
        return new SimulationStage.Ground(setup, sandbox -> {
            ScenePlacements placements = ScenePlacements.of(sandbox);
            placements.add(ScenePlacement.asPlayed(placements.takeId(), id, settings.bounds(), objects, registries));
        });
    }

    /**
     * Its spawn anchor; else on whatever stands at the middle of its bounds — its floor, or the background's — as the
     * editor enters it, above the bounds where nothing does.
     */
    static SceneEditing.Spot start(
            SceneSettings settings,
            SceneTerrain terrain,
            SceneObjects objects,
            ChunkGenerator background,
            RegistryAccess registries) {
        SceneEditing.Spot spawn =
                settings.spawn().map(objects::get).map(SceneEditing::spotOf).orElse(null);
        if (spawn != null) {
            return spawn;
        }
        BoundingBox bounds = settings.bounds();
        int x = bounds.getCenter().getX();
        int z = bounds.getCenter().getZ();
        // the floor's layers from the level's bottom up, as the generator lays them
        List<BlockState> floor =
                background instanceof FlatLevelSource flat ? flat.settings().getLayers() : List.of();
        int minY = SceneBackground.type(registries).value().minY();
        for (int y = bounds.maxY(); y >= minY; y--) {
            BlockState state = terrain.blockAt(x, y, z);
            if (state == SceneTerrain.OUTSIDE) {
                int layer = y - minY;
                state = layer < floor.size() ? floor.get(layer) : null;
            }
            if (state != null && Heightmap.Types.MOTION_BLOCKING.isOpaque().test(state)) {
                return new SceneEditing.Spot(new Vec3(x + 0.5, y + 1, z + 0.5), 0f, 0f);
            }
        }
        return new SceneEditing.Spot(new Vec3(x + 0.5, bounds.maxY() + 1, z + 0.5), 0f, 0f);
    }
}
