package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.EntityDimensions;

/**
 * One box a body can wear, in blocks — its standing box, or a row's for a tag its mover holds ({@link TaggedShape}).
 *
 * <p>Width serves as depth too, because Minecraft's entity box does: {@code EntityDimensions.makeBoundingBox}
 * uses half the width as both the x and the z radius. There is no way to author a long body here,
 * and the honest advice (doc 28 §2.2) is to size this to the trunk and put the rest in colliders.
 *
 * <p>Defaults are the vanilla player's standing figures, so a {@code body_shape} nobody has touched
 * changes nothing about a player wearing it.
 */
public final class StanceShape {

    @Configurable(name = "es.body.width", tips = "es.body.width.tips")
    @ConfigNumber(
            range = {0.05, 16},
            wheel = 0.05)
    public float width = 0.6f;

    @Configurable(name = "es.body.height", tips = "es.body.height.tips")
    @ConfigNumber(
            range = {0.05, 16},
            wheel = 0.05)
    public float height = 1.8f;

    /** Where the eyes — and the camera — sit above the feet. */
    @Configurable(name = "es.body.eye_height", tips = "es.body.eye_height.tips")
    @ConfigNumber(
            range = {0, 16},
            wheel = 0.05)
    public float eyeHeight = 1.62f;

    public StanceShape() {}

    public StanceShape(float width, float height, float eyeHeight) {
        this.width = width;
        this.height = height;
        this.eyeHeight = eyeHeight;
    }

    /**
     * As vanilla's own record, unscaled. {@code scalable} rather than {@code fixed} so the
     * {@code SCALE} attribute keeps working on a body that has one.
     */
    public EntityDimensions dimensions() {
        return EntityDimensions.scalable(width, height).withEyeHeight(eyeHeight);
    }
}
