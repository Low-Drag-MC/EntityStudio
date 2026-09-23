package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import org.jetbrains.annotations.Nullable;

/**
 * <b>How much room this body takes up in the world</b> — the one box Minecraft moves, pushes and
 * looks out of, sized by the prefab instead of by the host entity's class.
 *
 * <p>This is doc 28's first layer and only that: the movement shape. It says nothing about what can
 * hit the body (that is a {@code collider}, layer two) and it is deliberately one per driving tree,
 * because an entity has exactly one bounding box. Unreal draws the same line — the capsule a
 * {@code CharacterMovementComponent} moves is a single, always-upright shape and the mesh's collision
 * is a separate, query-only affair ({@code Character.h:358}, {@code BaseEngine.ini} {@code CharacterMesh}).
 *
 * <h2>Per stance, decided by the mover</h2>
 *
 * <p>One box per {@link Stance}. Which stance applies is the driving mover's answer
 * ({@code MovementComponent.stance()}), never the shift key's: a mover that only ever stands has a
 * body that only ever has the standing box, and pressing shift does nothing to it. That is what makes
 * a dragon a dragon without a line of code saying "no crouching" — see doc 28 §4 for why the rule is
 * additive.
 *
 * <p>The boxes reach the entity through NeoForge's {@code EntityEvent.Size}, fired from
 * {@code Entity.refreshDimensions()} for players as for everything else, so no mixin is involved
 * and the eye height — the camera — comes along for free ({@code Entity.java:2970}).
 *
 * <h2>Growing needs room</h2>
 *
 * <p>Vanilla does not push a <i>player</i> out of blocks when its box grows
 * ({@code refreshDimensions}'s {@code !(this instanceof Player)}), so a body standing up under a low
 * ceiling would simply be inside the ceiling. The mover therefore holds the smaller stance until
 * there is room — Mover 2.0's {@code FStanceModifier::CanExpand()} — and {@link BodyShapes#settle}
 * is where that decision lives.
 *
 * <h2>What is not here</h2>
 *
 * <p>{@code noPhysics} for a flying body is not in this component yet: {@code Player.tick()} writes
 * {@code noPhysics = isSpectator()} every tick ({@code Player.java:258}), so for a player host it
 * would take a mixin rather than a field. Recorded in doc 28 §3 as a follow-up.
 */
public class BodyShapeComponent extends ESComponent {

    public static final String TYPE = "body_shape";

    @Configurable(name = "es.body.standing", subConfigurable = true)
    protected final StanceShape standing = new StanceShape(0.6f, 1.8f, 1.62f);

    @Configurable(name = "es.body.crouching", subConfigurable = true)
    protected final StanceShape crouching = new StanceShape(0.6f, 1.5f, 1.27f);

    @Configurable(name = "es.body.prone", subConfigurable = true)
    protected final StanceShape prone = new StanceShape(0.6f, 0.6f, 0.4f);

    @Configurable(name = "es.body.swimming", subConfigurable = true)
    protected final StanceShape swimming = new StanceShape(0.6f, 0.6f, 0.4f);

    @Configurable(name = "es.body.gliding", subConfigurable = true)
    protected final StanceShape gliding = new StanceShape(0.6f, 0.6f, 0.4f);

    /**
     * Whether {@link #stepHeight} replaces the host's own step height in the mover's environment.
     *
     * <p>Off by default so that adding this component changes nothing a body was already doing; a
     * pig keeps stepping up its own 0.6 until somebody says otherwise. A flag beside the number
     * rather than a sentinel value, because every height is a legal one.
     */
    @Configurable(name = "es.body.override_step_height", tips = "es.body.override_step_height.tips")
    protected boolean overrideStepHeight = false;

    /** How high the body steps without jumping, in blocks. Vanilla's player is 0.6. */
    @Configurable(name = "es.body.step_height", tips = "es.body.step_height.tips")
    @ConfigNumber(range = {0, 4}, wheel = 0.1)
    protected float stepHeight = 0.6f;

    /**
     * <b>What this body answers as, to queries</b> — the collision profile of the entity's own box
     * (doc 41 §3.4), shown as its preset. Unreal's capsule profile ({@code Pawn}). Nothing to do with
     * walking: that is the boxes above.
     */
    @Configurable(name = "es.body.collision_preset", tips = "es.body.collision_preset.tips")
    protected com.lowdragmc.entitystudio.core.collision.ProfileName collisionProfile =
            com.lowdragmc.entitystudio.core.collision.ProfileName.of(
                    com.lowdragmc.entitystudio.core.collision.CollisionProfiles.BODY);

    /** The profile this body's box answers queries as. */
    public String collisionProfile() {
        return collisionProfile.id();
    }

    public void setCollisionProfile(String profile) {
        this.collisionProfile = com.lowdragmc.entitystudio.core.collision.ProfileName.of(profile);
    }

    /**
     * The entity this shape was applied to, held so that switching the component off can hand the
     * entity its own box back. Captured when the tree is whole ({@link #onLoaded}), because
     * {@link #onDisable} is promised the tree but the fastest way to have nothing to ask is to
     * ask it too late.
     */
    @Nullable
    private transient Entity host;

    @Override
    public String type() {
        return TYPE;
    }

    /** The box for one stance, unscaled. */
    public StanceShape shape(Stance stance) {
        return switch (stance) {
            case STANDING -> standing;
            case CROUCHING -> crouching;
            case PRONE -> prone;
            case SWIMMING -> swimming;
            case GLIDING -> gliding;
        };
    }

    /** The box for one stance as vanilla's record, unscaled. */
    public EntityDimensions dimensions(Stance stance) {
        return shape(stance).dimensions();
    }

    public boolean overridesStepHeight() {
        return overrideStepHeight;
    }

    public float stepHeight() {
        return stepHeight;
    }

    public void setStepHeight(float stepHeight, boolean override) {
        this.stepHeight = stepHeight;
        this.overrideStepHeight = override;
    }

    /** Authors one stance's box — what a test or an importer does instead of clicking rows. */
    public BodyShapeComponent set(Stance stance, float width, float height, float eyeHeight) {
        StanceShape target = shape(stance);
        target.width = width;
        target.height = height;
        target.eyeHeight = eyeHeight;
        return this;
    }

    // ---- reaching the entity ----

    @Override
    public void onLoaded() {
        var tree = tree();
        host = tree == null ? null : tree.host();
    }

    /** Switched on: the host takes this shape at once, rather than on the next stance change. */
    @Override
    public void onEnable() {
        if (host != null) {
            BodyShapes.applyIfChanged(host);
        }
    }

    /**
     * Switched off, removed, or the tree destroyed: the host gets its own box back.
     *
     * <p>Every removal path arrives here — {@code ESEntityRuntime.release} takes the tree out of
     * its map <i>before</i> destroying it, so by the time this runs the resolver already answers
     * "no shape" for the entity and one refresh restores vanilla's dimensions.
     */
    @Override
    public void onDisable() {
        if (host != null) {
            BodyShapes.applyIfChanged(host);
            BodyShapes.applyStepHeight(host, null);
        }
    }

    @Override
    public String toString() {
        return "BodyShapeComponent{standing=" + standing.width + "x" + standing.height + "}";
    }
}
