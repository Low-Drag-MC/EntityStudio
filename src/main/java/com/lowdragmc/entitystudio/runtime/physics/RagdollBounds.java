package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What an entity is drawn within while it ragdolls</b> (doc 56 §20): its own box, grown by its simulating bodies' — UE
 * bounds a simulating skeletal mesh by its bodies ({@code BoundsBodies}). Asked by the culling of every entity drawn, so an
 * entity in a level with no ragdoll pays one map lookup.
 */
public final class RagdollBounds {

    /** The bodies are drawn up to a tick behind where the physics has them */
    private static final double MARGIN = 0.5;
    /** The level's thread's own: the client draws on it */
    private static final List<PoseSourceComponent> SOURCES = new ArrayList<>();
    private static final double[] BOX = new double[6];

    private RagdollBounds() {
    }

    /** {@code box} grown by the entity's simulating bodies; {@code box} itself when it has none. */
    public static AABB cullingBox(Entity entity, AABB box) {
        Level level = entity.level();
        LevelPhysicsScene scene = level.isClientSide() ? LevelPhysicsScene.existing(level) : null;
        if (scene == null || scene.isEmpty() || !scene.onItsThread()) {
            return box;
        }
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return box;
        }
        SOURCES.clear();
        runtime.findAll(PoseSourceComponent.class, SOURCES);
        BOX[0] = box.minX;
        BOX[1] = box.minY;
        BOX[2] = box.minZ;
        BOX[3] = box.maxX;
        BOX[4] = box.maxY;
        BOX[5] = box.maxZ;
        boolean grown = false;
        for (PoseSourceComponent source : SOURCES) {
            grown |= source.physics().scene() == scene && source.physics().growBounds(BOX);
        }
        SOURCES.clear();
        return grown ? new AABB(BOX[0] - MARGIN, BOX[1] - MARGIN, BOX[2] - MARGIN, BOX[3] + MARGIN, BOX[4] + MARGIN,
                BOX[5] + MARGIN) : box;
    }
}
