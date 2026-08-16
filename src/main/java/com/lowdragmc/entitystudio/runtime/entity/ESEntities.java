package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Entity types EntityStudio registers. */
public final class ESEntities {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, EntityStudio.MODID);

    /**
     * The vertical slice's test subject (doc 16 §7). Kept in the real registry rather than behind
     * a debug flag so it goes through exactly the same spawn, tracking and save path any shipped
     * entity would — a test entity that skips those proves nothing about them.
     */
    public static final DeferredHolder<EntityType<?>, EntityType<StudioEntity>> STUDIO_ENTITY =
            ENTITY_TYPES.register("studio_entity", () -> EntityType.Builder
                    .<StudioEntity>of(StudioEntity::new, MobCategory.MISC)
                    .sized(0.8f, 1.9f)
                    .clientTrackingRange(12)
                    .updateInterval(2)
                    .build("studio_entity"));

    private ESEntities() {
    }

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
    }
}
