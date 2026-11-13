package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A body damaged — Unreal's {@code FAIDamageEvent}.
 *
 * @param damagedActor the body hurt — whose perception perceives it
 * @param instigator   who did it — the stimulus's source; a hurt nobody did is not perceived
 * @param amount       how much — the stimulus's strength
 * @param location     where it came from; null for where the hit landed, or else the hurt body
 * @param hitLocation  where it landed; null for where it came from, or else the hurt body
 * @param tag          what kind — a damage type's id for one reported by the server
 */
public record DamageEvent(
        Entity damagedActor,
        Entity instigator,
        float amount,
        @Nullable Vec3 location,
        @Nullable Vec3 hitLocation,
        String tag) {

    /**
     * Where it came from, falling back as Unreal's header says it does. Its {@code FAIDamageEvent::Compile} instead
     * copies the missing one over the present one; that is not followed.
     */
    public Vec3 resolvedLocation() {
        return location != null ? location : hitLocation != null ? hitLocation : damagedActor.position();
    }

    /** Where it landed, falling back the same way. */
    public Vec3 resolvedHitLocation() {
        return hitLocation != null ? hitLocation : location != null ? location : damagedActor.position();
    }
}
