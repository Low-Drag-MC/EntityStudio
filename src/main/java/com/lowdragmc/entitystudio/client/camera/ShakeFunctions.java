package com.lowdragmc.entitystudio.client.camera;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.Constant;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;

/**
 * Works out the camera shake values kept as Photon number functions ({@link ShakeValue}): only a client has Photon's
 * functions, and only a client plays a shake.
 */
public final class ShakeFunctions {

    private ShakeFunctions() {}

    /**
     * Each saved function read once, by the tag itself: a value never changes its tag, and is gone with it. A tag
     * Photon cannot read is its zero.
     */
    private static final Map<CompoundTag, NumberFunction> READ =
            new MapMaker().weakKeys().makeMap();

    public static void install() {
        ShakeValue.install(ShakeFunctions::at);
    }

    private static float at(CompoundTag function, float progress, float chance) {
        return READ.computeIfAbsent(function, NumberFunction::deserializeWrapper)
                .get(progress, () -> chance)
                .floatValue();
    }

    /** A shake value of one of Photon's functions; a constant is kept as the plain number it is. */
    public static ShakeValue of(NumberFunction function) {
        return function instanceof Constant constant
                ? ShakeValue.of(constant.getNumber().floatValue())
                : ShakeValue.function(function.serializeWrapper());
    }

    /**
     * A function of {@code value}, to edit: a new one each time, which Photon's controls change in place. Copied, as
     * for a tag it cannot read Photon hands back the one zero it keeps for everybody.
     */
    public static NumberFunction functionOf(ShakeValue value) {
        CompoundTag saved = value.function();
        return saved == null
                ? NumberFunction.constant(value.constant())
                : NumberFunction.deserializeWrapper(saved).copy();
    }
}
