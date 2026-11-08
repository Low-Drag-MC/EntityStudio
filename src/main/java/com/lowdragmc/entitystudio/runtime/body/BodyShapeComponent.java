package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavModifier;
import com.lowdragmc.entitystudio.runtime.navigation.NavModifierSource;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.runtime.collision.CanBeCharacterBase;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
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
     * Whether Step Height replaces the body's own step height — vanilla's Step Height attribute.
     *
     * <p>Off by default so that adding this component changes nothing a body was already doing; a
     * pig keeps stepping up its own 0.6 until somebody says otherwise. A flag beside the number
     * rather than a sentinel value, because every height is a legal one.
     */
    @Configurable(name = "es.body.override_step_height", tips = "es.body.override_step_height.tips")
    @ScriptProperty(setter = "setOverrideStepHeight")
    protected boolean overrideStepHeight = false;

    /**
     * How high the body steps without jumping, in blocks, while Override Step Height is on — Unreal's
     * {@code MaxStepHeight}. Vanilla's player is 0.6.
     */
    @Configurable(name = "es.body.step_height", tips = "es.body.step_height.tips")
    @ConfigNumber(range = {0, 4}, wheel = 0.1)
    @ScriptProperty(setter = "setStepHeight", keywords = "max step height")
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

    /**
     * <b>Whether the box meets the level's rigid bodies</b> — crates, ragdolls: it pushes them, and they stop, carry and
     * push it; off, the two pass through each other. Unreal's capsule with its physics collision on, and off as a game turns
     * it when the character's ragdoll takes over. Queries are the profile's, not this. On the side it is set on.
     */
    @Configurable(name = "es.body.physics_collision", tips = "es.body.physics_collision.tips")
    @ScriptProperty(getter = "isPhysicsCollisionEnabled", setter = "setPhysicsCollisionEnabled")
    protected boolean physicsCollision = true;

    /**
     * Whether another body may step up onto a part of this one — Unreal's capsule's {@code CanCharacterStepUpOn}, no for a
     * character ({@code Character.cpp}), which its pawn answers for every part of it ({@code APawn::CanBeBaseForCharacter}):
     * its colliders' and rigid bodies' shapes, its ragdoll. Yes or the owner's: each part as it says.
     */
    @Configurable(name = "es.body.can_character_step_up_on", tips = "es.body.can_character_step_up_on.tips")
    @ScriptProperty(getter = "canCharacterStepUpOn", setter = "setCanCharacterStepUpOn")
    protected CanBeCharacterBase canCharacterStepUpOn = CanBeCharacterBase.NO;

    /**
     * <b>Whether navigation takes the body's box for something in the way</b> — Unreal's {@code bDynamicObstacle} on a
     * shape (doc 60 §3.1): the ground under it becomes the obstacle area, so a path goes round whenever there is a way
     * round, and it follows the body. Off by default: a body is in nobody's way.
     */
    @Configurable(name = "es.body.dynamic_obstacle", tips = "es.body.dynamic_obstacle.tips")
    protected boolean dynamicObstacle = false;

    /** Whether the obstacle's area is the obstacle area — Unreal's {@code bUseSystemDefaultObstacleAreaClass}. */
    @Configurable(name = "es.body.use_system_default_obstacle_area", tips = "es.body.use_system_default_obstacle_area.tips")
    protected boolean useSystemDefaultObstacleArea = true;

    /** The obstacle's area when it is not the obstacle area, blank for none — Unreal's {@code AreaClassOverride}. */
    @Configurable(name = "es.body.obstacle_area_override", tips = "es.body.obstacle_area_override.tips")
    protected NavAreaName obstacleAreaOverride = NavAreaName.NONE;

    @Nullable
    private transient NavModifierSource obstacle;
    @Nullable
    private transient NavigationSystem obstacleSystem;

    /**
     * The profile this body's box answers queries as — Unreal's {@code GetCollisionProfileName} on the
     * capsule. Nothing to do with walking: that is the boxes.
     */
    @ScriptCallable(name = "getCollisionProfileName", pure = true)
    public String collisionProfile() {
        return collisionProfile.id();
    }

    /**
     * Puts this body's box on another profile — Unreal's {@code SetCollisionProfileName} on the capsule. The
     * next query sees it. A blank name changes nothing.
     *
     * @param profile the profile's id — {@code es:body}, say
     */
    @ScriptCallable(name = "setCollisionProfileName")
    public void setCollisionProfile(@ScriptPin(kind = "collision_profile") String profile) {
        if (profile != null && !profile.isBlank()) {
            this.collisionProfile = com.lowdragmc.entitystudio.core.collision.ProfileName.of(profile.strip());
        }
    }

    public boolean isPhysicsCollisionEnabled() {
        return physicsCollision;
    }

    @ConfigSetter(field = "physicsCollision")
    public void setPhysicsCollisionEnabled(boolean enabled) {
        physicsCollision = enabled;
        if (host != null && isActive()) {
            EntityShapes.setPhysicsCollision(host, enabled);
        }
    }

    public CanBeCharacterBase canCharacterStepUpOn() {
        return canCharacterStepUpOn;
    }

    public void setCanCharacterStepUpOn(CanBeCharacterBase stepUpOn) {
        if (stepUpOn != null) {
            canCharacterStepUpOn = stepUpOn;
        }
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
        if (Float.isFinite(stepHeight)) {
            // the Inspector's range: a script's number in centimetres would otherwise step the body over houses
            this.stepHeight = Math.clamp(stepHeight, 0f, MAX_STEP);
        }
        this.overrideStepHeight = override;
        reapplyStep();
    }

    public void setStepHeight(float stepHeight) {
        setStepHeight(stepHeight, overrideStepHeight);
    }

    public void setOverrideStepHeight(boolean override) {
        setStepHeight(stepHeight, override);
    }

    /**
     * The step the body takes now, not at its mover's next tick — when this is the shape the body goes by: the one
     * its driving mover reads. A shape anywhere else on the tree decides nothing about the body's step, and writing
     * it here would only be taken back at the mover's next tick.
     */
    private void reapplyStep() {
        if (host != null && isActive()) {
            var mover = com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.drivingMover(host);
            if (mover != null && mover.bodyShape() == this) {
                BodyShapes.applyStepHeight(host, this);
            }
        }
    }

    /** Authors one stance's box — what a test or an importer does instead of clicking rows. */
    public BodyShapeComponent set(Stance stance, float width, float height, float eyeHeight) {
        StanceShape target = shape(stance);
        target.width = width;
        target.height = height;
        target.eyeHeight = eyeHeight;
        return this;
    }

    // ---- what a script changes (doc 47) ----

    /**
     * Resizes one stance's box — Unreal's {@code SetCapsuleSize}. The body wears it at once if it is in that
     * stance, with no look for room, as Unreal's does not look: grown under a ceiling, it is in the ceiling until it
     * moves. A mover asks for room when it changes stance, and holds a smaller one while the bigger box has none.
     *
     * <p>Every copy works its box out for itself, so set it on every copy — from Begin Play or an event every copy
     * hears — and not behind Switch Has Authority.
     *
     * @param stance    which box
     * @param width     blocks across, and deep: a body's box is square — the whole width, not a radius
     * @param height    blocks from the feet up — the whole height, not a half
     * @param eyeHeight where the eyes, and the camera, sit above the feet
     * @implNote {@code UCapsuleComponent::SetCapsuleSize}, in blocks and whole sizes. Nothing about the box is sent,
     * as Unreal sends no capsule size: a size set behind Switch Has Authority leaves the player's client moving in a
     * box the server does not have. Held to the Inspector's ranges, 0.05 to 16 blocks — Unreal clamps at 0 alone,
     * but a body of no size is one nothing can find or push, and one of a hundred blocks makes every move sweep a
     * hundred blocks of world — and a number that is not one (a division by zero) is refused.
     */
    @ScriptCallable(keywords = {"capsule size", "collision size", "dimensions"})
    public void setBodySize(Stance stance, float width, float height, float eyeHeight) {
        if (stance == null) {
            return;
        }
        StanceShape target = shape(stance);
        target.width = size(width, target.width);
        target.height = size(height, target.height);
        target.eyeHeight = eyes(eyeHeight, target.eyeHeight);
        reapply();
    }

    /**
     * Sets how wide one stance's box is, leaving its height and eyes — Unreal's {@code SetCapsuleRadius}, but the
     * whole width. See Set Body Size.
     *
     * @param stance which box
     * @param width  blocks across, and deep
     */
    @ScriptCallable(keywords = {"capsule radius", "body width"})
    public void setBodyWidth(Stance stance, float width) {
        if (stance != null) {
            shape(stance).width = size(width, shape(stance).width);
            reapply();
        }
    }

    /**
     * Sets how tall one stance's box is, leaving its width and eyes — Unreal's {@code SetCapsuleHalfHeight}, but the
     * whole height. See Set Body Size.
     *
     * @param stance which box
     * @param height blocks from the feet up
     */
    @ScriptCallable(keywords = {"capsule half height", "body height"})
    public void setBodyHeight(Stance stance, float height) {
        if (stance != null) {
            shape(stance).height = size(height, shape(stance).height);
            reapply();
        }
    }

    /**
     * Sets where the eyes, and the camera, sit in one stance — Unreal's {@code BaseEyeHeight} and
     * {@code CrouchedEyeHeight}, measured from the feet where Unreal's is from the capsule's middle. See Set Body
     * Size.
     *
     * @param stance    which box
     * @param eyeHeight blocks above the feet
     */
    @ScriptCallable(keywords = {"base eye height", "crouched eye height", "camera height"})
    public void setEyeHeight(Stance stance, float eyeHeight) {
        if (stance != null) {
            shape(stance).eyeHeight = eyes(eyeHeight, shape(stance).eyeHeight);
            reapply();
        }
    }

    /** A size in the Inspector's range; {@code was} for a number that is not one. */
    private static float size(float wanted, float was) {
        return Float.isFinite(wanted) ? Math.clamp(wanted, MIN_SIZE, MAX_SIZE) : was;
    }

    /** An eye height in the Inspector's range; {@code was} for a number that is not one. */
    private static float eyes(float wanted, float was) {
        return Float.isFinite(wanted) ? Math.clamp(wanted, 0f, MAX_SIZE) : was;
    }

    /**
     * How wide one stance's box is, as set — Unreal's {@code GetUnscaledCapsuleRadius}.
     *
     * @param stance which box
     */
    @ScriptCallable(pure = true, keywords = {"capsule radius", "unscaled"})
    public float getBodyWidth(Stance stance) {
        return stance == null ? 0f : shape(stance).width;
    }

    /**
     * How tall one stance's box is, as set — Unreal's {@code GetUnscaledCapsuleHalfHeight}.
     *
     * @param stance which box
     */
    @ScriptCallable(pure = true, keywords = {"capsule half height", "unscaled"})
    public float getBodyHeight(Stance stance) {
        return stance == null ? 0f : shape(stance).height;
    }

    /**
     * Where the eyes sit in one stance, as set — Unreal's {@code BaseEyeHeight}.
     *
     * @param stance which box
     */
    @ScriptCallable(pure = true, keywords = {"base eye height", "crouched eye height"})
    public float getEyeHeight(Stance stance) {
        return stance == null ? 0f : shape(stance).eyeHeight;
    }

    /**
     * How wide one stance's box is on this body, its scale included — Unreal's {@code GetScaledCapsuleRadius}.
     * A body's scale is Minecraft's Scale attribute.
     *
     * @param stance which box
     */
    @ScriptCallable(pure = true, keywords = {"capsule radius"})
    public float getScaledBodyWidth(Stance stance) {
        return getBodyWidth(stance) * hostScale();
    }

    /**
     * How tall one stance's box is on this body, its scale included — Unreal's {@code GetScaledCapsuleHalfHeight}.
     *
     * @param stance which box
     */
    @ScriptCallable(pure = true, keywords = {"capsule half height"})
    public float getScaledBodyHeight(Stance stance) {
        return getBodyHeight(stance) * hostScale();
    }

    /**
     * Where the eyes sit in one stance on this body, its scale included.
     *
     * @param stance which box
     */
    @ScriptCallable(pure = true)
    public float getScaledEyeHeight(Stance stance) {
        return getEyeHeight(stance) * hostScale();
    }

    /** The smallest box a script can ask for: a body of no size is one nothing can find or push. */
    private static final float MIN_SIZE = 0.05f;
    /** The largest, as the Inspector's: every move sweeps the box through the world. */
    private static final float MAX_SIZE = 16f;
    /** The highest step, as the Inspector's. */
    private static final float MAX_STEP = 4f;

    /** The body wears the change now, not at its next stance change. */
    private void reapply() {
        if (host != null && isActive()) {
            BodyShapes.applyIfChanged(host);
        }
    }

    private float hostScale() {
        return host instanceof net.minecraft.world.entity.LivingEntity living ? living.getScale() : 1f;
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
            // only ever turned off by this: on is the entity's own, which another mod may have its say on
            if (!physicsCollision) {
                EntityShapes.setPhysicsCollision(host, false);
            }
            if (host.level() instanceof ServerLevel server) {
                // asked every tick whether it is one, so the switch flipped while it runs is followed too
                obstacle = NavModifierSource.of(host, this::isActive, this::obstacleModifier);
                obstacleSystem = NavigationSystem.of(server);
                obstacleSystem.addModifierSource(obstacle);
            }
        }
    }

    public boolean isDynamicObstacle() {
        return dynamicObstacle;
    }

    public void setDynamicObstacle(boolean dynamicObstacle) {
        this.dynamicObstacle = dynamicObstacle;
    }

    /** The obstacle's area from now on, blank for none — Unreal's {@code SetAreaClassOverride}. */
    public void setObstacleAreaOverride(NavAreaName area) {
        this.obstacleAreaOverride = area == null ? NavAreaName.NONE : area;
        this.useSystemDefaultObstacleArea = false;
    }

    /** The obstacle's area the obstacle area again — Unreal's {@code SetUseSystemDefaultObstacleAreaClass}. */
    public void setUseSystemDefaultObstacleArea() {
        this.useSystemDefaultObstacleArea = true;
    }

    /** The modifier the body lays as a dynamic obstacle now, or null when it is none. */
    @Nullable
    public NavModifier obstacleModifier() {
        NavArea area = useSystemDefaultObstacleArea ? NavAreas.OBSTACLE : obstacleAreaOverride.resolve();
        if (!dynamicObstacle || host == null || area == null) {
            return null;
        }
        AABB box = host.getBoundingBox();
        return new NavModifier(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, area, null, false);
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
            if (!physicsCollision) {
                EntityShapes.setPhysicsCollision(host, true);
            }
        }
        if (obstacle != null && obstacleSystem != null) {
            obstacleSystem.removeModifierSource(obstacle);
        }
        obstacle = null;
        obstacleSystem = null;
    }

    @Override
    public String toString() {
        return "BodyShapeComponent{standing=" + standing.width + "x" + standing.height + "}";
    }
}
