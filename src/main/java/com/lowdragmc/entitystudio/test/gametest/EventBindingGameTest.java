package com.lowdragmc.entitystudio.test.gametest;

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
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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

/**
 * <b>Binding a declared event at run time, and hearing one from Java</b> — {@code Bind Event} going on at its own
 * {@code On Fired} with the event's values on its pins, {@code Unbind Event} by the binding it handed back, a filter
 * pin that is read when the firing arrives, and {@code ESEvent.bind} — all on the ability system's
 * {@code On Tag Changed}, which a test can raise by hand.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EventBindingGameTest {

    private EventBindingGameTest() {
    }

    private static final String BATCH = "event_binding";
    private static final String SCRIPT_REF = "estest:event_binding";
    private static final GameplayTag BOUND = GameplayTag.of("test.bound");
    private static final GameplayTag ONCE = GameplayTag.of("test.once");
    private static final GameplayTag AGAIN = GameplayTag.of("test.again");
    private static final GameplayTag MULTI = GameplayTag.of("test.multi");
    private static final GameplayTag LATE = GameplayTag.of("test.late");
    private static final GameplayTag WANTED = GameplayTag.of("test.wanted");
    private static final GameplayTag OTHER = GameplayTag.of("test.other");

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
        setOption(arm, EventParams.OPTION, EventParams.write(List.of(new EventParams.Param("label", TypeHandles.STRING))));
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
        NodeModel unbindSelf = GraphAuthoring.addFunction(model, BoundEvents.class, "unbindEvent",
                new Vector2f(800, 700));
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
        var who = (VariableDeclarationModelBase) model.createVariable("who", ESComponent.class, null, VariableKind.LOCAL);
        var readWho = model.createVariableNode(who, new Vector2f(100, 1450), null, null);
        model.createWire(GraphAuthoring.port(multi, "target", true), readWho.getOutputPort());
        NodeModel multiCount = increment(model, "multiFired", 600, 1350);
        wire(model, multi, EsDelegateNodes.ON_FIRED, multiCount, "trigger");
        NodeModel letGo = GraphAuthoring.addFunction(model, BoundEvents.class, "unbindEvent", new Vector2f(900, 1350));
        wire(model, multiCount, "next", letGo, "trigger");
        wire(model, multi, EsDelegateNodes.BINDING_PIN, letGo, EsDelegateNodes.BINDING_PIN);

        // what End Play binds would outlive the graph
        NodeModel end = addNode(model, EsScriptNodes.EndPlay.class, new Vector2f(0, 1600));
        wire(model, end, "next", bindTagChanged(model, LATE, 300, 1600), "trigger");

        // an entry whose filter is a variable, read when the firing arrives
        var wanted = (VariableDeclarationModelBase) model.createVariable("wanted", String.class, "", VariableKind.LOCAL);
        wanted.setDataTypeHandle(EsTagTypeHandles.TAG);
        NodeModel entry = GraphAuthoring.addEvent(model, AbilitySystemComponent.ON_TAG_CHANGED, new Vector2f(0, 1000));
        var read = model.createVariableNode(wanted, new Vector2f(-300, 1100), null, null);
        model.createWire(GraphAuthoring.port(entry, EsDelegateNodes.filterPin("tag"), true), read.getOutputPort());
        NodeModel entryTag = setFrom(model, "entryTag", entry, "tag", 300, 1000);
        wire(model, entry, "next", entryTag, "trigger");

        // every binding to the event on this script's object, whichever node made it
        NodeModel stopAll = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 1800));
        setOption(stopAll, "name", "stopAll");
        NodeModel unbindAll = GraphAuthoring.addFunction(model, BoundEvents.class, "unbindAllEvents",
                new Vector2f(300, 1800));
        setInputConstant(unbindAll, "event", AbilitySystemComponent.ON_TAG_CHANGED.id());
        wire(model, stopAll, "next", unbindAll, "trigger");
        wire(model, unbindAll, "next", setFrom(model, "unboundAll", unbindAll, MemberNodes.RESULT, 600, 1800),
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
        var blueprint = giveBlueprint(pig, clipBlueprint("idle"),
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
        assertEq(helper, "its own outputs, then On Tag Changed's values",
                List.of("next", EsDelegateNodes.ON_FIRED, EsDelegateNodes.BINDING_PIN, "bound", "tag", "count", "held"),
                outputs);
        assertTrue(helper, "and the event's filter as a pin",
                bind.getInputsById().containsKey(EsDelegateNodes.filterPin("tag")));
        // picked after the node was made, which is when the model took its name
        assertEq(helper, "titled with the event, as Unreal's Bind Event to is",
                Component.translatable("es.node.bind_event.title",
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
        assertEq(helper, "both bindings to On Tag Changed ended — the arm's and Begin Play's", 2,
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
        assertEq(helper, "and the second's too: its binding was not the one let go", 2f,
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
        assertEq(helper, "the binding on the body that went was let go as the next was made", held,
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
        assertTrue(helper, "switched off, the graph let go of everything, End Play's binding too: "
                + f.script.boundEvents().size(), f.script.boundEvents().isEmpty() && !f.script.boundEvents().isOpen());
        f.script.setEnabled(true);
        assertTrue(helper, "and it takes bindings again once it runs", f.script.boundEvents().isOpen());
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
        assertEq(helper, "and when the variable changes, the filter changes with it", OTHER.name(),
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
        ESEventBinding<AbilitySystemComponent.TagCountChanged> binding = AbilitySystemComponent.ON_TAG_CHANGED
                .bind(f.script.owner(), "", Map.of("tag", WANTED.name()), heard::add);
        assertEq(helper, "it found the ability system the script's object reaches", List.of(f.system),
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
}
