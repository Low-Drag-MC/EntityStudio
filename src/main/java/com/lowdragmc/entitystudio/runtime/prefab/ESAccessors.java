package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.syncdata.AccessorRegistries;
import com.lowdragmc.lowdraglib2.syncdata.accessor.direct.CustomDirectAccessor;
import net.minecraft.network.codec.ByteBufCodecs;

/**
 * Teaches LDLib2's serializer about EntityStudio's two reference types.
 *
 * <p>A plain static method rather than an {@code @LDLibPlugin}, because the tests have to be able
 * to call the very same thing: LDLib2's own {@code AccessorRegistries.init()} cannot run outside a
 * launched game (it scans {@code ModList}, which is null), so a registration hook that only fires
 * from the mod bus would leave every unit test serializing components the game never would. Same
 * shape KilaGraph uses — registered from the mod constructor.
 *
 * <p>Priority 100 is LDLib2's band for "unique/standalone value type", which is exactly what these
 * are: a uuid and a path, both terminal, neither one a container.
 */
public final class ESAccessors {

    private static boolean registered;

    private ESAccessors() {
    }

    public static synchronized void registerAll() {
        if (registered) {
            return;   // the mod constructor and a test's @BeforeAll both call this
        }
        registered = true;

        // A copy has to be a NEW ref: ESObjectRef is mutable (remap rewrites it in place), so a
        // shared instance would let a deep copy's uuid remap reach back into the template.
        AccessorRegistries.registerAccessor(CustomDirectAccessor.builder(ESObjectRef.class)
                .codec(ESObjectRef.CODEC)
                .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                        ESObjectRef::deserialize,
                        ref -> ref.target() == null ? "" : ref.target().toString()))
                .copyMark(ref -> ESObjectRef.deserialize(
                        ref.target() == null ? "" : ref.target().toString()))
                .build(), 100);

        // AssetRef is an immutable record, so it needs no copy mark.
        AccessorRegistries.registerAccessor(CustomDirectAccessor.builder(AssetRef.class)
                .codec(AssetRef.CODEC)
                .streamCodec(ByteBufCodecs.STRING_UTF8.map(AssetRef::of, AssetRef::ref))
                .build(), 100);

        // BoneName persists as the bare string a String field wrote, so older files read unchanged.
        AccessorRegistries.registerAccessor(CustomDirectAccessor.builder(
                        com.lowdragmc.entitystudio.core.skeleton.BoneName.class)
                .codec(com.lowdragmc.entitystudio.core.skeleton.BoneName.CODEC)
                .streamCodec(ByteBufCodecs.STRING_UTF8.map(
                        com.lowdragmc.entitystudio.core.skeleton.BoneName::of,
                        com.lowdragmc.entitystudio.core.skeleton.BoneName::name))
                .build(), 100);
    }
}
