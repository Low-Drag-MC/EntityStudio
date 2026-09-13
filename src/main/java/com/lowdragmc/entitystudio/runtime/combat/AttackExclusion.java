package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Who an attack leaves out: the attacker itself, and whatever it is riding or carrying — Unreal's
 * {@code IgnoreActors = {Owner, Instigator}} on the sweep (doc 32 §3.2).
 *
 * <p>"Riding or carrying" is one question in Minecraft: two entities share a ride chain when they
 * have the same root vehicle. A rider's swing must not hit its horse, and the horse's bite must not
 * hit its rider; nor must a second rider on the same horse be hit by the first's swing. An entity
 * riding nothing is its own root, so nothing unrelated is ever excluded by that rule.
 *
 * <p>One object per window, no allocation per contact — the sweep asks this for every volume it
 * passes.
 */
public final class AttackExclusion implements CollisionQueries.Exclusion {

    @Nullable
    private final Entity attacker;
    private final boolean hitSelf;
    private final boolean hitVehicle;

    public AttackExclusion(@Nullable Entity attacker, boolean hitSelf, boolean hitVehicle) {
        this.attacker = attacker;
        this.hitSelf = hitSelf;
        this.hitVehicle = hitVehicle;
    }

    @Override
    public boolean excludes(@Nullable Entity entity) {
        if (entity == null || attacker == null) {
            return false;
        }
        if (entity == attacker) {
            return !hitSelf;
        }
        return !hitVehicle && entity.getRootVehicle() == attacker.getRootVehicle();
    }
}
