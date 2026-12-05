package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * One thing an attack found — what was met, as the query layer answers it ({@link HitResult}), and who attacked, as
 * the attack fixed it when it started ({@link AttackInfo}) — doc 41 §7.4. Unreal's
 * {@code FGameplayAbilityTargetData_SingleTargetHit} is the same pair: a hit result and the ability that made it.
 *
 * <p>The part is a volume, not a bone name. Unreal reports {@code FHitResult::BoneName}, which cannot tell two volumes
 * on one bone apart; {@link #targetPart()} is the volume itself, and the object it is mounted on says what the author
 * called it ({@link #targetPartName()}).
 *
 * <p>And it is null for a plain Minecraft entity — a cow, a zombie, a boat. Those carry no volume of ours and are met
 * as the box Minecraft gives them (their body, doc 41 §3.4), so there is no part to name and {@link #targetPartName()}
 * is empty. A graph that multiplies damage by the part has to cope with a body that has none, which is most bodies in
 * the game.
 *
 * @param result           what was met, where and how — the target is its entity, the part its volume
 * @param attack           who attacked, and as what
 * @param source           the attack volume that met the target; for a window's own shape, the
 *                         temporary volume it swings
 * @param sourceBone       the bone that shape hangs on; empty for a volume of the prefab
 * @param fraction         how far through this tick's sweep the contact was, {@code [0, 1]}; zero for
 *                         a target the volume was already inside
 * @param firstHitOnTarget whether this is the attack's first hit on this target; false for a re-hit
 *                         under a re-hit interval
 * @param reported         whether it came from the attacker's own client's report, which the server checked, and
 *                         not from the server's own sweep of the window (doc 32 §10) — the point, the normal and
 *                         the fraction are then the client's
 */
public record Hit(
        HitResult result,
        AttackInfo attack,
        @Nullable ColliderComponent source,
        String sourceBone,
        float fraction,
        boolean firstHitOnTarget,
        boolean reported) {

    public Hit {
        sourceBone = sourceBone == null ? "" : sourceBone;
    }

    /** A hit found where it is dispatched — not {@link #reported}. */
    public Hit(
            HitResult result,
            AttackInfo attack,
            @Nullable ColliderComponent source,
            String sourceBone,
            float fraction,
            boolean firstHitOnTarget) {
        this(result, attack, source, sourceBone, fraction, firstHitOnTarget, false);
    }

    /**
     * A hit on {@code target} made up by hand — what an ability or a test hands the pipeline when no
     * sweep found it: {@code part} the volume struck or null for its body.
     */
    public static Hit on(
            @Nullable Entity target,
            @Nullable ColliderComponent part,
            Vec3 point,
            Vector3f normal,
            boolean blocked,
            AttackInfo attack) {
        String type = part != null ? part.objectType() : CollisionChannels.BODY_ID;
        HitResult result = new HitResult(
                target,
                part,
                null,
                null,
                type,
                point,
                point,
                new Vector3f(normal),
                0f,
                0.0,
                point,
                point,
                blocked,
                true,
                null);
        return new Hit(result, attack, null, "", 0f, true);
    }

    // ---- what was met ----

    /**
     * The entity that was hit, or null for a volume on a tree riding nothing — the owner of a vanilla part, as Unreal's
     * {@code OtherActor} is the actor and not the component ({@link Body#ownerOf}). The part itself is
     * {@code result().entity()}.
     */
    @Nullable
    public Entity target() {
        return Body.ownerOf(result.entity());
    }

    /** The volume that was hit — the part; null for a plain entity. */
    @Nullable
    public ColliderComponent targetPart() {
        return result.volume();
    }

    /**
     * The rigid body of the level's physics that was hit — a crate; null for anything else. A hit on a bare one has no
     * {@link #target()}: nobody takes it, and pushing the crate is the handler's to decide (doc 56 §19.4 #1). One made of
     * a body's volumes (a rigid body component, doc 56 §21.7) has its entity as the target too.
     */
    @Nullable
    public PhysicsBody physicsBody() {
        PhysicsBody struck = result.physicsBody();
        if (struck == null && result.volume() != null) {
            // a volume a simulating rigid body is made of: the crate is its entity's, and pushed as any crate is
            RigidBodyComponent body = RigidBodyComponent.holding(result.volume());
            return body != null && body.isSimulatingPhysics() ? body.getPhysicsBody() : null;
        }
        return struck;
    }

    /** Where, in level space. */
    public Vec3 point() {
        return result.impactPoint();
    }

    /** The surface normal at the point, pointing back at the attack volume. */
    public Vector3f normal() {
        return result.normal();
    }

    /**
     * Whether the part answers the attack with {@code BLOCK} — the shield case: the sweep stopped here and nothing
     * behind it was met.
     *
     * <p>A vanilla hit asks the other way: its query is {@code es:vanilla_aim}, which every part blocks so that an
     * arrow stops at the first one it meets — so what it says about a shield is the part's answer to a blade
     * ({@code es:attack}), and a body is never a shield.
     *
     * <p>Nor is a crate: it stops the blade as a wall does, and the attack's actions still run for it — read as a
     * shield, an Event To Instigator never came for a blow on a crate.
     */
    public boolean blocked() {
        if (attack.vanilla()) {
            ColliderComponent part = result.volume();
            return part != null && part.responseTo(CollisionChannels.ATTACK_ID) == ChannelResponse.BLOCK;
        }
        return result.blocking() && result.physicsBody() == null;
    }

    /** The part's surface, for a spark or a sound — {@link GameplayTag#NONE} for a plain body. */
    public GameplayTag surface() {
        return result.surface();
    }

    /**
     * The name of the object the part is mounted on — {@code Head}, {@code Chest} — or empty for a
     * plain entity, which has no part.
     */
    public String targetPartName() {
        return result.partName();
    }

    /** The target's prefab tree, for a handler that wants its components; null when it has none. */
    @Nullable
    public PrefabInstance targetTree() {
        ColliderComponent part = result.volume();
        ESObject owner = part == null ? null : part.owner();
        return owner == null ? null : owner.tree();
    }

    // ---- who attacked ----

    @Nullable
    public Entity attacker() {
        return attack.attacker();
    }

    @Nullable
    public PrefabInstance attackerTree() {
        return attack.attackerTree();
    }

    /** The attack's name — what {@code On Hit} filters on. */
    public String window() {
        return attack.name();
    }

    public int windowId() {
        return attack.windowId();
    }

    public int montageInstanceId() {
        return attack.montageInstanceId();
    }

    public AttackActions actions() {
        return attack.actions();
    }

    public boolean authority() {
        return attack.authority();
    }

    /** What struck — the arrow, for a vanilla projectile; the attacker for a swing. */
    @Nullable
    public Entity causer() {
        return attack.causer();
    }

    /** Whether Minecraft's own aiming produced it rather than an attack of ours. */
    public boolean vanilla() {
        return attack.vanilla();
    }

    @Override
    public String toString() {
        Entity target = target();
        return "Hit[" + window() + " on "
                + (target == null ? "nothing" : target.getName().getString())
                + (targetPart() == null ? " (plain)" : "/" + targetPartName()) + " at " + fraction
                + (blocked() ? " blocked" : "") + (authority() ? "" : " (client)") + (reported ? " reported" : "")
                + "]";
    }
}
