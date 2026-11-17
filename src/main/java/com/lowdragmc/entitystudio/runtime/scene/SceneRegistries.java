package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** What scenes register with the game (doc 65). */
public final class SceneRegistries {

    private static final DeferredRegister<MapCodec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, EntityStudio.MODID);

    /** A type name for the edit level's generator, which the game asks every generator for. */
    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<SceneChunkGenerator>>
            SCENE_GENERATOR = CHUNK_GENERATORS.register("scene", () -> SceneChunkGenerator.CODEC);

    private SceneRegistries() {}

    public static void register(IEventBus modEventBus) {
        CHUNK_GENERATORS.register(modEventBus);
    }
}
