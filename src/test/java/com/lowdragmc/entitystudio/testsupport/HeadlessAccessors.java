package com.lowdragmc.entitystudio.testsupport;

import com.lowdragmc.entitystudio.runtime.prefab.ESAccessors;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.PrimitiveAccessor;
import com.mojang.serialization.Codec;
import net.minecraft.network.codec.ByteBufCodecs;

/**
 * Makes annotation-driven serialization work in a plain JUnit run.
 *
 * <p>LDLib2's own {@code AccessorRegistries.init()} <b>cannot</b> run outside a launched game: it
 * registers a resource-path accessor whose auto-registry walks {@code ModList}, which is null
 * without FML. So a headless test that serializes a {@code @Configurable float} fails with
 * "No payload found for class float" — not because anything is wrong, but because the registry is
 * empty.
 *
 * <p>What is registered here is a subset of what the game registers, with the <b>same codecs</b>, so
 * the NBT a test sees is byte-for-byte what the game would write. Adding a type here is fine; giving
 * one a different codec than {@code AccessorRegistries.init} uses would make these tests pin a shape
 * the game does not produce, which is worse than having no test.
 */
public final class HeadlessAccessors {

    private static boolean registered;

    private HeadlessAccessors() {
    }

    public static synchronized void registerAll() {
        if (registered) {
            return;
        }
        registered = true;
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.INT, ByteBufCodecs.VAR_INT, int.class, Integer.class));
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.FLOAT, ByteBufCodecs.FLOAT, float.class, Float.class));
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.BOOL, ByteBufCodecs.BOOL, boolean.class, Boolean.class));
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.STRING, ByteBufCodecs.STRING_UTF8, String.class));
        ESAccessors.registerAll();
    }
}
