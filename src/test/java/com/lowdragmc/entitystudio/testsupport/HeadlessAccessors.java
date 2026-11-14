package com.lowdragmc.entitystudio.testsupport;

import com.lowdragmc.entitystudio.runtime.prefab.ESAccessors;
import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.CustomDirectAccessor;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.EnumAccessor;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.PrimitiveAccessor;
import com.mojang.serialization.Codec;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.util.ExtraCodecs;
import org.joml.Vector3f;

/**
 * Makes annotation-driven serialization work in a plain JUnit run.
 *
 * <p>LDLib2's own {@code AccessorRegistries.init()} cannot run outside a launched game: it registers a resource-path
 * accessor whose auto-registry walks {@code ModList}, which is null without FML. A headless test serializing a
 * {@code @Configurable float} then fails with "No payload found for class float" only because the registry is empty.
 *
 * <p>A subset of what the game registers, with the same codecs, so the NBT a test sees is byte-for-byte what the
 * game writes. Adding a type is fine; giving one a different codec than {@code AccessorRegistries.init} would make
 * tests pin a shape the game does not produce, which is worse than no test.
 */
public final class HeadlessAccessors {

    private static boolean registered;

    private HeadlessAccessors() {}

    public static synchronized void registerAll() {
        if (registered) {
            return;
        }
        registered = true;
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.INT, ByteBufCodecs.VAR_INT, int.class, Integer.class));
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.FLOAT, ByteBufCodecs.FLOAT, float.class, Float.class));
        // A double needs its own entry: the first persisted one (a plane constraint's world coordinate) failed with
        // "No payload found for class double" in the tests only, because AccessorRegistries.init registers it and
        // this list did not.
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.DOUBLE, ByteBufCodecs.DOUBLE, double.class, Double.class));
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.BOOL, ByteBufCodecs.BOOL, boolean.class, Boolean.class));
        AccessorRegistries.registerAccessor(
                PrimitiveAccessor.of(Codec.STRING, ByteBufCodecs.STRING_UTF8, String.class));
        // MoveStateBlock fields are vectors; the codec and copy mark are copied verbatim from
        // AccessorRegistries.init so a headless round trip produces the game's own bytes
        AccessorRegistries.registerAccessor(CustomDirectAccessor.builder(Vector3f.class)
                .codec(ExtraCodecs.VECTOR3F)
                .streamCodec(ByteBufCodecs.VECTOR3F)
                .copyMark(Vector3f::new)
                .build());
        // enums, for whatever a settings struct declares: the same accessor AccessorRegistries.init registers, not a
        // stand-in
        AccessorRegistries.registerAccessor(new EnumAccessor());
        ESAccessors.registerAll();
    }
}
