package com.lowdragmc.entitystudio.mixin.client;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * <b>Where vanilla's camera keeps its eyes</b> — the eye height it eases toward the body's each tick
 * ({@code Camera.tick}), which is what crouching lowers the view by and what {@code Camera.setup}
 * puts the camera at.
 *
 * <p>A camera rig is placed at the first moment Minecraft asks for the camera — its angle event —
 * and the eyes are only set after that, from these two private fields. Reading them lets the whole
 * rig be placed at once from the same eyes vanilla is about to use ({@code ESCameraDriver}).
 */
@Mixin(Camera.class)
public interface CameraAccessor {

    @Accessor("eyeHeight")
    float entitystudio$eyeHeight();

    @Accessor("eyeHeightOld")
    float entitystudio$eyeHeightOld();

    /** Written by a cut to something else to look through: eased, the view would slide to its eyes over a few ticks. */
    @Accessor("eyeHeight")
    void entitystudio$setEyeHeight(float eyeHeight);

    @Accessor("eyeHeightOld")
    void entitystudio$setEyeHeightOld(float eyeHeightOld);
}
