package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedPressTrigger;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;

/**
 * The actions every character already has — walk, look, jump, sneak, sprint, toggle flight — and the bindings that
 * feed them; the fighting actions, each an input tag, which nothing binds; and the target lock's two, Lock On bound to
 * Pick Block by a context of its own. They mean the same in every prefab;
 * authored per project there would be several incompatible "Jump"s and no way for a shared script to name one.
 *
 * <p>Built in rather than written into the project's folder: a built-in has the same id everywhere, exists on both
 * dists, resolves on a client that never opened the editor, and cannot be deleted from under a prefab. Authoring them
 * from example code (as at first) gave none of that.
 *
 * <p>Otherwise ordinary registrations ({@link InputActions}, {@link InputContexts}), made from common setup
 * ({@link #bootstrap}): picked from the same field and named by the same reference. An author who wants different
 * behaviour copies one and edits the copy.
 *
 * <p>Every binding here is a {@link KeyKind#VANILLA} key, so the player's controls screen works: rebinding W rebinds
 * this, conflicts are detected, and a mapping inactive in a GUI is inactive here.
 *
 * <p>The ids carry no colon: they are resource names, which become file names when an asset is copied into a writable
 * library, and {@code es:move} crashed the copy on an illegal path character. The {@code es_} prefix does what the
 * namespace did, since a registration is asked before any file. {@code BuiltinInputsTest} holds the rule.
 */
public final class BuiltinInputs {

    // ---- actions ----

    /**
     * Walking, as one two-dimensional axis. X is forward, Y is strafe. One action rather than four, so a script reads
     * where the stick points instead of combining four booleans.
     */
    public static final String MOVE = "es_move";

    /**
     * Aiming, as one two-dimensional delta. X turns left and right, Y up and down.
     *
     * <p>Built in so a shared script can name it, but deliberately bound by nobody: no default is right for
     * everyone.
     *
     * <ul>
     *   <li>{@code mouse.x}/{@code mouse.y} takes the camera over: the game stops turning the player, so a prefab
     *       binding these without a look handler has a camera that does not move.
     *   <li>{@code view.turned_yaw}/{@code view.turned_pitch} watches it: vanilla still turns the player and the
     *       action reports how far, for a lean or a flick-to-dodge.
     * </ul>
     *
     * <p>{@link #DEFAULT_CONTROLS} once bound the watching pair, which made the obvious wiring (Look into Add Control
     * Rotation) a positive feedback loop: it settles at about 1.18x with a tail after the mouse stops, and reads as
     * "sensitivity a bit high" rather than a wiring fault.
     */
    public static final String LOOK = "es_look";

    public static final String JUMP = "es_jump";
    public static final String SNEAK = "es_sneak";
    public static final String SPRINT = "es_sprint";

    /**
     * Flip creative flight — the double tap on jump, as an action.
     *
     * <p>Vanilla's own double tap is switched off for a driven player, so a prefab that binds this can fly and one
     * that does not has no flight. Built in because the trigger is not obvious: {@code es:repeated_press} with two
     * presses is vanilla's double tap. Not {@code es:repeated_tap} — Unreal's double tap fires on the second release,
     * only for presses let go within 0.2 s, so tapping once and holding the second press to climb did nothing.
     */
    public static final String TOGGLE_FLY = "es_toggle_fly";

    /**
     * The fighting actions — attack, heavy attack, skill, dodge, block, interact, confirm, cancel — each the standard
     * input tag of its name ({@code input.attack} …), so pressing one presses that tag on the body the player steers and
     * starts or tells whatever answers to it. Bound to no key, by anyone: which key a game fights with is the game's to
     * say, in a context of its own.
     */
    public static final String ATTACK = "es_attack";

    public static final String ATTACK_HEAVY = "es_attack_heavy";
    public static final String SKILL = "es_skill";
    public static final String DODGE = "es_dodge";
    public static final String BLOCK = "es_block";
    public static final String INTERACT = "es_interact";
    public static final String CONFIRM = "es_confirm";
    public static final String CANCEL = "es_cancel";

    /**
     * Lock on to the body most in view, or let go of the one locked on — what a target lock ({@code LockOnComponent})
     * listens for by default. A button with no input tag: it is the lock's, not an ability's.
     */
    public static final String LOCK_ON = "es_lock_on";

    /**
     * Move the lock to the next body on one side: below zero the left, above zero the right, once per push. One axis
     * rather than two buttons, so a stick's side to side is one binding. Bound by nobody: flicking the mouse while
     * locked on switches as well, which needs no key.
     */
    public static final String SWITCH_TARGET = "es_switch_target";

    /**
     * The context binding movement, Jump, Sneak, Sprint and flight to the player's own key mappings — everything
     * except {@link #LOOK}, which is the author's to bind, and the fighting actions, which no default binds.
     */
    public static final String DEFAULT_CONTROLS = "es_default_controls";

