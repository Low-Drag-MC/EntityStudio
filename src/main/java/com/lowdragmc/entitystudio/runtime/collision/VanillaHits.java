package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * <b>Minecraft's own aiming, against our volumes</b> — the crosshair, an arrow, a snowball (doc 41 §9).
 *
 * <p>Every vanilla path that asks "what did this line hit" tests one box per entity. Two hooks make
 * it ask us too, asking as {@code es:vanilla_aim}:
 * <ul>
 *   <li>{@link #nearest} — the volume a ray meets, compared with vanilla's own answer
 *       ({@code ProjectileUtilMixin}); a volume sticking out of its body's box is found here too;</li>
 *   <li>{@link #aimsAtVolumes} — <b>precise first</b> (doc 41 §18 #5): an entity with a live volume
 *       answering the aim is not tested as a box at all, so an arrow through the gap between two
 *       legs misses, as against Unreal's per-bone bodies.</li>
 * </ul>
 *
 * <p>⚠️ Narrow on purpose: {@code Level.getEntities(box)} is also how vanilla pushes, suffocates and
 * finds targets; answering it with volumes would make a wing push players around. Only the aiming
 * helper is hooked; area effects keep the body's box ({@code Expose To Vanilla AoE} is the opt-in).
 */
public final class VanillaHits {

    private VanillaHits() {
    }

    /** One volume a vanilla ray met. */
    public record Hit(Entity entity, Vec3 location, double distanceSqr, HitResult result) {
    }

    /**
     * The nearest volume a vanilla-style ray meets, or null — bodies are left to vanilla's own test.
     *
     * @param filter vanilla's predicate for this call, applied to the volume's <b>entity</b>, which is
     *               what vanilla would have been testing
     */
    @Nullable
    public static Hit nearest(Entity shooter, Vec3 from, Vec3 to, Predicate<Entity> filter) {
        Level level = shooter.level();
        if (CollisionWorld.existing(level) == null) {
            return null;   // nothing has ever placed a volume here
        }
        for (HitResult hit : Collision.trace(level, from, to).byChannel(CollisionChannels.VANILLA_AIM_ID)
                .ignore(shooter).bodies(false).world(false).filter(filter).multi()) {
            Entity entity = hit.entity();
            if (entity == null) {
                continue;
            }
            // the first thing met, blocking or not: an arrow through a cape into a shield met the cape
            return new Hit(entity, hit.impactPoint(), from.distanceToSqr(hit.impactPoint()), hit);
        }
        return null;
    }

    /** Whether vanilla's box test should skip this entity, because its volumes answer the aim instead. */
    public static boolean aimsAtVolumes(Entity entity) {
        return Body.answersByVolumes(entity, CollisionChannels.VANILLA_AIM_ID, ~0L);
    }

    /**
     * Whether any of this entity's aimable volumes is within the player's reach — the server's side of
     * a melee hit, which checks distance against the entity's own box and would refuse a click on a
     * wing five blocks from the body. A box per volume, never one around all of them.
     */
    public static boolean anyColliderWithinReach(Player player, Entity target, double padding) {
        ESEntityRuntime runtime = ESEntityRuntime.of(target);
        if (runtime == null) {
            return false;
        }
        List<ColliderComponent> colliders = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(ColliderComponent.class, colliders);
        }
        for (ColliderComponent collider : colliders) {
            if (!collider.isActive() || !collider.isInWorld()
                    || collider.responseTo(CollisionChannels.VANILLA_AIM_ID) == ChannelResponse.IGNORE) {
                continue;
            }
            Vec3 at = collider.worldPositionAbsolute();
            double r = collider.shape().boundingRadius() * collider.worldScale();
            AABB box = new AABB(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
            if (player.canInteractWithEntity(box, padding)) {
                return true;
            }
        }
        return false;
    }
}
