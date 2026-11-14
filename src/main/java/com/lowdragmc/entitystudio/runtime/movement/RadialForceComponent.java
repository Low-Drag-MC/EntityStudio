package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodies;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A push, or a pull, on everything within a radius — Unreal's {@code URadialForceComponent}: while active, a force
 * every tick on what is in range, and {@link #fireImpulse} for one shove. A strength below zero pulls, as in Unreal.
 *
 * <p>It reaches every body in the radius, whatever moves it:
 *
 * <ul>
 *   <li>A body a mover drives (a player's included) is pushed by its own mover: a one-tick additive
 *       {@link LinearVelocityMove} scheduled as the server's
 *       ({@link MovementComponent#scheduleLayeredMoveAsAuthority}), so the driving client runs it on the same frame
 *       rather than being corrected into it. Unreal's radial force never reaches a Mover pawn
 *       ({@code UMoverComponent} is not a {@code UMovementComponent}); Mover's answer for a server-decided push is
 *       this "Schedule Layered Move (Authority)".
 *   <li>Anything else (a zombie, a vanilla player) is pushed as Minecraft pushes it: {@code Entity.push}, with the
 *       client told at once ({@code hurtMarked}), as a hit's knockback is.
 * </ul>
 *
 * <p>A force is a change of velocity every tick, building against whatever holds the body back (friction, drag, its own
 * walking) to a speed of its own: Unreal's {@code AddForce}. An impulse is one change of velocity: {@code AddImpulse}
 * with {@code bVelChange}, the only kind a body without a mass can take.
 *
 * <p>Server only: a client's copy of the prefab (the one drawing its effects) pushes nothing, because what moves bodies
 * is decided where bodies are simulated.
 */
@ScriptClass(category = "es_movement")
public class RadialForceComponent extends ESComponent {

    public static final String TYPE = "radial_force";

    /** Unreal's {@code ERadialImpulseFalloff}. */
    public enum Falloff {
        /** As strong at the edge as at the middle — Unreal's {@code RIF_Constant}. */
        CONSTANT,
        /** Fading to nothing at the edge — Unreal's {@code RIF_Linear}. */
        LINEAR
    }

    /**
     * How far it reaches, in blocks.
     *
     * @implNote Unreal's {@code Radius}.
     */
    @Configurable(name = "es.radial_force.radius", tips = "es.radial_force.radius.tips")
    @ConfigNumber(range = {0, 256})
    @ScriptProperty(getter = "radius", setter = "setRadius")
    private float radius = 2f;

    /**
     * How near the middle nothing is pushed, in blocks. A pull that kept pulling at the middle would carry
     * everything through it and back, round and round — so a vortex has a still eye.
     *
     * @implNote Not in Unreal.
     */
    @Configurable(name = "es.radial_force.inner_radius", tips = "es.radial_force.inner_radius.tips")
    @ConfigNumber(range = {0, 256})
    @ScriptProperty(getter = "innerRadius", setter = "setInnerRadius")
    private float innerRadius = 0f;

    /**
     * How it weakens toward the edge.
     *
     * @implNote Unreal's {@code Falloff}.
     */
    @Configurable(name = "es.radial_force.falloff", tips = "es.radial_force.falloff.tips")
    @ScriptProperty(getter = "falloff", setter = "setFalloff")
    private Falloff falloff = Falloff.CONSTANT;

    /**
     * The force while active, in blocks per second per second, away from the middle; below zero pulls
     * toward it.
     *
     * @implNote Unreal's {@code ForceStrength}.
     */
    @Configurable(name = "es.radial_force.force_strength", tips = "es.radial_force.force_strength.tips")
    @ScriptProperty(getter = "forceStrength", setter = "setForceStrength")
    private float forceStrength = 10f;

    /**
     * The shove Fire Impulse gives, in blocks per second.
     *
     * @implNote Unreal's {@code ImpulseStrength}.
     */
    @Configurable(name = "es.radial_force.impulse_strength", tips = "es.radial_force.impulse_strength.tips")
    @ScriptProperty(getter = "impulseStrength", setter = "setImpulseStrength")
    private float impulseStrength = 10f;

    /**
     * Leaves alone the body this prefab is on.
     *
     * @implNote Unreal's {@code bIgnoreOwningActor}.
     */
    @Configurable(name = "es.radial_force.ignore_owning_actor", tips = "es.radial_force.ignore_owning_actor.tips")
    @ScriptProperty(getter = "ignoresOwningActor", setter = "setIgnoreOwningActor")
    private boolean ignoreOwningActor = true;

    /**
     * Leaves alone the one its prefab was spawned for — the spawn's Instigator.
     *
     * @implNote Not in Unreal, whose component skips only its own actor. {@link PrefabInstance#instigator()}. Every
     * "pull everything but me" written on Unreal's component
     * filters the caster out by hand.
     */
    @Configurable(name = "es.radial_force.ignore_instigator", tips = "es.radial_force.ignore_instigator.tips")
    @ScriptProperty(getter = "ignoresInstigator", setter = "setIgnoreInstigator")
    private boolean ignoreInstigator = true;

    /**
     * Reaches what is not alive too — a dropped item, an arrow in flight. Off, living bodies only. Simulating rigid
     * bodies are pushed either way.
     *
     * @implNote Unreal's {@code ObjectTypesToAffect}, narrowed to the one question a Minecraft entity answers.
     */
    @Configurable(name = "es.radial_force.affects_non_living", tips = "es.radial_force.affects_non_living.tips")
    @ScriptProperty(getter = "affectsNonLiving", setter = "setAffectsNonLiving")
    private boolean affectsNonLiving = false;

    public RadialForceComponent() {}

    @Override
    public String type() {
        return TYPE;
    }

    // ---- Java ----

    public float radius() {
        return radius;
    }

    public RadialForceComponent setRadius(float radius) {
        this.radius = Math.max(0f, radius);
        return this;
    }

    public float innerRadius() {
        return innerRadius;
    }

    public RadialForceComponent setInnerRadius(float innerRadius) {
        this.innerRadius = Math.max(0f, innerRadius);
        return this;
    }

    public Falloff falloff() {
        return falloff;
    }

    public RadialForceComponent setFalloff(Falloff falloff) {
        this.falloff = falloff == null ? Falloff.CONSTANT : falloff;
        return this;
    }

    public float forceStrength() {
        return forceStrength;
    }

    public RadialForceComponent setForceStrength(float forceStrength) {
        this.forceStrength = forceStrength;
        return this;
    }

    public float impulseStrength() {
        return impulseStrength;
    }

    public RadialForceComponent setImpulseStrength(float impulseStrength) {
        this.impulseStrength = impulseStrength;
        return this;
    }

    public boolean ignoresOwningActor() {
        return ignoreOwningActor;
    }

    public RadialForceComponent setIgnoreOwningActor(boolean ignore) {
        this.ignoreOwningActor = ignore;
        return this;
    }

    public boolean ignoresInstigator() {
        return ignoreInstigator;
    }

    public RadialForceComponent setIgnoreInstigator(boolean ignore) {
        this.ignoreInstigator = ignore;
        return this;
    }

    public boolean affectsNonLiving() {
        return affectsNonLiving;
    }

    public RadialForceComponent setAffectsNonLiving(boolean affects) {
        this.affectsNonLiving = affects;
        return this;
    }

    /** Who its prefab was spawned for, or null — see {@link #ignoreInstigator}. */
    @Nullable
    public Entity instigator() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.instigator();
    }

    /**
     * One shove, now, on everything in range: Impulse Strength away from the middle (toward it, below zero), as a
     * change of velocity.
     *
     * @return the bodies it reached; none on a client
     * @implNote Unreal's {@code FireImpulse}.
     */
    @ScriptCallable
    public List<Entity> fireImpulse() {
        return apply(impulseStrength);
    }

    /**
     * One tick's worth of the force, for as long as the component is enabled; Unreal's {@code Activate} /
     * {@code Deactivate} is {@code Set Component Enabled} here, or its box in Details.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        apply(forceStrength * deltaSeconds);
    }

    /**
     * Changes every body in range's velocity by {@code change} blocks per second, along the line from the
     * middle — Unreal's {@code AddRadialForce} / {@code AddRadialImpulse} on each one it overlaps.
     */
    private List<Entity> apply(float change) {
        PrefabInstance tree = tree();
        Level level = tree == null ? null : tree.level();
        if (level == null || level.isClientSide() || change == 0f || radius <= 0f) {
            return List.of();
        }
        Vec3 middle = middle(tree);
        AABB reach = new AABB(
                middle.x - radius,
                middle.y - radius,
                middle.z - radius,
                middle.x + radius,
                middle.y + radius,
                middle.z + radius);
        Entity owning = hostEntity();
        Entity instigator = tree.instigator();
        List<Entity> reached = new ArrayList<>();
        Vector3f toward = new Vector3f();
        for (Entity body : level.getEntities((Entity) null, reach, Entity::isAlive)) {
            if (ignoreOwningActor && body == owning || ignoreInstigator && body == instigator) {
                continue;
            }
            // its rigid bodies, each from its own centre, living or not, as Unreal reaches every simulating
            // primitive in range; an entity its root body moves is moved by that alone
            RigidBodies.Pushed pushed =
                    RigidBodies.pushRadially(body, middle.x, middle.y, middle.z, radius, innerRadius, change, falloff);
            if (pushed.any()) {
                reached.add(body);
            }
            if (pushed.drivesEntity() || !reaches(body)) {
                continue;
            }
            // from the middle to the body's feet, which is where Minecraft says it is
            toward.set((float) (body.getX() - middle.x), (float) (body.getY() - middle.y), (float)
                    (body.getZ() - middle.z));
            float distance = toward.length();
            if (distance > radius || distance < innerRadius || distance < 1e-4f) {
                continue;
            }
            float scale = falloff == Falloff.LINEAR ? 1f - distance / radius : 1f;
            toward.mul(change * scale / distance);
            push(body, toward);
            if (!reached.contains(body)) {
                reached.add(body);
            }
        }
        return reached;
    }

    /** Where it pushes from, in the level; the origin while it is in no tree. */
    public Vec3 centre() {
        PrefabInstance tree = tree();
        return tree == null ? Vec3.ZERO : middle(tree);
    }

    /** Where it stands in the level, in doubles ({@code ESObject.levelPosition}). */
    private Vec3 middle(PrefabInstance tree) {
        return owner().levelPosition();
    }

    private boolean reaches(Entity body) {
        return body.isAlive() && !body.isSpectator() && (affectsNonLiving || body instanceof LivingEntity);
    }

    /** One body's change of velocity, in blocks per second, by whatever moves it. */
    private static void push(Entity body, Vector3f perSecond) {
        MovementComponent mover = DrivenEntities.drivingMover(body);
        if (mover != null) {
            mover.scheduleLayeredMoveAsAuthority(
                    LinearVelocityMove.push(new Vector3f(perSecond), 0f, MoveMixMode.ADDITIVE_VELOCITY));
            return;
        }
        // Minecraft's velocity is per tick
        body.push(perSecond.x / 20f, perSecond.y / 20f, perSecond.z / 20f);
        body.hurtMarked = true;
    }
}
