package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventBinding;
import com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptDelegate;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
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
 * <b>Binding a declared event at run time, and hearing one from Java</b> — {@code Bind Event}'s red pin, the
 * {@code Custom Script Event} that takes the bound event's signature through it (Unreal's
 * {@code UK2Node_CustomEvent::ReconstructNode}), {@code Unbind Event}, {@code Create Event}, a filter pin that is
 * read when the firing arrives, and {@code ESEvent.bind} — all on the ability system's {@code On Tag Changed},
 * which a test can raise by hand.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EventBindingGameTest {

    private EventBindingGameTest() {
    }

    private static final String BATCH = "event_binding";
    private static final String SCRIPT_REF = "estest:event_binding";
    private static final GameplayTag BOUND = GameplayTag.of("test.bound");
    private static final GameplayTag NAMED = GameplayTag.of("test.named");
    private static final GameplayTag WANTED = GameplayTag.of("test.wanted");
    private static final GameplayTag OTHER = GameplayTag.of("test.other");

    /**
     * <pre>
     * Begin Play → Bind Event(On Tag Changed, tag = test.bound, Event ← onTag.Delegate) → bound = Bound
     *            → Bind Event(On Tag Changed, tag = test.named, Event ← Create Event("byName")) → named = Bound
     * onTag   → heardTag = p0 (tag) → heardCount = p1 (count)
     * stop    → Unbind Event(On Tag Changed, Event ← onTag.Delegate)
     * byName  → byName = the Create Event's own name, as a string
     * Event(On Tag Changed, tag ← wanted) → entryTag = tag
     * </pre>
     */
    static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel onTag = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
        setOption(onTag, "name", "onTag");

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel bind = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(300, 0));
        setOption(bind, EsDelegateNodes.EVENT_OPTION, AbilitySystemComponent.ON_TAG_CHANGED.id());
        setFilter(bind, "tag", BOUND.name());
        wire(model, begin, "next", bind, "trigger");
        // ⭐ the red wire — which is what gives onTag the event's pins, declared nowhere else
        wire(model, onTag, EsLatentNodes.CustomScriptEvent.DELEGATE_PORT, bind, EsDelegateNodes.DELEGATE_PIN);
        NodeModel bound = setFrom(model, "bound", bind, "bound", 600, 0);
        wire(model, bind, "next", bound, "trigger");

        // after the wire: the pins it took from the bound event are there to be wired
        NodeModel heardTag = setFrom(model, "heardTag", onTag, EventParams.portId(0), 300, 400);
        wire(model, onTag, "next", heardTag, "trigger");
        NodeModel heardCount = setFrom(model, "heardCount", onTag, EventParams.portId(1), 600, 400);
        wire(model, heardTag, "next", heardCount, "trigger");

        NodeModel byNameMaker = addNode(model, EsLatentNodes.CreateEvent.class, new Vector2f(600, 150));
        setInputConstant(byNameMaker, EsLatentNodes.CreateEvent.EVENT_PIN, "byName");
        NodeModel bindNamed = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(900, 0));
        setOption(bindNamed, EsDelegateNodes.EVENT_OPTION, AbilitySystemComponent.ON_TAG_CHANGED.id());
        setFilter(bindNamed, "tag", NAMED.name());
        wire(model, bound, "next", bindNamed, "trigger");
        wire(model, byNameMaker, "delegate", bindNamed, EsDelegateNodes.DELEGATE_PIN);
        wire(model, bindNamed, "next", setFrom(model, "named", bindNamed, "bound", 1200, 0), "trigger");

        NodeModel byName = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 700));
        setOption(byName, "name", "byName");
        // Set Var's value pin carries no constant of its own: the text arrives on a wire, from a Trim holding it
        NodeModel ran = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.string.TrimNode.class,
                new Vector2f(150, 800));
        setInputConstant(ran, "in", "ran");
        NodeModel sawName = setFrom(model, "byName", ran, "out", 300, 700);
        wire(model, byName, "next", sawName, "trigger");

        NodeModel stop = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 900));
        setOption(stop, "name", "stop");
        NodeModel unbind = addNode(model, EsDelegateNodes.UnbindEvent.class, new Vector2f(300, 900));
        setOption(unbind, EsDelegateNodes.EVENT_OPTION, AbilitySystemComponent.ON_TAG_CHANGED.id());
        wire(model, stop, "next", unbind, "trigger");
        wire(model, onTag, EsLatentNodes.CustomScriptEvent.DELEGATE_PORT, unbind, EsDelegateNodes.DELEGATE_PIN);

        // an entry whose filter is a variable, read when the firing arrives
        var wanted = (VariableDeclarationModelBase) model.createVariable("wanted", String.class, "", VariableKind.LOCAL);
        wanted.setDataTypeHandle(EsTagTypeHandles.TAG);
        NodeModel entry = GraphAuthoring.addEvent(model, AbilitySystemComponent.ON_TAG_CHANGED, new Vector2f(0, 1100));
        var read = model.createVariableNode(wanted, new Vector2f(-300, 1200), null, null);
        model.createWire(GraphAuthoring.port(entry, EsDelegateNodes.filterPin("tag"), true), read.getOutputPort());
        NodeModel entryTag = setFrom(model, "entryTag", entry, "tag", 300, 1100);
        wire(model, entry, "next", entryTag, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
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

    /**
     * ⭐⭐⭐ <b>Wiring a custom script event into Bind Event gives it the bound event's pins</b> — as Unreal
     * rewrites a custom event's signature to the delegate's it is linked to. Checked on the graph as built,
     * before anything runs.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBoundCustomScriptEventTakesTheEventsPins(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), script());
        EsLatentNodes.CustomScriptEvent onTag = null;
        for (NodeModel node : graph.entriesOf(EsLatentNodes.CustomScriptEvent.class)) {
            if (((ICustomNodeModel) node).getNode() instanceof EsLatentNodes.CustomScriptEvent event
                    && "onTag".equals(event.eventName())) {
                onTag = event;
            }
        }
        assertTrue(helper, "the graph has its onTag", onTag != null);
        List<EventParams.Param> expected = new ArrayList<>();
        for (ESEvent.Param<?> param : AbilitySystemComponent.ON_TAG_CHANGED.params()) {
            expected.add(new EventParams.Param(param.name(), param.type()));
        }
        assertEq(helper, "its parameters are On Tag Changed's, by name and type", expected, onTag.params());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A firing runs the bound event with the event's values by name</b>, only the firings its filter
     * pin lets through, until Unbind Event takes it off; and a Create Event binds by name as well.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void bindEventRunsTheWiredEventUntilUnbound(GameTestHelper helper) {
        Fixture f = fixture(helper);
        EsScriptRunner runner = f.runner();
        assertEq(helper, "Bind Event bound", true, runner.variable("bound"));
        assertEq(helper, "and so did the one given a Create Event", true, runner.variable("named"));

        f.system.addLooseTag(OTHER);
        assertTrue(helper, "a tag the filter does not name ran nothing", runner.variable("heardTag") == null);

        f.system.addLooseTag(BOUND);
        assertEq(helper, "the bound event ran with the tag, by name", BOUND.name(), runner.variable("heardTag"));
        assertEq(helper, "and its count", 1, runner.variable("heardCount"));

        f.system.addLooseTag(NAMED);
        assertEq(helper, "the event Create Event named ran", "ran", runner.variable("byName"));

        assertTrue(helper, "stop is declared", f.script.callCustomScriptEvent("stop", Map.of()));
        runner.clearVariable("heardTag");
        f.system.addLooseTag(BOUND);
        assertTrue(helper, "after Unbind Event nothing runs it: " + runner.variable("heardTag"),
                runner.variable("heardTag") == null);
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

    /**
     * ⭐⭐ <b>Java hears an event where a script on the object would</b> ({@code ESEvent.bind}), with its filter,
     * until the binding is closed — and calls a custom script event through a delegate.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void javaBindsAnEventAndCallsADelegate(GameTestHelper helper) {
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

        ScriptDelegate delegate = ScriptDelegate.of(f.script, "onTag");
        assertTrue(helper, "a delegate to a declared event runs it",
                delegate.execute(AbilitySystemComponent.ON_TAG_CHANGED.arguments(
                        new AbilitySystemComponent.TagCountChanged(NAMED, 3, 2))));
        assertEq(helper, "with the firing's values, by name", NAMED.name(), f.runner().variable("heardTag"));
        assertEq(helper, "every one of them", 3, f.runner().variable("heardCount"));
        assertTrue(helper, "one to nothing says so", !ScriptDelegate.of(f.script, "nobody").execute(Map.of()));
        f.pig.discard();
        helper.succeed();
    }
}
