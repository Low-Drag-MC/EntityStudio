package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedPressTrigger;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The actions every character already has — walk, look, jump, sneak, sprint, toggle flight — and the bindings that
 * feed them; and the fighting actions, each an input tag, which nothing binds. They mean the same in every prefab;
 * authored per project there would be several incompatible "Jump"s and no way for a shared script to name one.
 *
 * <p>Built in rather than written into the project's folder: a built-in has the same id everywhere, exists on both
 * dists, resolves on a client that never opened the editor, and cannot be deleted from under a prefab. Authoring them
 * from example code (as at first) gave none of that.
 *
 * <p>Otherwise ordinary assets: listed in the Resources panel under {@code registered}, as whatever else Java registers
 * is, picked from the same field and named by the same reference. An author who wants different behaviour copies one
 * and edits the copy.
 *
 * <p>Every binding here is a {@link KeyKind#VANILLA} key, so the player's controls screen works: rebinding W rebinds
 * this, conflicts are detected, and a mapping inactive in a GUI is inactive here.
 *
 * <p>The ids carry no colon: they are resource names, which become file names when an asset is copied into a writable
 * library, and {@code es:move} crashed the copy on an illegal path character. The {@code es_} prefix does what the
 * namespace did, since shadowing is prevented by {@link ESAssets} asking {@link #SOURCE} first, not by the spelling.
 * {@code BuiltinInputsTest} holds the rule.
 */
public final class BuiltinInputs {

    /** The built-ins, as the source every library asks before its own. */
    public static final AssetSource SOURCE = new AssetSource() {
        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.INPUT_ACTION) {
                return kind.cast(action(ref));
            }
            return kind == ESAssetKinds.INPUT_CONTEXT ? kind.cast(context(ref)) : null;
        }

        @Override
        public List<String> refs(ESAssetKind<?> kind) {
            if (kind == ESAssetKinds.INPUT_ACTION) {
                return idsOf(ACTIONS);
            }
            return kind == ESAssetKinds.INPUT_CONTEXT ? idsOf(CONTEXTS) : List.of();
        }
    };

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
     * The context binding movement, Jump, Sneak, Sprint and flight to the player's own key mappings — everything
     * except {@link #LOOK}, which is the author's to bind, and the fighting actions, which no default binds.
     */
    public static final String DEFAULT_CONTROLS = "es_default_controls";

    private static final Map<String, InputActionDef> ACTIONS = new LinkedHashMap<>();
    private static final Map<String, InputContextDef> CONTEXTS = new LinkedHashMap<>();

    private BuiltinInputs() {}

    /**
     * A built-in action, or null when the id is not one.
     *
     * <p>The same object every time: {@code ESInputRuntime} compares identity to decide whether an asset was edited,
     * and a fresh copy per call would rebuild the action, timers and all, every frame, so no hold would ever complete.
     * Shared, so it must not be mutated; the editor refuses to edit a built-in.
     */
    @Nullable
    public static synchronized InputActionDef action(String ref) {
        ensureBuilt();
        InputActionDef action = ACTIONS.get(ref);
        // the panel's spelling ({@code built-in(registered:es_move)}) unwrapped only when the bare id missed
        return action != null || ref == null ? action : ACTIONS.get(RegistryRefs.bareId(ref));
    }

    /** A built-in context. Same identity rule, and likewise read-only. */
    @Nullable
    public static synchronized InputContextDef context(String ref) {
        ensureBuilt();
        InputContextDef context = CONTEXTS.get(ref);
        return context != null || ref == null ? context : CONTEXTS.get(RegistryRefs.bareId(ref));
    }

    /** Every built-in action — what the Resources panel lists, in the input pages' {@code registered} folder. */
    public static synchronized Map<String, InputActionDef> actions() {
        ensureBuilt();
        return Map.copyOf(ACTIONS);
    }

    public static synchronized Map<String, InputContextDef> contexts() {
        ensureBuilt();
        return Map.copyOf(CONTEXTS);
    }

    /** The ids in the order they were built, as the panel lists them. */
    private static synchronized List<String> idsOf(Map<String, ?> definitions) {
        ensureBuilt();
        return List.copyOf(definitions.keySet());
    }

    /** Builds the definitions, once. */
    private static void ensureBuilt() {
        if (!ACTIONS.isEmpty()) {
            return;
        }
        ACTIONS.put(
                MOVE,
                new InputActionDef()
                        .valueType(InputValueType.AXIS2)
                        // cumulative so W and S cancel; highest-absolute would let binding order pick the direction
                        .accumulation(ActionAccumulation.CUMULATIVE));
        ACTIONS.put(
                LOOK, new InputActionDef().valueType(InputValueType.AXIS2).accumulation(ActionAccumulation.CUMULATIVE));
        ACTIONS.put(JUMP, button());
        ACTIONS.put(SNEAK, button());
        ACTIONS.put(SPRINT, button());
        // the only built-in with a trigger: it fires once, on the second press, not every frame the key is down
        ACTIONS.put(TOGGLE_FLY, button().trigger(new RepeatedPressTrigger()));

        // down while held, so a running block hears its key come up; a tap or a hold is the binding's trigger to add
        ACTIONS.put(ATTACK, button().inputTags(EsGameplayTags.INPUT_ATTACK));
        ACTIONS.put(ATTACK_HEAVY, button().inputTags(EsGameplayTags.INPUT_ATTACK_HEAVY));
        ACTIONS.put(SKILL, button().inputTags(EsGameplayTags.INPUT_SKILL));
        ACTIONS.put(DODGE, button().inputTags(EsGameplayTags.INPUT_DODGE));
        ACTIONS.put(BLOCK, button().inputTags(EsGameplayTags.INPUT_BLOCK));
        ACTIONS.put(INTERACT, button().inputTags(EsGameplayTags.INPUT_INTERACT));
        ACTIONS.put(CONFIRM, button().inputTags(EsGameplayTags.INPUT_CONFIRM));
        ACTIONS.put(CANCEL, button().inputTags(EsGameplayTags.INPUT_CANCEL));

        CONTEXTS.put(DEFAULT_CONTROLS, defaultControls());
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
