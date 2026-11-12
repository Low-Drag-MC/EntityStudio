package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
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
    public static final DeferredHolder<EntityType<?>, EntityType<StudioEntity>> STUDIO_ENTITY = ENTITY_TYPES.register(
            "studio_entity", () -> EntityType.Builder.<StudioEntity>of(StudioEntity::new, MobCategory.MISC)
                    // no box of its own: a mover gives it a character's (StudioEntity.getDimensions)
                    .sized(0f, 0f)
                    .clientTrackingRange(12)
                    .updateInterval(2)
                    .build("studio_entity"));

    /**
     * <b>The same thing, alive</b> — see {@link StudioLivingEntity} for why it is a second type
     * rather than the first one growing health.
     */
    public static final DeferredHolder<EntityType<?>, EntityType<StudioLivingEntity>> STUDIO_LIVING =
            ENTITY_TYPES.register("studio_living", () -> EntityType.Builder.<StudioLivingEntity>of(
                            StudioLivingEntity::new, MobCategory.MISC)
                    .sized(0.8f, 1.9f)
                    .clientTrackingRange(12)
                    .updateInterval(2)
                    .build("studio_living"));

    private ESEntities() {}

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
        // ⚠️⚠️ Without this the type registers and then CRASHES the first time one spawns:
        // LivingEntity reads its attribute map in the constructor, and a type with no supplier has
        // none. It is a separate event from the registry's own, which is exactly why it is easy to
        // ship a living entity type that has never been spawned in a test.
        modEventBus.addListener(ESEntities::createAttributes);
    }

    private static void createAttributes(EntityAttributeCreationEvent event) {
        event.put(STUDIO_LIVING.get(), StudioLivingEntity.createAttributes().build());
    }
}
