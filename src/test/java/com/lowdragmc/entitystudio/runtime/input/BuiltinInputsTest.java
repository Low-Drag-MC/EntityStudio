package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The actions every character already has: they exist without anybody authoring them, they mean the same thing
 * everywhere, and they cannot be taken away.
 *
 * <p>When the example builder authored them into the project's folder, they existed only if that code had run, came
 * as a fresh copy per call, could be deleted out from under a prefab naming them, and could not be resolved by a
 * client that had never opened the editor. Each of those is asserted here, because each is silent: a missing action is
 * an action that never fires.
 */
class BuiltinInputsTest {

    /** {@link InputCodecs} writes through LDLib2's parser, which needs its accessors — see doc 22. */
    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
        BuiltinInputs.bootstrap();
    }

    @AfterEach
    void uninstall() {
        ESAssets.installClient(null);
    }

    /**
     * The same tag object every time, and this is not a micro-optimisation.
     *
     * <p>{@code ESInputRuntime} decides an asset has been edited by comparing tag identity, and re-reading an action
     * rebuilds its runtime — timers included. A built-in that answered a fresh copy per call would therefore look
     * freshly edited on every tick, so every hold on one would restart every tick and none would ever complete.
     * Nothing would be logged; "hold to go prone" would simply never fire.
     */
    @Test
    void aBuiltinAnswersTheSameObjectEveryTime() {
        InputActionDef first = InputActions.get(BuiltinInputs.JUMP);
        assertNotNull(first);
        assertSame(first, InputActions.get(BuiltinInputs.JUMP));
        assertSame(
                InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS), InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS));
    }

    /** An id nothing declared is not a built-in, rather than an empty one. */
    @Test
    void anUnknownIdIsNotABuiltin() {
        assertNull(InputActions.get("estest:not_a_builtin"));
        assertNull(InputContexts.get("estest:not_a_builtin"));
    }

    /**
     * Move is the shape a script expects it to be.
     *
     * <p>Cumulative is the load-bearing half. With the default rule (highest absolute) holding W and S leaves
     * whichever key was folded in last deciding the direction — so the character walks off in one of them, and which
     * one depends on the order the bindings happen to be in. Cancelling is what an author expects and it is a property
     * of this asset alone.
     */
    @Test
    void moveIsATwoDimensionalCumulativeAxis() {
        InputActionDef move = InputActions.get(BuiltinInputs.MOVE);
        assertEquals(InputValueType.AXIS2, move.valueType());
        assertEquals(ActionAccumulation.CUMULATIVE, move.accumulation());
    }

    /**
     * Space as a person presses it, at sixty frames a second — {@code downs} are {@code [from, to)}
     * spans in milliseconds — through the built-in action; answers the millisecond of every frame it
     * fired on.
     */
    private static List<Integer> flightTogglesOf(int untilMs, int[]... downs) {
        ActionRuntime runtime = new ActionRuntime(InputActions.get(BuiltinInputs.TOGGLE_FLY));
        TestContext context = new TestContext();
        float frame = 1f / 60f;
        List<Integer> fired = new ArrayList<>();
        for (int i = 0; i * frame * 1000f < untilMs; i++) {
            int ms = Math.round(i * frame * 1000f);
            boolean held = false;
            for (int[] span : downs) {
                held |= ms >= span[0] && ms < span[1];
            }
            runtime.beginEvaluation();
            runtime.feed(context, List.of(), List.of(), InputValue.of(held), frame);
            if (runtime.endEvaluation(context, frame).fires(TriggerEvent.TRIGGERED)) {
                fired.add(ms);
            }
            context.advance(frame);
        }
        return fired;
    }

    /**
     * The flight toggle is vanilla's double tap — {@code LocalPlayer.aiStep}: the second press within seven ticks of
     * the first ({@code jumpTriggerTime = 7}, counted down the tick it is set, so six), however long either is held.
     * It was Unreal's Repeated Tap, which fires on the second release and only for presses let go within 0.2 s — so
     * the way a Minecraft player flies up, a double tap with the second press held, did nothing at all (reported as
     * "needs a long gap between the presses, nothing like vanilla").
     */
    @Test
    void theFlightToggleIsVanillasDoubleTap() {
        assertEquals(
                List.of(150),
                flightTogglesOf(800, new int[] {0, 70}, new int[] {140, 800}),
                "tap, then press and hold to climb: on the second press, while it is held");
        assertEquals(
                List.of(133),
                flightTogglesOf(400, new int[] {0, 70}, new int[] {130, 190}),
                "a quick double tap: on the press, not on the release");
        assertEquals(
                List.of(),
                flightTogglesOf(800, new int[] {0, 70}, new int[] {400, 470}),
                "a second press past vanilla's six ticks is the first of a new one");
        assertEquals(
                List.of(150, 433),
                flightTogglesOf(
                        800, new int[] {0, 70}, new int[] {140, 210}, new int[] {280, 350}, new int[] {420, 490}),
                "the press after a toggle starts over, as jumpTriggerTime = 0 does");
    }

    /** The buttons are buttons. A 2D jump would type the event node's value pin as a vector. */
    @Test
    void theButtonsAreButtons() {
        for (String id : List.of(BuiltinInputs.JUMP, BuiltinInputs.SNEAK, BuiltinInputs.SPRINT)) {
            assertEquals(InputValueType.BOOL, InputActions.get(id).valueType(), id);
        }
    }

    /**
     * Every movement key is bound to a {@code vanilla:} mapping, not to a physical key.
     *
     * <p>This is the whole of "the player's own controls still work": a {@code KeyMapping} is where Minecraft keeps
     * what this player bound, and where it detects two mods claiming one key. A {@code raw:} binding is invisible to
     * both — it cannot be rebound in the options screen and it fires alongside whatever else is on that key. The two
     * forms differ by one word in a string, both work on the developer's machine, and only one of them respects a
     * player who has moved W.
     */
    @Test
    void everyBuiltinBindingGoesThroughThePlayersOwnControls() {
        assertFalse(
                InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS).bindings().isEmpty(),
                "the default controls bind nothing at all");

        for (String id : InputContexts.ids()) {
            for (InputBinding binding : InputContexts.get(id).bindings()) {
                KeyKind kind = binding.key().kind();
                assertEquals(
                        KeyKind.VANILLA,
                        kind,
                        id + " binds " + binding.key().id() + " as '" + kind + "' — a built-in must use the "
                                + "player's own key mapping and nothing else");
            }
        }
    }

    /**
     * The default controls bind no axis, and above all not {@link BuiltinInputs#LOOK}. Either choice would be wrong
     * for somebody, silently:
     *
     * <ul>
     *   <li>{@code mouse.*} means this context takes the camera over — {@code MouseHandlerMixin} stops vanilla turning
     *       the player the moment an active context mentions a mouse axis. Every prefab that starts from these
     *       controls without writing a look handler would have a camera that does not move.</li>
     *   <li>{@code look.*} once shipped here, from before the mouse could be taken at all. It reports the turn that
     *       already happened, so the obvious wiring — Look straight into Add Control Rotation — adds the camera's own
     *       output back to it: about 1.18× with a tail after the mouse stops, which presents as "the sensitivity is
     *       high" and not as a wiring fault.</li>
     * </ul>
     *
     * <p>So the action stays built in — it is a meaning a shared script has to be able to name — and what feeds it is
     * the author's, once, visibly. {@code InputExample} is where that binding lives.
     */
    @Test
    void theDefaultControlsLeaveLookToTheAuthor() {
        InputContextDef controls = InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS);

        assertNotNull(
                InputActions.get(BuiltinInputs.LOOK),
                "the action itself must stay, or a shared script has no name for aiming");

        for (InputBinding binding : controls.bindings()) {
            assertNotEquals(
                    KeyKind.AXIS,
                    binding.key().kind(),
                    "the default controls bind the axis " + binding.key().id() + "; an axis is a "
                            + "camera decision and belongs to whoever authored the prefab");
            assertNotEquals(
                    BuiltinInputs.LOOK, binding.actionId(), "the default controls feed Look from " + binding.key());
        }
    }

    /** All four movement keys feed one action, which is what makes Move a single 2D axis. */
    @Test
    void theFourMovementKeysFeedOneAction() {
        InputContextDef controls = InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS);
        List<KeySpec> movementKeys = List.of(
                KeySpec.vanilla("key.forward"),
                KeySpec.vanilla("key.back"),
                KeySpec.vanilla("key.left"),
                KeySpec.vanilla("key.right"));
        for (KeySpec key : movementKeys) {
            InputBinding binding = controls.bindings().stream()
                    .filter(b -> b.key().equals(key))
                    .findFirst()
                    .orElse(null);
            assertNotNull(binding, key + " is not bound at all");
            assertEquals(BuiltinInputs.MOVE, binding.actionId(), key + " feeds the wrong action");
        }
        // and three of them shape the value on the way in — that per-binding chain is the only
        // reason one action can serve four keys, and a context codec that dropped it would leave
        // all four meaning "forward"
        long shaped = controls.bindings().stream()
                .filter(b -> movementKeys.contains(b.key()))
                .filter(b -> !b.mapping().modifiers().isEmpty())
                .count();
        assertEquals(3, shaped, "W is the identity; S, A and D each need their own chain");
    }

    /**
     * A built-in cannot be shadowed by an authored asset of the same name. Otherwise a project that happened to
     * contain something called {@code es:jump} would replace the action every shipped script names — on that project
     * only, and with nothing to indicate why the same prefab behaves differently there.
     */
    @Test
    void aBuiltinWinsOverTheLibrary() {
        InputActionDef impostor = new InputActionDef().valueType(InputValueType.AXIS3);
        ESAssets.installClient(ESAssets.of(AssetSource.of(ESAssetKinds.INPUT_ACTION, ref -> impostor)));

        assertSame(InputActions.get(BuiltinInputs.JUMP), action(BuiltinInputs.JUMP));
        assertSame(impostor, action("estest:something_authored"), "and an authored asset still resolves");
    }

    /**
     * Built-ins resolve with no library installed at all — a client that never opened the editor, a headless fixture,
     * a dedicated server loading a prefab. When the actions lived in the editor's asset folder, a prefab mounted on a
     * fresh client bound nothing.
     */
    @Test
    void builtinsResolveWithNoLibrary() {
        ESAssets.installClient(null);
        assertNotNull(action(BuiltinInputs.MOVE));
        assertNotNull(ESAssets.client().get(ESAssetKinds.INPUT_CONTEXT, BuiltinInputs.DEFAULT_CONTROLS));
        assertNull(action("estest:authored"), "and nothing else does");
    }

    @Nullable
    private static InputActionDef action(String ref) {
        return ESAssets.client().get(ESAssetKinds.INPUT_ACTION, ref);
    }

    /**
     * A built-in's id is a resource name, and a resource name becomes a file name.
     *
     * <p>These are not registry ids like {@code es:walking} or {@code es:negate}, which only ever live inside a tag. A
     * built-in is listed in the Resources panel, and the moment somebody uses Create Editable Copy the panel writes
     * {@code <name>_copy} into a folder — so an id the filesystem will not take is a crash, in
     * {@code FileResourceProvider.addResource}, three layers below anything that says "input".
     *
     * <p>Not {@code ResourceLocation.isAllowedInResourceLocation}: it permits a colon (it validates
     * {@code namespace:path} as one string), so a test on it passed against the very bug — and it is also why the
     * panel's own name field accepted {@code es:move_copy} and handed it to {@code File.toPath()}. So this asks the
     * filesystem, with the call that actually threw: the name has to parse as a path and be a single element, since a
     * {@code /} would silently mean a subdirectory.
     */
    @Test
    void everyBuiltinIdIsUsableAsAFileName() {
        List<String> illegal = new ArrayList<>();
        for (String id : allBuiltinIds()) {
            // "_copy" because that is what Create Editable Copy appends before writing the file,
            // and the suffix is part of what has to survive
            String asWritten = id + "_copy";
            try {
                if (Path.of(asWritten).getNameCount() != 1) {
                    illegal.add(id + " (would become a subdirectory)");
                }
            } catch (InvalidPathException e) {
                illegal.add(id + " (" + e.getMessage() + ")");
            }
        }
        assertTrue(illegal.isEmpty(), "these cannot be written to disk, so copying one crashes: " + illegal);
    }

    /**
     * Each fighting action is a button carrying exactly its standard input tag — and none is bound by the default
     * controls: which key a game fights with is the game's to say.
     */
    @Test
    void theFightingActionsAreTheirInputTagsAndBoundByNoDefault() {
        List<String> fighting = List.of(
                BuiltinInputs.ATTACK,
                BuiltinInputs.ATTACK_HEAVY,
                BuiltinInputs.SKILL,
                BuiltinInputs.DODGE,
                BuiltinInputs.BLOCK,
                BuiltinInputs.INTERACT,
                BuiltinInputs.CONFIRM,
                BuiltinInputs.CANCEL);
        List<String> tags = List.of(
                "input.attack",
                "input.attack.heavy",
                "input.skill",
                "input.dodge",
                "input.block",
                "input.interact",
                "input.confirm",
                "input.cancel");
        for (int i = 0; i < fighting.size(); i++) {
            InputActionDef action = InputActions.get(fighting.get(i));
            assertNotNull(action, fighting.get(i));
            assertEquals(InputValueType.BOOL, action.valueType(), fighting.get(i) + " is a button");
            assertEquals(1, action.inputTags().size(), fighting.get(i) + " is one tag");
            assertEquals(tags.get(i), action.inputTags().iterator().next().name(), fighting.get(i) + "'s tag");
        }
        for (InputBinding binding :
                InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS).bindings()) {
            assertFalse(fighting.contains(binding.actionId()), binding.actionId() + " bound by the default controls");
        }
    }

    /**
     * The lock's actions: a button, and one axis whose side picks the side. Their context binds Lock On to the
     * player's own Pick Block key and takes that key over, so the middle button does not also pick a block; the
     * default controls bind neither, a lock being something a game adds.
     */
    @Test
    void theLockControlsBindPickBlockToLockOnAndTakeItOver() {
        assertEquals(
                InputValueType.BOOL, InputActions.get(BuiltinInputs.LOCK_ON).valueType());
        assertTrue(InputActions.get(BuiltinInputs.LOCK_ON).inputTags().isEmpty(), "the lock's, not an ability's");
        assertEquals(
                InputValueType.AXIS1,
                InputActions.get(BuiltinInputs.SWITCH_TARGET).valueType());

        InputContextDef lock = InputContexts.get(BuiltinInputs.LOCK_ON_CONTROLS);
        assertNotNull(lock);
        assertEquals(1, lock.bindings().size());
        InputBinding binding = lock.bindings().getFirst();
        assertEquals(KeySpec.vanilla("key.pickItem"), binding.key(), "the player's own Pick Block, rebindable");
        assertEquals(BuiltinInputs.LOCK_ON, binding.actionId());
        assertEquals(Set.of(VanillaInteraction.PICK_BLOCK), lock.suppressed());

        for (InputBinding other :
                InputContexts.get(BuiltinInputs.DEFAULT_CONTROLS).bindings()) {
            assertNotEquals(BuiltinInputs.LOCK_ON, other.actionId());
            assertNotEquals(BuiltinInputs.SWITCH_TARGET, other.actionId());
        }
    }

    /** Every id the two built-in libraries are registered under. */
    private static List<String> allBuiltinIds() {
        List<String> ids = new ArrayList<>(InputActions.ids());
        ids.addAll(InputContexts.ids());
        assertFalse(ids.isEmpty(), "no built-ins at all, so this would assert nothing");
        return ids;
    }
}
