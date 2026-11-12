package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The actions every character already has, and the key bindings that feed them.</b>
 *
 * <p>Walking, looking, jumping, sneaking, sprinting. These are not things an author should have to
 * invent: every Minecraft character has them, they mean the same thing in every prefab, and a
 * project where each one had authored its own would have five incompatible "Jump"s and no way for a
 * shared script to name one.
 *
 * <p>⚠️ <b>They are built in rather than written into the project's folder, and the difference is
 * not cosmetic.</b> The first version of this had {@code InputExample} <i>author</i> them — so they
 * existed only if that code had run, they were duplicated once per call, an author could delete them
 * out from under a prefab, and nothing outside the editor could resolve one. A built-in is a
 * constant: same id everywhere, on both dists, resolvable by a client that has never opened the
 * editor, and undeletable because there is nothing to delete.
 *
 * <h2>They are ordinary assets in every other respect</h2>
 *
 * <p>They appear in the Resources panel under {@code built-in}, they are picked from the same field
 * as an authored one, and a script names one by the same reference. An author who wants different
 * behaviour copies one and edits the copy — {@link #DEFAULT_CONTROLS} is a starting point, not a
 * rule.
 *
 * <p><b>Every binding here is a {@code vanilla:} key</b>, which is what makes the player's own
 * controls screen work: rebinding W rebinds this, key conflicts are detected, and a mapping that is
 * inactive in a GUI is inactive here. See {@link KeySpec} for why a {@code raw:} binding cannot say
 * any of that.
 *
 * <h2>⚠️ The ids carry no colon, and that is load-bearing</h2>
 *
 * <p>These are not registry ids like {@code es:walking} — they are <b>resource names</b>, and a
 * resource name becomes a <b>file name</b> the moment somebody copies the asset into a writable
 * library. {@code es:move} did, and the copy crashed on
 * {@code Illegal char <:> at index 42: …\global\es:move_copy.es_input_action.nbt} — a stack trace
 * about a path, three layers below anything that mentions input.
 *
 * <p>So they are {@code es_}-prefixed instead. It buys the same thing the namespace did, because
 * shadowing is prevented by {@link ESAssets} asking {@link #SOURCE} first rather than by the spelling.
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
    };

    // ---- actions ----

    /**
     * Walking, as one two-dimensional axis. X is forward, Y is strafe.
     *
     * <p>One action rather than four, which is the arrangement the modifier chain exists for and is
     * what lets a script read "where is the stick pointing" instead of four booleans it has to
     * combine itself. Cumulative, so W and S <b>cancel</b>.
     */
    public static final String MOVE = "es_move";

    /**
     * Aiming, as one two-dimensional delta. X turns left and right, Y up and down.
     *
     * <p>Built in for the same reason {@link #MOVE} is — every character aims, and a shared script
     * has to be able to name the action — but ⚠️ <b>deliberately bound by nobody</b>. What feeds it
     * is a choice with a consequence, and there is no default that is right for everyone:
     *
     * <ul>
     *   <li>{@code mouse.x}/{@code mouse.y} is <b>taking the camera over</b>. The game stops turning
     *       the player and whatever the script does with the value is what happens — so a prefab
     *       that binds these and has no look handler has a camera that does not move.</li>
     *   <li>{@code view.turned_yaw}/{@code view.turned_pitch} is <b>watching</b> it. Vanilla still
     *       turns the player and the action reports how far; a script drives a lean or a
     *       flick-to-dodge from it and leaves the camera alone.</li>
     * </ul>
     *
     * <p>⚠️ <b>{@link #DEFAULT_CONTROLS} bound it to the watching pair for one round</b>, from before
     * the mouse could be taken at all. That made the obvious wiring — Look straight into Add Control
     * Rotation — a <b>positive feedback loop</b>: the action reports the turn that already happened,
     * adds it again, and the next frame reports the sum. It settles at about 1.18× with a tail after
     * the mouse stops, which reads as "the sensitivity is a bit high" rather than as a wiring fault.
     */
    public static final String LOOK = "es_look";

    public static final String JUMP = "es_jump";
    public static final String SNEAK = "es_sneak";
    public static final String SPRINT = "es_sprint";

    /**
     * <b>Flip creative flight</b> — the double tap on jump, as an action.
     *
     * <p>Vanilla's own double tap is switched off for a driven player, so this is where it lives
     * now: a prefab binds it and can fly, a prefab that does not simply has no flight. Declared here
     * rather than left to each author because it is one of the things "the controls" means, and
     * because the trigger is not obvious — {@code es:repeated_press} with two presses is what makes
     * it vanilla's double tap rather than a jump.
     *
     * <p>⚠️ Not {@code es:repeated_tap}, which it was: Unreal's double tap fires on the second
     * <i>release</i>, and only for presses let go within 0.2 s, so tapping once and holding the
     * second press to climb — how flight is taken in Minecraft — did nothing.
     */
    public static final String TOGGLE_FLY = "es_toggle_fly";

    /**
     * The context binding the movement keys, Jump, Sneak and Sprint to the player's own key
     * mappings — everything except {@link #LOOK}, which is the author's to bind.
     */
    public static final String DEFAULT_CONTROLS = "es_default_controls";

    private static final Map<String, InputActionDef> ACTIONS = new LinkedHashMap<>();
    private static final Map<String, InputContextDef> CONTEXTS = new LinkedHashMap<>();

    private BuiltinInputs() {}

    /**
     * A built-in action, or null when the id is not one.
     *
     * <p>⚠️ <b>The same object every time</b>, which is the identity {@code ESInputRuntime} compares
     * to decide whether an asset has been edited. A fresh copy per call would make every built-in
     * look freshly edited on every tick, and the runtime would rebuild the action — timers and all —
     * so no hold on a built-in would ever complete.
     *
     * <p>⚠️ It is therefore <b>shared and must not be mutated</b>. Nothing does: the runtime reads
     * it, and the editor refuses to edit a built-in.
     */
    @Nullable
    public static synchronized InputActionDef action(String ref) {
        ensureBuilt();
        return ACTIONS.get(ref);
    }

    /** Likewise for the built-in context. Same identity rule, same read-only warning. */
    @Nullable
    public static synchronized InputContextDef context(String ref) {
        ensureBuilt();
        return CONTEXTS.get(ref);
    }

    /** Every built-in action, in declaration order — what the Resources panel lists. */
    public static synchronized Map<String, InputActionDef> actions() {
        ensureBuilt();
        return Map.copyOf(ACTIONS);
    }

    public static synchronized Map<String, InputContextDef> contexts() {
        ensureBuilt();
        return Map.copyOf(CONTEXTS);
    }

    /**
     * Builds the definitions, once.
     *
     * <p>⚠️ They used to be built and then <b>encoded to NBT</b> here, because this class could not
     * name an {@code InputActionDef} and a tag at the same time — the definitions lived in
     * {@code core}, which may not name Minecraft. Now they are simply the objects, which is what
     * every caller wanted: no encode here and no decode at each of the two lookup sites.
     */
    private static void ensureBuilt() {
        if (!ACTIONS.isEmpty()) {
            return;
        }
        ACTIONS.put(
                MOVE,
                new InputActionDef()
                        .valueType(InputValueType.AXIS2)
                        // ⚠️ Cumulative, not highest-absolute: W and S must CANCEL. With the default rule,
                        // holding both leaves whichever key was folded in last deciding the direction, and
                        // which one that is depends on the order the bindings happen to be in.
                        .accumulation(ActionAccumulation.CUMULATIVE));
        ACTIONS.put(
                LOOK, new InputActionDef().valueType(InputValueType.AXIS2).accumulation(ActionAccumulation.CUMULATIVE));
        ACTIONS.put(JUMP, button());
        ACTIONS.put(SNEAK, button());
        ACTIONS.put(SPRINT, button());
        // ⚠️ The one built-in action with a trigger on it. Everything else here fires while its key
        // is down; this one has to fire once, on the second press, or "toggle" would mean "flip
        // twenty times a second while jumping".
        ACTIONS.put(
                TOGGLE_FLY,
                button().trigger(new com.lowdragmc.entitystudio.runtime.input.triggers.RepeatedPressTrigger()));

        CONTEXTS.put(DEFAULT_CONTROLS, defaultControls());
    }

    private static InputActionDef button() {
        return new InputActionDef().valueType(InputValueType.BOOL);
    }

    /**
     * The bindings.
     *
     * <p>The four movement keys all feed {@link #MOVE}: <b>W is the identity, S is negated, A is
     * swizzled onto the other axis, and D is negated then swizzled.</b>
     *
     * <p>⚠️ <b>Negate before swizzle for D.</b> The other order negates X — which the swizzle has
     * not written to yet — and then moves the untouched value onto Y, so D comes out identical to A
     * and the two never cancel. The chain runs in the author's order and the author has to mean it.
     *
     * <p>⚠️ <b>{@link #LOOK} is not here, and its absence is the design.</b> Binding it either way
     * commits every prefab that starts from these controls to an answer: {@code mouse.*} takes the
     * camera from anyone who has not written a look handler, and {@code look.*} — which is what this
     * bound for one round — feeds the camera its own output. {@code InputExample} shows the binding
     * an author adds; {@code BuiltinInputsTest} holds the rule that nothing here does.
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
        // ⚠️ The SAME key as JUMP, and that is not a conflict: one key may feed several actions, and
        // these two want different things from it — a level ("space is down") and an edge ("space
        // was pressed twice"). Vanilla does exactly this too; the double tap and the jump are both on
        // it. A body that jumps but must not fly binds only the first.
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
