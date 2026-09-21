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
        // ⚠️ A double is not a bigger float here: nothing in this project persisted one until a
        // plane constraint needed a world coordinate a float cannot name, and the first thing that
        // did failed with "No payload found for class double" — in the tests only, because the game
        // registers it (AccessorRegistries.init line 245) and this list did not.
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
        // enums, for whatever a settings struct declares. The same instance the game
        // registers (AccessorRegistries.init line 247), not a stand-in
        AccessorRegistries.registerAccessor(new EnumAccessor());
        ESAccessors.registerAll();
    }
}
