package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;

/**
 * The tags the mover names — Unreal's Mover tags, declared at mod construction on both sides.
 *
 * <p>What a body is doing, in the vocabulary every other system speaks: a mode carries the ones that describe it
 * ({@link MovementMode#gameplayTags()}), a running layered move or modifier adds its own, and anything outside may
 * add more ({@code MovementComponent.addGameplayTag}). Asking {@code hasGameplayTag(IS_IN_AIR)} instead of comparing
 * a mode id lets a mode added later (a wall run, a dragon's dive) be "in the air" to every reader without any of them
 * knowing it exists. Unreal's own {@code IsFalling}, {@code IsOnGround} and {@code CanActorJump} are asked this way.
 *
 * <p>Folded to this project's spelling (lower case, underscores) where Unreal writes {@code Mover.IsOnGround}.
 * {@link #IS_GLIDING} and {@link #IS_CLIMBING} are ours: Unreal has no glide or climb mode. Two of Unreal's are not
 * declared, since nothing here would carry or read them yet: {@code Mover.IsNavWalking} (no nav walking mode) and
 * {@code Mover.SkipAnimRootMotion}, which only its mesh-attribute root motion reads; they come with that move.
 */
public final class MoverTags {

    private static final String SOURCE = "es";

    public static final GameplayTag MOVER = GameplayTag.of("mover");
    /** Unreal's {@code Mover_IsOnGround}: walking carries it. */
    public static final GameplayTag IS_ON_GROUND = GameplayTag.of("mover.is_on_ground");
    /** Unreal's {@code Mover_IsInAir}: falling and flying carry it, and so does gliding. */
    public static final GameplayTag IS_IN_AIR = GameplayTag.of("mover.is_in_air");

    public static final GameplayTag IS_FALLING = GameplayTag.of("mover.is_falling");
    public static final GameplayTag IS_FLYING = GameplayTag.of("mover.is_flying");
    public static final GameplayTag IS_SWIMMING = GameplayTag.of("mover.is_swimming");
    /** Ours — gliding on a wing. */
    public static final GameplayTag IS_GLIDING = GameplayTag.of("mover.is_gliding");
    /** Ours — hauling up a ladder, a vine or a scaffold. */
    public static final GameplayTag IS_CLIMBING = GameplayTag.of("mover.is_climbing");
    /**
     * Unreal's {@code Mover_IsCrouching}, spelled {@code Mover.Stance.IsCrouching} there. Reported from the legs' own
     * stance rather than by a stance modifier, which is how Unreal carries a crouch and this project does not.
     */
    public static final GameplayTag IS_CROUCHING = GameplayTag.of("mover.stance.is_crouching");
    /** Ours — flat on the ground, from the legs as the crouch is. Unreal's stance modifier has no prone. */
    public static final GameplayTag IS_PRONE = GameplayTag.of("mover.stance.is_prone");
    /**
     * Ours — lying flat in the water, vanilla's swimming pose, from the legs ({@code CharacterMoveBlock.swimming}).
     * Not {@link #IS_SWIMMING}, the mode: a body wading or treading water is in the swimming mode and stands up in it,
     * as vanilla's does until it sprints with its head under.
     */
    public static final GameplayTag IS_SWIMMING_STANCE = GameplayTag.of("mover.stance.is_swimming");
    /**
     * Ours — sprinting, from the legs: vanilla's sprint, a state that holds once started rather than a key held
     * ({@code CharacterMoveBlock.sprinting}). Unreal's Mover has no sprint state; ALS and GASP keep it as a gait.
     */
    public static final GameplayTag IS_SPRINTING = GameplayTag.of("mover.is_sprinting");
    /** A parent only: nothing carries it itself, so a non-exact ask covers every kind below it. */
    public static final GameplayTag ANIM_ROOT_MOTION = GameplayTag.of("mover.anim_root_motion");
    /** Carried by a montage's root motion move — Unreal's {@code Mover_AnimRootMotion_Montage}. */
    public static final GameplayTag ANIM_ROOT_MOTION_MONTAGE = GameplayTag.of("mover.anim_root_motion.montage");
    /**
     * Unreal's {@code Mover_SkipVerticalAnimRootMotion}, which falling carries: a root motion move that overrides
     * everything keeps the mode's vertical instead, so gravity goes on working. Gliding, ours, carries it too; walking
     * takes the height and puts the body back on its floor, and flying keeps it, which is what a montage that rises is
     * played in.
     */
    public static final GameplayTag SKIP_VERTICAL_ANIM_ROOT_MOTION =
            GameplayTag.of("mover.skip_vertical_anim_root_motion");
    /**
     * Unreal's {@code Mover_DisableLanding}: falling does not hand the body to the ground mode while it is held; the
     * floor still stops it, and the body rests on it in the air mode. Core Mover declares it and never reads it;
     * ChaosMover's landing check does, and so does our falling.
     *
     * <p>As there, only what the simulation gives the body counts (a mode, a running modifier or layered move carrying
     * it), never a tag added from outside, which is not rolled back with the state
     * ({@code StateTags.heldBySimulation}). And it holds hard: walking drops into falling on any step down, where ChaosMover's walking keeps its footing
     * within a step height, so a body walking over a slab edge with it held stays in the air mode until it is let go.
     */
    public static final GameplayTag DISABLE_LANDING = GameplayTag.of("mover.disable_landing");

    private static boolean bootstrapped;

    private MoverTags() {}

    public static synchronized void bootstrap() {
        if (bootstrapped) {
            return;
        }
        bootstrapped = true;
        GameplayTags.define(MOVER.name(), "What the mover says a body is doing", SOURCE);
        GameplayTags.define(IS_ON_GROUND.name(), "On the ground — the walking mode carries it", SOURCE);
        GameplayTags.define(IS_IN_AIR.name(), "In the air — falling, flying and gliding carry it", SOURCE);
        GameplayTags.define(IS_FALLING.name(), "Falling", SOURCE);
        GameplayTags.define(IS_FLYING.name(), "Flying", SOURCE);
        GameplayTags.define(IS_SWIMMING.name(), "Swimming", SOURCE);
        GameplayTags.define(IS_GLIDING.name(), "Gliding on a wing", SOURCE);
        GameplayTags.define(IS_CLIMBING.name(), "Climbing a ladder, a vine or a scaffold", SOURCE);
        GameplayTags.define(IS_CROUCHING.name(), "Crouching", SOURCE);
        GameplayTags.define(IS_PRONE.name(), "Flat on the ground", SOURCE);
        GameplayTags.define(IS_SWIMMING_STANCE.name(), "Lying flat in the water, swimming", SOURCE);
        GameplayTags.define(IS_SPRINTING.name(), "Sprinting", SOURCE);
        GameplayTags.define(
                ANIM_ROOT_MOTION.name(), "Moved by an animation's root motion — a parent, asked for any kind", SOURCE);
        GameplayTags.define(ANIM_ROOT_MOTION_MONTAGE.name(), "Moved by a montage's root motion", SOURCE);
        GameplayTags.define(
                SKIP_VERTICAL_ANIM_ROOT_MOTION.name(),
                "Root motion that overrides everything leaves the mode's vertical alone",
                SOURCE);
        GameplayTags.define(DISABLE_LANDING.name(), "Falling does not land while this is held", SOURCE);
    }
}
