package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.registries.datamaps.DataMapType;
import net.neoforged.neoforge.registries.datamaps.RegisterDataMapTypesEvent;

/**
 * <b>Which profile a vanilla entity's body is</b> — the data map {@code entitystudio:body_profile}
 * (doc 41 §3.5), keyed by entity type or entity type tag, so a data pack decides it:
 * {@code data/<ns>/data_maps/entity_type/body_profile.json} →
 * {@code {"values": {"minecraft:arrow": "es:overlap_all"}}}.
 *
 * <p>Synced to clients, because queries run on both sides and must agree on what a body answers.
 */
public final class BodyProfiles {

    public static final DataMapType<EntityType<?>, String> BODY_PROFILE = DataMapType.builder(
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "body_profile"),
                    Registries.ENTITY_TYPE,
                    Codec.STRING)
            .synced(Codec.STRING, false)
            .build();

    private BodyProfiles() {}

    /** Mod bus. */
    public static void register(RegisterDataMapTypesEvent event) {
        event.register(BODY_PROFILE);
    }
}
