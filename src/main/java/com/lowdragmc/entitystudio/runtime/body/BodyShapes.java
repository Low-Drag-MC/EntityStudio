package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a driven body's box comes from, and when it changes.</b> One place answers both, on
 * both sides, so the two cannot drift apart.
 *
 * <h2>The answer</h2>
 *
 * <p>{@link #dimensionsFor}: the driving mover's {@link BodyShapeComponent}, the box of the row the
 * mover settled into, scaled by the entity's own scale — or null, meaning "vanilla's". Null is also the
 * answer for a pose that is not a movement stance at all: a sleeping or dying player keeps vanilla's
 * box, because {@code Pose} carries those alongside crouching and swimming, and taking the whole
 * field would take the bed with it (doc 28 §4.4, and the sixth time that shape has been met).
 *
 * <h2>The hook</h2>
 *
 * <p>NeoForge fires {@code EntityEvent.Size} from {@code Entity.refreshDimensions()} — for a player
 * exactly as for a pig — and lets a listener replace the size. So the entity is never told what its
 * box is; it is asked again whenever it refreshes, and this listener answers. What is ours is to
 * <i>cause</i> a refresh when the answer changes: {@link #applyIfChanged} compares the answer with
 * what the entity is wearing and refreshes only on a difference, which is what makes it safe to call
 * every tick.
 *
 * <h2>Growing needs room</h2>
 *
 * <p>{@link #settle} is Mover 2.0's {@code FStanceModifier::CanExpand()} as a pure function: a
 * stance whose box would not fit where the body stands is not entered until it would, while
 * shrinking is always allowed. Pure so a test can hand it a world of its own choosing.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class BodyShapes {

    private BodyShapes() {}

    // ---- the poses a stance owns ----

    /**
     * Whether a vanilla pose is one a stance decides. The others — sleeping, dying, the riptide spin
     * — are vanilla's and stay so on a driven body.
     */
    public static boolean isMovementPose(Pose pose) {
        return pose == Pose.STANDING || pose == Pose.CROUCHING || pose == Pose.SWIMMING || pose == Pose.FALL_FLYING;
    }

    /** The vanilla pose that draws a stance. Prone has no pose of its own; vanilla crawls in SWIMMING. */
    public static Pose poseOf(Stance stance) {
        return switch (stance) {
            case STANDING -> Pose.STANDING;
            case CROUCHING -> Pose.CROUCHING;
            case PRONE, SWIMMING -> Pose.SWIMMING;
            case GLIDING -> Pose.FALL_FLYING;
        };
    }

    // ---- the answer ----

    /**
     * The box this entity should be wearing in {@code pose}, or null for vanilla's own.
     *
     * <p>Through {@link DrivenEntities} rather than the entity's mover, so a passenger — moved by its
     * vehicle, not by its mover — keeps vanilla's box like it keeps vanilla's movement.
     */
    @Nullable
    public static EntityDimensions dimensionsFor(Entity entity, Pose pose) {
        if (!isMovementPose(pose)) {
            return null;
        }
        MovementComponent mover = DrivenEntities.drivingMover(entity);
        if (mover == null) {
            return null;
        }
        BodyShapeComponent shape = mover.bodyShape();
        if (shape == null || !shape.isActive()) {
            return null;
        }
        // before the mover's first settle nothing has asked whether there is room, so the body keeps
        // the box it had: a mount under a low ceiling must not spend a tick inside the ceiling
        Settled settled = mover.settled();
        if (settled == null) {
            return null;
        }
        EntityDimensions base = shape.dimensionsOf(settled.row());
        float scale = entity instanceof LivingEntity living ? living.getScale() : 1f;
        return base.scale(scale);
    }

    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        EntityDimensions ours = dimensionsFor(event.getEntity(), event.getPose());
        if (ours != null) {
            event.setNewSize(withItsOwnAttachments(ours, event.getNewSize()));
        }
    }

    /**
     * {@code ours}, carrying what hangs off the entity's own box — where it sits on a vehicle (a player 0.6 down into the
     * seat), where its riders sit, where its name shows — stretched as the box is, as vanilla's own scale stretches them.
     * ⚠️ The shape's size alone puts them at a plain box's: a player wearing one rode a boat 0.6 high after a crouch.
     */
    private static EntityDimensions withItsOwnAttachments(EntityDimensions ours, EntityDimensions own) {
        if (own.width() <= 0 || own.height() <= 0) {
            return ours;
        }
        float width = ours.width() / own.width(), height = ours.height() / own.height();
        return new EntityDimensions(
                ours.width(),
                ours.height(),
                ours.eyeHeight(),
                own.attachments().scale(width, height, width),
                ours.fixed());
    }

    /**
     * Refreshes the entity's box if the answer has changed since it was last asked.
     *
     * <p>Three floats compared against what the entity is wearing, so this can run once a tick per
     * driven body; the refresh itself — vanilla's {@code refreshDimensions}, which re-fires the size
     * event and repositions the box — runs only when something moved.
     */
    public static void applyIfChanged(Entity entity) {
        Pose pose = entity.getPose();
        EntityDimensions want = dimensionsFor(entity, pose);
        if (want == null) {
            want = entity.getDimensions(pose); // vanilla's own, which the event leaves alone
        }
        if (want.width() != entity.getBbWidth()
                || want.height() != entity.getBbHeight()
                || want.eyeHeight() != entity.getEyeHeight()) {
            entity.refreshDimensions();
        }
    }

    // ---- the step height, through the attribute vanilla's collision reads ----

    /** Our modifier on {@code STEP_HEIGHT}; one per entity, replaced in place when the shape changes. */
    private static final ResourceLocation STEP_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "body_shape_step");

    /**
     * Makes the shape's step height the one the body actually steps with, or takes ours back off.
     *
     * <p>⚠️ Through the {@code STEP_HEIGHT} attribute and not through {@code MoveEnv.stepHeight},
     * because the latter is <b>read by nothing</b>: stepping up is done inside {@code Entity.move},
     * which the solver deliberately keeps ({@code collide} uses {@code maxUpStep()}), and that reads
     * the attribute. The env field is the third "sampled every tick, consumed by nobody" field this
     * project has found in the sampler (after {@code climbable} and {@code maxSpeed}). The attribute
     * is synced, so the predicting client steps the same height the server does.
     *
     * <p>Written only when the amount changes: {@code addOrUpdateTransientModifier} marks the
     * attribute dirty, and dirty means a packet — once a tick per driven player would be a stream.
     */
    public static void applyStepHeight(Entity entity, @Nullable BodyShapeComponent shape) {
        if (!(entity instanceof LivingEntity living)) {
            return; // a plain Entity has no attributes and no step to speak of
        }
        var step = living.getAttribute(Attributes.STEP_HEIGHT);
        if (step == null) {
            return;
        }
        var current = step.getModifier(STEP_MODIFIER);
        if (shape == null || !shape.isActive() || !shape.overridesStepHeight()) {
            if (current != null) {
                step.removeModifier(STEP_MODIFIER);
            }
            return;
        }
        double amount = shape.stepHeight() - step.getBaseValue();
        if (current != null && current.amount() == amount) {
            return;
        }
        step.addOrUpdateTransientModifier(
                new AttributeModifier(STEP_MODIFIER, amount, AttributeModifier.Operation.ADD_VALUE));
    }

    // ---- growing needs room ----

    /** Whether {@code dims} would sit in the world where the entity stands without overlapping anything. */
    public static boolean fits(Entity entity, EntityDimensions dims) {
        float scale = entity instanceof LivingEntity living ? living.getScale() : 1f;
        return entity.level()
                .noCollision(
                        entity,
                        dims.scale(scale).makeBoundingBox(entity.position()).deflate(1.0E-7));
    }

    public static boolean grows(StanceShape from, StanceShape to) {
        return to.height > from.height + 1e-4f || to.width > from.width + 1e-4f;
    }

    /**
     * The vanilla pose a body is drawn in and the row it wears (null = standing), held together while there is no room
     * to grow, so a body kept crouched under a ceiling is drawn crouched too. The row is held by identity, not index:
     * reordering or removing rows must not change the box a body is already in.
     */
    public record Settled(Stance stance, @Nullable TaggedShape row) {}

    private static final Stance[] SMALLER = {Stance.CROUCHING, Stance.PRONE};
    private static final GameplayTag[] SMALLER_TAGS = {MoverTags.IS_CROUCHING, MoverTags.IS_PRONE};

    /**
     * The pose and box a body may be in this tick (UE's {@code CanExpand}): {@code wanted} when it fits or does not grow
     * from {@code current}, else {@code current} until there is room. On a first settle ({@code current} null) with no
     * room: the standing box, then a crouch's row, then a prone one, whichever is no bigger and fits; else
     * {@code wanted}, stuck as vanilla would be.
     */
    public static Settled settle(
            Settled wanted, @Nullable Settled current, BodyShapeComponent shape, Predicate<EntityDimensions> fits) {
        if (wanted.equals(current)) {
            return wanted;
        }
        StanceShape box = shape.boxOf(wanted.row());
        if (fits.test(box.dimensions())) {
            return wanted;
        }
        if (current != null) {
            return grows(shape.boxOf(current.row()), box) ? current : wanted;
        }
        if (wanted.row() != null
                && !grows(box, shape.standing())
                && fits.test(shape.standing().dimensions())) {
            return new Settled(wanted.stance(), null);
        }
        for (int i = 0; i < SMALLER.length; i++) {
            TaggedShape row = shape.rowOf(SMALLER_TAGS[i]);
            if (row != null && row != wanted.row() && !grows(box, row.shape) && fits.test(row.shape.dimensions())) {
                return new Settled(SMALLER[i], row);
            }
        }
        return wanted;
    }
}