    /**
     * The context binding Lock On to the player's own Pick Block key, which it takes over: a body wearing it locks on
     * with the middle button rather than picking blocks. Rebinding Pick Block in the controls screen rebinds this.
     * Added by whoever wants a lock with no input context of their own; the built-in {@code es:lock_on} carries it.
     */
    public static final String LOCK_ON_CONTROLS = "es_lock_on_controls";

    private BuiltinInputs() {}

    /** Registers them; from common setup, both sides. Idempotent. */
    public static synchronized void bootstrap() {
        if (InputActions.get(MOVE) != null) {
            return;
        }
        InputActions.register(
                MOVE,
                new InputActionDef()
                        .valueType(InputValueType.AXIS2)
                        // cumulative so W and S cancel; highest-absolute would let binding order pick the direction
                        .accumulation(ActionAccumulation.CUMULATIVE));
        InputActions.register(
                LOOK, new InputActionDef().valueType(InputValueType.AXIS2).accumulation(ActionAccumulation.CUMULATIVE));
        InputActions.register(JUMP, button());
        InputActions.register(SNEAK, button());
        InputActions.register(SPRINT, button());
        // the only built-in with a trigger: it fires once, on the second press, not every frame the key is down
        InputActions.register(TOGGLE_FLY, button().trigger(new RepeatedPressTrigger()));

        // down while held, so a running block hears its key come up; a tap or a hold is the binding's trigger to add
        InputActions.register(ATTACK, button().inputTags(EsGameplayTags.INPUT_ATTACK));
        InputActions.register(ATTACK_HEAVY, button().inputTags(EsGameplayTags.INPUT_ATTACK_HEAVY));
        InputActions.register(SKILL, button().inputTags(EsGameplayTags.INPUT_SKILL));
        InputActions.register(DODGE, button().inputTags(EsGameplayTags.INPUT_DODGE));
        InputActions.register(BLOCK, button().inputTags(EsGameplayTags.INPUT_BLOCK));
        InputActions.register(INTERACT, button().inputTags(EsGameplayTags.INPUT_INTERACT));
        InputActions.register(CONFIRM, button().inputTags(EsGameplayTags.INPUT_CONFIRM));
        InputActions.register(CANCEL, button().inputTags(EsGameplayTags.INPUT_CANCEL));
        InputActions.register(LOCK_ON, button());
        InputActions.register(
                SWITCH_TARGET,
                new InputActionDef().valueType(InputValueType.AXIS1).accumulation(ActionAccumulation.CUMULATIVE));

        InputContexts.register(DEFAULT_CONTROLS, defaultControls());
        InputContexts.register(
                LOCK_ON_CONTROLS,
                new InputContextDef()
                        .bind(new InputBinding(KeySpec.vanilla("key.pickItem"), new InputMappingDef(LOCK_ON)))
                        .suppressing(VanillaInteraction.PICK_BLOCK));
    }

    private static InputActionDef button() {
        return new InputActionDef().valueType(InputValueType.BOOL);
    }

    /**
     * The four movement keys all feed {@link #MOVE}: W as is, S negated, A swizzled onto the other axis, D negated
     * then swizzled. Negate before swizzle for D: the other order moves the value onto Y first and then negates the
     * now-empty X, so D equals A and they never cancel.
     *
     * <p>{@link #LOOK} is left unbound on purpose (see there). {@code InputExample} shows the binding an author adds;
     * {@code BuiltinInputsTest} holds the rule that nothing here does.
     */
    private static InputContextDef defaultControls() {
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.vanilla("key.forward"), new InputMappingDef(MOVE)));
        context.bind(new InputBinding(KeySpec.vanilla("key.back"), new InputMappingDef(MOVE).modifier(negateX())));
        context.bind(new InputBinding(KeySpec.vanilla("key.left"), new InputMappingDef(MOVE).modifier(swizzle())));
        context.bind(new InputBinding(
                KeySpec.vanilla("key.right"),
                new InputMappingDef(MOVE).modifier(negateX()).modifier(swizzle())));

        context.bind(new InputBinding(KeySpec.vanilla("key.jump"), new InputMappingDef(JUMP)));
        // the same key as JUMP on purpose, as in vanilla: one wants a level, the other an edge. A body that jumps but
        // must not fly binds only the first
        context.bind(new InputBinding(KeySpec.vanilla("key.jump"), new InputMappingDef(TOGGLE_FLY)));
        context.bind(new InputBinding(KeySpec.vanilla("key.sneak"), new InputMappingDef(SNEAK)));
        context.bind(new InputBinding(KeySpec.vanilla("key.sprint"), new InputMappingDef(SPRINT)));
        return context;
    }

    private static NegateModifier negateX() {
        NegateModifier negate = new NegateModifier();
        negate.y = false;
        negate.z = false;
        return negate;
    }

    private static SwizzleModifier swizzle() {
        SwizzleModifier swizzle = new SwizzleModifier();
        swizzle.order = SwizzleModifier.Order.YXZ;
        return swizzle;
    }
}
