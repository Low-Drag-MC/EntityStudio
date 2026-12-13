package com.lowdragmc.entitystudio.gui.editor.tool.collider;

import com.lowdragmc.entitystudio.core.collision.gen.CollisionGenerator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/** The collider generator's choices, kept for the session ({@code EditorTools.settings}). */
public final class ColliderGeneratorSettings implements IConfigurable {

    @Configurable(name = "es.tool.collider_generator.mode", tips = "es.tool.collider_generator.mode.tips")
    public CollisionGenerator.Mode mode = CollisionGenerator.Mode.AUTO;

    @Configurable(name = "es.tool.collider_generator.precision", tips = "es.tool.collider_generator.precision.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float precision = 0.5f;

    @Configurable(name = "es.tool.collider_generator.rigid_body", tips = "es.tool.collider_generator.rigid_body.tips")
    public boolean rigidBody;

    @Configurable(name = "es.tool.collider_generator.hulls", tips = "es.tool.collider_generator.hulls.tips")
    @ConfigNumber(
            range = {1, 16},
            wheel = 1)
    public int hulls = 8;

    @Configurable(name = "es.tool.collider_generator.children", tips = "es.tool.collider_generator.children.tips")
    public boolean children = true;

    @Configurable(name = "es.tool.collider_generator.replace", tips = "es.tool.collider_generator.replace.tips")
    public boolean replace = true;

    /**
     * The colliders put on are Buildable (doc 83), as the Solid preset's are: they are its colliders. Read as they are
     * put on, not part of {@link #choices()}: it changes nothing fitted, and ticking it must not fit everything again.
     */
    @Configurable(name = "es.tool.collider_generator.buildable", tips = "es.tool.collider_generator.buildable.tips")
    public boolean buildable = true;

    /** The choices as they are now, to compare with the ones a result was made with. */
    Choices choices() {
        return new Choices(mode, Math.max(0, Math.min(1, precision)), rigidBody, Math.max(1, hulls), children, replace);
    }

    record Choices(
            CollisionGenerator.Mode mode,
            float precision,
            boolean rigidBody,
            int hulls,
            boolean children,
            boolean replace) {

        /** {@code moving}: the object will be part of a rigid body, this tool's or one already above it. */
        CollisionGenerator.Options options(double scale, boolean moving) {
            return new CollisionGenerator.Options(mode, precision, moving, hulls, scale);
        }
    }
}
