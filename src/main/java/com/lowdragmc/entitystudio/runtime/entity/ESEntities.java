package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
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
     * A body whose prefab is the entity ({@link StudioEntity}), first the vertical slice's test subject (doc 16 §7). In
     * the real registry rather than behind a debug flag, so it takes the same spawn, tracking and save path as any
     * shipped entity.
     */
    public static final DeferredHolder<EntityType<?>, EntityType<StudioEntity>> STUDIO_ENTITY = ENTITY_TYPES.register(
            "studio_entity", () -> EntityType.Builder.<StudioEntity>of(StudioEntity::new, MobCategory.MISC)
                    // no box of its own: a mover gives it a character's (StudioEntity.getDimensions)
                    .sized(0f, 0f)
                    .clientTrackingRange(12)
                    .updateInterval(2)
                    .build("studio_entity"));

    /** The same, alive — see {@link StudioLivingEntity} for why it is a second type. */
    public static final DeferredHolder<EntityType<?>, EntityType<StudioLivingEntity>> STUDIO_LIVING =
            ENTITY_TYPES.register("studio_living", () -> EntityType.Builder.<StudioLivingEntity>of(
                            StudioLivingEntity::new, MobCategory.MISC)
                    .sized(0.8f, 1.9f)
                    .clientTrackingRange(12)
                    .updateInterval(2)
                    .build("studio_living"));

    /** A point of a scene ({@link SceneAnchor}): an entity only while the scene is edited. */
    public static final DeferredHolder<EntityType<?>, EntityType<SceneAnchor>> SCENE_ANCHOR = ENTITY_TYPES.register(
            "scene_anchor", () -> EntityType.Builder.<SceneAnchor>of(SceneAnchor::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f)
                    .fireImmune()
                    .clientTrackingRange(10)
                    .updateInterval(10)
                    .build("scene_anchor"));

    private ESEntities() {}

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
        // without this the type registers and then crashes the first time one spawns: LivingEntity reads its
        // attribute map in the constructor, and a type with no supplier has none. A separate event from the
        // registry's, so easy to miss
        modEventBus.addListener(ESEntities::createAttributes);
    }

    private static void createAttributes(EntityAttributeCreationEvent event) {
        event.put(STUDIO_LIVING.get(), StudioLivingEntity.createAttributes().build());
    }
}
