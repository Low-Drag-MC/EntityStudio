package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BodyEvents;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Where a hit goes</b> — both sides of it, in the order doc 41 §6.3 fixes:
 * <ol>
 *   <li><b>the attacker</b>: the attacking entity ({@code Body#onHit}), then the volume that swung
 *       ({@code ColliderComponent#onHit});</li>
 *   <li><b>the defender</b>: the entity ({@code Body#onTakeHit}), then the part that was struck
 *       ({@code ColliderComponent#onTakeHit}) — {@link Hit#blocked()} says whether one of its volumes
 *       stopped it, which is all a shield, a parry or a stagger needs;</li>
 *   <li><b>everybody else</b>: {@link AttackHitEvent} on the NeoForge bus;</li>
 *   <li><b>the attacking window's actions</b> last: the {@link HitReceiver}s on the attacking tree —
 *       the ability system applying the window's effect. Last on purpose: the defender has been told
 *       by then, so a guard it raised in {@code On Take Hit} (a tag, a block) is already there for
 *       the effect's requirements to see.</li>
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

    private HitEvents() {
    }

    /** The sink an attack window on {@code tree} hands its hits to. */
    public static AttackWindow.Sink sinkFor(@Nullable PrefabInstance tree) {
        List<HitReceiver> actions = tree == null ? List.of()
                : tree.root().getComponentsInChildren(HitReceiver.class, new ArrayList<>(2));
        return hit -> dispatch(hit, actions);
    }

    /** Tells both sides of one hit, then the bus, then {@code actions} — see the class note. */
    public static void dispatch(Hit hit, List<HitReceiver> actions) {
        // ⚠️⚠️ The whole delivery is inside the hit's context, so that anything the handlers do — an
        // Apply Damage, an effect — is recognisable on the receiving side as THIS swing rather than
        // as damage from nowhere. That is the single reason a defender can ask which window hit it,
        // which part, and what the payload said.
        try (var scope = HitContext.enter(HitContext.Origin.ATTACK_WINDOW, hit)) {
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
            for (int i = 0; i < actions.size(); i++) {
                try {
                    actions.get(i).onHit(hit);
                } catch (RuntimeException e) {
                    EntityStudio.LOGGER.error("[es] a hit action threw on {}", hit, e);
                }
            }
        }
    }
}
