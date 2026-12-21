package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.collision.Body;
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
public final class AttackExclusion {

    @Nullable
    private final Entity attacker;

    private final boolean hitSelf;
    private final boolean hitVehicle;
    private final boolean hitAllies;

    public AttackExclusion(@Nullable Entity attacker, boolean hitSelf, boolean hitVehicle, boolean hitAllies) {
        this.attacker = attacker;
        this.hitSelf = hitSelf;
        this.hitVehicle = hitVehicle;
        this.hitAllies = hitAllies;
    }

    /** Whether this attack leaves {@code entity} out. */
    public boolean excludes(@Nullable Entity entity) {
        entity = Body.ownerOf(entity);
        if (entity == null || attacker == null) {
            return false;
        }
        if (entity == attacker) {
            return !hitSelf;
        }
        if (!hitVehicle && entity.getRootVehicle() == attacker.getRootVehicle()) {
            return true;
        }
        return !hitAllies && friends(attacker, entity);
    }

    /** Whether a blow between these two is not an attack: they are on one side, and that side does not hurt its own. */
    public static boolean friends(Entity one, Entity other) {
        // our teams first, and they are the whole answer where they make the two friends: a team that lets its
        // members hurt each other is struck (Teams.canCauseDamage, doc 52 §4.19.20) — which vanilla's allies question,
        // saying yes to teammates as well, would hide
        if (Teams.friendsByTeam(one, other)) {
            return !Teams.canCauseDamage(one, other);
        }
        return allied(one, other);
    }

    /**
     * Minecraft's own answer to "are these two on the same side": a scoreboard team, or a tamed animal and its owner
     * ({@code Entity.isAlliedTo}, overridden only by {@code TamableAnimal}, {@code AbstractIllager} and {@code Evoker})
     * — and, where both are on a team of ours, our teams' answer alone, which that question gives too
     * ({@code EntityMixin}, {@link Teams#alliedByTeams}). Two entities on no team are not allied, so nothing is
     * excluded by this unless somebody said so.
     *
     * <p>Asked both ways round, because vanilla's is not symmetric: a wolf answers that it is allied to its owner,
     * while the owner — a player with no team — answers that it is not allied to the wolf. One direction would let the
     * owner cut the wolf down while the wolf cannot bite its owner, which is not what "do not hit my own side" means.
     */
    public static boolean allied(Entity one, Entity other) {
        return one.isAlliedTo(other) || other.isAlliedTo(one);
    }
}
