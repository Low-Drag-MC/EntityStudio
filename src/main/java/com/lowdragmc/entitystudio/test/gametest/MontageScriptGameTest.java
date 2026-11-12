package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.animation.MontageEvents;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * A script driving and hearing a montage on its own prefab (doc 24 §4.9.3): {@code Play Montage}
 * from {@code Begin Play}, then every montage entry in turn — started, the notify window a
 * {@code es:montage_notify_window} notify opens and closes, the section change, blending out and
 * ended — with {@code Montage Is Playing} and {@code Get Montage Position} read every tick. The
 * whole thing on an entity, through the component that listens, with nothing hand-fired.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MontageScriptGameTest {

    private static final String SCRIPT_REF = "file(./ldlib2/assets/entitystudio/scripts/attack.es_script.nbt)";
    private static final String MONTAGE_REF = "file(./ldlib2/assets/entitystudio/montages/attack.es_montage.nbt)";

    private MontageScriptGameTest() {}

    // ---- the script ----

    private static CompoundTag attackScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // Begin Play -> Play Montage(attack) -> played = instanceId, length = length
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel play = playMontage(model, 200, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, begin, "next", play, "trigger");
        NodeModel setPlayed = setPlayed(model, "played", play, "instanceId", 400, 0);
        wire(model, play, "next", setPlayed, "trigger");
        NodeModel setLength = setPlayed(model, "length", play, "length", 600, 0);
        wire(model, setPlayed, "next", setLength, "trigger");

        // entries, each writing what it was told
        NodeModel started = addEvent(model, MontageEvents.STARTED, new Vector2f(0, 300));
        wire(model, started, "next", setFrom(model, "started", started, "montage", 300, 300), "trigger");
        NodeModel blendedIn = addEvent(model, MontageEvents.BLENDED_IN, new Vector2f(0, 450));
        wire(model, blendedIn, "next", setFrom(model, "blendedIn", blendedIn, "instanceId", 300, 450), "trigger");
        NodeModel section = addEvent(model, MontageEvents.SECTION_CHANGED, new Vector2f(0, 600));
        wire(model, section, "next", setFrom(model, "section", section, "section", 300, 600), "trigger");
        NodeModel windowBegin = addEvent(model, MontageEvents.NOTIFY_BEGIN, new Vector2f(0, 750));
        setFilter(windowBegin, "notify", "DamageWindow");
        wire(model, windowBegin, "next", setFrom(model, "window", windowBegin, "name", 300, 750), "trigger");
        NodeModel windowEnd = addEvent(model, MontageEvents.NOTIFY_END, new Vector2f(0, 900));
        wire(model, windowEnd, "next", setFrom(model, "windowEnd", windowEnd, "instanceId", 300, 900), "trigger");
        NodeModel blendingOut = addEvent(model, MontageEvents.BLENDING_OUT, new Vector2f(0, 1050));
        wire(
                model,
                blendingOut,
                "next",
                setFrom(model, "blendingOut", blendingOut, "interrupted", 300, 1050),
                "trigger");
        NodeModel ended = addEvent(model, MontageEvents.ENDED, new Vector2f(0, 1200));
        wire(model, ended, "next", setFrom(model, "ended", ended, "interrupted", 300, 1200), "trigger");
        // an entry filtered to a montage that never plays
        NodeModel other = addEvent(model, MontageEvents.STARTED, new Vector2f(0, 1350));
        setFilter(other, "filter", "somebody_else");
        wire(model, other, "next", setFrom(model, "wrong", other, "montage", 300, 1350), "trigger");

        // Tick -> playing = Montage Is Playing, position = Get Montage Position
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 1500));
        NodeModel isPlaying =
                addFunction(model, AnimationBlueprintComponent.class, "montageIsPlaying", new Vector2f(200, 1650));
        NodeModel setPlaying = setFrom(model, "playing", isPlaying, MemberNodes.RESULT, 300, 1500);
        wire(model, tick, "next", setPlaying, "trigger");
        NodeModel position =
                addFunction(model, AnimationBlueprintComponent.class, "montageGetPosition", new Vector2f(400, 1650));
        NodeModel setPosition = setFrom(model, "position", position, MemberNodes.RESULT, 600, 1500);
        wire(model, setPlaying, "next", setPosition, "trigger");
        NodeModel currentSection = addFunction(
                model, AnimationBlueprintComponent.class, "montageGetCurrentSection", new Vector2f(600, 1650));
        NodeModel setCurrent = setFrom(model, "current", currentSection, MemberNodes.RESULT, 800, 1500);
        wire(model, setPosition, "next", setCurrent, "trigger");

        // ⚠️ The pull beside the Begin/End entries above: "am I inside that window right now", which is
        // what an interruptible recovery is read with. Both a name that exists and one that does not,
        // because a node that answered yes to everything would satisfy the first on its own.
        NodeModel inWindow =
                addFunction(model, AnimationBlueprintComponent.class, "isMontageWindowOpen", new Vector2f(1000, 1650));
        setInputConstant(inWindow, "window", "DamageWindow");
        NodeModel setInWindow = setFrom(model, "inWindow", inWindow, MemberNodes.RESULT, 1000, 1500);
        wire(model, setCurrent, "next", setInWindow, "trigger");
        NodeModel inNothing =
                addFunction(model, AnimationBlueprintComponent.class, "isMontageWindowOpen", new Vector2f(1200, 1650));
        setInputConstant(inNothing, "window", "NotAWindow");
        NodeModel setNothing = setFrom(model, "inNothing", inNothing, MemberNodes.RESULT, 1200, 1500);
        wire(model, setInWindow, "next", setNothing, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the montage and the blueprint ----

    /** A 1 s montage: sections A@0 → B@0.5 (B has no next, so it blends out over its last 0.25 s). */
    private static Montage attack() {
        return ESGameTestHelpers.montageOf(
                "attack",
                "swing",
                1f,
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f)),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                true,
                NotifyEvent.state(1, 0.2f, 0.2f, 0, new MontageNotifyWindow("DamageWindow")));
    }

    /** {@code SequencePlayer(idle) → Slot(DefaultSlot) → Output} — the shape a montage needs. */
    private static AnimationBlueprint slotBlueprint() {
        return montageSlotBlueprint("idle");
    }

    private static int frames;

    /**
     * Ticks until {@code done}, for at most {@code limit} <b>more</b> frames.
     *
     * <p>⚠️ The budget is relative — a deadline read off the shared counter — and it used to be
     * compared against that counter directly. Every call made after the count had passed the number
     * was therefore a budget of <i>zero</i>: the loop never ran once, and the assertion tested a
     * condition nothing had been given the chance to make true. One call site was hand-adjusted
     * with {@code frames + 12} to work around it; the rest were quietly waiting for nothing.
     */
    private static void until(
            GameTestHelper helper,
            net.minecraft.world.entity.Entity pig,
            String what,
            java.util.function.BooleanSupplier done,
            int limit) {
        int deadline = frames + limit;
        while (!done.getAsBoolean() && frames < deadline) {
            frameThenTick(pig);
            frames++;
        }
        assertTrue(helper, what + " (by frame " + frames + ", limit " + deadline + ")", done.getAsBoolean());
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptPlaysAMontageAndHearsEveryEventOfIt(GameTestHelper helper) {
        CompoundTag script = attackScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> "swing".equals(ref)
                                ? constX("swing", "spine", 7f, 1f, false)
                                : constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);
        frames = 0;

        // Begin Play runs on the first tick; the frame after it advances what it played
        until(
                helper,
                pig,
                "Begin Play played the montage",
                () -> scripted.runner() != null && scripted.runner().variable("played") instanceof Integer id && id > 0,
                3);
        EsScriptRunner runner = scripted.runner();
        assertEq(helper, "and was told its length", 1f, (Float) runner.variable("length"), 1e-3f);
        assertEq(helper, "started fired with the montage's name, at once", "attack", runner.variable("started"));
        assertTrue(helper, "an entry filtered to another montage stayed quiet", runner.variable("wrong") == null);
        assertTrue(
                helper,
                "the component listens on the blueprint's player",
                component.montages().isPlaying(montage));

        until(helper, pig, "the instant blend-in reported blended-in", () -> runner.variable("blendedIn") != null, 6);
        // ⚠️ Every limit below is in TICKS (0.05 s each), because a GameTest entity is a server
        // entity and its montages advance on the tick. They used to be 0.2 s × 60 and friends,
        // sized for the frame clock — 3.4× slack, enough for a montage running at half speed to
        // still arrive "on time".
        until(
                helper,
                pig,
                "the damage window opened at 0.2 s",
                () -> "DamageWindow".equals(runner.variable("window")),
                6);
        // A server entity: the montage advances a twentieth of a second per tick, so 0.2 s is four
        // advances. ⚠️ Three COUNTED ticks, because one of the four can happen before the count
        // starts: the fixture mounts the prefab with a tick of its own, and the component is on its
        // tree from that tick rather than from a second one adopted afterwards. What pins the 0.2 s
        // is the position assertion below, which reads the montage's own clock instead of the test's.
        assertTrue(helper, "not before its instant: " + frames, frames >= 3);
        assertTrue(helper, "Tick reads the montage as playing", Boolean.TRUE.equals(runner.variable("playing")));
        assertTrue(
                helper,
                "and its position, in section A: " + runner.variable("position") + " " + runner.variable("current"),
                // the script's own Tick ran before the montage's on the tick the window opened,
                // so what it read is one tick behind the window's 0.2 s
                runner.variable("position") instanceof Float p
                        && p >= 0.15f
                        && p < 0.3f
                        && "A".equals(runner.variable("current")));

        until(helper, pig, "Montage In Window says so too", () -> Boolean.TRUE.equals(runner.variable("inWindow")), 4);
        assertEq(helper, "and a window nothing opened is not open", false, runner.variable("inNothing"));

        until(helper, pig, "the window closed at 0.4 s", () -> runner.variable("windowEnd") != null, 10);
        assertTrue(
                helper,
                "with the id the begin carried",
                runner.variable("windowEnd").equals(runner.variable("played")));
        until(
                helper,
                pig,
                "and Montage In Window closes with it",
                () -> Boolean.FALSE.equals(runner.variable("inWindow")),
                4);
        until(helper, pig, "section B was entered at 0.5 s", () -> "B".equals(runner.variable("section")), 12);
        until(
                helper,
                pig,
                "B has no next, so the montage blends out from 0.75 s",
                () -> runner.variable("blendingOut") != null,
                18);
        assertEq(helper, "not interrupted", false, runner.variable("blendingOut"));
        until(helper, pig, "and ends at 1 s", () -> runner.variable("ended") != null, 24);
        assertEq(helper, "not interrupted either", false, runner.variable("ended"));
        frameThenTick(pig);
        assertEq(helper, "Tick now reads it as not playing", false, runner.variable("playing"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A montage stopped from inside a window closes that window</b>, and that is the whole
     * reason the runtime answers this question rather than a graph variable.
     *
     * <p>Interrupting a montage part-way is the feature ({@code Montage In Window}): a recovery marks
     * itself interruptible, something cuts in, and the montage goes away <i>while its window is
     * open</i>. A graph keeping the same state in a boolean has to clear it on every path out — the
     * end, a section jump, a stop, an interruption, the entity unloading — and the one it forgets
     * leaves the character permanently interruptible, with nothing to see and nothing logged. Here the
     * close is the same code that ends the notify.
     *
     * <p>⚠️ Asserted on <b>both</b> the runtime's own answer and the graph's variable: the player could
     * be right while the node read the wrong tree, and the node could be right while the player leaked
     * the count.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageCutShortInsideAWindowClosesIt(GameTestHelper helper) {
        CompoundTag script = attackScript();
        // ⚠️ A long window — 0.2 s to 0.8 s — and not {@link #attack}'s 0.2 s one, so that the close
        // asserted below cannot be the window simply running out on its own: the montage is stopped
        // around 0.25 s and the check is given four ticks, while this window's own end is eleven away.
        Montage montage = ESGameTestHelpers.montageOf(
                "attack",
                "swing",
                1f,
                List.of(new MontageSection("A", 0f)),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                true,
                NotifyEvent.state(1, 0.2f, 0.6f, 0, new MontageNotifyWindow("DamageWindow")));
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> "swing".equals(ref)
                                ? constX("swing", "spine", 7f, 1f, false)
                                : constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        if (scripted == null) {
            helper.fail("the script rides beside the blueprint");
            return;
        }
        frames = 0;
        until(
                helper,
                pig,
                "Begin Play played the montage",
                () -> scripted.runner() != null && scripted.runner().variable("played") instanceof Integer id && id > 0,
                3);
        EsScriptRunner runner = scripted.runner();
        until(helper, pig, "the window is open", () -> component.montages().isWindowOpen("DamageWindow"), 8);
        until(helper, pig, "and the graph can see it", () -> Boolean.TRUE.equals(runner.variable("inWindow")), 4);

        // cut it short where it stands, which is what a light attack over a recovery does
        component.montages().stop(0f, montage);
        // ⚠️ Given a few ticks rather than asserted on the spot: a stop asks for a blend-out, and the
        // instance — and with it its windows — goes on the advance after the blend finishes.
        until(
                helper,
                pig,
                "the window closed with the montage that owned it",
                () -> !component.montages().isWindowOpen("DamageWindow"),
                4);
        assertEq(
                helper,
                "and the montage really is gone rather than still running",
                false,
                component.montages().isPlaying(montage));
        until(
                helper,
                pig,
                "and the graph stopped seeing it as well",
                () -> Boolean.FALSE.equals(runner.variable("inWindow")),
                4);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    private static final String WEAPON_SCRIPT_REF = "file(./ldlib2/assets/entitystudio/scripts/weapon.es_script.nbt)";

    /**
     * The target pin (design doc 24 §12.3), in the one shape that tells "the owner" from "the
     * first blueprint on the tree": the character's root has a blueprint <b>and</b> a child
     * {@code weapon} has its own, with a script on each.
     *
     * <ul>
     *   <li>The character's script aims Play Montage at the weapon through
     *       {@code Get Owner → Get Object("weapon")}: the montage plays on the weapon's
     *       blueprint, not the character's. A target wired to nothing plays nowhere.</li>
     *   <li>The weapon's script plays with the target <b>unwired</b>: that lands on the weapon —
     *       its owner — and not on the tree's first blueprint, which is the character's.</li>
     *   <li>Each script hears its own object's montages: the weapon's On Montage Started heard
     *       the plays on the weapon; the character's stayed silent until a montage was played on
     *       the character itself, which the weapon's then did not hear.</li>
     *   <li>The pure nodes read through the target too: Montage Is Playing aimed at the weapon
     *       is true while the unwired one (the character) is false, and Get Component aimed at the
     *       weapon finds its blueprint component.</li>
     * </ul>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageAimedAtAnotherObjectPlaysThereAndNotOnTheOwner(GameTestHelper helper) {
        CompoundTag script = aimedScript();
        CompoundTag weaponScript = weaponScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : WEAPON_SCRIPT_REF.equals(ref) ? weaponScript : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                    ESObject weapon = new ESObject("weapon");
                    AnimationBlueprintComponent fresh = new AnimationBlueprintComponent();
                    fresh.setSkeletonRef("s");
                    weapon.addComponent(fresh);
                    ScriptComponent weaponScripted = new ScriptComponent();
                    weaponScripted.setScriptRef(WEAPON_SCRIPT_REF);
                    weapon.addComponent(weaponScripted);
                    root.addChild(weapon);
                });
        component.setUpdateRateOptimization(false);
        // ⚠️ the live one, not the one built above: giveBody instantiates the tree from what the
        // supplier returned, so the objects in it are copies — the helper fetches its own the same way
        ESObject weapon = component.owner().findByName("weapon");
        AnimationBlueprintComponent weaponBlueprint =
                resolveLive(weapon.getComponent(AnimationBlueprintComponent.class));
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        ScriptComponent weaponScripted = weapon.getComponent(ScriptComponent.class);
        frames = 0;
        until(
                helper,
                pig,
                "both Begin Plays ran",
                () -> scripted.runner() != null
                        && weaponScripted.runner() != null
                        && scripted.runner().variable("missing") != null
                        && weaponScripted.runner().variable("played") != null,
                3);
        EsScriptRunner runner = scripted.runner();
        EsScriptRunner weaponRunner = weaponScripted.runner();
        assertTrue(
                helper,
                "the character's play aimed at the weapon happened: " + runner.variable("played"),
                runner.variable("played") instanceof Integer id && id > 0);
        assertTrue(
                helper,
                "and the weapon's own, unwired, play too: " + weaponRunner.variable("played"),
                weaponRunner.variable("played") instanceof Integer id && id > 0);
        assertTrue(
                helper,
                "the montage is playing on the weapon's blueprint",
                weaponBlueprint.montages().isPlaying(montage));
        assertTrue(
                helper,
                "and on the character's — the tree's first — it is not",
                !component.montages().isPlaying(montage));
        assertEq(helper, "a target wired to a missing object played nothing", -1, runner.variable("missing"));
        assertEq(
                helper,
                "⭐ and said On Interrupted for it, as Unreal's proxy does when nothing plays",
                -1,
                runner.variable("missInterrupted"));
        assertTrue(helper, "Get Object said so", Boolean.FALSE.equals(runner.variable("found")));
        assertTrue(
                helper,
                "the weapon's script heard the plays on the weapon — the last was its own: "
                        + weaponRunner.variable("heardId") + " vs " + weaponRunner.variable("played"),
                weaponRunner.variable("heardId") instanceof Integer heard
                        && heard.equals(weaponRunner.variable("played")));

        until(
                helper,
                pig,
                "the character's Tick read through the targets",
                () -> runner.variable("weaponPlaying") != null,
                3);
        assertEq(helper, "Montage Is Playing aimed at the weapon says yes", true, runner.variable("weaponPlaying"));
        assertEq(helper, "and unwired — the character — says no", false, runner.variable("ownPlaying"));
        assertEq(
                helper,
                "Get Component aimed at the weapon found its blueprint component",
                true,
                runner.variable("weaponHasBlueprint"));
        assertTrue(
                helper,
                "the character's On Montage Started heard nothing of the weapon's plays",
                runner.variable("started") == null);

        // now a montage on the character itself: its script hears it, the weapon's does not
        Object weaponHeard = weaponRunner.variable("heardId");
        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true, 0);
        until(helper, pig, "the character's On Montage Started fired", () -> runner.variable("started") != null, 3);
        assertEq(helper, "with the montage's name", "attack", runner.variable("started"));
        assertEq(helper, "and the weapon's script did not hear it", weaponHeard, weaponRunner.variable("heardId"));
        until(helper, pig, "the next Tick read again", () -> Boolean.TRUE.equals(runner.variable("ownPlaying")), 3);
        helper.succeed();
    }

    /**
     * A <b>component</b> in the target pin, which is what {@code ESTarget} bought. Two plays, one for
     * each half of {@code ScriptTargets.component}:
     *
     * <ul>
     *   <li>Aimed at the weapon's <b>blueprint component</b> ({@code Get ESComponent}): that exact
     *       player, with no search at all. Before this the finest aim available was the object, and a
     *       tree with two blueprints could only be reached through whichever one a walk found first.</li>
     *   <li>Aimed at the owner's <b>script component</b> — not a blueprint at all: the object it sits
     *       on, searched as usual, so it lands on the character's own player. A component names a
     *       place as well as a behaviour (Unity's rule); it is not an error to name the wrong one.</li>
     * </ul>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComponentWiredIntoATargetPinIsTheOneActedOn(GameTestHelper helper) {
        CompoundTag script = componentAimedScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                    ESObject weapon = new ESObject("weapon");
                    AnimationBlueprintComponent fresh = new AnimationBlueprintComponent();
                    fresh.setSkeletonRef("s");
                    weapon.addComponent(fresh);
                    root.addChild(weapon);
                });
        component.setUpdateRateOptimization(false);
        ESObject weapon = component.owner().findByName("weapon");
        AnimationBlueprintComponent weaponBlueprint =
                resolveLive(weapon.getComponent(AnimationBlueprintComponent.class));
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(
                helper,
                pig,
                "Begin Play ran both plays",
                () -> scripted.runner() != null && scripted.runner().variable("viaScript") != null,
                3);
        EsScriptRunner runner = scripted.runner();
        assertTrue(
                helper,
                "the play aimed at the weapon's blueprint component happened: " + runner.variable("viaComponent"),
                runner.variable("viaComponent") instanceof Integer id && id > 0);
        assertTrue(
                helper,
                "it landed on the weapon's player",
                weaponBlueprint.montages().isPlaying(montage));
        assertTrue(
                helper,
                "the play aimed at a script component happened: " + runner.variable("viaScript"),
                runner.variable("viaScript") instanceof Integer id && id > 0);
        assertTrue(
                helper,
                "and landed on the object that component sits on — the character's player",
                component.montages().isPlaying(montage));
        helper.succeed();
    }

    private static final String OTHER_MONTAGE_REF = "file(./ldlib2/assets/entitystudio/montages/other.es_montage.nbt)";

    /**
     * <b>Which montages an entry hears.</b> Two montages that share a name and a notify — the case
     * the old filter could not tell apart, because it compared the montage's free-text {@code name}
     * field and nothing else. Each of the three ways of naming a set is asserted on both:
     *
     * <ul>
     *   <li>by <b>reference</b>: the one asset, and not the other one called the same;</li>
     *   <li>by <b>tag</b>: every montage carrying it, whatever it is called;</li>
     *   <li>by <b>name</b>: what every saved graph does, still both of them — which is the reason
     *       the other two exist.</li>
     * </ul>
     *
     * <p>And the notify entry's new montage restriction: a {@code DamageWindow} on one montage only.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntryHearsTheMontagesItsFilterNames(GameTestHelper helper) {
        // same name, same notify, different assets: one tagged, one not
        Montage attack = taggedMontageOf(
                "twin",
                "swing",
                1f,
                List.of("Attack"),
                NotifyEvent.state(1, 0.2f, 0.4f, 0, new MontageNotifyWindow("DamageWindow")));
        Montage other = taggedMontageOf(
                "twin",
                "swing",
                1f,
                List.of(),
                NotifyEvent.state(1, 0.2f, 0.4f, 0, new MontageNotifyWindow("DamageWindow")));
        CompoundTag script = filteringScript();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? attack : OTHER_MONTAGE_REF.equals(ref) ? other : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(helper, pig, "the script is running", () -> scripted.runner() != null, 3);
        EsScriptRunner runner = scripted.runner();
        // ⚠️ And that it is LISTENING. A montage event is raised synchronously inside play(), so a
        // play made before the component has subscribed is not late — it is never heard at all.
        // Subscribing happens on the component's tick, one after the runner appears.
        int subscribed = frames + 2;
        until(helper, pig, "the component subscribed to the player", () -> frames >= subscribed, 3);

        component.montages().play(attack, MONTAGE_REF, 1f, 0f, true, 0);
        until(helper, pig, "the tagged montage was heard", () -> runner.variable("byTag") != null, 3);
        assertEq(helper, "the reference filter heard its own asset", MONTAGE_REF, runner.variable("byRef"));
        assertEq(helper, "the tag filter heard it", MONTAGE_REF, runner.variable("byTag"));
        assertEq(helper, "the name filter heard it", MONTAGE_REF, runner.variable("byName"));
        until(helper, pig, "its damage window opened", () -> runner.variable("window") != null, 8);
        assertEq(
                helper,
                "the notify entry restricted to this montage heard it",
                "DamageWindow",
                runner.variable("window"));

        // the other asset: same name, no tag, different reference
        runner.clearVariable("byRef");
        runner.clearVariable("byTag");
        runner.clearVariable("byName");
        runner.clearVariable("window");
        component.montages().play(other, OTHER_MONTAGE_REF, 1f, 0f, true, 0);
        until(helper, pig, "the other montage was heard by name", () -> runner.variable("byName") != null, 3);
        assertEq(
                helper,
                "the name filter hears the twin too — names are not identities",
                OTHER_MONTAGE_REF,
                runner.variable("byName"));
        assertTrue(
                helper, "the reference filter did not: " + runner.variable("byRef"), runner.variable("byRef") == null);
        assertTrue(
                helper,
                "and neither did the tag filter: " + runner.variable("byTag"),
                runner.variable("byTag") == null);
        // the twin's DamageWindow opens too, and the entry restricted to the other asset stays quiet
        int windowDeadline = frames + 8;
        until(helper, pig, "the twin played past its window", () -> frames >= windowDeadline, 8);
        assertTrue(
                helper,
                "the notify entry did not hear the twin's window: " + runner.variable("window"),
                runner.variable("window") == null);
        helper.succeed();
    }

    /**
     * Three Started entries — by reference, by {@code #attack}, by the name {@code twin} — each
     * writing the reference it heard into a variable of its own.
     */
    private static CompoundTag filteringScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        entryWriting(model, "byRef", MONTAGE_REF, 0);
        entryWriting(model, "byTag", com.lowdragmc.entitystudio.runtime.script.MontageFilter.forTag("attack"), 200);
        entryWriting(model, "byName", "twin", 400);
        // a notify entry: the name of the window, AND the one montage it is allowed to be on
        NodeModel window = addEvent(model, MontageEvents.NOTIFY_BEGIN, new Vector2f(0, 600));
        setFilter(window, "notify", "DamageWindow");
        setFilter(window, "montage", MONTAGE_REF);
        wire(model, window, "next", setFrom(model, "window", window, "name", 300, 600), "trigger");
        // the same window's END, restricted by TAG — so it can only run if the delivery still knows
        // which montage it came from. Writes the ref pin, which is the other half of that.
        NodeModel closed = addEvent(model, MontageEvents.NOTIFY_END, new Vector2f(0, 800));
        setFilter(closed, "notify", "DamageWindow");
        setFilter(closed, "montage", com.lowdragmc.entitystudio.runtime.script.MontageFilter.forTag("attack"));
        wire(model, closed, "next", setFrom(model, "closed", closed, "montageRef", 300, 800), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>{@code MontageFilter}'s copy of LDLib2's resource-path pattern has not drifted.</b>
     *
     * <p>A filter has to tell a library <b>reference</b> from a montage <b>name</b>, and the answer
     * is the serialisation contract {@code IResourcePath.getPathWithType()} writes. The runtime
     * layer may not import that class — it lives in LDLib2's editor package and
     * {@code ArchitectureGuardTest} forbids the dependency, because these classes also run on a
     * dedicated server — so the pattern is copied, and this is what keeps the copy honest.
     *
     * <p>⚠️ A GameTest and not a unit test: {@code IResourcePath}'s own initialiser builds codecs
     * against the game's registries, and loading it without a game throws.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFilterRecognisesAReferenceTheWayLDLib2WritesOne(GameTestHelper helper) {
        assertEq(
                helper,
                "MontageFilter's copy of the resource-path pattern has drifted from LDLib2's",
                com.lowdragmc.lowdraglib2.editor.resource.IResourcePath.PATH_WITH_TYPE_PATTERN.pattern(),
                com.lowdragmc.entitystudio.runtime.script.MontageFilter.referencePattern());
        helper.succeed();
    }

    /**
     * <b>A window closed by its montage <i>ending</i> still reaches the entry that filtered for it.</b>
     *
     * <p>The case the filtering test above does not reach: its window closes in the middle of the
     * play. This one is still open when the play ends, so its END is the leftover kind — and a
     * review round argued those arrive after {@code MontagePlayer.advance} has dropped the instance
     * the delivery is filtered against, which would make every montage filter refuse and the entry
     * never run. This says it does run; the ordering is safe. Written down as a test rather than as
     * a reply, because "it happens to be safe" is the kind of thing a later change quietly breaks.
     *
     * <p>⚠️ The filter is a <b>tag</b> on purpose: a tag can only be tested against the montage
     * object itself, so this fails if the delivery loses it — an assertion on the notify's name
     * alone would pass either way.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowClosedByTheMontageEndingStillReachesItsEntry(GameTestHelper helper) {
        // the window OUTLASTS the montage, so its END is the leftover kind — closed because the play
        // ended under it rather than because the playhead reached its end
        Montage attack = taggedMontageOf(
                "twin",
                "swing",
                1f,
                List.of("Attack"),
                NotifyEvent.state(1, 0.5f, 5f, 0, new MontageNotifyWindow("DamageWindow")));
        CompoundTag script = filteringScript();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? attack : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(helper, pig, "the script is running", () -> scripted.runner() != null, 3);
        EsScriptRunner runner = scripted.runner();
        int subscribed = frames + 2;
        until(helper, pig, "the component subscribed to the player", () -> frames >= subscribed, 3);

        component.montages().play(attack, MONTAGE_REF, 1f, 0f, true, 0);
        until(helper, pig, "the damage window opened", () -> runner.variable("window") != null, 12);
        until(
                helper,
                pig,
                "and closed, on the entry filtered by the montage's tag",
                () -> runner.variable("closed") != null,
                30);
        assertEq(helper, "the END knew which montage it came from", MONTAGE_REF, runner.variable("closed"));
        helper.succeed();
    }

    private static void entryWriting(CustomGraphModelImpl model, String variable, String filter, int y) {
        NodeModel started = addEvent(model, MontageEvents.STARTED, new Vector2f(0, y));
        setFilter(started, "filter", filter);
        wire(model, started, "next", setFrom(model, variable, started, "montageRef", 300, y), "trigger");
    }

    /**
     * Begin Play → Play Montage(target = Get Component(Find Object("weapon"), animation_blueprint))
     * → viaComponent, then Play Montage(target = Get Component(unwired owner, script)) → viaScript.
     */
    private static CompoundTag componentAimedScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel owner = GraphAuthoring.addFunction(model, ScriptContext.class, "getOwner", new Vector2f(-300, 150));
        NodeModel weapon = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 150));
        setInputConstant(weapon, "path", "weapon");
        wire(model, owner, MemberNodes.RESULT, weapon, ScriptTargets.PORT);
        NodeModel weaponBlueprint =
                GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(300, 150));
        setInputConstant(weaponBlueprint, "type", "animation_blueprint");
        wire(model, weapon, MemberNodes.RESULT, weaponBlueprint, ScriptTargets.PORT);
        NodeModel play = playMontage(model, 600, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, weaponBlueprint, MemberNodes.RESULT, play, "object");
        wire(model, begin, "next", play, "trigger");
        NodeModel setVia = setPlayed(model, "viaComponent", play, "instanceId", 900, 0);
        wire(model, play, "next", setVia, "trigger");
        // the owner's own script component: not a blueprint, so the object it is on answers
        NodeModel ownScript = GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(900, 150));
        setInputConstant(ownScript, "type", ScriptComponent.TYPE);
        NodeModel viaScript = playMontage(model, 1200, 0);
        setInputConstant(viaScript, "montageToPlay", MONTAGE_REF);
        wire(model, ownScript, MemberNodes.RESULT, viaScript, "object");
        wire(model, setVia, "next", viaScript, "trigger");
        NodeModel setViaScript = setPlayed(model, "viaScript", viaScript, "instanceId", 1500, 0);
        wire(model, viaScript, "next", setViaScript, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * The fallback in {@code playerOn}: a script on the root, whose object has <b>no</b> blueprint
     * component; the mesh and its blueprint sit on a child. Play Montage with the target unwired
     * lands on the child's blueprint — the first below the owner — rather than on nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnwiredTargetFallsThroughToTheBlueprintBelowTheOwner(GameTestHelper helper) {
        CompoundTag script = ownPlayScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var assets = clipLibrary(
                ref -> constX("idle", "spine", 1f, 1f, true),
                ref -> SCRIPT_REF.equals(ref) ? script : null,
                ref -> MONTAGE_REF.equals(ref) ? montage : null);
        var instance = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject();
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
            ESObject mesh = new ESObject("mesh");
            AnimationBlueprintComponent fresh = new AnimationBlueprintComponent();
            fresh.setSkeletonRef("s");
            mesh.addComponent(fresh);
            root.addChild(mesh);
            return root;
        });
        com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.in(assets)
                .host(pig)
                .controlledBy(() -> true)
                .adopt(instance.root());
        AnimationBlueprintComponent below =
                resolveLive(instance.root().findByName("mesh").getComponent(AnimationBlueprintComponent.class));
        ScriptComponent scripted = instance.root().getComponent(ScriptComponent.class);
        assertTrue(
                helper,
                "the root itself carries no blueprint component",
                instance.root().getComponent(AnimationBlueprintComponent.class) == null);
        frames = 0;
        until(
                helper,
                pig,
                "Begin Play played",
                () -> scripted.runner() != null && scripted.runner().variable("played") != null,
                3);
        assertTrue(
                helper,
                "with an id: " + scripted.runner().variable("played"),
                scripted.runner().variable("played") instanceof Integer id && id > 0);
        assertTrue(helper, "on the blueprint below the owner", below.montages().isPlaying(montage));
        helper.succeed();
    }

    /**
     * A child object's blueprint component, resolved the way {@code giveBlueprint} resolves the
     * root's: an unresolved one has no slot to play into and its montage is over the moment it
     * starts.
     */
    private static AnimationBlueprintComponent resolveLive(AnimationBlueprintComponent component) {
        AnimationBlueprint graph = slotBlueprint();
        CompoundTag ir = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(graph));
        CompoundTag events = graph.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        component.setLiveIr(() -> ir);
        component.setLiveEventGraph(() -> events);
        component.resolveNow();
        component.setUpdateRateOptimization(false);
        return component;
    }

    /**
     * The character's script. Begin Play → Play Montage aimed at Find Object(target = Get Owner,
     * "weapon"), then at Find Object("nobody"); On Montage Started → started; Tick →
     * weaponPlaying = Montage Is Playing(target = weapon), ownPlaying = Montage Is Playing
     * (unwired), weaponHasBlueprint = whether Get Component(target = weapon, animation blueprint) found one.
     */
    private static CompoundTag aimedScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel owner = GraphAuthoring.addFunction(model, ScriptContext.class, "getOwner", new Vector2f(-300, 150));
        NodeModel weapon = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(0, 150));
        setInputConstant(weapon, "path", "weapon");
        wire(model, owner, MemberNodes.RESULT, weapon, ScriptTargets.PORT);
        NodeModel play = playMontage(model, 300, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, weapon, MemberNodes.RESULT, play, "object");
        wire(model, begin, "next", play, "trigger");
        NodeModel setPlayed = setPlayed(model, "played", play, "instanceId", 600, 0);
        wire(model, play, "next", setPlayed, "trigger");
        NodeModel nobody = GraphAuthoring.addFunction(model, ESObject.class, "findObject", new Vector2f(600, 150));
        setInputConstant(nobody, "path", "nobody");
        NodeModel miss = playMontage(model, 900, 0);
        setInputConstant(miss, "montageToPlay", MONTAGE_REF);
        wire(model, nobody, MemberNodes.RESULT, miss, "object");
        wire(model, setPlayed, "next", miss, "trigger");
        NodeModel nobodyFound = addNode(model, NotNullNode.class, new Vector2f(900, 250));
        wire(model, nobody, MemberNodes.RESULT, nobodyFound, "in");
        NodeModel setFound = setFrom(model, "found", nobodyFound, "out", 1200, 150);
        wire(model, miss, "next", setFound, "trigger");
        NodeModel setMissing = setPlayed(model, "missing", miss, "instanceId", 1500, 0);
        wire(model, setFound, "next", setMissing, "trigger");
        // nothing to play says On Interrupted, there and then, as Unreal's proxy does
        NodeModel missInterrupted = setPlayed(model, "missInterrupted", miss, "instanceId", 1200, 450);
        wire(model, miss, "onInterrupted", missInterrupted, "trigger");
        NodeModel started = addEvent(model, MontageEvents.STARTED, new Vector2f(0, 400));
        wire(model, started, "next", setFrom(model, "started", started, "montage", 300, 400), "trigger");
        // Tick: the pure nodes, aimed and unaimed
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 600));
        NodeModel weaponPlaying =
                addFunction(model, AnimationBlueprintComponent.class, "montageIsPlaying", new Vector2f(200, 750));
        wire(model, weapon, MemberNodes.RESULT, weaponPlaying, ScriptTargets.PORT);
        NodeModel setWeaponPlaying = setFrom(model, "weaponPlaying", weaponPlaying, MemberNodes.RESULT, 300, 600);
        wire(model, tick, "next", setWeaponPlaying, "trigger");
        NodeModel ownPlaying =
                addFunction(model, AnimationBlueprintComponent.class, "montageIsPlaying", new Vector2f(500, 750));
        NodeModel setOwnPlaying = setFrom(model, "ownPlaying", ownPlaying, MemberNodes.RESULT, 600, 600);
        wire(model, setWeaponPlaying, "next", setOwnPlaying, "trigger");
        NodeModel weaponBlueprint =
                GraphAuthoring.addFunction(model, ESObject.class, "getComponent", new Vector2f(800, 750));
        setInputConstant(weaponBlueprint, "type", "animation_blueprint");
        wire(model, weapon, MemberNodes.RESULT, weaponBlueprint, ScriptTargets.PORT);
        NodeModel hasBlueprint = addNode(model, NotNullNode.class, new Vector2f(900, 750));
        wire(model, weaponBlueprint, MemberNodes.RESULT, hasBlueprint, "in");
        NodeModel setHas = setFrom(model, "weaponHasBlueprint", hasBlueprint, "out", 900, 600);
        wire(model, setOwnPlaying, "next", setHas, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The weapon's script: Begin Play → Play Montage (unwired) → played; On Montage Started → heardId. */
    private static CompoundTag weaponScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel play = playMontage(model, 300, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, begin, "next", play, "trigger");
        wire(model, play, "next", setPlayed(model, "played", play, "instanceId", 600, 0), "trigger");
        NodeModel started = addEvent(model, MontageEvents.STARTED, new Vector2f(0, 300));
        wire(model, started, "next", setFrom(model, "heardId", started, "instanceId", 300, 300), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐ <b>Montage Play</b> — Unreal's {@code Montage_Play}, the play without callbacks (what a notify's script, which holds
     * no task, plays with): the montage plays on the script's own blueprint, and hands back its duration at the rate it
     * was given when asked for that.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void montagePlayPlaysWithoutCallbacks(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel play = addFunction(model, AnimationBlueprintComponent.class, "montagePlay", new Vector2f(300, 0));
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        setInputConstant(play, "inPlayRate", 2f);
        setInputConstant(play, "returnValueType", AnimationBlueprintComponent.MontagePlayReturnType.DURATION);
        wire(model, begin, "next", play, "trigger");
        wire(model, play, "next", setFrom(model, "duration", play, MemberNodes.RESULT, 600, 0), "trigger");
        CompoundTag script = model.serializeNBT(Platform.getFrozenRegistry());
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var assets = clipLibrary(
                ref -> constX("idle", "spine", 1f, 1f, true),
                ref -> SCRIPT_REF.equals(ref) ? script : null,
                ref -> MONTAGE_REF.equals(ref) ? montage : null);
        var instance = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject();
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
            AnimationBlueprintComponent fresh = new AnimationBlueprintComponent();
            fresh.setSkeletonRef("s");
            root.addComponent(fresh);
            return root;
        });
        com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance.in(assets)
                .host(pig)
                .controlledBy(() -> true)
                .adopt(instance.root());
        AnimationBlueprintComponent own = resolveLive(instance.root().getComponent(AnimationBlueprintComponent.class));
        ScriptComponent scripted = instance.root().getComponent(ScriptComponent.class);
        frames = 0;
        until(
                helper,
                pig,
                "Begin Play played",
                () -> scripted.runner() != null && scripted.runner().variable("duration") != null,
                3);
        assertEq(
                helper,
                "⭐ its duration at twice the rate is half its length",
                montage.length() / 2f,
                (Float) scripted.runner().variable("duration"),
                1e-3f);
        assertTrue(
                helper,
                "and it plays on the script's own blueprint",
                own.montages().isPlaying(montage));
        helper.succeed();
    }

    /** Begin Play → Play Montage (unwired) → played. */
    private static CompoundTag ownPlayScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel play = playMontage(model, 300, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, begin, "next", play, "trigger");
        wire(model, play, "next", setPlayed(model, "played", play, "instanceId", 600, 0), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Unreal's Play Montage callbacks, on the node itself: the notify window of the play comes
     * back on On Notify Begin / End with its name, the blend-out on On Blend Out, the end on On
     * Completed — and On Interrupted stays silent for a montage that played through.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void playMontageCallsBackOnItsOwnPins(GameTestHelper helper) {
        CompoundTag script = callbackScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> "swing".equals(ref)
                                ? constX("swing", "spine", 7f, 1f, false)
                                : constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(
                helper,
                pig,
                "Begin Play played",
                () -> scripted.runner() != null && scripted.runner().variable("played") instanceof Integer id && id > 0,
                3);
        EsScriptRunner runner = scripted.runner();
        Object played = runner.variable("played");
        until(
                helper,
                pig,
                "the damage window opened, on the node's own pin",
                () -> "DamageWindow".equals(runner.variable("notifyBegin")),
                8);
        assertEq(helper, "with this play's id on Instance Id", played, runner.variable("windowId"));
        assertTrue(
                helper,
                "nothing else fired yet",
                runner.variable("blendOut") == null
                        && runner.variable("completed") == null
                        && runner.variable("interrupted") == null);
        // while the play is pending, what an entry publishes is kept for the pins' chains (doc 24 §14.4)
        scripted.callCustomScriptEvent("tag", argsOf(7));
        assertTrue(helper, "a pending play keeps the entry's publication", runner.retainedExecOutputs() > 0);
        until(helper, pig, "and closed", () -> "DamageWindow".equals(runner.variable("notifyEnd")), 8);
        until(
                helper,
                pig,
                "On Blend Out fired when the montage reached its blend-out",
                () -> runner.variable("blendOut") != null,
                40);
        assertEq(helper, "for this play", played, runner.variable("blendOut"));
        until(helper, pig, "and On Completed once it was over", () -> runner.variable("completed") != null, 40);
        assertEq(helper, "for this play too", played, runner.variable("completed"));
        assertEq(
                helper,
                "and its chain read the arguments the Custom Script Event published while the play was pending",
                7,
                argN(runner.variable("completedArgs")));
        assertEq(helper, "which were released once the play was over", 0, runner.retainedExecOutputs());
        assertTrue(
                helper,
                "On Interrupted never fired for a montage that played through",
                runner.variable("interrupted") == null);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * The other two Play Montage pins, and the other callback. {@code Starting Section} lands the
     * play in section B (0.5 s in); a second play with {@code Stop All Montages} off leaves the
     * first alive beside it; stopping everything from outside calls both back on On Interrupted
     * and neither on On Completed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void startingSectionStopAllAndTheInterruptedCallback(GameTestHelper helper) {
        CompoundTag script = twoPlaysScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> "swing".equals(ref)
                                ? constX("swing", "spine", 7f, 1f, false)
                                : constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(
                helper,
                pig,
                "Begin Play played twice",
                () -> scripted.runner() != null
                        && scripted.runner().variable("playedB") instanceof Integer id
                        && id > 0,
                3);
        EsScriptRunner runner = scripted.runner();
        var instances = component.montages().instances();
        assertEq(helper, "with Stop All Montages off on the second, both plays are alive", 2, instances.size());
        assertEq(
                helper,
                "the first, asked for Starting Section B, is in B",
                "B",
                instances.get(0).currentSection());
        assertTrue(
                helper,
                "half a second in: " + instances.get(0).position(),
                instances.get(0).position() >= 0.5f);
        assertEq(helper, "the second, not asked, is in A", "A", instances.get(1).currentSection());

        component.montages().stop(0f, null);
        until(
                helper,
                pig,
                "both came back on On Interrupted",
                () -> runner.variable("interruptedA") != null && runner.variable("interruptedB") != null,
                6);
        assertEq(helper, "each with its own id", runner.variable("playedA"), runner.variable("interruptedA"));
        assertEq(helper, "each with its own id (B)", runner.variable("playedB"), runner.variable("interruptedB"));
        // ⚠️ Waited on the player, not on the frame counter. This used to read
        // `until(..., () -> frames >= 12, 12)`, whose condition IS the loop's own limit: it could
        // not fail, ran no matter what the montages did, and would have been just as green with
        // the stop removed. What makes "neither reported Completed" mean anything is that both
        // instances are gone — after which no callback of any kind can still arrive.
        until(
                helper,
                pig,
                "the stopped montages left the player",
                () -> component.montages().instances().isEmpty(),
                12);
        // two frames more: an end is queued and dispatched on the next one, so a Completed that
        // was going to fire has had its chance by the time the assertion below reads the runner
        for (int i = 0; i < 2; i++) {
            frameThenTick(pig);
            frames++;
        }
        assertTrue(
                helper,
                "and neither on On Completed",
                runner.variable("completedA") == null && runner.variable("completedB") == null);
        helper.succeed();
    }

    /**
     * A montage as an exposed <b>variable</b> (design doc 24 §12.9): the script declares
     * {@code attack} of the montage asset type with no default, the instance is given the asset in
     * the Inspector (here through the same call), and Play Montage plays whatever the variable
     * names. Unset, it plays nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageVariableFeedsPlayMontage(GameTestHelper helper) {
        CompoundTag script = variableMontageScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent fresh = new ScriptComponent();
                    fresh.setScriptRef(SCRIPT_REF);
                    root.addComponent(fresh);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(
                helper,
                pig,
                "the first Tick ran",
                () -> scripted.runner() != null && scripted.runner().variable("played") != null,
                3);
        assertEq(
                helper,
                "with the variable unset, nothing played",
                -1,
                scripted.runner().variable("played"));
        scripted.setVariable("attack", MONTAGE_REF);
        // the saved shape names the kind: an asset, which is what tells the Inspector to draw the
        // montage picker rather than a text box — a plain String constant would read back the same
        CompoundTag saved = (CompoundTag) scripted.serializeAdditionalNBT(Platform.getFrozenRegistry());
        assertEq(
                helper,
                "and saves it as an asset, not a plain constant",
                "asset",
                saved.getCompound("attack").getString("kind"));
        assertEq(
                helper,
                "with the path the Inspector was given",
                MONTAGE_REF,
                saved.getCompound("attack").getString("value"));
        until(
                helper,
                pig,
                "the next Tick played it",
                () -> scripted.runner().variable("played") instanceof Integer id && id > 0,
                3);
        assertTrue(helper, "on the blueprint", component.montages().isPlaying(montage));
        helper.succeed();
    }

    /**
     * <b>Montage Set Play Rate / Get Montage Play Rate</b> on a montage that is already playing —
     * Unreal's {@code Montage_SetPlayRate} / {@code Montage_GetPlayRate} (both BlueprintCallable,
     * {@code AnimInstance.h:681-719}). {@code Play Montage}'s own rate pin can only decide the speed
     * at the start; this is the pair that changes it afterwards.
     *
     * <p>⚠️ The rate read back is not the whole assertion — a getter echoing a setter proves nothing
     * about the montage. What is asserted after it is that <b>the playhead moves at the new rate</b>.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptChangesTheRateOfAMontageAlreadyPlaying(GameTestHelper helper) {
        CompoundTag script = playRateScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent fresh = new ScriptComponent();
                    fresh.setScriptRef(SCRIPT_REF);
                    root.addComponent(fresh);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(
                helper,
                pig,
                "Begin Play played it and set the rate",
                () -> scripted.runner() != null && scripted.runner().variable("afterRate") != null,
                3);
        EsScriptRunner runner = scripted.runner();
        assertEq(helper, "the rate Play Montage started it at", 2f, runner.variable("startRate"));
        assertEq(helper, "the rate the script set on it", 0.5f, runner.variable("afterRate"));
        var instance = component.montages().instances().get(0);
        assertEq(helper, "and the instance itself is at that rate", 0.5f, instance.playRate());

        // ⚠️ The part a getter cannot fake: eight frames at 0.5 must cover about half of what rate
        // 1 would — and a quarter of the 2 it was played at.
        float before = instance.position();
        for (int i = 0; i < 8; i++) {
            frameThenTick(pig);
            frames++;
        }
        float moved = instance.position() - before;
        float full = 8f * 0.05f; // eight frames of a twentieth of a second, at rate 1
        assertTrue(
                helper,
                "moved " + moved + "s, which should be about half of " + full,
                moved > full * 0.3f && moved < full * 0.75f);
        helper.succeed();
    }

    /**
     * Begin Play → Play Montage(rate 2) → startRate = Get Montage Play Rate → Set Play Rate(0.5)
     * → afterRate = Get Montage Play Rate. Neither of the two names a montage, so both act on
     * whatever is playing — Unreal's null behaviour.
     */
    private static CompoundTag playRateScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel play = playMontage(model, 300, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        setInputConstant(play, "playRate", 2f);
        wire(model, begin, "next", play, "trigger");
        NodeModel readBefore =
                addFunction(model, AnimationBlueprintComponent.class, "montageGetPlayRate", new Vector2f(600, 150));
        NodeModel startRate = setFrom(model, "startRate", readBefore, MemberNodes.RESULT, 600, 0);
        wire(model, play, "next", startRate, "trigger");
        NodeModel set =
                addFunction(model, AnimationBlueprintComponent.class, "montageSetPlayRate", new Vector2f(900, 0));
        setInputConstant(set, "newPlayRate", 0.5f);
        wire(model, startRate, "next", set, "trigger");
        NodeModel readAfter =
                addFunction(model, AnimationBlueprintComponent.class, "montageGetPlayRate", new Vector2f(1200, 150));
        wire(model, set, "next", setFrom(model, "afterRate", readAfter, MemberNodes.RESULT, 1200, 0), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Exposed {@code attack} (montage asset type); Tick → Play Montage(montage ← attack) → played, gated on not playing. */
    private static CompoundTag variableMontageScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var attackVar = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "attack",
                        String.class,
                        "",
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        attackVar.setDataTypeHandle(com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.MONTAGE));
        attackVar.setScope(com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope.EXPOSED);
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel playing =
                addFunction(model, AnimationBlueprintComponent.class, "montageIsPlaying", new Vector2f(0, 150));
        NodeModel branch =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(300, 0));
        wire(model, playing, MemberNodes.RESULT, branch, "cond");
        wire(model, tick, "next", branch, "in");
        var read = model.createVariableNode(attackVar, new Vector2f(300, 150), null, null);
        NodeModel play = playMontage(model, 600, 0);
        model.createWire(port(play, "montageToPlay", true), read.getOutputPort());
        wire(model, branch, "falseExec", play, "trigger");
        wire(model, play, "next", setPlayed(model, "played", play, "instanceId", 900, 0), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>On Completed wired back into its own Play Montage plays the montage again</b> — the callback came back
     * in a run that still carried it, and a node that took it a second time fired On Completed at once instead of
     * playing. The Do Once in the loop is what makes that a failure rather than a hung server.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onCompletedLeadingBackIntoPlayMontagePlaysAgain(GameTestHelper helper) {
        CompoundTag script = replayScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> "swing".equals(ref)
                                ? constX("swing", "spine", 7f, 1f, false)
                                : constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(
                helper,
                pig,
                "Begin Play played",
                () -> scripted.runner() != null && scripted.runner().variable("played") instanceof Integer id && id > 0,
                3);
        EsScriptRunner runner = scripted.runner();
        Object first = runner.variable("played");
        until(helper, pig, "the first play completed", () -> runner.variable("completed") != null, 60);
        until(
                helper,
                pig,
                "and the pin led back into the node, which played again",
                () -> !first.equals(runner.variable("played")),
                3);
        Object second = runner.variable("played");
        until(
                helper,
                pig,
                "and that play completed in its turn",
                () -> second.equals(runner.variable("completed")),
                60);
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        pig.discard();
        helper.succeed();
    }

    /** Begin Play → Play Montage → played = instanceId; On Completed → completed = instanceId → Do Once → the Play Montage. */
    private static CompoundTag replayScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel play = playMontage(model, 300, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, begin, "next", play, "trigger");
        wire(model, play, "next", setPlayed(model, "played", play, "instanceId", 600, 0), "trigger");
        NodeModel completed = setPlayed(model, "completed", play, "instanceId", 600, 300);
        wire(model, play, "onCompleted", completed, "trigger");
        NodeModel once =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.DoOnceNode.class, new Vector2f(900, 300));
        wire(model, completed, "next", once, "in");
        wire(model, once, "out", play, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Begin Play → Play Montage → played; each callback pin into its own variable; Custom Script Event
     * {@code tag}(n) → nothing, and On Completed → completedArgs = tag.n.
     */
    private static CompoundTag callbackScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel play = playMontage(model, 300, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, begin, "next", play, "trigger");
        wire(model, play, "next", setPlayed(model, "played", play, "instanceId", 600, 0), "trigger");
        NodeModel notifyBegin = setFrom(model, "notifyBegin", play, "notifyName", 600, 150);
        wire(model, play, "onNotifyBegin", notifyBegin, "trigger");
        wire(model, notifyBegin, "next", setPlayed(model, "windowId", play, "instanceId", 900, 150), "trigger");
        wire(model, play, "onNotifyEnd", setFrom(model, "notifyEnd", play, "notifyName", 600, 300), "trigger");
        wire(model, play, "onBlendOut", setPlayed(model, "blendOut", play, "instanceId", 600, 450), "trigger");
        NodeModel completed = setPlayed(model, "completed", play, "instanceId", 600, 600);
        wire(model, play, "onCompleted", completed, "trigger");
        wire(model, play, "onInterrupted", setPlayed(model, "interrupted", play, "instanceId", 600, 750), "trigger");
        // a Custom Script Event that only publishes its arguments; On Completed reads them long after
        NodeModel tag = addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new Vector2f(0, 900));
        setOption(tag, "name", "tag");
        declareIntParam(tag);
        wire(model, completed, "next", setFrom(model, "completedArgs", tag, "p0", 900, 600), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Begin Play → Play Montage A (Starting Section B) → Play Montage B (Stop All Montages off). */
    private static CompoundTag twoPlaysScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel playA = playMontage(model, 300, 0);
        setInputConstant(playA, "montageToPlay", MONTAGE_REF);
        setInputConstant(playA, "startingSection", "B");
        wire(model, begin, "next", playA, "trigger");
        NodeModel setA = setPlayed(model, "playedA", playA, "instanceId", 600, 0);
        wire(model, playA, "next", setA, "trigger");
        NodeModel playB = playMontage(model, 900, 0);
        setInputConstant(playB, "montageToPlay", MONTAGE_REF);
        setInputConstant(playB, "shouldStopAllMontages", false);
        wire(model, setA, "next", playB, "trigger");
        wire(model, playB, "next", setPlayed(model, "playedB", playB, "instanceId", 1200, 0), "trigger");
        wire(model, playA, "onInterrupted", setPlayed(model, "interruptedA", playA, "instanceId", 600, 300), "trigger");
        wire(model, playA, "onCompleted", setPlayed(model, "completedA", playA, "instanceId", 600, 450), "trigger");
        wire(
                model,
                playB,
                "onInterrupted",
                setPlayed(model, "interruptedB", playB, "instanceId", 1200, 300),
                "trigger");
        wire(model, playB, "onCompleted", setPlayed(model, "completedB", playB, "instanceId", 1200, 450), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
