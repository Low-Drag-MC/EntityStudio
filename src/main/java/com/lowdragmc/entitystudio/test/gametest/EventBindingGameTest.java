package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFilter;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setInputConstant;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setOption;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.event.ESEventBinding;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
import com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>Binding a declared event at run time, and hearing one from Java</b> — {@code Bind Event} going on at its own
 * {@code On Fired} with the event's values on its pins, {@code Unbind Event} by the binding it handed back, a filter
 * pin that is read when the firing arrives, and {@code ESEvent.bind} — all on the ability system's
 * {@code On Tag Changed}, which a test can raise by hand.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EventBindingGameTest {

    private EventBindingGameTest() {}

    private static final String BATCH = "event_binding";
    private static final String SCRIPT_REF = "estest:event_binding";
    private static final GameplayTag BOUND = GameplayTag.of("test.bound");
    private static final GameplayTag ONCE = GameplayTag.of("test.once");
    private static final GameplayTag AGAIN = GameplayTag.of("test.again");
    private static final GameplayTag MULTI = GameplayTag.of("test.multi");
    private static final GameplayTag LATE = GameplayTag.of("test.late");
    private static final GameplayTag WANTED = GameplayTag.of("test.wanted");
    private static final GameplayTag OTHER = GameplayTag.of("test.other");
    private static final GameplayTag INSIDE = GameplayTag.of("test.inside");
    private static final GameplayTag ARMED = GameplayTag.of("test.armed");

    /**
     * <pre>
     * arm(label) → Bind Event(On Tag Changed, tag = test.bound) → bound = Bound
     *                On Fired → fired = fired + 1 → heardTag = tag → heardCount = count → armedLabel = arm.label
     * stop       → Unbind Event(Binding ← that Bind Event's)
     * Begin Play → Bind Event(On Tag Changed, tag = test.once)
     *                On Fired → onceTag = tag → Unbind Event(Binding ← its own)
     * again      → Bind Event(On Tag Changed, tag = test.again)
     *                On Fired → againTag = tag → that same Bind Event
     * bindTo     → Bind Event(On Tag Changed, tag = test.multi, Target ← who)
     *                On Fired → multiFired += 1 → Unbind Event(Binding ← its own)
     * End Play   → Bind Event(On Tag Changed, tag = test.late)
     * Event(On Tag Changed, tag ← wanted) → entryTag = tag
     * stopAll    → unboundAll = Unbind All Events(On Tag Changed)
     * </pre>
     */
    static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel arm = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        setOption(arm, "name", "arm");
        setOption(
                arm,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("label", TypeHandles.STRING))));
        NodeModel bind = bindTagChanged(model, BOUND, 300, 0);
        wire(model, arm, "next", bind, "trigger");
        wire(model, bind, "next", setFrom(model, "bound", bind, "bound", 600, 0), "trigger");

        // how many times On Fired ran, whatever the firings said
        NodeModel count = increment(model, "fired", 600, 150);
        wire(model, bind, EsDelegateNodes.ON_FIRED, count, "trigger");
        NodeModel heardTag = setFrom(model, "heardTag", bind, "tag", 800, 150);
        wire(model, count, "next", heardTag, "trigger");
        NodeModel heardCount = setFrom(model, "heardCount", bind, "count", 1000, 150);
        wire(model, heardTag, "next", heardCount, "trigger");
        // what ran before the node, read in a later run: the arm that bound it published this, not the firing
        wire(model, heardCount, "next", setFrom(model, "armedLabel", arm, EventParams.portId(0), 1200, 150), "trigger");

        NodeModel stop = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
        setOption(stop, "name", "stop");
        NodeModel unbind = GraphAuthoring.addFunction(model, BoundEvents.class, "unbindEvent", new Vector2f(300, 400));
        wire(model, stop, "next", unbind, "trigger");
        wire(model, bind, EsDelegateNodes.BINDING_PIN, unbind, EsDelegateNodes.BINDING_PIN);

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 600));
        NodeModel once = bindTagChanged(model, ONCE, 300, 600);
        wire(model, begin, "next", once, "trigger");
        NodeModel onceTag = setFrom(model, "onceTag", once, "tag", 600, 700);
        wire(model, once, EsDelegateNodes.ON_FIRED, onceTag, "trigger");
        NodeModel unbindSelf =
                GraphAuthoring.addFunction(model, BoundEvents.class, "unbindEvent", new Vector2f(800, 700));
        wire(model, onceTag, "next", unbindSelf, "trigger");
        wire(model, once, EsDelegateNodes.BINDING_PIN, unbindSelf, EsDelegateNodes.BINDING_PIN);

        NodeModel again = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 850));
        setOption(again, "name", "again");
        NodeModel rebind = bindTagChanged(model, AGAIN, 300, 850);
        wire(model, again, "next", rebind, "trigger");
        NodeModel againTag = setFrom(model, "againTag", rebind, "tag", 600, 900);
        wire(model, rebind, EsDelegateNodes.ON_FIRED, againTag, "trigger");
        // back into its own node, as binding whatever a firing found would be
        wire(model, againTag, "next", rebind, "trigger");

        // one node bound on whichever ability system the variable names, run once per target
        NodeModel bindTo = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 1300));
        setOption(bindTo, "name", "bindTo");
        NodeModel multi = bindTagChanged(model, MULTI, 300, 1300);
        wire(model, bindTo, "next", multi, "trigger");
        var who =
                (VariableDeclarationModelBase) model.createVariable("who", ESComponent.class, null, VariableKind.LOCAL);
        var readWho = model.createVariableNode(who, new Vector2f(100, 1450), null, null);
        model.createWire(GraphAuthoring.port(multi, "target", true), readWho.getOutputPort());
        NodeModel multiCount = increment(model, "multiFired", 600, 1350);
        wire(model, multi, EsDelegateNodes.ON_FIRED, multiCount, "trigger");
        NodeModel letGo = GraphAuthoring.addFunction(model, BoundEvents.class, "unbindEvent", new Vector2f(900, 1350));
        wire(model, multiCount, "next", letGo, "trigger");
        wire(model, multi, EsDelegateNodes.BINDING_PIN, letGo, EsDelegateNodes.BINDING_PIN);

        // a firing the flow itself sets off: Bind Event on INSIDE, INSIDE added, then what On Fired set read at once
        var insideFired =
                (VariableDeclarationModelBase) model.createVariable("insideFired", float.class, 0f, VariableKind.LOCAL);
        NodeModel inside = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 2000));
        setOption(inside, "name", "inside");
        NodeModel bindInside = bindTagChanged(model, INSIDE, 300, 2000);
        wire(model, inside, "next", bindInside, "trigger");
        NodeModel fired = addNode(model, SetVarNode.class, new Vector2f(600, 2150));
        setOption(fired, "varName", "insideFired");
        setInputConstant(fired, "value", 1f);
        wire(model, bindInside, EsDelegateNodes.ON_FIRED, fired, "trigger");
        NodeModel add = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "addLooseGameplayTag", new Vector2f(600, 2000));
        setInputConstant(add, "gameplayTag", INSIDE.name());
        wire(model, bindInside, "next", add, "trigger");
        NodeModel after = addNode(model, SetVarNode.class, new Vector2f(900, 2000));
        setOption(after, "varName", "seenAfter");
        model.createWire(
                GraphAuthoring.port(after, "value", true),
                model.createVariableNode(insideFired, new Vector2f(800, 2100), null, null)
                        .getOutputPort());
        wire(model, add, MemberNodes.NEXT, after, "trigger");

        // an event entry its own flow sets off: armSelf adds ARMED, which the On Tag Changed entry hears, then calls
        // fire
        var armedByEntry = (VariableDeclarationModelBase)
                model.createVariable("armedByEntry", float.class, 0f, VariableKind.LOCAL);
        NodeModel armedEntry =
                GraphAuthoring.addEvent(model, AbilitySystemComponent.ON_TAG_CHANGED, new Vector2f(0, 2400));
        setFilter(armedEntry, "tag", ARMED.name());
        NodeModel marked = addNode(model, SetVarNode.class, new Vector2f(300, 2400));
        setOption(marked, "varName", "armedByEntry");
        setInputConstant(marked, "value", 1f);
        wire(model, armedEntry, "next", marked, "trigger");
        NodeModel armSelf = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 2600));
        setOption(armSelf, "name", "armSelf");
        NodeModel addArmed = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "addLooseGameplayTag", new Vector2f(300, 2600));
        setInputConstant(addArmed, "gameplayTag", ARMED.name());
        wire(model, armSelf, "next", addArmed, "trigger");
        NodeModel armedAfter = addNode(model, SetVarNode.class, new Vector2f(600, 2600));
        setOption(armedAfter, "varName", "armedRightAfter");
        model.createWire(
                GraphAuthoring.port(armedAfter, "value", true),
                model.createVariableNode(armedByEntry, new Vector2f(500, 2700), null, null)
                        .getOutputPort());
        wire(model, addArmed, MemberNodes.NEXT, armedAfter, "trigger");
        NodeModel callFire = addNode(model, EsLatentNodes.CallCustomScriptEvent.class, new Vector2f(800, 2600));
        setOption(callFire, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, "fire");
        wire(model, armedAfter, "next", callFire, "trigger");
        NodeModel fire = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 2800));
        setOption(fire, "name", "fire");
        NodeModel fireSaw = addNode(model, SetVarNode.class, new Vector2f(300, 2800));
        setOption(fireSaw, "varName", "fireSaw");
        model.createWire(
                GraphAuthoring.port(fireSaw, "value", true),
                model.createVariableNode(armedByEntry, new Vector2f(200, 2900), null, null)
                        .getOutputPort());
        wire(model, fire, "next", fireSaw, "trigger");

        // what End Play binds would outlive the graph
        NodeModel end = addNode(model, EsScriptNodes.EndPlay.class, new Vector2f(0, 1600));
        wire(model, end, "next", bindTagChanged(model, LATE, 300, 1600), "trigger");

        // an entry whose filter is a variable, read when the firing arrives
        var wanted =
                (VariableDeclarationModelBase) model.createVariable("wanted", String.class, "", VariableKind.LOCAL);
        wanted.setDataTypeHandle(EsTagTypeHandles.TAG);
        NodeModel entry = GraphAuthoring.addEvent(model, AbilitySystemComponent.ON_TAG_CHANGED, new Vector2f(0, 1000));
        var read = model.createVariableNode(wanted, new Vector2f(-300, 1100), null, null);
        model.createWire(GraphAuthoring.port(entry, EsDelegateNodes.filterPin("tag"), true), read.getOutputPort());
        NodeModel entryTag = setFrom(model, "entryTag", entry, "tag", 300, 1000);
        wire(model, entry, "next", entryTag, "trigger");

        // every binding to the event on this script's object, whichever node made it
        NodeModel stopAll = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 1800));
        setOption(stopAll, "name", "stopAll");
        NodeModel unbindAll =
                GraphAuthoring.addFunction(model, BoundEvents.class, "unbindAllEvents", new Vector2f(300, 1800));
        setInputConstant(unbindAll, "event", AbilitySystemComponent.ON_TAG_CHANGED.id());
        wire(model, stopAll, "next", unbindAll, "trigger");
        wire(
                model,
                unbindAll,
                "next",
                setFrom(model, "unboundAll", unbindAll, MemberNodes.RESULT, 600, 1800),
                "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code var = var + 1}, as a Set Var node to chain. */
    private static NodeModel increment(CustomGraphModelImpl model, String var, float x, float y) {
        var declared = (VariableDeclarationModelBase) model.createVariable(var, float.class, 0f, VariableKind.LOCAL);
        var read = model.createVariableNode(declared, new Vector2f(x - 150, y + 100), null, null);
        NodeModel add = addNode(model, AddNode.class, new Vector2f(x - 50, y + 100));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), read.getOutputPort());
        setInputConstant(add, PortIds.in(2), 1f);
        return setFrom(model, var, add, "out", x, y);
    }

    private static NodeModel bindTagChanged(CustomGraphModelImpl model, GameplayTag tag, float x, float y) {
        NodeModel bind = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(x, y));
        setOption(bind, EsDelegateNodes.EVENT_OPTION, AbilitySystemComponent.ON_TAG_CHANGED.id());
        setFilter(bind, "tag", tag.name());
        return bind;
    }

    private record Fixture(Pig pig, ScriptComponent script, AbilitySystemComponent system) {
        EsScriptRunner runner() {
            return script.runner();
        }
    }

    private static Fixture fixture(GameTestHelper helper) {
        CompoundTag saved = script();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? saved : null),
                root -> {
                    root.addComponent(new AbilitySystemComponent());
                    ScriptComponent script = new ScriptComponent();
                    script.setScriptRef(SCRIPT_REF);
                    root.addComponent(script);
                });
        ScriptComponent script = blueprint.owner().getComponent(ScriptComponent.class);
        AbilitySystemComponent system = AbilitySystems.of(pig);
        assertTrue(helper, "the pig carries its script and its ability system", script != null && system != null);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "which resolved and began", script.runner() != null);
        return new Fixture(pig, script, system);
    }

    private static float floatOf(Object value) {
        return value instanceof Number number ? number.floatValue() : 0f;
    }

    /**
     * ⭐ <b>A firing the script's own flow sets off runs inside it</b> — Bind Event on a tag, then the tag added by the same
     * flow: On Fired has run before the node after the Add, as Unreal's delegate runs its bound event inside the broadcast
     * (doc 52 §4.15).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aFiringTheFlowSetsOffRunsInsideIt(GameTestHelper helper) {
        Fixture f = fixture(helper);
        f.script().callCustomScriptEvent("inside", Map.of());
        assertEq(helper, "On Fired ran", 1f, floatOf(f.runner().variable("insideFired")), 1e-4f);
        assertEq(
                helper,
                "⭐ before the node after the Add read it",
                1f,
                floatOf(f.runner().variable("seenAfter")),
                1e-4f);
        helper.succeed();
    }

    /**
     * ⭐ <b>An event entry the script's own flow sets off runs inside it</b> — the flow adds a tag its On Tag Changed entry
     * listens for: the entry has run before the next node, and before a custom event the flow calls after it — the order
     * Unreal's has, where queued it would have come after the custom event (doc 52 §4.17).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntryTheFlowSetsOffRunsInsideIt(GameTestHelper helper) {
        Fixture f = fixture(helper);
        f.script().callCustomScriptEvent("armSelf", Map.of());
        assertEq(helper, "the entry ran", 1f, floatOf(f.runner().variable("armedByEntry")), 1e-4f);
        assertEq(
                helper,
                "⭐ before the node after the Add read it",
                1f,
                floatOf(f.runner().variable("armedRightAfter")),
                1e-4f);
        assertEq(
                helper,
                "⭐ and before the custom event the flow called next",
                1f,
                floatOf(f.runner().variable("fireSaw")),
                1e-4f);
        helper.succeed();
    }

    /** ⭐⭐ <b>Bind Event's pins are its event's</b>: the filters in, the values out, after its own. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void bindEventCarriesItsEventsPins(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        NodeModel bind = bindTagChanged(graph.graphModel, BOUND, 0, 0);
        List<String> outputs = new ArrayList<>();
        for (PortModel port : bind.getOutputsByDisplayOrder()) {
            outputs.add(port.getUniqueName());
        }
        assertEq(
                helper,
                "its own outputs, then On Tag Changed's values",
                List.of("next", EsDelegateNodes.ON_FIRED, EsDelegateNodes.BINDING_PIN, "bound", "tag", "count", "held"),
                outputs);
        assertTrue(
                helper,
                "and the event's filter as a pin",
                bind.getInputsById().containsKey(EsDelegateNodes.filterPin("tag")));
        // picked after the node was made, which is when the model took its name
        assertEq(
                helper,
                "titled with the event, as Unreal's Bind Event to is",
                Component.translatable(
                        "es.node.bind_event.title",
                        Component.translatable(AbilitySystemComponent.ON_TAG_CHANGED.label())),
                bind.getTitle());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A firing goes on at On Fired with the event's values</b>, only for the firings the filter pin lets
     * through, once per firing however often the node ran, reading what ran before the node — until Unbind Event
     * takes the binding off.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void onFiredRunsForEveryFiringUntilUnbound(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EsScriptRunner runner = f.runner();
        assertTrue(helper, "arm is declared", f.script.callCustomScriptEvent("arm", "first"));
        f.script.callCustomScriptEvent("arm", "second");
        assertEq(helper, "Bind Event bound", true, runner.variable("bound"));

        f.system.addLooseTag(OTHER);
        assertTrue(helper, "a tag the filter does not name ran nothing", runner.variable("heardTag") == null);

        f.system.addLooseTag(BOUND);
        assertEq(helper, "On Fired ran once, though the node ran twice", 1f, floatOf(runner.variable("fired")));
        assertEq(helper, "with the tag on the node's pin", BOUND.name(), runner.variable("heardTag"));
        assertEq(helper, "and its count", 1, runner.variable("heardCount"));
        assertEq(helper, "reading what the latest arm published", "second", runner.variable("armedLabel"));

        assertTrue(helper, "stop is declared", f.script.callCustomScriptEvent("stop", Map.of()));
        f.system.addLooseTag(BOUND);
        assertEq(helper, "after Unbind Event nothing runs it", 1f, floatOf(runner.variable("fired")));
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Unbind All Events lets go of every binding this graph made to the event</b> — Unreal's
     * {@code Unbind all Events from}, the graph's bindings' own function: the one an arm made and the one Begin Play
     * made, on the script's own object when nothing is wired, and after it neither runs.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void unbindAllEventsLetsGoOfEveryBindingToTheEvent(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EsScriptRunner runner = f.runner();
        f.script.callCustomScriptEvent("arm", "first");
        assertEq(helper, "Bind Event bound", true, runner.variable("bound"));
        assertTrue(helper, "stopAll is declared", f.script.callCustomScriptEvent("stopAll", Map.of()));
        assertEq(
                helper,
                "both bindings to On Tag Changed ended — the arm's and Begin Play's",
                2,
                runner.variable("unboundAll"));
        f.system.addLooseTag(BOUND);
        f.system.addLooseTag(ONCE);
        assertEq(helper, "neither On Fired runs", 0f, floatOf(runner.variable("fired")));
        assertTrue(helper, "not the Begin Play one either", runner.variable("onceTag") == null);
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>On Fired can unbind its own binding</b> — "the first time only": the Binding its node handed back in
     * an earlier run is still there to read. With nothing bound any more, what the graph kept for it is let go.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void onFiredCanUnbindItsOwnBinding(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EsScriptRunner runner = f.runner();
        f.system.addLooseTag(ONCE);
        assertEq(helper, "the first firing ran it", ONCE.name(), runner.variable("onceTag"));
        runner.clearVariable("onceTag");
        f.system.addLooseTag(ONCE);
        assertTrue(helper, "the second did not: " + runner.variable("onceTag"), runner.variable("onceTag") == null);
        assertEq(helper, "and nothing is kept for a resume any more", 0, runner.retainedExecOutputs());
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A wire from On Fired back into its own node binds again</b> — a no-op on the same source — and goes on at
     * Then, rather than taking the firing a second time and running On Fired for ever.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void onFiredLeadingBackIntoItsNodeBindsAgain(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EsScriptRunner runner = f.runner();
        assertTrue(helper, "again is declared", f.script.callCustomScriptEvent("again", Map.of()));
        f.system.addLooseTag(AGAIN);
        assertEq(helper, "the firing ran On Fired", AGAIN.name(), runner.variable("againTag"));
        assertTrue(helper, "and the run came to an end", !runner.hasFailed());
        runner.clearVariable("againTag");
        f.system.addLooseTag(AGAIN);
        assertEq(helper, "still bound for the next firing", AGAIN.name(), runner.variable("againTag"));
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>One node on several targets, and On Fired's Binding is the one that fired</b> — run once per target, the
     * node listens to each, and an Unbind Event in On Fired lets go of the target that answered and of no other. A
     * binding whose source has gone is let go when the next one is made.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void onFiredLetsGoOfTheBindingThatFired(GameTestHelper helper) {
        Fixture a = fixture(helper);
        Fixture b = fixture(helper);
        EsScriptRunner runner = a.runner();
        runner.setVariable("who", a.system);
        a.script.callCustomScriptEvent("bindTo", Map.of());
        runner.setVariable("who", b.system);
        a.script.callCustomScriptEvent("bindTo", Map.of());

        a.system.addLooseTag(MULTI);
        assertEq(helper, "the first target's firing ran On Fired", 1f, floatOf(runner.variable("multiFired")));
        b.system.addLooseTag(MULTI);
        assertEq(
                helper,
                "and the second's too: its binding was not the one let go",
                2f,
                floatOf(runner.variable("multiFired")));
        a.system.addLooseTag(MULTI);
        b.system.addLooseTag(MULTI);
        assertEq(helper, "each let go of itself when it fired", 2f, floatOf(runner.variable("multiFired")));

        runner.setVariable("who", b.system);
        a.script.callCustomScriptEvent("bindTo", Map.of());
        int held = a.script.boundEvents().size();
        b.pig.discard();
        frameThenTick(a.pig);
        runner.setVariable("who", a.system);
        a.script.callCustomScriptEvent("bindTo", Map.of());
        assertEq(
                helper,
                "the binding on the body that went was let go as the next was made",
                held,
                a.script.boundEvents().size());
        a.pig.discard();
        helper.succeed();
    }

    /** ⭐⭐ <b>What End Play binds is refused</b> — the graph is going, and a binding it made would outlive it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void endPlayBindsNothing(GameTestHelper helper) {
        Fixture f = fixture(helper);
        f.script.setEnabled(false);
        assertTrue(
                helper,
                "switched off, the graph let go of everything, End Play's binding too: "
                        + f.script.boundEvents().size(),
                f.script.boundEvents().isEmpty() && !f.script.boundEvents().isOpen());
        f.script.setEnabled(true);
        assertTrue(
                helper,
                "and it takes bindings again once it runs",
                f.script.boundEvents().isOpen());
        f.pig.discard();
        helper.succeed();
    }

    /** ⭐⭐ <b>An entry's filter pin is read when the firing arrives</b> — wired to a variable, it follows it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntrysFilterPinIsReadWhenItFires(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EsScriptRunner runner = f.runner();
        runner.setVariable("wanted", WANTED.name());
        f.system.addLooseTag(OTHER);
        assertTrue(helper, "a tag the variable does not name ran nothing", runner.variable("entryTag") == null);
        f.system.addLooseTag(WANTED);
        assertEq(helper, "the tag the variable names ran it", WANTED.name(), runner.variable("entryTag"));

        runner.setVariable("wanted", OTHER.name());
        f.system.addLooseTag(OTHER);
        assertEq(
                helper,
                "and when the variable changes, the filter changes with it",
                OTHER.name(),
                runner.variable("entryTag"));
        f.pig.discard();
        helper.succeed();
    }

    /** ⭐⭐ <b>Java hears an event where a script on the object would</b> ({@code ESEvent.bind}), with its filter, until the binding is closed. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void javaBindsAnEvent(GameTestHelper helper) {
        Fixture f = fixture(helper);
        List<AbilitySystemComponent.TagCountChanged> heard = new ArrayList<>();
        ESEventBinding<AbilitySystemComponent.TagCountChanged> binding = AbilitySystemComponent.ON_TAG_CHANGED.bind(
                f.script.owner(), "", Map.of("tag", WANTED.name()), heard::add);
        assertEq(
                helper,
                "it found the ability system the script's object reaches",
                List.of(f.system),
                binding.sources());
        f.system.addLooseTag(OTHER);
        assertTrue(helper, "the filter held: " + heard, heard.isEmpty());
        f.system.addLooseTag(WANTED);
        assertEq(helper, "and let the named tag through", 1, heard.size());
        assertEq(helper, "handing over the firing itself", WANTED, heard.get(0).tag());

        binding.close();
        f.system.addLooseTag(WANTED);
        assertEq(helper, "nothing after it was closed", 1, heard.size());
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⚠️ <b>A script's tasks are ended once, and its going lets go of every one whatever another throws</b> — on the host
     * every script's tasks run on, this file's script standing in: a task asked to end twice is cancelled once, as
     * Unreal's {@code EndTask} does nothing to one already finished ({@code GameplayTask.cpp:171}); and as the graph goes
     * — the script re-assigned, the component switched off — a task or a latent wait whose cancel throws is said once
     * by the script that went, and the rest are let go of all the same, as an ability's run lets go of its own.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptsTasksAreEndedOnceAndAllLetGoOfAsItGoes(GameTestHelper helper) {
        Fixture f = fixture(helper);
        List<String> told = new ArrayList<>();
        ScriptTask once = () -> told.add("ended");
        assertTrue(helper, "it holds a task", f.script.beginTask(once));
        f.script.endTask(once);
        f.script.endTask(once);
        assertEq(helper, "⭐ asked twice, ended once", List.of("ended"), told);

        // re-assigned: the graph that goes is said by its own name, not by the one it goes for
        assertTrue(helper, "it holds one more", f.script.beginTask(() -> {
            throw new ReassignGoingBreaks();
        }));
        f.script.setScriptRef(ANOTHER_REF);
        f.script.runner();
        assertTrue(
                helper,
                "⭐ the throw said by the script that went",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "script-let-go-threw-server-" + SCRIPT_REF + "#" + ReassignGoingBreaks.class.getName()));
        f.script.setScriptRef(SCRIPT_REF);
        assertTrue(helper, "and back to its own", f.script.runner() != null);

        told.clear();
        ScriptTask breaks = () -> {
            throw new TaskGoingBreaks();
        };
        f.script.beginTask(breaks);
        f.script.beginTask(() -> told.add("the other task"));
        // keys of a fixed order — the map walks the one that breaks first, so a catch around the whole walk would show
        f.script.putLatentAction(new java.util.UUID(0L, 1L), () -> {
            throw new WaitGoingBreaks();
        });
        f.script.putLatentAction(new java.util.UUID(0L, 2L), () -> told.add("the other wait"));
        boolean threw = false;
        try {
            f.script.setEnabled(false);
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(helper, "⭐ nothing came out of its going", !threw);
        assertTrue(
                helper,
                "⭐ and every other one was let go of: " + told,
                told.size() == 2 && told.containsAll(List.of("the other task", "the other wait")));
        assertTrue(
                helper,
                "each throw said by the script",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "script-let-go-threw-server-" + SCRIPT_REF + "#" + TaskGoingBreaks.class.getName())
                        && com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                                "script-let-go-threw-server-" + SCRIPT_REF + "#" + WaitGoingBreaks.class.getName()));
        f.pig.discard();
        helper.succeed();
    }

    /** What a task of the script's breaks with as it is let go of — a class of this file's own. */
    private static final class TaskGoingBreaks extends IllegalStateException {
        TaskGoingBreaks() {
            super("a task that breaks as the script lets go of it");
        }
    }

    /** And a latent wait of the script's. */
    private static final class WaitGoingBreaks extends IllegalStateException {
        WaitGoingBreaks() {
            super("a latent wait that breaks as the script lets go of it");
        }
    }

    /** And a task let go of as the script is re-assigned. */
    private static final class ReassignGoingBreaks extends IllegalStateException {
        ReassignGoingBreaks() {
            super("a task that breaks as the script is re-assigned");
        }
    }

    /** A script nothing here holds — the one re-assigned to. */
    private static final String ANOTHER_REF = "estest:event_binding_another";

    private static final String STAYING_REF = "estest:event_binding_staying";

    /**
     * What listens through {@link #CLOSE_STAYS} — never taken back off its source: its unsubscribe breaks before it
     * lets go, as a mod's might, so a firing still reaches what was let go of.
     */
    private static final List<java.util.function.Consumer<? super Object>> STAYING = new ArrayList<>();

    /**
     * Another mod's event, heard on the script's own body's ability system, whose unsubscribe breaks before it lets go.
     * Its text is Tag Changed's, so the check that every declared event has its text holds with it registered.
     */
    private static final com.lowdragmc.entitystudio.runtime.event.ESEvent<AbilitySystemComponent, Object> CLOSE_STAYS =
            com.lowdragmc.entitystudio.runtime.event.ESEvent.builder(
                            "estest:close_stays",
                            AbilitySystemComponent.ON_TAG_CHANGED.label(),
                            AbilitySystemComponent.class,
                            Object.class)
                    .docs(AbilitySystemComponent.ON_TAG_CHANGED.docs())
                    .category(AbilitySystemComponent.ON_TAG_CHANGED.category())
                    .providedBy(AbilitySystemComponent.ON_TAG_CHANGED.providedBy())
                    .subscriber((source, listener) -> {
                        STAYING.add(listener);
                        return () -> {
                            throw new StaysBreaks();
                        };
                    })
                    .locator(AbilitySystemComponent.ON_TAG_CHANGED.locator())
                    .build();

    private static final class StaysBreaks extends IllegalStateException {
        StaysBreaks() {
            super("an unsubscribe that breaks before it lets go");
        }
    }

    /** {@code On Close Stays → heard + 1}; {@code Begin Play → Bind Event(Close Stays) → On Fired → fired + 1}. */
    private static CompoundTag stayingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel entry = GraphAuthoring.addEvent(model, CLOSE_STAYS, new Vector2f(0, 0));
        wire(model, entry, "next", increment(model, "heard", 300, 0), "trigger");
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 300));
        NodeModel bind = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(300, 300));
        setOption(bind, EsDelegateNodes.EVENT_OPTION, CLOSE_STAYS.id());
        wire(model, begin, "next", bind, "trigger");
        wire(model, bind, EsDelegateNodes.ON_FIRED, increment(model, "fired", 600, 400), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A body whose script hears Close Stays both ways — an event entry and a Bind Event — switched off and on again:
     * what it let go of is still on the source beside what it subscribed and bound again; then every one fired.
     */
    private static Fixture firedAfterSwitchingOffAndOn(GameTestHelper helper) {
        com.lowdragmc.entitystudio.runtime.event.ESEvents.register(CLOSE_STAYS);
        STAYING.clear();
        CompoundTag saved = stayingScript();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> STAYING_REF.equals(ref) ? saved : null),
                root -> {
                    root.addComponent(new AbilitySystemComponent());
                    ScriptComponent script = new ScriptComponent();
                    script.setScriptRef(STAYING_REF);
                    root.addComponent(script);
                });
        ScriptComponent script = blueprint.owner().getComponent(ScriptComponent.class);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        assertEq(helper, "heard both ways", 2, STAYING.size());
        script.setEnabled(false);
        script.setEnabled(true);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        assertEq(helper, "and both again, what it let go of still on the source", 4, STAYING.size());
        for (var listener : List.copyOf(STAYING)) {
            listener.accept("fired");
        }
        return new Fixture(pig, script, AbilitySystems.of(pig));
    }

    /**
     * ⚠️ <b>An event entry let go of runs nothing, whatever its unsubscribe did</b> — switched off, its unsubscribe broke
     * before it let go; switched on, the entry is subscribed again: a firing runs it once, where the one let go of used
     * to run it a second time (or, after a save, the old graph's nodes on the new one).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEventEntryLetGoOfRunsNothingWhateverItsUnsubscribeDid(GameTestHelper helper) {
        Fixture f = firedAfterSwitchingOffAndOn(helper);
        assertEq(helper, "⭐ the entry ran once", 1f, floatOf(f.runner().variable("heard")), 1e-6f);
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Bind Event let go of runs nothing, whatever its unsubscribe did</b> — the same for what Begin Play bound: a
     * firing runs On Fired once, where the binding let go of used to run it again — into the next run of an instance
     * too.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBindingLetGoOfRunsNothingWhateverItsUnsubscribeDid(GameTestHelper helper) {
        Fixture f = firedAfterSwitchingOffAndOn(helper);
        assertEq(helper, "⭐ On Fired ran once", 1f, floatOf(f.runner().variable("fired")), 1e-6f);
        f.pig.discard();
        helper.succeed();
    }

    /**
     * ⚠️ <b>A graph's bindings are each let go of whatever another's unsubscribe throws</b> — Unbind All Events and
     * Unbind Event let go of every one they name, the first throw going to the caller once all are let go; a binding
     * being made goes ahead whatever a gone source's unsubscribe throws, which is said once. One let go of is no longer
     * held, whether or not its unsubscribe took it off its source.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGraphsBindingsAreEachLetGoOfWhateverOnesUnsubscribeThrows(GameTestHelper helper) {
        Fixture f = fixture(helper);
        BoundEvents bound = f.script.boundEvents();
        var event = AbilitySystemComponent.ON_TAG_CHANGED;
        List<String> told = new ArrayList<>();
        List<java.util.function.BooleanSupplier> held = new ArrayList<>();
        // Unbind All Events walks the last bound first: the one that breaks is bound last
        bound.bind(event, "all", "kept", h -> () -> told.add("the other of all"));
        bound.bind(event, "all", "breaks", h -> {
            held.add(h);
            return () -> {
                throw new UnbindAllBreaks();
            };
        });
        Throwable caught = null;
        try {
            bound.unbindAll(event, "all");
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ Unbind All Events let go of the other, then handed on the throw",
                caught instanceof UnbindAllBreaks && told.equals(List.of("the other of all")));
        assertTrue(
                helper,
                "⭐ and the one that threw is no longer held",
                !held.get(0).getAsBoolean() && !bound.isBound(event, "all", "breaks"));

        // Unbind Event walks its handle's sources in order: the one that breaks first
        told.clear();
        bound.bind(event, "first", "node", h -> {
            held.add(h);
            return () -> {
                throw new HandleUnbindBreaks();
            };
        });
        bound.bind(event, "second", "node", h -> () -> told.add("the other of the handle"));
        caught = null;
        try {
            bound.unbind(new BoundEvents.Handle(event, List.of("first", "second"), "node"));
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ Unbind Event let go of every one its handle names, then handed on the throw",
                caught instanceof HandleUnbindBreaks
                        && told.equals(List.of("the other of the handle"))
                        && !bound.isBound(event, "first", "node")
                        && !bound.isBound(event, "second", "node"));
        assertTrue(
                helper,
                "⭐ and the one of the handle that threw is no longer held",
                !held.get(1).getAsBoolean());

        // a binding being made, past a gone source whose unsubscribe throws
        Pig gone = pig(helper, new BlockPos(3, 2, 3));
        bound.bind(event, gone, "gone", h -> {
            held.add(h);
            return () -> {
                throw new PruneBreaks();
            };
        });
        gone.discard();
        boolean threw = false;
        boolean made = false;
        try {
            made = bound.bind(event, "fresh", "node", h -> () -> {});
        } catch (RuntimeException | Error unexpected) {
            threw = true;
        }
        assertTrue(
                helper,
                "⭐ the new binding was made, the gone one let go of",
                !threw
                        && made
                        && !bound.isBound(event, gone, "gone")
                        && !held.get(2).getAsBoolean());
        assertTrue(
                helper,
                "and its throw said by the side and the event",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny(
                        "bound-event-close-threw-server-" + event.id() + "#" + PruneBreaks.class.getName()));

        // a subscribe that put a listener on and then threw: handed on, nothing bound, and what it put on runs nothing
        caught = null;
        try {
            bound.bind(event, "attached", "node", h -> {
                held.add(h);
                throw new SubscribeBreaks();
            });
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ a subscribe that threw: handed on, nothing bound, what it put on no longer held",
                caught instanceof SubscribeBreaks
                        && !bound.isBound(event, "attached", "node")
                        && !held.get(3).getAsBoolean());

        // and one that throws a checked one sneakily (Kotlin, a mod's sneaky throw): the same
        caught = null;
        try {
            bound.bind(event, "sneaks", "node", h -> {
                held.add(h);
                throw EventBindingGameTest.<RuntimeException>sneaky(new java.io.IOException("a subscribe that sneaks"));
            });
        } catch (Throwable t) {
            caught = t;
        }
        assertTrue(
                helper,
                "⭐ a subscribe that threw a checked one sneakily: handed on, what it put on no longer held",
                caught instanceof java.io.IOException
                        && !bound.isBound(event, "sneaks", "node")
                        && !held.get(4).getAsBoolean());
        f.pig.discard();
        helper.succeed();
    }

    /** Throws {@code thrown} as whatever the caller says — the compiler's check of checked exceptions sidestepped. */
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E sneaky(Throwable thrown) throws E {
        throw (E) thrown;
    }

    private static final class SubscribeBreaks extends IllegalStateException {
        SubscribeBreaks() {
            super("a subscribe that breaks after it put its listener on");
        }
    }

    /** A source of {@link #TWO_SOURCES} — a class of its own, so the target a script names is never taken for one. */
    private record Spot(String name) {}

    private static final Spot SPOT_ONE = new Spot("one");
    private static final Spot SPOT_TWO = new Spot("two");

    /**
     * An event another mod declares on two sources its locator finds on any object — a stand-in for an event on a kind of
     * component an object holds two of. Bound here by hand, so its subscriber is never asked. Its text is Tag Changed's.
     */
    private static final com.lowdragmc.entitystudio.runtime.event.ESEvent<Spot, Object> TWO_SOURCES =
            com.lowdragmc.entitystudio.runtime.event.ESEvent.builder(
                            "estest:two_sources",
                            AbilitySystemComponent.ON_TAG_CHANGED.label(),
                            Spot.class,
                            Object.class)
                    .docs(AbilitySystemComponent.ON_TAG_CHANGED.docs())
                    .category(AbilitySystemComponent.ON_TAG_CHANGED.category())
                    .providedBy(AbilitySystemComponent.ON_TAG_CHANGED.providedBy())
                    .subscriber((spot, listener) -> com.lowdragmc.entitystudio.core.util.Subscription.NONE)
                    .locator(new com.lowdragmc.entitystudio.runtime.event.ESEvent.Locator<>() {
                        @Override
                        public void locate(
                                com.lowdragmc.entitystudio.runtime.prefab.ESObject listener,
                                String objectName,
                                List<Spot> into) {
                            into.add(SPOT_ONE);
                            into.add(SPOT_TWO);
                        }

                        @Override
                        public Object memo(com.lowdragmc.entitystudio.runtime.prefab.ESObject listener) {
                            return "two";
                        }
                    })
                    .build();

    /**
     * ⚠️ <b>Unbind All Events lets go of every source's bindings whatever one's unsubscribe throws</b> — the event found
     * on two sources: the second's let go of after the first's threw, and the first throw handed to the caller once all
     * are let go. It used to stop at the first source, the rest left bound.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void unbindAllEventsLetsGoOfEverySourceWhateverOnesUnsubscribeThrows(GameTestHelper helper) {
        com.lowdragmc.entitystudio.runtime.event.ESEvents.register(TWO_SOURCES);
        Fixture f = fixture(helper);
        BoundEvents bound = f.script.boundEvents();
        List<String> told = new ArrayList<>();
        bound.bind(TWO_SOURCES, SPOT_ONE, "node", h -> () -> {
            throw new SourceUnbindBreaks();
        });
        bound.bind(TWO_SOURCES, SPOT_TWO, "node", h -> () -> told.add("the second source let go of"));
        Throwable caught = null;
        try {
            bound.unbindAllEvents(TWO_SOURCES.id(), f.script, null);
        } catch (RuntimeException | Error e) {
            caught = e;
        }
        assertTrue(
                helper,
                "⭐ the second source's let go of, then the throw handed on",
                caught instanceof SourceUnbindBreaks && told.equals(List.of("the second source let go of")));
        assertTrue(
                helper,
                "and neither is bound",
                !bound.isBound(TWO_SOURCES, SPOT_ONE, "node") && !bound.isBound(TWO_SOURCES, SPOT_TWO, "node"));
        // and with nothing thrown, every source's are counted
        bound.bind(TWO_SOURCES, SPOT_ONE, "node", h -> () -> {});
        bound.bind(TWO_SOURCES, SPOT_TWO, "node", h -> () -> {});
        assertEq(
                helper,
                "⭐ with nothing thrown, every source's counted",
                2,
                bound.unbindAllEvents(TWO_SOURCES.id(), f.script, null));
        f.pig.discard();
        helper.succeed();
    }

    private static final class SourceUnbindBreaks extends IllegalStateException {
        SourceUnbindBreaks() {
            super("an unsubscribe that breaks as Unbind All Events lets the first source go");
        }
    }

    /** The delegate {@link #IN_PROGRESS} is raised on, one for each body — broadcast from outside any run. */
    private static final Map<AbilitySystemComponent, com.lowdragmc.entitystudio.core.util.MulticastDelegate<Object>>
            IN_PROGRESS_ON = new java.util.WeakHashMap<>();

    /** An event on a delegate of the test's own, heard on the script's own body's ability system. Text: Tag Changed's. */
    private static final com.lowdragmc.entitystudio.runtime.event.ESEvent<AbilitySystemComponent, Object> IN_PROGRESS =
            com.lowdragmc.entitystudio.runtime.event.ESEvent.builder(
                            "estest:in_progress",
                            AbilitySystemComponent.ON_TAG_CHANGED.label(),
                            AbilitySystemComponent.class,
                            Object.class)
                    .docs(AbilitySystemComponent.ON_TAG_CHANGED.docs())
                    .category(AbilitySystemComponent.ON_TAG_CHANGED.category())
                    .providedBy(AbilitySystemComponent.ON_TAG_CHANGED.providedBy())
                    .delegate(system -> IN_PROGRESS_ON.computeIfAbsent(
                            system, s -> new com.lowdragmc.entitystudio.core.util.MulticastDelegate<>()))
                    .locator(AbilitySystemComponent.ON_TAG_CHANGED.locator())
                    .build();

    private static final String IN_PROGRESS_REF = "estest:event_binding_in_progress";

    /** {@code Begin Play → Bind Event(In Progress) → Bind Event(In Progress)}, each {@code On Fired → n + 1 → Unbind All Events}. */
    private static CompoundTag inProgressScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel first = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(300, 0));
        setOption(first, EsDelegateNodes.EVENT_OPTION, IN_PROGRESS.id());
        NodeModel second = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(600, 0));
        setOption(second, EsDelegateNodes.EVENT_OPTION, IN_PROGRESS.id());
        wire(model, begin, "next", first, "trigger");
        wire(model, first, "next", second, "trigger");
        String[] counts = {"first", "second"};
        NodeModel[] binds = {first, second};
        for (int i = 0; i < 2; i++) {
            NodeModel count = increment(model, counts[i], 300 + 300 * i, 200);
            wire(model, binds[i], EsDelegateNodes.ON_FIRED, count, "trigger");
            NodeModel unbindAll = GraphAuthoring.addFunction(
                    model, BoundEvents.class, "unbindAllEvents", new Vector2f(300 + 300 * i, 400));
            setInputConstant(unbindAll, "event", IN_PROGRESS.id());
            wire(model, count, "next", unbindAll, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️ <b>A binding unbound by another's On Fired is still told the broadcast under way</b> — as Unreal's dynamic
     * delegate calls every handle it copied that is still bound to a live object ({@code ScriptDelegates.h:1436-1447}),
     * and as our delegates tell the broadcast in progress ({@code MulticastDelegate}; whether that changes waits on the
     * user, doc 33 §35.13 D4): two Bind Events on one delegate, each unbinding every binding to it as it fires — one
     * broadcast from outside any run runs both, and the next runs neither. Only a binding whose unsubscribe threw is
     * kept from running.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBindingUnboundByAnothersOnFiredIsStillToldTheBroadcastUnderWay(GameTestHelper helper) {
        com.lowdragmc.entitystudio.runtime.event.ESEvents.register(IN_PROGRESS);
        CompoundTag saved = inProgressScript();
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> IN_PROGRESS_REF.equals(ref) ? saved : null),
                root -> {
                    root.addComponent(new AbilitySystemComponent());
                    ScriptComponent script = new ScriptComponent();
                    script.setScriptRef(IN_PROGRESS_REF);
                    root.addComponent(script);
                });
        ScriptComponent script = blueprint.owner().getComponent(ScriptComponent.class);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        var delegate = IN_PROGRESS_ON.get(AbilitySystems.of(pig));
        assertTrue(helper, "both bound", delegate != null && delegate.size() == 2);
        delegate.broadcast("once");
        assertEq(helper, "⭐ the first ran", 1f, floatOf(script.runner().variable("first")), 1e-6f);
        assertEq(
                helper,
                "⭐ and the second too, unbound by the first as the broadcast went on",
                1f,
                floatOf(script.runner().variable("second")),
                1e-6f);
        delegate.broadcast("again");
        assertTrue(
                helper,
                "and the next broadcast runs neither",
                delegate.isEmpty()
                        && floatOf(script.runner().variable("first")) == 1f
                        && floatOf(script.runner().variable("second")) == 1f);
        pig.discard();
        helper.succeed();
    }

    private static final class UnbindAllBreaks extends IllegalStateException {
        UnbindAllBreaks() {
            super("an unsubscribe that breaks as Unbind All Events lets it go");
        }
    }

    private static final class HandleUnbindBreaks extends IllegalStateException {
        HandleUnbindBreaks() {
            super("an unsubscribe that breaks as Unbind Event lets it go");
        }
    }

    private static final class PruneBreaks extends IllegalStateException {
        PruneBreaks() {
            super("an unsubscribe that breaks as its source has gone");
        }
    }
}
