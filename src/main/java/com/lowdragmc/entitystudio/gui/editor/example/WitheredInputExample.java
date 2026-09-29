package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputCodecs;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.animation.MontageEvents;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.script.EsCombatNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ParseNumberNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ToIntNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ToStringNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.AndNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.OrNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AbsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.SubtractNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_B;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_F;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_L;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DODGE_R;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addMovementInput;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setFilter;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>WASD, space, shift and the left button.</b>
 *
 * <pre>
 * W A S D      move, relative to the camera — and, inside a CancelWindow, cut short whatever
 *              montage is playing, which is how a dodge is walked out of
 * mouse        turn the camera — and with it the body, which faces the view
 * space        jump. A flag and no animation: this character has no take-off clip, so the
 *              locomotion blend space keeps playing while it is in the air
 * shift        dodge, in whichever of the four directions is being held; standing still, backwards
 * left click   the light chain — clicked again during a stage, the next one is queued behind it
 * right click  the heavy, and which heavy is <b>how many lights came before it</b>: on its own the
 *              opener, after one light the second, after two and three the two big ones. Pressed
 *              during the chain it is <b>queued</b> — the light attack being watched plays out and
 *              the heavy takes the boundary, ahead of the light stage queued behind it
 * X, C         a skill each, played from a section of their own and chaining with nothing
 * </pre>
 *
 * <p>⚠️ <b>Every vanilla interaction is suppressed while this context is live.</b> The left button
 * is the attack, so it has to be; the rest go with it because a character that owns the mouse owns
 * all of it. The context is third person only, so first person hands the world straight back.
 *
 * <h2>⚠️ Shift, and there is no fight with vanilla over it</h2>
 *
 * <p>{@link InputExample} explicitly chose V over shift for its roll, because "a tap on shift
 * crouched for a tick and a hold went on sneaking, and a roll that also ducks is two things on one
 * key". That is a fact about a context that <b>binds {@link BuiltinInputs#SNEAK}</b>, and this one
 * does not: the built-in bindings are copied and everything that is not {@link BuiltinInputs#MOVE}
 * is dropped. Nothing sets the sneak flag, so the mover's stance is never {@code CROUCHING}, and
 * {@code LocalPlayerMixin} makes {@code isShiftKeyDown()} the <b>mover's</b> answer rather than the
 * key's — so vanilla does not crouch either. The key is genuinely free, with nothing suppressed to
 * free it.
 *
 * <p>Which is also why there is no jump, no sprint and no creative-flight toggle: they are bindings
 * that were not copied, rather than behaviour that was turned off. A character has the verbs its
 * context names.
 *
 * <h2>⚠️ Third person only</h2>
 *
 * <p>{@link PerspectiveFilter#THIRD_PERSON}, the whole context — movement included, which is
 * <b>not</b> what {@link SwordInputExample} does (it keeps movement live in both and filters only
 * the combat keys). The reason to do it here is that in first person Minecraft draws no local
 * player, so {@code ESMountRenderer} never calls {@code noteDrawn()} for the driver's own tree and
 * the default {@code FrameVisibility.WHEN_DRAWN} leaves its pose alone: a four-way blend space and
 * four dodge animations are, from inside the character's own head, invisible. A context that is
 * live only where its character can be seen says that in one field.
 *
 * <p>⚠️ <b>The cost, stated because an example should state it:</b> in first person this prefab
 * contributes no movement at all, and the body stands still while vanilla's own keys do nothing
 * either — the mover owns the body whether or not anything is steering it. Press F5.
 *
 * <h2>The graph</h2>
 *
 * <pre>
 * [Move].Triggered  ─► Branch(Montage In Window "CancelWindow"?)
 *        yes ─► Stop Montage(blendOut 0.08) ─┐
 *        no  ─────────────────────────────────┴─► Set Character Input (Move ← value)
 * [Jump].Triggered  ─► Set Character Input (Jump)
 * [Look].Triggered  ─► Add Control Rotation(value)
 * [Attack].Started  ─► Branch(something playing that will not be cut short?)
 *        no  ─► Play Montage(Light, "1") ─► Call Server "light"{key, "1", jump:false}
 *        yes ─► Branch(Light playing AND ComboWindow AND stage &lt; last)
 *               ─► Set Next Section(current → stage + 1) ─► window = false ─► "light"{0, next, true}
 *                  ⚠️ QUEUED, not jumped: the stage plays out and the next picks up at the
 *                  boundary — see advanceChain
 * [Dodge].Started   ─► Branch(any montage playing?)
 *        no ─► Play Montage(Dodge, startingSection = pick) ─► Call Server RPC "dodge"{key, section}
 * [Heavy].Started   ─► Branch(busy, unless it is the light chain that is busy)
 *        no ─► heavySection = str(the light stage PLAYING right now, or 0 for none)
 *              ├─ chain playing ─► heavyPending = true   ⚠️ QUEUED: the stage plays out first
 *              └─ nothing       ─► Play Montage(Heavy, heavySection) ─► RPC "heavy"
 * [Section Changed | Blending Out](Light) ─► heavyPending? ─► Play Montage(Heavy, heavySection)
 *              ⚠️ at the stage boundary, and it beats the light stage queued behind it
 * [Skill n].Started ─► Branch(any montage playing?)
 *        no ─► Play Montage(Skills, its own section) ─► Call Server RPC "skill"{key, section}
 *
 * pick = moving ? (|forward| &gt;= |strafe| ? (forward &gt; 0 ? "F" : "B")
 *                                        : (strafe  &gt; 0 ? "L" : "R"))
 *               : "B"
 *
 * Server RPC "dodge"{key, section} ─► Play Montage(Dodge, section, predictionKey = key)
 * </pre>
 *
 * <p><b>The section is chosen from the Move action's own value</b>, not from the body's velocity:
 * the player's intent is what a dodge should follow, and it exists on the frame the key goes down
 * while the velocity is still whatever the last tick left. {@code X} is forward and {@code Y} is
 * strafe (the character block's {@code Move} field's own convention), and {@code +Y} is <b>left</b> — the four
 * movement keys are bound so that A swizzles a positive X onto Y and D negates first, which is
 * {@code Orientation}'s "+X is left" arriving on the strafe axis.
 */
public final class WitheredInputExample {

    private WitheredInputExample() {
    }

    /** What {@link #build} produced. */
    public record Built(String contextRef, String scriptRef, String dodgeActionRef,
                        String attackActionRef, String heavyActionRef,
                        List<String> skillActionRefs) {
    }

    /**
     * Everything the script is built out of, in one place — the actions it listens to and the
     * montages it plays, resolved before a single node exists.
     *
     * @param skillActions  one action per skill, in {@link #SKILL_KEYS} order
     * @param skillSections the section each of those plays in {@code skillsMontage}, same order
     * @param lightStages   how many stages the light chain has, which is also the highest section
     *                      the heavy has
     */
    private record Wiring(String dodgeAction, String attackAction, String heavyAction,
                          List<String> skillActions, List<String> skillSections,
                          String dodgeMontage, String lightMontage, int lightStages,
                          String heavyMontage, String skillsMontage, String recoilMontage) {
    }

    /**
     * The dodge key: vanilla's own sneak mapping rather than a raw {@code key.keyboard.left.shift},
     * so a player who rebound sneak in the options screen dodges with the key they chose. Reading it
     * costs nothing here precisely because nothing else in this context wants it.
     */
    public static final String DODGE_KEY = "key.sneak";
    /** Left mouse, as Unreal's third-person template binds it. */
    public static final String ATTACK_KEY = "key.mouse.left";
    /**
     * Right mouse: the heavy, which is also every finisher of the light chain.
     *
     * <p>⚠️ Free without anything being taken for it — the context already suppresses every vanilla
     * interaction because the <b>left</b> button is the attack ({@link #controls}), so the right one
     * was already not going to use an item.
     */
    public static final String HEAVY_KEY = "key.mouse.right";

    /**
     * <b>One key per standalone skill</b>, in the order {@link WitheredSet#skills()} lists them.
     *
     * <p>Raw key names rather than vanilla mappings, unlike {@link #DODGE_KEY}: there is no vanilla
     * verb called "skill" to inherit a player's rebinding from, and X and C are two of the few keys
     * the context is not already using for something. A set naming more skills than there are keys
     * here is a set that has to say which key the next one is on, so {@link #build} refuses it rather
     * than dropping one.
     */
    public static final List<String> SKILL_KEYS = List.of("key.keyboard.x", "key.keyboard.c");

    public static final String RPC_DODGE = "dodge";
    public static final String RPC_LIGHT = "light";
    /** The heavy, and with it every finisher of the light chain — the section says which. */
    public static final String RPC_HEAVY = "heavy";
    /** A standalone skill, named by its section. */
    public static final String RPC_SKILL = "skill";
    static final String KEY = "key";
    static final String SECTION = "section";
    static final String JUMP = "jump";
    /**
     * The section the <b>client</b> linked from, carried so the server links the same pair.
     *
     * <p>⚠️⚠️⚠️ A link is stored against the section it starts at, so a {@code Set Next Section}
     * needs two names and only one of them used to travel. The server filled the other in from its
     * own playhead, on the argument that the two copies are a round trip apart while a stage lasts
     * half a second — true when a player presses once and watches, false when they mash: a press
     * landing near a boundary finds the server already in the next stage, and the pair becomes
     * {@code 1 → 3} (a stage skipped) or {@code 2 → 2} (a stage repeated). Reported as "本来combo是
     * 3段abc可以直接跳过其中一个或两个". Sending both names removes the assumption rather than
     * widening it.
     */
    static final String FROM = "from";

    /**
     * Whether the stage that is playing is inside its {@code ComboWindow}.
     *
     * <p>⚠️ Sound only because <b>every</b> way the chain can stop closes it — the window's own End,
     * a section change, and {@code On Montage Ended} with no filter at all. Give that last one a
     * filter and a leftover window would let the next click advance a chain that is not playing.
     */
    public static final String COMBO_WINDOW_VAR = "comboWindow";

    /**
     * <b>How long a press that could not be used is remembered</b>, in seconds counted down on Tick.
     *
     * <p>⚠️ Not a refinement here — the chain does not work without it. The stages are slices of one
     * take and two of them are well under a second, so once the blend-out is taken out of each
     * window what is left to be right about is about a fifth of a second. Measured without a buffer,
     * a click aimed by eye at stage 2's blow landed after its window had shut, every time.
     *
     * <p>⚠️ There is nothing to reuse for this: Unreal's Enhanced Input has no buffer of any kind
     * (its triggers all judge the current frame's shape) and GAS's nearest equivalent is one bit with
     * no timestamp. A buffer is the game's to write, so it lives in the script.
     */
    public static final String ATTACK_BUFFER_VAR = "attackBuffer";

    /**
     * The section the heavy is <b>about to</b> play, written down before it plays.
     *
     * <p>⚠️⚠️ <b>A snapshot rather than the expression, and it is not tidiness.</b> What it is
     * computed from — the section the light chain is playing — changes underneath: the queued heavy
     * is played at a <b>boundary</b>, which is the instant the chain moves to the next section, and
     * playing the heavy stops the chain outright. Pure nodes are pulled where they are used, so an
     * expression read again by the {@code Call Server RPC} after the play would hand the
     * <b>server</b> a different section from the one the client just played.
     */
    public static final String HEAVY_SECTION_VAR = "heavySection";

    /**
     * <b>A heavy asked for during the chain, waiting for the stage to finish.</b>
     *
     * <p>⚠️⚠️ The right button <b>queues</b> exactly as the left one does — it was a
     * {@code Play Montage} on the spot for one round, which cut the light attack the player was
     * watching off mid-swing. Reported as <i>"不是按一下左键再按一下右键直接播放 heavy，而是在左键的那次
     * 攻击播放完后播放 heavy"</i>.
     *
     * <p>⚠️⚠️⚠️ <b>And it outranks the queued light.</b> Both links are honoured at the same
     * instant — the stage boundary — so the heavy does not have to <i>replace</i> the light's link
     * to win, it only has to be played there: a {@code Play Montage} stops the group's other
     * montages, so the stage the light chain had queued is over before it renders a frame.
     */
    public static final String HEAVY_PENDING_VAR = "heavyPending";

    /**
     * ⚠️ 0.4 s, and the number is not taste: it has to cover the gap between one stage's window
     * closing and the next one's opening. A window closes {@code blendOut + guard} before its stage
     * ends ({@code WitheredExample}), and the next opens the instant that stage does — so the gap
     * <b>is</b> {@code blendOut + guard} = 0.36 s. Anything shorter and a press aimed at the end of a
     * stage falls between two windows and is silently dropped.
     */
    static final float ATTACK_BUFFER_SECONDS = 0.4f;

    /**
     * How far the stick has to be pushed for the dodge to follow it rather than going backwards.
     *
     * <p>The same number {@link SwordInputExample} uses, and for the same reason: a key that was
     * released in the same frame leaves a value near zero, and a dodge that picked a direction out
     * of that noise would roll sideways for no visible reason.
     */
    static final float MOVING_THRESHOLD = 0.1f;

    /**
     * How long a <b>cancelled</b> montage takes to go away — not the montage's authored blend-out.
     *
     * <p>Its own value, rather than the asset's, because the two answer different questions: the
     * asset's is what a montage wears when it <i>finishes</i>, and this is what it wears when
     * something cuts it short. Unreal draws the same line — {@code Montage_Stop} takes the
     * blend-out as an argument rather than reading the asset's.
     *
     * <p>⚠️⚠️⚠️ <b>It used to be 0.08 s, and that was a workaround for a bug rather than a
     * judgement about feel.</b> Back then a cut montage went on carrying the body for the whole
     * blend-out — pose and <i>root motion</i> alike — so any blend long enough to look like one
     * made walking out of a dodge look like the dodge still happening. The only way to hide that
     * was to make the blend almost instant, which is why cancelling read as a hard cut to the walk
     * with no transition at all: reported as "闪身取消后的动画直接跳到走路,没有插值".
     *
     * <p>⭐ A cut montage now stops carrying the body <b>at the cut</b>
     * ({@code AnimationBlueprintComponent.onMontageBlendingOut}), which is what Unreal does, so the
     * blend is free to be a blend again. Long enough to see, short enough that the walk answers
     * immediately — the body is already walking underneath it the whole time.
     */
    static final float CANCEL_BLEND_OUT = 0.15f;

    public static Built build(String name, String dodgeMontageRef, String lightMontageRef,
                              int lightStages, String heavyMontageRef, String skillsMontageRef,
                              List<String> skills, String recoilMontageRef) {
        if (skills.size() > SKILL_KEYS.size()) {
            throw new IllegalStateException("the set names " + skills.size() + " skills and there are "
                    + SKILL_KEYS.size() + " keys to put them on (" + SKILL_KEYS + "); add a key "
                    + "rather than leaving one of " + skills + " unreachable");
        }
        String dodge = action(name + "Dodge");
        String attack = action(name + "Attack");
        String heavy = action(name + "Heavy");
        List<String> skillActions = new ArrayList<>();
        for (int i = 0; i < skills.size(); i++) {
            skillActions.add(action(name + "Skill" + (i + 1)));
        }
        Wiring wiring = new Wiring(dodge, attack, heavy, skillActions, skills, dodgeMontageRef,
                lightMontageRef, lightStages, heavyMontageRef, skillsMontageRef, recoilMontageRef);
        String context = writeAsset(InputContextResource.INSTANCE, name + "Controls",
                controls(wiring));
        String script = writeAsset(ScriptResource.INSTANCE, name + "Input", buildScript(wiring));
        return new Built(context, script, dodge, attack, heavy, List.copyOf(skillActions));
    }

    private static String action(String name) {
        return writeAsset(InputActionResource.INSTANCE, name,
                new InputActionDef().valueType(InputValueType.BOOL));
    }

    /**
     * The built-in movement keys, the mouse, and shift.
     *
     * <p>⚠️ <b>Subtractive rather than written from scratch</b>, and that is the point: the four
     * movement bindings carry modifier chains whose <i>order</i> matters (negate before swizzle, or D
     * comes out identical to A — {@code BuiltinInputs.defaultControls}), and re-deriving them here
     * would be copying a trap. Taking the built-in set and dropping the verbs this character does not
     * have leaves one line that says exactly what the difference is.
     */
    private static InputContextDef controls(Wiring wiring) {
        // a copy, because a built-in is shared and read-only — see BuiltinInputs
        InputContextDef context = InputCodecs.readContext(InputCodecs.writeContext(
                BuiltinInputs.context(BuiltinInputs.DEFAULT_CONTROLS)));
        // ⚠️ MOVE and JUMP, and deliberately not TOGGLE_FLY — which the built-in set also binds to
        // the space bar, so keeping "everything on key.jump" would give this character creative
        // flight on a double tap that nobody asked for.
        context.bindings().removeIf(binding -> !BuiltinInputs.MOVE.equals(binding.actionId())
                && !BuiltinInputs.JUMP.equals(binding.actionId()));
        context.perspective(PerspectiveFilter.THIRD_PERSON);

        // the mouse: what it ASKED FOR, before anything turned anybody — see InputExample.controls
        // for why this and not view.turned_yaw
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_X),
                new InputMappingDef(BuiltinInputs.LOOK)));
        context.bind(new InputBinding(KeySpec.axis(KeyCatalogue.MOUSE_Y),
                new InputMappingDef(BuiltinInputs.LOOK).modifier(InputExample.swizzleForLook())));
        // ⚠️ No chord on the dodge, unlike InputExample's roll: a dodge standing still is a move of
        // its own here (the back-hop), so the key has to mean something on its own.
        context.bind(new InputBinding(KeySpec.vanilla(DODGE_KEY),
                new InputMappingDef(wiring.dodgeAction())));
        context.bind(new InputBinding(KeySpec.raw(ATTACK_KEY),
                new InputMappingDef(wiring.attackAction())));
        context.bind(new InputBinding(KeySpec.raw(HEAVY_KEY),
                new InputMappingDef(wiring.heavyAction())));
        for (int i = 0; i < wiring.skillActions().size(); i++) {
            context.bind(new InputBinding(KeySpec.raw(SKILL_KEYS.get(i)),
                    new InputMappingDef(wiring.skillActions().get(i))));
        }

        // ⚠️⚠️ <b>Every vanilla interaction this context knows how to take, taken.</b> The left
        // button is the light attack, so everything vanilla would do with a click has to go or the
        // block in front of the player breaks every time the chain starts — and the empty swing, and
        // the arm that goes with it. The rest are switched off with it because a character that owns
        // the mouse owns all of it; leaving "use item" behind is how a right click ends up eating
        // while the body attacks.
        //
        // ⚠️ What it costs, and it is the first thing a player runs into: behind the shoulder there
        // is no mining, placing, chest opening, eating, drinking, throwing, mounting, leashing or
        // pick-block. Press F5 and the world comes back, because this whole context is third person
        // only. The command that installs the example says so too.
        context.suppressing(VanillaInteraction.values());
        return context;
    }

    private static CompoundTag buildScript(Wiring wiring) {
        String dodge = wiring.dodgeAction();
        String attack = wiring.attackAction();
        String dodgeMontage = wiring.dodgeMontage();
        String lightMontage = wiring.lightMontage();
        int lightStages = wiring.lightStages();
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // ⚠️ Every rpc entry FIRST. A call node's argument pins <i>are</i> the entry's declaration,
        // read back out of the graph, so an entry built after its callers leaves them with no pins
        // to wire — see SwordInputExample.declareRpcs.
        NodeModel dodgeRpc = entry(model, RPC_DODGE, key(), section());
        NodeModel lightRpc = entry(model, RPC_LIGHT, key(), section(),
                new EventParams.Param(JUMP, TypeHandles.BOOL),
                new EventParams.Param(FROM, TypeHandles.STRING));
        NodeModel heavyRpc = entry(model, RPC_HEAVY, key(), section());
        NodeModel skillRpc = entry(model, RPC_SKILL, key(), section());

        var window = (VariableDeclarationModelBase) model.createVariable(COMBO_WINDOW_VAR,
                Boolean.class, false, VariableKind.LOCAL);
        var buffer = (VariableDeclarationModelBase) model.createVariable(ATTACK_BUFFER_VAR,
                Float.class, 0f, VariableKind.LOCAL);
        var heavySection = (VariableDeclarationModelBase) model.createVariable(HEAVY_SECTION_VAR,
                String.class, "", VariableKind.LOCAL);
        var heavyPending = (VariableDeclarationModelBase) model.createVariable(HEAVY_PENDING_VAR,
                Boolean.class, false, VariableKind.LOCAL);
        Chain chain = chain(model, lightMontage, -700, 1400);

        NodeModel move = InputExample.event(model, BuiltinInputs.MOVE, 0);
        NodeModel setMove = addMovementInput(model, new Vector2f(880, 0), CharacterIntentBlock.MOVE);
        // one wire: the action is Axis2D and the pin takes the pair — X forward, Y strafe
        wire(model, move, "value", setMove, InputExample.pin(CharacterIntentBlock.MOVE));

        // ⚠️⚠️ <b>Asking to move inside a CancelWindow stops what is playing.</b> This is the whole
        // of "the dodge has a pause at the end before I can move again": a dodge is travel and then
        // the body standing back up, and without this the standing up has to finish and then fade
        // before a held direction does anything. The montage says which part of itself it is willing
        // to be cut out of (WitheredExample.writeDodgeMontage); this says what does the cutting.
        NodeModel cancelable = windowOpen(model, 320, 260);
        NodeModel recovering = addNode(model, BranchNode.class, new Vector2f(560, 0));
        wire(model, move, "triggered", recovering, "in");
        wire(model, cancelable, MemberNodes.RESULT, recovering, "cond");
        NodeModel cut = InputExample.montageFunction(model, "montageStop", "", 560, 120);
        // ⚠️ An explicit SHORT blend-out, not the montage's own (−1). Fading over the dodge's
        // authored 0.15 s keeps playing the dodge — pose and root motion — for three more ticks
        // after the player asked to walk out of it, which is the same pause wearing a different hat.
        setInputConstant(cut, "inBlendOutTime", CANCEL_BLEND_OUT);
        wire(model, recovering, "trueExec", cut, "trigger");
        // both ways reach the same statement: the request to move is made either way, and the cut is
        // only about what happened to be playing while it was made
        wire(model, cut, "next", setMove, "trigger");
        wire(model, recovering, "falseExec", setMove, "trigger");

        // Jump: the button, and nothing else. This character has no jump clip and wants none — the
        // locomotion blend space keeps playing while it is in the air, which is honest and is what
        // a body with no take-off animation should look like.
        InputExample.inputEvent(model, BuiltinInputs.JUMP, 420, CharacterIntentBlock.JUMP);

        NodeModel look = InputExample.event(model, BuiltinInputs.LOOK, 600);
        NodeModel turn = addNode(model, EsInputNodes.AddControlRotation.class, new Vector2f(320, 600));
        wire(model, look, "triggered", turn, "trigger");
        wire(model, look, "value", turn, "look");

        attackBlock(model, attack, lightMontage, lightStages, chain, window, 820);
        dodgeBlock(model, dodge, dodgeMontage, 2100);
        serverBlock(model, dodgeRpc, lightRpc, chain, dodgeMontage, lightMontage, 3000);
        notifyBlock(model, lightMontage, chain, lightStages, window, buffer, 4600);
        bufferBlock(model, buffer, 6000);
        heavyBlock(model, wiring, chain, heavySection, 6600);
        queuedHeavyBlock(model, wiring, heavySection, heavyPending, 8400);
        skillBlocks(model, wiring, 10200);
        // ⚠️ Below everything, rather than beside the two handlers they are twins of: the notify
        // block reaches 700 above its own y and would be sitting on top of them there. Nothing but
        // the editor's eye depends on it, and the editor's eye is the reason to bother.
        serveSection(model, heavyRpc, wiring.heavyMontage(), 11800);
        serveSection(model, skillRpc, wiring.skillsMontage(), 12100);
        recoilBlock(model, wiring.recoilMontage(), 12400);
        flightBlock(model, wiring.heavyMontage(), wiring.skillsMontage(), 12800);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The heavies and the skills are played in flight</b> — Unreal's answer to root motion that
     * rises: walking puts a body back on its floor after every move and falling leaves the height
     * to gravity, so a body that is to go up with its animation is put in flying for it.
     *
     * <pre>
     * On Montage Started(Heavy)  ─► Queue Next Mode(flying)
     * On Montage Ended(Heavy)    ─► Branch(Heavy or Skills still playing?)
     *                                  no ─► Queue Next Mode(falling)
     * (and the same pair for Skills)
     * </pre>
     *
     * <p>The height itself is in the clips because the source is imported with vertical root motion
     * ({@code WitheredExample.liftingHeight}); a blow among them that stays level stays level in
     * flight. Played by the ability layer ({@code WitheredGasExample}) they fly as well: these hear
     * the montage player, not whoever asked it to play.
     *
     * <p>⭐ <b>On both ends</b>, as Unreal's {@code QueueNextMode} is called: the owner plays the
     * montage it predicts and the server the one it was told to, each hears its own start and end,
     * and each queues the mode change for its own simulation — so the owner flies on the tick it
     * attacks rather than when the server's correction arrives. Anybody else's copy is refused by
     * its mover and follows the server.
     *
     * <p>⚠️⚠️ <b>Ended asks whether another flying montage is playing before it lands the body.</b> A
     * skill cutting a heavy starts before the heavy ends — the heavy blends out first — so the heavy's
     * end would otherwise put the skill's body back into falling half way up. At that moment the
     * ended montage no longer counts as playing, so the question is only ever about the other one.
     */
    private static void flightBlock(CustomGraphModelImpl model, String heavyMontage,
                                    String skillsMontage, float y) {
        float row = y;
        for (String montage : List.of(heavyMontage, skillsMontage)) {
            NodeModel started = addEvent(model, MontageEvents.STARTED, new Vector2f(0, row));
            setFilter(started, "filter", montage);
            NodeModel fly = addNode(model, EsMovementNodes.QueueNextMode.class, new Vector2f(300, row));
            setInputConstant(fly, "mode", MovementModes.FLYING);
            wire(model, started, "next", fly, "trigger");

            NodeModel ended = addEvent(model, MontageEvents.ENDED, new Vector2f(0, row + 200));
            setFilter(ended, "filter", montage);
            NodeModel heavyPlaying = InputExample.montageFunction(model, "montageIsPlaying", heavyMontage, 0,
                    row + 360);
            NodeModel skillsPlaying = InputExample.montageFunction(model, "montageIsPlaying", skillsMontage, 0,
                    row + 460);
            NodeModel either = addNode(model, OrNode.class, new Vector2f(300, row + 400));
            wire(model, heavyPlaying, MemberNodes.RESULT, either, "in1");
            wire(model, skillsPlaying, MemberNodes.RESULT, either, "in2");
            NodeModel stillFlying = branch(model, ended, "next", either, "out", 560, row + 200);
            NodeModel land = addNode(model, EsMovementNodes.QueueNextMode.class, new Vector2f(820, row + 200));
            setInputConstant(land, "mode", MovementModes.FALLING);
            wire(model, stillFlying, "falseExec", land, "trigger");
            row += 700;
        }
    }

    /**
     * <b>A blow a shield stopped throws the arm back</b> (doc 41 C3's gate): the attacking side of a
     * block is an {@code On Hit} whose Blocked is set, and what the character does about it is this.
     *
     * <pre>
     * On Hit ─► Branch(Blocked) ─► Switch Has Authority ─► Play Montage(Recoil)
     * </pre>
     *
     * <p>⚠️ <b>The server's alone.</b> Both sides sweep, so the owner hears its own blow blocked too,
     * but a montage the owner started from a hit of its own would be one the server knew nothing about
     * — the next record from the server stops it again. Played on the server it replicates to every
     * copy, the owner's included, and stops the chain it interrupts there as well.
     */
    private static void recoilBlock(CustomGraphModelImpl model, String recoilMontage, float y) {
        NodeModel hit = addEvent(model, Body.ON_HIT, new Vector2f(0, y));
        NodeModel blocked = addNode(model, BranchNode.class, new Vector2f(300, y));
        wire(model, hit, "next", blocked, "in");
        wire(model, hit, "blocked", blocked, "cond");
        NodeModel side = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(560, y));
        wire(model, blocked, "trueExec", side, "trigger");
        NodeModel recoil = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, recoilMontage,
                820, y);
        wire(model, side, "authority", recoil, "trigger");
    }

    /**
     * <b>Left click: start the chain, or advance it.</b>
     *
     * <pre>
     * [Attack].Started ─► Branch(something playing that will not be cut short?)
     *      no  ─► Play Montage(Light, section "1") ─► Call Server "light"{key, "1", jump:false}
     *      yes ─► Branch(the Light chain is playing AND its ComboWindow is open AND this is not the
     *                    last stage)
     *             yes ─► Jump To Section(stage + 1) ─► window = false
     *                    └► Call Server "light"{key:0, next, jump:true}
     * </pre>
     *
     * <p><b>The stage is the montage's section, not a counter</b> — read back as {@code Parse Number}
     * of the section's name, so nothing here can drift from what is actually playing, and the server,
     * which never runs a key handler, knows the stage the same way.
     *
     * <p>⚠️ The chain <b>cancels</b> rather than queues: the jump cuts the stage's recovery and the
     * next one starts at once, which is what an action game's light attacks feel like. Because the
     * stages are contiguous slices of one take (see {@code WitheredExample}), the
     * pose either side of the cut is the same pose, so there is nothing to match up.
     */
    private static void attackBlock(CustomGraphModelImpl model, String action, String montage,
                                    int stages, Chain chain, VariableDeclarationModelBase window,
                                    float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        NodeModel busy = branch(model, pressed, "started", blockedGate(model, 0, y + 200), "out", 560, y);

        // free: the first stage
        NodeModel first = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montage, 820, y);
        setInputConstant(first, "startingSection", "1");
        wire(model, busy, "falseExec", first, "trigger");
        NodeModel askFirst = callServer(model, first, "next", RPC_LIGHT, 1360, y);
        wire(model, first, "key", askFirst, EventParams.portId(0));
        setInputConstant(askFirst, EventParams.portId(1), "1");
        setInputConstant(askFirst, EventParams.portId(2), false);

        // busy: the next stage, if this is the chain inside its window and there is a next one
        float cy = y + 560;
        NodeModel canAdvance = canAdvance(model, chain, window, stages, 180, cy + 80);
        NodeModel advance = branch(model, busy, "trueExec", canAdvance, "out", 560, cy);
        advanceChain(model, montage, chain, advance, "trueExec", 820, cy);

        // ⚠️⚠️ And a press that could NOT be used is remembered rather than dropped — see
        // ATTACK_BUFFER_SECONDS. Without this the chain is unplayable here rather than merely
        // unforgiving: stage 2's slice is 0.58 s long and its window, after the blend-out comes out
        // of it, is about a fifth of a second. Measured, a click aimed by eye at the blow landed
        // after it had shut and the chain stopped at stage 2 every time.
        setBuffer(model, advance, "falseExec", ATTACK_BUFFER_SECONDS, 820, cy + 500);
    }

    /**
     * The pure readers the chain is judged by: is it playing, where its playhead is, and which stage
     * that section name is as a number.
     *
     * <p>Built once and shared, because the key handler and the window's own Begin both ask.
     */
    private record Chain(NodeModel playing, NodeModel section, NodeModel stage) {
    }

    private static Chain chain(CustomGraphModelImpl model, String montage, float x, float y) {
        NodeModel playing = InputExample.montageFunction(model, "montageIsPlaying", montage, x, y);
        NodeModel section = InputExample.montageFunction(model, "montageGetCurrentSection", montage, x, y + 120);
        NodeModel stage = addNode(model, ParseNumberNode.class, new Vector2f(x + 240, y + 120));
        wire(model, section, MemberNodes.RESULT, stage, "in");
        return new Chain(playing, section, stage);
    }

    /** {@code the chain is playing AND its window is open AND this is not the last stage}. */
    private static NodeModel canAdvance(CustomGraphModelImpl model, Chain chain,
                                        VariableDeclarationModelBase window, int stages,
                                        float x, float y) {
        var inWindow = model.createVariableNode(window, new Vector2f(x - 300, y + 240), null, null);
        NodeModel chainable = addNode(model, AndNode.class, new Vector2f(x, y));
        wire(model, chain.playing(), MemberNodes.RESULT, chainable, "in1");
        model.createWire(port(chainable, "in2", true), inWindow.getOutputPort());
        NodeModel notLast = addNode(model, LessThanNode.class, new Vector2f(x, y + 120));
        wire(model, chain.stage(), "out", notLast, "a");
        setInputConstant(notLast, "b", (float) stages);
        NodeModel both = addNode(model, AndNode.class, new Vector2f(x + 220, y));
        wire(model, chainable, "out", both, "in1");
        wire(model, notLast, "out", both, "in2");
        return both;
    }

    /**
     * <b>Into the next stage when this one is done</b> — {@code Set Next Section}, not
     * {@code Jump To Section}.
     *
     * <p>⚠️⚠️ <b>It jumped for one round, and that is what "连招的动画更加糟糕了，感觉是进入了 combo
     * 区间后，当前的动画直接不播了就跳到下个动画去了" is.</b> A jump cuts the stage that is playing and
     * starts the next one on the spot; a queue leaves the link on the section and the montage follows
     * it when it gets there. Unreal has both and documents both ({@code Montage_JumpToSection} vs
     * {@code Montage_SetNextSection}); which one is right is a fact about the animation, not a
     * preference.
     *
     * <p>⭐ For <b>this</b> set it is not even a trade. The stages are contiguous slices of one
     * take, so a queued continuation runs the playhead straight from one into the next — the montage
     * player's own comment for that case reads "two adjacent sections share their boundary and moved
     * nothing". The chain is then literally {@code skills5} played through, which is as smooth as it
     * is possible to be.
     *
     * <p>⭐ And it is what lets the window cover the whole stage: queueing early takes nothing away,
     * so there is no reason to make the player wait for a moment to press in.
     *
     * <p>Shared by the two ways the chain continues — a press inside the window, and a window opening
     * on a press already buffered — so the two cannot drift.
     */
    private static void advanceChain(CustomGraphModelImpl model, String montage, Chain chain,
                                     NodeModel from, String port, float x, float y) {
        // the next stage's name is this section's number plus one
        NodeModel plusOne = addNode(model, AddNode.class, new Vector2f(x - 580, y + 320));
        wire(model, chain.stage(), "out", plusOne, "in1");
        setInputConstant(plusOne, "in2", 1f);
        NodeModel whole = addNode(model, ToIntNode.class, new Vector2f(x - 400, y + 320));
        wire(model, plusOne, "out", whole, "in");
        NodeModel nextName = addNode(model, ToStringNode.class, new Vector2f(x - 220, y + 320));
        wire(model, whole, "out", nextName, "in");

        NodeModel link = InputExample.montageFunction(model, "montageSetNextSection", montage, x, y);
        // ⚠️ The section the playhead is actually in, read back rather than remembered: the link is
        // stored against that section, and one set against the wrong section does nothing at all.
        wire(model, chain.section(), MemberNodes.RESULT, link, "sectionNameToChange");
        wire(model, nextName, "out", link, "nextSection");
        wire(model, from, port, link, "trigger");
        NodeModel closed = setWindow(model, link, "next", false, x + 280, y);
        NodeModel ask = callServer(model, closed, "next", RPC_LIGHT, x + 780, y);
        // no key: nothing was predicted here, the chain being relinked is already playing on both ends
        setInputConstant(ask, EventParams.portId(0), 0);
        wire(model, nextName, "out", ask, EventParams.portId(1));
        setInputConstant(ask, EventParams.portId(2), true);
        // the same "from" this copy just linked against, so the server links the identical pair
        wire(model, chain.section(), MemberNodes.RESULT, ask, EventParams.portId(3));
    }

    /**
     * {@code attackBuffer = seconds}, appended to the chain.
     *
     * <p>⚠️ Through an {@code Add} of the number and zero: a {@code Set Variable}'s value pin is
     * defined from the variable's own type and carries no inline constant, the same reason
     * {@link #setWindow} feeds it a {@code Not}.
     */
    private static NodeModel setBuffer(CustomGraphModelImpl model, NodeModel from, String port,
                                       float seconds, float x, float y) {
        NodeModel literal = addNode(model, AddNode.class, new Vector2f(x, y + 120));
        setInputConstant(literal, "in1", seconds);
        setInputConstant(literal, "in2", 0f);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", ATTACK_BUFFER_VAR);
        wire(model, literal, "out", set, "value");
        wire(model, from, port, set, "trigger");
        return set;
    }

    /**
     * <b>The buffer runs down on its own</b>: {@code attackBuffer = max(0, attackBuffer − dt)} every
     * tick, which is the whole of its bookkeeping.
     *
     * <p>Counted down rather than compared against a clock: a script has the tick's own delta and no
     * notion of "now", and a countdown cannot go wrong when the transport is paused in the editor.
     */
    private static void bufferBlock(CustomGraphModelImpl model, VariableDeclarationModelBase buffer,
                                    float y) {
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, y));
        var left = model.createVariableNode(buffer, new Vector2f(0, y + 200), null, null);
        NodeModel spent = addNode(model, SubtractNode.class, new Vector2f(320, y + 200));
        model.createWire(port(spent, "a", true), left.getOutputPort());
        wire(model, tick, "deltaSeconds", spent, "b");
        NodeModel floored = addNode(model, MaxNode.class, new Vector2f(560, y + 200));
        wire(model, spent, "out", floored, "in1");
        setInputConstant(floored, "in2", 0f);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(820, y));
        setOption(set, "varName", ATTACK_BUFFER_VAR);
        wire(model, floored, "out", set, "value");
        wire(model, tick, "next", set, "trigger");
    }

    /**
     * <b>What every montage the server serves looks like</b>, laid out where the entries were
     * declared.
     */
    private static void serverBlock(CustomGraphModelImpl model, NodeModel dodgeRpc, NodeModel lightRpc,
                                    Chain chain, String dodgeMontage, String lightMontage, float y) {
        NodeModel serveDodge = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class,
                dodgeMontage, 620, y);
        dodgeRpc.setPosition(new Vector2f(0, y));
        wire(model, dodgeRpc, "next", serveDodge, "trigger");
        wire(model, dodgeRpc, EventParams.portId(0), serveDodge, "predictionKey");
        wire(model, dodgeRpc, EventParams.portId(1), serveDodge, "startingSection");

        // the light chain: a link queued on the chain already playing, or a fresh play from the
        // named stage
        float ly = y + 400;
        lightRpc.setPosition(new Vector2f(0, ly));
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(500, ly));
        wire(model, lightRpc, "next", which, "in");
        wire(model, lightRpc, EventParams.portId(2), which, "cond");
        NodeModel link = InputExample.montageFunction(model, "montageSetNextSection", lightMontage, 760, ly);
        // ⚠️⚠️ BOTH names come from the client — see FROM. Filling this one in from the server's own
        // playhead assumed the two copies were in the same stage, which mashing breaks.
        wire(model, lightRpc, EventParams.portId(3), link, "sectionNameToChange");
        wire(model, lightRpc, EventParams.portId(1), link, "nextSection");
        wire(model, which, "trueExec", link, "trigger");
        NodeModel play = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class,
                lightMontage, 760, ly + 220);
        wire(model, lightRpc, EventParams.portId(1), play, "startingSection");
        wire(model, lightRpc, EventParams.portId(0), play, "predictionKey");
        wire(model, which, "falseExec", play, "trigger");
    }

    /**
     * <b>Right click: the heavy, and it is the light chain's finisher at the same time.</b>
     *
     * <pre>
     * [Heavy].Started ─► Branch(something playing that will neither be cut short nor finished?)
     *      no ─► heavySection = str(lightStage)     ⚠️ written down at the PRESS
     *            ─► Branch(the light chain is playing?)
     *                 yes ─► heavyPending = true            (and nothing else happens yet)
     *                 no  ─► Play Montage(Heavy, heavySection)
     *                        ─► Call Server "heavy"{key, heavySection}
     * </pre>
     *
     * <p><b>One key, four attacks.</b> The heavy's sections are named after the number of light
     * stages that came before it ({@code WitheredExample.heavySection}), so choosing which one plays
     * is <b>the section the chain is playing</b> turned into a string — and adding a stage to the
     * chain adds a finisher rather than a branch.
     *
     * <p>⚠️⚠️⚠️ <b>The stage that is PLAYING, not the number of clicks.</b> It was a counter of
     * clicks for one round, and that is wrong in the one case the two differ: a second left click
     * early in stage 1 <i>queues</i> stage 2, and then a right click cancels that queued stage —
     * so the stage never plays and must not be paid for. Reported as <i>"如果在第一次 combo 区间内，
     * 按一下左键，再按一下右键，理论上应该是放 attacka2 才对，但是会变成直接跳过二段 light，直接
     * skill1 了"</i>. Two lights buy {@code skills1} only once the second one has actually played.
     *
     * <p>⚠️⚠️ <b>Read at the press, not at the boundary.</b> The boundary is the instant the chain
     * moves on, so reading it there would give the stage the heavy is about to cancel.
     *
     * <p>⚠️⚠️ <b>The gate has to let a press through while the light chain is playing</b>, and that
     * is the whole difference from {@link #dodgeBlock}'s. The light stages carry no cancel window on
     * purpose ({@code WitheredExample.writeLightMontage}: a cut between the planted attack pose and
     * the floating locomotion is the flash the user reported), so the shared gate says "busy" for
     * the whole chain — which is precisely when the finisher is wanted. Widening it for <b>this
     * montage only</b> keeps the dodge's and the skills' answers untouched.
     *
     * <p>⚠️ <b>A press during the chain is taken wherever it lands in the stage</b>, rather than
     * only inside the {@code ComboWindow} the left button answers to. It does not need a window
     * because it does not need aiming: it is played at the boundary whenever it was made, so the
     * only thing a window would add is a sliver of stage in which the button is dead. The window is
     * for the press that has to <i>compete</i> with the stage it lands in.
     */
    private static void heavyBlock(CustomGraphModelImpl model, Wiring wiring, Chain chain,
                                   VariableDeclarationModelBase heavySection, float y) {
        NodeModel pressed = InputExample.event(model, wiring.heavyAction(), y);
        // "there is a chain to finish": the light montage is running and the heavy is not already
        // the thing running.
        //
        // ⚠️⚠️⚠️ The second half is not belt and braces. A montage that was <b>interrupted</b> keeps
        // {@code playing} through its blend-out ({@code MontageInstance.stop} only clears it for a
        // zero-length blend) — so for the 0.3 s after the heavy takes over, the light chain it cut
        // still answers "playing" and a second right click would have been let through to queue
        // another heavy behind a boundary that is never coming. A montage that ends <b>naturally</b>
        // does clear it ("ran off the end with nowhere to go"), which is why a press during the
        // chain's own fade correctly plays on the spot instead.
        NodeModel chaining = InputExample.montageFunction(model, "montageIsPlaying", wiring.lightMontage(), 0,
                y + 460);
        NodeModel heavyGoing = InputExample.montageFunction(model, "montageIsPlaying", wiring.heavyMontage(), 0,
                y + 560);
        NodeModel notHeavy = addNode(model, NotNode.class, new Vector2f(220, y + 560));
        wire(model, heavyGoing, MemberNodes.RESULT, notHeavy, "in");
        NodeModel finishable = addNode(model, AndNode.class, new Vector2f(400, y + 500));
        wire(model, chaining, MemberNodes.RESULT, finishable, "in1");
        wire(model, notHeavy, "out", finishable, "in2");

        NodeModel notFinishable = addNode(model, NotNode.class, new Vector2f(560, y + 500));
        wire(model, finishable, "out", notFinishable, "in");
        NodeModel blocked = addNode(model, AndNode.class, new Vector2f(560, y + 200));
        wire(model, blockedGate(model, 0, y + 200), "out", blocked, "in1");
        wire(model, notFinishable, "out", blocked, "in2");
        NodeModel busy = branch(model, pressed, "started", blocked, "out", 700, y);

        // which heavy: the light stage that is PLAYING, as the section's name — and 0 when none is
        NodeModel reached = select(model, TypeHandles.FLOAT, chaining, MemberNodes.RESULT, 740, y + 700);
        wire(model, chain.stage(), "out", reached, "ifTrue");
        setInputConstant(reached, "ifFalse", 0f);
        NodeModel whole = addNode(model, ToIntNode.class, new Vector2f(920, y + 700));
        wire(model, reached, "out", whole, "in");
        NodeModel sectionName = addNode(model, ToStringNode.class, new Vector2f(1080, y + 700));
        wire(model, whole, "out", sectionName, "in");
        NodeModel remembered = addNode(model, SetVarNode.class, new Vector2f(960, y));
        setOption(remembered, "varName", HEAVY_SECTION_VAR);
        wire(model, sectionName, "out", remembered, "value");
        wire(model, busy, "falseExec", remembered, "trigger");

        // a chain to finish waits for the stage to finish; nothing to finish plays on the spot
        NodeModel queueing = branch(model, remembered, "next", finishable, "out", 1240, y);
        setPending(model, queueing, "trueExec", true, 1520, y);
        playHeavy(model, wiring, heavySection, queueing, "falseExec", 1520, y + 300);
    }

    /**
     * <b>The queued heavy, played at the stage boundary</b> — both the ways a stage can reach one.
     *
     * <pre>
     * [On Montage Section Changed(Light)] ─┐   the chain had a next stage queued
     * [On Montage Blending Out(Light)]  ───┴─► Branch(heavyPending?)
     *      yes ─► Branch(locally controlled?)
     *             yes ─► heavyPending = false ─► Play Montage(Heavy, heavySection)
     *                    ─► Call Server "heavy"{key, heavySection}
     * </pre>
     *
     * <p>⚠️⚠️ <b>Two entries and not one, because a stage ends in one of two ways.</b> With a light
     * queued behind it the section changes; with nothing queued the montage runs out and starts its
     * blend-out. Both happen at the same instant — the section's end — and exactly one of them fires,
     * so the heavy lands at the boundary whether or not the player also kept clicking.
     *
     * <p>⚠️⚠️⚠️ <b>The pending flag is cleared BEFORE the play.</b> Playing the heavy stops the light
     * chain, which starts <i>its</i> blend-out, which re-enters the second entry above — and a flag
     * still set there would play a second heavy on top of the first.
     *
     * <p>⚠️ Only on the copy that is steering: these fire on every copy, and the server plays what
     * the request asks it for.
     */
    private static void queuedHeavyBlock(CustomGraphModelImpl model, Wiring wiring,
                                         VariableDeclarationModelBase heavySection,
                                         VariableDeclarationModelBase pending, float y) {
        NodeModel handedOver = addEvent(model, MontageEvents.SECTION_CHANGED, new Vector2f(0, y));
        setFilter(handedOver, "filter", wiring.lightMontage());
        fireQueuedHeavy(model, wiring, heavySection, pending, handedOver, "next", y);

        NodeModel ranOut = addEvent(model, MontageEvents.BLENDING_OUT, new Vector2f(0, y + 800));
        setFilter(ranOut, "filter", wiring.lightMontage());
        fireQueuedHeavy(model, wiring, heavySection, pending, ranOut, "next", y + 800);
    }

    private static void fireQueuedHeavy(CustomGraphModelImpl model, Wiring wiring,
                                        VariableDeclarationModelBase heavySection,
                                        VariableDeclarationModelBase pending,
                                        NodeModel from, String port, float y) {
        NodeModel waiting = branchOnVar(model, from, port, pending, 320, y);
        NodeModel driving = addFunction(model, ScriptContext.class, "isLocallyControlled",
                new Vector2f(560, y + 200));
        NodeModel mine = branch(model, waiting, "trueExec", driving, MemberNodes.RESULT, 700, y);
        NodeModel cleared = setPending(model, mine, "trueExec", false, 960, y);
        playHeavy(model, wiring, heavySection, cleared, "next", 1240, y);
    }

    /**
     * {@code Play Montage(Heavy, heavySection)} and the request that goes with it.
     *
     * <p>⚠️ The section is read back out of the variable rather than recomputed — see
     * {@link #HEAVY_SECTION_VAR}: the play ends the light chain, and the chain ending sets the
     * number it was computed from back to 0 under the {@code Call Server RPC} that follows.
     */
    private static void playHeavy(CustomGraphModelImpl model, Wiring wiring,
                                  VariableDeclarationModelBase heavySection, NodeModel from,
                                  String port, float x, float y) {
        var chosen = model.createVariableNode(heavySection, new Vector2f(x, y + 300), null, null);
        NodeModel play = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class,
                wiring.heavyMontage(), x, y);
        model.createWire(port(play, "startingSection", true), chosen.getOutputPort());
        wire(model, from, port, play, "trigger");
        NodeModel ask = callServer(model, play, "next", RPC_HEAVY, x + 540, y);
        wire(model, play, "key", ask, EventParams.portId(0));
        model.createWire(port(ask, EventParams.portId(1), true), chosen.getOutputPort());
    }

    /** A {@code Branch} whose condition is a local variable rather than a node's output. */
    private static NodeModel branchOnVar(CustomGraphModelImpl model, NodeModel from, String port,
                                         VariableDeclarationModelBase variable, float x, float y) {
        var value = model.createVariableNode(variable, new Vector2f(x, y + 200), null, null);
        NodeModel node = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, from, port, node, "in");
        model.createWire(port(node, "cond", true), value.getOutputPort());
        return node;
    }

    /** {@code heavyPending = value}, appended to the chain — {@link #setWindow}'s shape. */
    private static NodeModel setPending(CustomGraphModelImpl model, NodeModel from, String port,
                                        boolean value, float x, float y) {
        NodeModel literal = addNode(model, NotNode.class, new Vector2f(x, y + 120));
        setInputConstant(literal, "in", !value);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", HEAVY_PENDING_VAR);
        wire(model, literal, "out", set, "value");
        wire(model, from, port, set, "trigger");
        return set;
    }

    /**
     * <b>One key, one skill, one section</b> — the plainest shape a montage key has, laid out once
     * per skill down the graph.
     *
     * <pre>
     * [Skill n].Started ─► Branch(something playing that will not be cut short?)
     *      no ─► Play Montage(Skills, &lt;the skill's section&gt;) ─► Call Server "skill"{key, section}
     * </pre>
     *
     * <p>⚠️ The <b>shared</b> gate, unlike the heavy's: a skill is not a finisher, so pressing one
     * during the light chain is a press that arrived while the character was busy. Its cancel window
     * is the dodge's — which the light chain has none of, so in practice a skill waits for the chain
     * to end. That is the same answer the dodge gives and it is deliberately the same answer.
     */
    private static void skillBlocks(CustomGraphModelImpl model, Wiring wiring, float y) {
        for (int i = 0; i < wiring.skillActions().size(); i++) {
            float sy = y + i * 700;
            String section = wiring.skillSections().get(i);
            NodeModel pressed = InputExample.event(model, wiring.skillActions().get(i), sy);
            NodeModel busy = branch(model, pressed, "started", blockedGate(model, 0, sy + 200),
                    "out", 560, sy);
            NodeModel play = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class,
                    wiring.skillsMontage(), 820, sy);
            setInputConstant(play, "startingSection", section);
            wire(model, busy, "falseExec", play, "trigger");
            NodeModel ask = callServer(model, play, "next", RPC_SKILL, 1360, sy);
            wire(model, play, "key", ask, EventParams.portId(0));
            setInputConstant(ask, EventParams.portId(1), section);
        }
    }

    /**
     * The server's half of a {@code {key, section}} request: play that section of that montage,
     * under the key the client predicted with.
     *
     * <p>The same three wires the dodge's handler has, which is what a montage with no chaining of
     * its own needs and all it needs.
     */
    private static void serveSection(CustomGraphModelImpl model, NodeModel rpc, String montage,
                                     float y) {
        rpc.setPosition(new Vector2f(0, y));
        NodeModel play = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montage,
                620, y);
        wire(model, rpc, "next", play, "trigger");
        wire(model, rpc, EventParams.portId(0), play, "predictionKey");
        wire(model, rpc, EventParams.portId(1), play, "startingSection");
    }

    /**
     * <b>What the montages say back, on every copy.</b>
     *
     * <p>⚠️ <b>Every way the chain can stop closes the window.</b> The notify's own End is not
     * enough: a section jumped leaves the window it was jumped out of, and a montage stopped for any
     * reason at all leaves it open for ever — after which the next click would advance a chain that
     * is not playing. {@code On Montage Ended} covers the rest, and it fires however the chain
     * ended, interruption included.
     *
     * <p>⚠️⚠️ <b>Filtered to the chain, and it was not for a round.</b> Unfiltered it meant "any
     * montage ending closes the window", so a <b>dodge</b> finishing its blend-out shut the window
     * of the attack that had just cut it short — and an attack out of a dodge is exactly when that
     * happens. Narrowing it loses nothing, for the reason above.
     *
     * <p>⚠️ Found by reading while chasing a chain that would not continue out of a dodge, and
     * <b>not</b> what that turned out to be (the measurement window was — see
     * {@code WitheredScenario.DODGE_MASH_POLLS}). Corrected because the wide version cannot be
     * right, not because a number moved.
     */
    private static void notifyBlock(CustomGraphModelImpl model, String lightMontage, Chain chain,
                                    int stages, VariableDeclarationModelBase window,
                                    VariableDeclarationModelBase buffer, float y) {
        NodeModel opened = addEvent(model, MontageEvents.NOTIFY_BEGIN, new Vector2f(0, y));
        setFilter(opened, "notify", WitheredExample.COMBO_WINDOW);
        NodeModel isOpen = setWindow(model, opened, "next", true, 320, y);

        // ⚠️⚠️ <b>The window opening spends a press that was too early.</b> A player does not watch
        // for windows — they click while they are still watching the blow — and these stages leave
        // about a fifth of a second to be right about. Without this the press was remembered and then
        // expired, and the chain stopped one stage short of wherever the player was aiming.
        //
        // ⚠️ Only on the copy that is steering: a notify fires on every copy, and the server replays
        // what the request below asks it for.
        float by = y - 700;
        NodeModel driving = addFunction(model, ScriptContext.class, "isLocallyControlled",
                new Vector2f(320, by + 200));
        NodeModel mine = branch(model, isOpen, "next", driving, MemberNodes.RESULT, 560, by);
        var buffered = model.createVariableNode(buffer, new Vector2f(560, by + 200), null, null);
        NodeModel waiting = addNode(model, GreaterThanNode.class, new Vector2f(800, by + 200));
        model.createWire(port(waiting, "a", true), buffered.getOutputPort());
        setInputConstant(waiting, "b", 0f);
        NodeModel wanted = branch(model, mine, "trueExec", waiting, "out", 1040, by);
        NodeModel able = branch(model, wanted, "trueExec",
                canAdvance(model, chain, window, stages, 1040, by + 400), "out", 1400, by);
        NodeModel spent = setBuffer(model, able, "trueExec", 0f, 1640, by);
        advanceChain(model, lightMontage, chain, spent, "next", 2200, by);

        NodeModel closed = addEvent(model, MontageEvents.NOTIFY_END, new Vector2f(0, y + 200));
        setFilter(closed, "notify", WitheredExample.COMBO_WINDOW);
        setWindow(model, closed, "next", false, 320, y + 200);

        NodeModel changed = addEvent(model, MontageEvents.SECTION_CHANGED, new Vector2f(0, y + 400));
        // the montage's asset REFERENCE, which is what tells two montages of the same name apart
        setFilter(changed, "filter", lightMontage);
        setWindow(model, changed, "next", false, 320, y + 400);

        NodeModel ended = addEvent(model, MontageEvents.ENDED, new Vector2f(0, y + 600));
        setFilter(ended, "filter", lightMontage);
        NodeModel shut = setWindow(model, ended, "next", false, 320, y + 600);
        // ⚠️⚠️ <b>And the buffer with it.</b> A press made in the last stage — which has no window to
        // spend it — was remembered for {@value #ATTACK_BUFFER_SECONDS}s and then spent by the FIRST
        // window of whatever chain came next, so a fresh attack jumped to its second stage on its
        // own. The buffer is for continuing the chain that was playing; when that chain is over it
        // has nothing left to mean.
        NodeModel emptied = setBuffer(model, shut, "next", 0f, 620, y + 600);
        // ⚠️⚠️ And a heavy still waiting for a boundary that is never coming. The blend-out entry
        // normally spends it before this runs; what is left here is the chain being interrupted by
        // something else, and a flag left standing would fire a finisher into the next chain.
        setPending(model, emptied, "next", false, 920, y + 600);
    }

    /**
     * <b>"Something is playing that is not willing to be cut short"</b> — the gate both the attack
     * and the dodge ask on the {@code out} pin.
     *
     * <p>A window that says "cut me" says it to everyone; <i>what</i> may cut in is the graph's to
     * decide, and the answer here is "whatever the player pressed".
     */
    private static NodeModel blockedGate(CustomGraphModelImpl model, float x, float y) {
        NodeModel cancelable = windowOpen(model, x, y + 200);
        NodeModel free = addNode(model, NotNode.class, new Vector2f(x + 160, y + 200));
        wire(model, cancelable, MemberNodes.RESULT, free, "in");
        NodeModel anyPlaying = InputExample.montageFunction(model, "montageIsPlaying", "", x, y + 100);
        NodeModel blocked = addNode(model, AndNode.class, new Vector2f(x + 320, y + 100));
        wire(model, anyPlaying, MemberNodes.RESULT, blocked, "in1");
        wire(model, free, "out", blocked, "in2");
        return blocked;
    }

    /** {@code Is Montage Window Open(CancelWindow)} on the script's own blueprint. */
    private static NodeModel windowOpen(CustomGraphModelImpl model, float x, float y) {
        NodeModel node = addFunction(model, com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.class,
                "isMontageWindowOpen", new Vector2f(x, y));
        setInputConstant(node, "window", CharacterExample.CANCEL_WINDOW);
        return node;
    }

    private static NodeModel branch(CustomGraphModelImpl model, NodeModel from, String port,
                                    NodeModel cond, String condPort, float x, float y) {
        NodeModel node = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, from, port, node, "in");
        wire(model, cond, condPort, node, "cond");
        return node;
    }

    private static NodeModel callServer(CustomGraphModelImpl model, NodeModel from, String port,
                                        String rpc, float x, float y) {
        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(x, y));
        setOption(ask, "name", rpc);
        wire(model, from, port, ask, "trigger");
        return ask;
    }

    /**
     * {@code comboWindow = value}, appended to the chain.
     *
     * <p>⚠️ Through a {@code Not} of the opposite: a {@code Set Variable}'s value pin is defined from
     * the variable's own type and carries no inline constant of its own.
     */
    private static NodeModel setWindow(CustomGraphModelImpl model, NodeModel from, String port,
                                       boolean value, float x, float y) {
        NodeModel literal = addNode(model, NotNode.class, new Vector2f(x, y + 120));
        setInputConstant(literal, "in", !value);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", COMBO_WINDOW_VAR);
        wire(model, literal, "out", set, "value");
        wire(model, from, port, set, "trigger");
        return set;
    }

    private static EventParams.Param key() {
        return new EventParams.Param(KEY, TypeHandles.INT);
    }

    private static EventParams.Param section() {
        return new EventParams.Param(SECTION, TypeHandles.STRING);
    }

    private static NodeModel entry(CustomGraphModelImpl model, String rpc, EventParams.Param... params) {
        NodeModel request = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 0));
        setOption(request, "name", rpc);
        InputExample.declare(request, params);
        return request;
    }

    private static void dodgeBlock(CustomGraphModelImpl model, String action, String montage, float y) {
        NodeModel pressed = InputExample.event(model, action, y);
        // ⚠️ The SHARED gate, not "is anything playing": a dodge out of an attack's recovery — or out
        // of another dodge's — is the whole point of a cancel window, and asking a narrower question
        // here would make the window mean something different per key.
        NodeModel gate = branch(model, pressed, "started", blockedGate(model, 0, y + 180), "out", 560, y);

        NodeModel section = pickSection(model, y + 420);
        NodeModel predict = InputExample.montageNode(model, EsMontageNodes.PlayMontage.class, montage,
                820, y);
        wire(model, section, "out", predict, "startingSection");
        wire(model, gate, "falseExec", predict, "trigger");

        NodeModel ask = callServer(model, predict, "next", RPC_DODGE, 1360, y);
        // the key the client predicted under: the replication layer confirms the prediction by it,
        // which is what stops the server's own copy playing the dodge a second time
        wire(model, predict, "key", ask, EventParams.portId(0));
        wire(model, section, "out", ask, EventParams.portId(1));
    }

    /**
     * <b>Which of the four dodges the held direction means</b>, as four {@code Select}s over the Move
     * action's own value.
     *
     * <p>⚠️ {@code Select} is pure data — <i>both</i> branches are evaluated whatever the condition
     * — which is exactly right for choosing a string and would be wrong for choosing an action. The
     * comparisons below are the whole of the decision, and the last one is the standing case: with
     * nothing held the dodge goes backwards, which is the one direction a player who pressed dodge
     * without pressing anything else can be assumed to want.
     */
    private static NodeModel pickSection(CustomGraphModelImpl model, float y) {
        NodeModel value = addNode(model, EsInputNodes.GetActionValue.class, new Vector2f(-360, y));
        setOption(value, EsInputNodes.ACTION_OPTION, BuiltinInputs.MOVE);
        NodeModel split = addNode(model, VectorNodes.Break.class, new Vector2f(-140, y + 80));
        wire(model, value, "value", split, "in");

        NodeModel moving = addNode(model, GreaterThanNode.class, new Vector2f(-140, y - 60));
        wire(model, value, "magnitude", moving, "a");
        setInputConstant(moving, "b", MOVING_THRESHOLD);

        // |forward| vs |strafe|: whichever axis is being pushed harder decides which pair to pick
        // from. Greater-or-equal so that a perfect diagonal resolves forward/back rather than
        // depending on a float comparison nobody can see.
        NodeModel absForward = addNode(model, AbsNode.class, new Vector2f(80, y + 40));
        wire(model, split, "x", absForward, "in");
        NodeModel absStrafe = addNode(model, AbsNode.class, new Vector2f(80, y + 120));
        wire(model, split, "y", absStrafe, "in");
        NodeModel frontBack = addNode(model, GreaterEqualNode.class, new Vector2f(280, y + 80));
        wire(model, absForward, "out", frontBack, "a");
        wire(model, absStrafe, "out", frontBack, "b");

        NodeModel forward = addNode(model, GreaterThanNode.class, new Vector2f(280, y + 200));
        wire(model, split, "x", forward, "a");
        setInputConstant(forward, "b", 0f);
        NodeModel left = addNode(model, GreaterThanNode.class, new Vector2f(280, y + 300));
        wire(model, split, "y", left, "a");
        setInputConstant(left, "b", 0f);

        NodeModel axis = stringSelect(model, forward, DODGE_F, DODGE_B, 520, y + 200);
        NodeModel side = stringSelect(model, left, DODGE_L, DODGE_R, 520, y + 300);
        NodeModel held = stringSelect(model, frontBack, null, null, 700, y + 80);
        wire(model, axis, "out", held, "ifTrue");
        wire(model, side, "out", held, "ifFalse");
        NodeModel chosen = stringSelect(model, moving, null, DODGE_B, 880, y);
        wire(model, held, "out", chosen, "ifTrue");
        return chosen;
    }

    /**
     * A {@code Select} of the given type, with its condition wired and <b>nothing else touched</b>.
     *
     * <p>⚠️⚠️ <b>The one rule, in the one place.</b> {@code ifTrue}, {@code ifFalse} and the output
     * are all <b>defined from</b> the {@code type} option, so anything written to them before it is
     * set goes onto a pin of the wrong type — or onto no pin at all. Every {@code Select} in this
     * file goes through here so that rule cannot be half-remembered at the second call site.
     */
    private static NodeModel select(CustomGraphModelImpl model,
                                    com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle type,
                                    NodeModel cond, String condPort, float x, float y) {
        NodeModel node = addNode(model, SelectNode.class, new Vector2f(x, y));
        setOption(node, "type", type.getIdentification());
        wire(model, cond, condPort, node, "cond");
        return node;
    }

    /** A {@link #select} over strings, with either branch given as a constant or left for a wire. */
    private static NodeModel stringSelect(CustomGraphModelImpl model, NodeModel cond,
                                          String ifTrue, String ifFalse, float x, float y) {
        NodeModel node = select(model, TypeHandles.STRING, cond, "out", x, y);
        if (ifTrue != null) {
            setInputConstant(node, "ifTrue", ifTrue);
        }
        if (ifFalse != null) {
            setInputConstant(node, "ifFalse", ifFalse);
        }
        return node;
    }
}
