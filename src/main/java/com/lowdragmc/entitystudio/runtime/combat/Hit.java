package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>One thing an attack window found</b> — the target data of design doc 32 §3.3, shaped after
 * Unreal's {@code FGameplayAbilityTargetData_SingleTargetHit}: who did it, with what, to whom, on
 * which part, where, and what the author wrote on the window. Made by {@link AttackWindow} and
 * handed to whoever answers it ({@link HitEvents}); the window itself decides nothing about damage.
 *
 * <p><b>The part is a collider, not a bone name.</b> Unreal reports {@code FHitResult::BoneName},
 * which cannot tell two volumes on one bone apart; {@link #targetPart()} is the volume itself, and
 * the object it is mounted on says what the author called it ({@link #targetPartName()}).
 *
 * <p>⚠️ <b>And it is null for a plain Minecraft entity</b> — a cow, a zombie, a boat. Those carry no
 * volume of ours and are met as the box Minecraft gives them (their body, doc 41 §3.4), so there is no
 * part to name and {@link #targetPartName()} is empty. A script that multiplies damage by the part
 * has to cope with a body that has none, which is most bodies in the game.
 *
 * @param attacker          whose swing it was — the entity the window's tree rides; null for a tree
 *                          riding nothing, which produces no hits in practice
 * @param attackerTree      that entity's prefab tree, for a handler that wants a component or a variable
 * @param source            the attack volume that met the target, in {@code Colliders} mode; null in
 *                          {@code Shape} mode, where {@link #sourceBone()} says where the shape hung
 * @param sourceBone        the bone the inline shape was on; empty in {@code Colliders} mode or for
 *                          a shape on the body itself
 * @param target            the entity that was hit, or null for a volume on a tree riding nothing
 * @param targetPart        the volume that was hit — the part; null for a plain entity
 * @param point             where, in level space
 * @param normal            the surface normal at the point, pointing back at the attack volume
 * @param fraction          how far through this tick's sweep the contact was, {@code [0, 1]}; zero
 *                          for a target the volume was already inside
 * @param blocked           whether the part answers the attack channel with {@code BLOCK} — the
 *                          shield case: the sweep stopped here and nothing behind it was met
 * @param payload           what the author wrote on the window
 * @param window            the window's name — the same string as {@code payload.tag()}
 * @param windowId          which activation of the window — one id from its begin to its end
 * @param montageInstanceId which montage play produced it, or {@code 0} from a clip player
 * @param firstHitOnTarget  whether this is the first hit of this window on this target; false for a
 *                          re-hit under a re-hit interval
 * @param authority         whether this was decided where damage may be dealt — the server. A
 *                          client's own sweep produces hits too, marked false, for things it may
 *                          do on its own: a spark, a sound, a frame of hit-stop (doc 32 §3.5)
 */
public record Hit(@Nullable Entity attacker, @Nullable PrefabInstance attackerTree,
                  @Nullable ColliderComponent source, String sourceBone,
                  @Nullable Entity target, @Nullable ColliderComponent targetPart,
                  Vec3 point, Vector3f normal, float fraction, boolean blocked,
                  HitPayload payload, String window, int windowId, int montageInstanceId,
                  boolean firstHitOnTarget, boolean authority) {

    /**
     * The name of the object the part is mounted on — {@code Head}, {@code Chest} — or empty for a
     * plain entity, which has no part.
     */
    public String targetPartName() {
        ESObject owner = targetPart == null ? null : targetPart.owner();
        return owner == null ? "" : owner.name();
    }

    /** The target's prefab tree, for a handler that wants its components; null when it has none. */
    @Nullable
    public PrefabInstance targetTree() {
        ESObject owner = targetPart == null ? null : targetPart.owner();
        return owner == null ? null : owner.tree();
    }

    /** Whether this body was met as a plain Minecraft box rather than as a volume of ours. */
    public boolean plainBody() {
        return targetPart == null;
    }

    @Override
    public String toString() {
        return "Hit[" + window + " on " + (target == null ? "nothing" : target.getName().getString())
                + (plainBody() ? " (plain)" : "/" + targetPartName()) + " at " + fraction
                + (blocked ? " blocked" : "") + (authority ? "" : " (client)") + "]";
    }
}
