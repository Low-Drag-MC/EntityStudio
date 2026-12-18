package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * An entity that carries no prefab — a villager, a vanilla mob, a vanilla-drawn player: at its feet, turned as a prefab
 * on it would be, so an effect authored against a body sits the same way on one.
 */
public record EntityAnchor(Entity entity) implements FxAnchor {

    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        Vec3 at = entity.getPosition(partialTicks);
        dest.translation((float) at.x, (float) at.y, (float) at.z);
        dest.rotate(IESEntity.of(entity).esOrientation(partialTicks, new Quaternionf()));
        dest.rotateY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN));
        return true;
    }

    @Override
    public boolean alive() {
        return !entity.isRemoved();
    }
}
