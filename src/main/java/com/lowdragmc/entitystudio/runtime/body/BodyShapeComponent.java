package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.navigation.NavArea;
import com.lowdragmc.entitystudio.core.navigation.NavAreaName;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavModifier;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.collision.CanBeCharacterBase;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.navigation.NavModifierSource;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * How much room this body takes up in the world — the one box Minecraft moves, pushes and
 * looks out of, sized by the prefab instead of by the host entity's class.
 *
 * <p>This is doc 28's first layer and only that: the movement shape. It says nothing about what can
 * hit the body (that is a {@code collider}, layer two) and it is deliberately one per driving tree,
 * because an entity has exactly one bounding box. Unreal draws the same line — the capsule a
 * {@code CharacterMovementComponent} moves is a single, always-upright shape and the mesh's collision
 * is a separate, query-only affair ({@code ACharacter::CapsuleComponent}, {@code BaseEngine.ini}'s
 * {@code CharacterMesh} profile).
 *
 * <p>Per tag the mover holds: a standing box, and a list of others. The first row whose tag the driving mover's
 * simulation holds is the box the body wears ({@link #rowFor}); none held, the standing box (doc 62 §10). Only
 * simulation tags count, so the server and a predicting client reach the same box. The vanilla pose
 * is decided apart from this, by {@link Stance}.
 *
 * <p>The boxes reach the entity through NeoForge's {@code EntityEvent.Size}, fired from
 * {@code Entity.refreshDimensions()} for players as for everything else, so no mixin is involved
 * and the eye height — the camera — comes along for free.
 *
 * <p>Growing needs room. Vanilla does not push a player out of blocks when its box grows
 * ({@code refreshDimensions}'s {@code !(this instanceof Player)}), so a body standing up under a low
 * ceiling would simply be inside the ceiling. The mover therefore holds the smaller stance until
 * there is room — Mover 2.0's {@code FStanceModifier::CanExpand()} — and {@link BodyShapes#settle}
 * is where that decision lives.
 *
 * <p>Not here yet: {@code noPhysics} for a flying body. {@code Player.tick()} writes {@code noPhysics = isSpectator()}
 * every tick, so for a player host it would take a mixin rather than a field (doc 28 §3, a follow-up).
 */
public class BodyShapeComponent extends ESComponent {

    public static final String TYPE = "body_shape";

    @Configurable(name = "es.body.standing", subConfigurable = true)
    protected final StanceShape standing = new StanceShape(0.6f, 1.8f, 1.62f);

    /** Defaults are the vanilla player's. Its Inspector rows are built in {@link #buildConfigurator}. */
    @Persisted
    protected final List<TaggedShape> shapes = new ArrayList<>(List.of(
            new TaggedShape(MoverTags.IS_GLIDING, 0.6f, 0.6f, 0.4f),
            // the stroke, not the swimming mode: a body wading or treading water keeps its standing box, as vanilla's
            new TaggedShape(MoverTags.IS_SWIMMING_STANCE, 0.6f, 0.6f, 0.4f),
            new TaggedShape(MoverTags.IS_PRONE, 0.6f, 0.6f, 0.4f),
            new TaggedShape(MoverTags.IS_CROUCHING, 0.6f, 1.5f, 1.27f)));

    /**
     * Whether Step Height replaces the body's own step height — vanilla's Step Height attribute.
     *
     * <p>Off by default so that adding this component changes nothing a body was already doing; a
     * pig keeps stepping up its own 0.6 until somebody says otherwise.
     *
     * @implNote A flag beside the number rather than a sentinel value, because every height is a legal one.
     */
    @Configurable(name = "es.body.override_step_height", tips = "es.body.override_step_height.tips")
    @ScriptProperty(setter = "setOverrideStepHeight")
    protected boolean overrideStepHeight = false;

    /**
     * How high the body steps without jumping, in blocks, while Override Step Height is on. Vanilla's player is 0.6.
     *
     * @implNote Unreal's {@code MaxStepHeight}.
     */
    @Configurable(name = "es.body.step_height", tips = "es.body.step_height.tips")
    @ConfigNumber(
            range = {0, 4},
            wheel = 0.1)
    @ScriptProperty(setter = "setStepHeight", keywords = "max step height")
    protected float stepHeight = 0.6f;

    /**
     * What this body answers as, to queries — the collision profile of the entity's own box
     * (doc 41 §3.4), shown as its preset. Unreal's capsule profile ({@code Pawn}). Nothing to do with
     * walking: that is the boxes above.
     */
    @Configurable(name = "es.body.collision_preset", tips = "es.body.collision_preset.tips")
    protected ProfileName collisionProfile = ProfileName.of(CollisionProfiles.BODY);

    /**
     * Whether the box meets the level's rigid bodies, such as crates: they stop, carry and push it, and it pushes them
     * unless its mover's Rigid Bodies setting is Walls (the default); off, the two pass through each other. Turn it off
     * when the character's ragdoll takes over. Traces and overlaps follow the collision profile, not this. Set from a
     * script, it changes only the side the script runs on.
     *
     * @implNote Unreal's capsule with its physics collision on, and off as a game turns it when the ragdoll takes over.
     */
    @Configurable(name = "es.body.physics_collision", tips = "es.body.physics_collision.tips")
    @ScriptProperty(getter = "isPhysicsCollisionEnabled", setter = "setPhysicsCollisionEnabled")
    protected boolean physicsCollision = true;

    /**
     * Whether another body may step up onto any part of this one — its colliders' and rigid bodies' shapes, its
     * ragdoll. No by default. No: no part can be stepped onto. Yes or Owner: each part goes by its own setting.
     *
     * @implNote Unreal's {@code CanCharacterStepUpOn} on a character's capsule, which the pawn answers for every part
     * of it ({@code APawn::CanBeBaseForCharacter}); No by default, as on Unreal's character.
     */
    @Configurable(name = "es.body.can_character_step_up_on", tips = "es.body.can_character_step_up_on.tips")
    @ScriptProperty(getter = "canCharacterStepUpOn", setter = "setCanCharacterStepUpOn")
    protected CanBeCharacterBase canCharacterStepUpOn = CanBeCharacterBase.NO;

    /**
     * Whether navigation takes the body's box for something in the way — Unreal's {@code bDynamicObstacle} on a
     * shape (doc 60 §3.1): the ground under it becomes the obstacle area, so a path goes round whenever there is a way
     * round, and it follows the body. Off by default: a body is in nobody's way.
     */
    @Configurable(name = "es.body.dynamic_obstacle", tips = "es.body.dynamic_obstacle.tips")
    protected boolean dynamicObstacle = false;

    /** Whether the obstacle's area is the obstacle area — Unreal's {@code bUseSystemDefaultObstacleAreaClass}. */
    @Configurable(
            name = "es.body.use_system_default_obstacle_area",
            tips = "es.body.use_system_default_obstacle_area.tips")
    protected boolean useSystemDefaultObstacleArea = true;

    /** The obstacle's area when it is not the obstacle area, blank for none — Unreal's {@code AreaClassOverride}. */
    @Configurable(name = "es.body.obstacle_area_override", tips = "es.body.obstacle_area_override.tips")
    protected NavAreaName obstacleAreaOverride = NavAreaName.NONE;

    @Nullable
    private transient NavModifierSource obstacle;

    @Nullable
    private transient NavigationSystem obstacleSystem;

    /**
     * The profile this body's box answers queries as. Nothing to do with walking: that is the boxes.
     *
     * @implNote Unreal's {@code GetCollisionProfileName} on the capsule.
     */
    @ScriptCallable(name = "getCollisionProfileName", pure = true)
    public String collisionProfile() {
        return collisionProfile.id();
    }

    /**
     * Puts this body's box on another profile. The next query sees it. A blank name changes nothing.
     *
     * @param profile the profile's id — {@code es:body}, say
     * @implNote Unreal's {@code SetCollisionProfileName} on the capsule.
     */
    @ScriptCallable(name = "setCollisionProfileName")
    public void setCollisionProfile(@ScriptPin(kind = "collision_profile") String profile) {
        if (profile != null && !profile.isBlank()) {
            this.collisionProfile = ProfileName.of(profile.strip());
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

    public StanceShape standing() {
        return standing;
    }

    public List<TaggedShape> shapes() {
        return shapes;
    }

    /** The first row whose tag {@code holds}, or null for the standing box. A row with no tag is never worn. */
    @Nullable
    public TaggedShape rowFor(Predicate<GameplayTag> holds) {
        for (TaggedShape row : shapes) {
            if (!row.tag.isNone() && holds.test(row.tag)) {
                return row;
            }
        }
        return null;
    }

    /**
     * A row's box, unscaled; the standing one for null. A row since taken out of the list still answers its own box, so a
     * body wearing it keeps it until its mover settles again and asks for room.
     */
    public StanceShape boxOf(@Nullable TaggedShape row) {
        return row == null ? standing : row.shape;
    }

    public EntityDimensions dimensionsOf(@Nullable TaggedShape row) {
        return boxOf(row).dimensions();
    }

    /** The first row for exactly {@code tag}, or null. */
    @Nullable
    public TaggedShape rowOf(@Nullable GameplayTag tag) {
        if (tag == null || tag.isNone()) {
            return null;
        }
        for (TaggedShape row : shapes) {
            if (tag.equals(row.tag)) {
                return row;
            }
        }
        return null;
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
            var mover = DrivenEntities.drivingMover(host);
            if (mover != null && mover.bodyShape() == this) {
                BodyShapes.applyStepHeight(host, this);
            }
        }
    }

    public BodyShapeComponent standing(float width, float height, float eyeHeight) {
        return when(GameplayTag.NONE, width, height, eyeHeight);
    }

    /** Sets the box for {@code tag} — its row, else a new last row; no tag is the standing box. */
    public BodyShapeComponent when(@Nullable GameplayTag tag, float width, float height, float eyeHeight) {
        StanceShape target = boxNamed(tag);
        if (target == null) {
            shapes.add(new TaggedShape(tag, width, height, eyeHeight));
        } else {
            target.width = width;
            target.height = height;
            target.eyeHeight = eyeHeight;
        }
        return this;
    }

    /** No tag names the standing box; any other, its row's box, or null when it has no row. */
    @Nullable
    private StanceShape boxNamed(@Nullable GameplayTag tag) {
        if (tag == null || tag.isNone()) {
            return standing;
        }
        TaggedShape row = rowOf(tag);
        return row == null ? null : row.shape;
    }

    // ---- what a script changes (doc 47) ----

    /**
     * Resizes one of the body's boxes. The body wears it at once if it is the one it is in, with no look for room:
     * grown under a ceiling, it can end up in the ceiling. A mover asks for room when it changes box, and holds a
     * smaller one while the bigger has none. A tag with no row of its own changes nothing: rows are added in the
     * Inspector.
     *
     * <p>Every copy works its box out for itself, so set it on every copy — from Begin Play or an event every copy
     * hears — and not behind Switch Has Authority.
     *
     * @param tag       which box: the row for this tag — none for the standing box
     * @param width     blocks across, and deep: a body's box is square — the whole width, not a radius
     * @param height    blocks from the feet up — the whole height, not a half
     * @param eyeHeight where the eyes, and the camera, sit above the feet
     * @implNote {@code UCapsuleComponent::SetCapsuleSize}, in blocks and whole sizes, and like it with no look for
     * room. Nothing about the box is sent,
     * as Unreal sends no capsule size: a size set behind Switch Has Authority leaves the player's client moving in a
     * box the server does not have. Held to the Inspector's ranges, 0.05 to 16 blocks — Unreal clamps at 0 alone,
     * but a body of no size is one nothing can find or push, and one of a hundred blocks makes every move sweep a
     * hundred blocks of world — and a number that is not one (a division by zero) is refused.
     */
    @ScriptCallable(keywords = {"capsule size", "collision size", "dimensions"})
    public void setBodySize(GameplayTag tag, float width, float height, float eyeHeight) {
        StanceShape target = boxNamed(tag);
        if (target == null) {
            return;
        }
        target.width = size(width, target.width);
        target.height = size(height, target.height);
        target.eyeHeight = eyes(eyeHeight, target.eyeHeight);
        reapply();
    }

    /**
     * Sets how wide one of the body's boxes is — the whole width, not a radius — leaving its height and eyes. See Set
     * Body Size.
     *
     * @param tag   which box: the row for this tag — none for the standing box
     * @param width blocks across, and deep
     * @implNote Unreal's {@code SetCapsuleRadius}, as the whole width.
     */
    @ScriptCallable(keywords = {"capsule radius", "body width"})
    public void setBodyWidth(GameplayTag tag, float width) {
        StanceShape target = boxNamed(tag);
        if (target != null) {
            target.width = size(width, target.width);
            reapply();
        }
    }

    /**
     * Sets how tall one of the body's boxes is — the whole height, not a half — leaving its width and eyes. See Set
     * Body Size.
     *
     * @param tag    which box: the row for this tag — none for the standing box
     * @param height blocks from the feet up
     * @implNote Unreal's {@code SetCapsuleHalfHeight}, as the whole height.
     */
    @ScriptCallable(keywords = {"capsule half height", "body height"})
    public void setBodyHeight(GameplayTag tag, float height) {
        StanceShape target = boxNamed(tag);
        if (target != null) {
            target.height = size(height, target.height);
            reapply();
        }
    }

    /**
     * Sets where the eyes, and the camera, sit in one of the body's boxes, measured from the feet. See Set Body Size.
     *
     * @param tag       which box: the row for this tag — none for the standing box
     * @param eyeHeight blocks above the feet
     * @implNote Unreal's {@code BaseEyeHeight} and {@code CrouchedEyeHeight}, measured from the feet where Unreal's is
     * from the capsule's middle.
     */
    @ScriptCallable(keywords = {"base eye height", "crouched eye height", "camera height"})
    public void setEyeHeight(GameplayTag tag, float eyeHeight) {
        StanceShape target = boxNamed(tag);
        if (target != null) {
            target.eyeHeight = eyes(eyeHeight, target.eyeHeight);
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
     * How wide one of the body's boxes is, as set, without the body's scale. 0 for a tag with no row.
     *
     * @param tag which box: the row for this tag — none for the standing box
     * @implNote Unreal's {@code GetUnscaledCapsuleRadius}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"capsule radius", "unscaled"})
    public float getBodyWidth(GameplayTag tag) {
        StanceShape box = boxNamed(tag);
        return box == null ? 0f : box.width;
    }

    /**
     * How tall one of the body's boxes is, as set, without the body's scale. 0 for a tag with no row.
     *
     * @param tag which box: the row for this tag — none for the standing box
     * @implNote Unreal's {@code GetUnscaledCapsuleHalfHeight}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"capsule half height", "unscaled"})
    public float getBodyHeight(GameplayTag tag) {
        StanceShape box = boxNamed(tag);
        return box == null ? 0f : box.height;
    }

    /**
     * Where the eyes sit in one of the body's boxes, as set, without the body's scale. 0 for a tag with no row.
     *
     * @param tag which box: the row for this tag — none for the standing box
     * @implNote Unreal's {@code BaseEyeHeight}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"base eye height", "crouched eye height"})
    public float getEyeHeight(GameplayTag tag) {
        StanceShape box = boxNamed(tag);
        return box == null ? 0f : box.eyeHeight;
    }

    /**
     * How wide one of the body's boxes is on this body, its scale included. A body's scale is Minecraft's Scale
     * attribute.
     *
     * @param tag which box: the row for this tag — none for the standing box
     * @implNote Unreal's {@code GetScaledCapsuleRadius}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"capsule radius"})
    public float getScaledBodyWidth(GameplayTag tag) {
        return getBodyWidth(tag) * hostScale();
    }

    /**
     * How tall one of the body's boxes is on this body, its scale included.
     *
     * @param tag which box: the row for this tag — none for the standing box
     * @implNote Unreal's {@code GetScaledCapsuleHalfHeight}.
     */
    @ScriptCallable(
            pure = true,
            keywords = {"capsule half height"})
    public float getScaledBodyHeight(GameplayTag tag) {
        return getBodyHeight(tag) * hostScale();
    }

    /**
     * Where the eyes sit in one of the body's boxes on this body, its scale included.
     *
     * @param tag which box: the row for this tag — none for the standing box
     */
    @ScriptCallable(pure = true)
    public float getScaledEyeHeight(GameplayTag tag) {
        return getEyeHeight(tag) * hostScale();
    }

    /** The smallest box a script can ask for: a body of no size is one nothing can find or push. */
    private static final float MIN_SIZE = 0.05f;
    /** The largest, as the Inspector's: every move sweeps the box through the world. */
    private static final float MAX_SIZE = 16f;
    /** The highest step, as the Inspector's. */
    private static final float MAX_STEP = 4f;

    private void reapply() {
        if (host != null && isActive()) {
            BodyShapes.applyIfChanged(host);
        }
    }

    private float hostScale() {
        return host instanceof LivingEntity living ? living.getScale() : 1f;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        var rows = new ArrayConfiguratorGroup<TaggedShape>(
                "es.body.shapes", true, () -> shapes, BodyShapeComponent::row, true);
        rows.setTips("es.body.shapes.tips");
        rows.setAddDefault(
                () -> new TaggedShape(GameplayTag.NONE, standing.width, standing.height, standing.eyeHeight));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> {
            List<TaggedShape> kept = new ArrayList<>(list);
            shapes.clear();
            shapes.addAll(kept);
            reapply();
        });
        // how the Inspector tells the editor's gizmo which row is picked
        rows.setSourceField(SHAPES_FIELD);
        var configurators = father.getConfigurators();
        int at = configurators.size();
        for (int i = 0; i < configurators.size(); i++) {
            var source = configurators.get(i).getSourceField();
            if (source != null && source.getName().equals("standing")) {
                at = i + 1;
                break;
            }
        }
        father.addConfiguratorAt(rows, at);
    }

    private static Configurator row(Supplier<TaggedShape> get, Consumer<TaggedShape> set) {
        // no title bar of its own: one with nothing in it sat above every row
        var row = new ConfiguratorGroup("", false).hideTitle();
        ConfiguratorParser.createConfigurators(row, get.get());
        return row;
    }

    private static final Field SHAPES_FIELD;

    static {
        try {
            SHAPES_FIELD = BodyShapeComponent.class.getDeclaredField("shapes");
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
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
            // what the mover settled into while this was off was never checked against this shape's boxes
            var mover = DrivenEntities.drivingMover(host);
            if (mover != null && mover.bodyShape() == this) {
                mover.forgetSettled();
            }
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
     * its map before destroying it, so by the time this runs the resolver already answers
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
