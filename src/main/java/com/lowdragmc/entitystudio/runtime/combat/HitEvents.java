package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BodyEvents;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a hit goes</b> — both sides of it, in the order doc 41 §6.3 fixes:
 * <ol>
 *   <li><b>the attacker</b>: the attacking entity ({@code Body#onHit}), then the volume that swung
 *       ({@code ColliderComponent#onHit});</li>
 *   <li><b>the defender</b>: the entity ({@code Body#onTakeHit}), then the part that was struck
 *       ({@code ColliderComponent#onTakeHit}) — {@link Hit#blocked()} says whether one of its volumes
 *       stopped it, which is all a shield, a parry or a stagger needs;</li>
 *   <li><b>everybody else</b>: {@link AttackHitEvent} on the NeoForge bus;</li>
 *   <li><b>the attack's actions</b> last ({@link AttackActions}): run by the attacker's
 *       {@link HitReceiver} — its ability system, on whichever of its mounts it sits — applying the
 *       effects and sending the events, then its {@link AttackActions#more More Actions} here. Last on
 *       purpose: the defender has been told by then, so a guard it raised in {@code On Take Hit} (a
 *       tag, a block) is already there for the effects' requirements to see.</li>
 * </ol>
 *
 * <p>Unreal sends a blocking hit to both components and both actors
 * ({@code DispatchBlockingHit}, {@code PrimitiveComponent.cpp:3588}), each side actor first and
 * component second ({@code AActor::InternalDispatchBlockingHit}, {@code Actor.cpp:3525–3548}); it has
 * no melee hit event of its own, so this is that rule applied to ours. Until this round only the
 * attacker heard a hit and the defender heard only a block.
 *
 * <p>⚠️ <b>Both sides send.</b> The client sweeps its own windows for what it may do on its own — a
 * spark, a sound. A listener that deals damage, or does anything else the server owns, checks
 * {@link Hit#authority()}; nothing here does it for them, because the query is not the decision.
 */
public final class HitEvents {

    private HitEvents() {}

    /** Tells both sides of one hit, then the bus, then runs the attack's actions — see the class note. */
    public static void dispatch(Hit hit) {
        // ⚠️ Damage a handler deals for this hit names it on its own source — an effect through its
        // context's hit, Apply Damage through EsDamage.applyPoint — so the defender can ask which
        // window and which part without anything held open around this delivery.
        BodyEvents attacker = Body.events(hit.attacker());
        if (attacker != null) {
            attacker.hit.broadcast(hit);
        }
        if (hit.source() != null) {
            hit.source().broadcastHit(hit);
        }
        BodyEvents target = Body.events(hit.target());
        if (target != null) {
            target.takeHit.broadcast(hit);
        }
        if (hit.targetPart() != null) {
            hit.targetPart().broadcastTakeHit(hit);
        }
        BodyEvents.post(new AttackHitEvent(hit));
        HitReceiver actions = actionsOf(hit.attacker());
        if (actions != null) {
            try {
                actions.onHit(hit);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a hit action threw on {}", hit, e);
            }
        }
        // ⚠️ Not the receiver's: a kind Java registered needs no ability system, and a grab on a
        // character without one is still a grab
        if (hit.authority() && hit.actions().runFor(hit)) {
            for (AttackAction action : hit.actions().more) {
                try {
                    action.run(hit);
                } catch (RuntimeException e) {
                    EntityStudio.LOGGER.error(
                            "[es] the attack action {} threw on {}",
                            action.type().id(),
                            hit,
                            e);
                }
            }
        }
    }

    /**
     * Who runs an attack's actions: the attacker's receiver — its ability system — found on the
     * <b>entity</b>, so a sword mounted as a prefab of its own swings with the character's.
     */
    @Nullable
    static HitReceiver actionsOf(@Nullable Entity attacker) {
        ESEntityRuntime runtime = attacker == null ? null : ESEntityRuntime.of(attacker);
        return runtime == null ? null : runtime.find(HitReceiver.class);
    }
}
