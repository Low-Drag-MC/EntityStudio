package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsWorldUINodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.MemberProperty;
import com.lowdragmc.entitystudio.runtime.script.member.MemberRedirects;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector4f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

/**
 * <b>Script members (doc 47), end to end</b>: the build's tables as the runtime reads them, and the three
 * nodes every member is placed as — through a real script on a real tree, so what is asserted is the Java
 * side of each call, not the pins alone.
 *
 * <p>{@link Fixture} is a component of this package, annotated like any other and read by the same
 * processor, so it carries every shape a member can have without leaning on a gameplay class for it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScriptMembersGameTest {

    private ScriptMembersGameTest() {
    }

    /** Every shape a member can have, on one component. */
    @ScriptClass(category = "es_test")
    public static final class Fixture extends ESComponent {

        static final String TYPE = "script_member_fixture";

        int calls;
        String lastWord = "";
        int labelWrites;

        /** Read and written straight in the field, so a write marks the state dirty. */
        @ScriptProperty
        public int counter;

        /** A name, read and written through its accessors. */
        @ScriptProperty(getter = "label", setter = "setLabel")
        private String label = "";

        /** Read only. */
        @ScriptProperty(readOnly = true)
        public int fixed = 7;

        /** A colour, as a field with no colour annotation says it. */
        @ScriptProperty(kind = "color")
        public int tint = 0xFFFFFFFF;

        @Override
        public String type() {
            return TYPE;
        }

        /** The label — read through this getter. */
        public String label() {
            return label;
        }

        /** Sets the label, counting the writes that came through here. */
        public void setLabel(String value) {
            labelWrites++;
            label = value;
        }

        /**
         * Counts one call.
         *
         * @return the count after it
         */
        @ScriptCallable
        public int bump() {
            return ++calls;
        }

        /**
         * Doubles a number.
         *
         * @param x the number
         */
        @ScriptCallable(pure = true)
        public float twice(float x) {
            return x * 2f;
        }

        /**
         * Remembers a word.
         *
         * @param word the word
         */
        @ScriptCallable(formerNames = "speak")
        public void say(String word) {
            lastWord = word;
        }

        /**
         * Whether the object is the one this component is on.
         *
         * @param object the object; unwired, the script's own
         */
        @ScriptCallable(pure = true)
        public boolean isOwner(@ScriptPin(defaultToSelf = true) ESObject object) {
            return object == owner();
        }

        /** Throws. */
        @ScriptCallable
        public void explode() {
            throw new IllegalStateException("the fixture explodes");
        }

        /**
         * Adds to the count on every fixture it reaches.
         *
         * @param amount how much
         */
        @ScriptCallable(each = true)
        public void add(int amount) {
            calls += amount;
        }

        /**
         * Adds two numbers.
         *
         * @param a one
         * @param b the other
         */
        @ScriptCallable(pure = true)
        public static int sum(int a, int b) {
            return a + b;
        }

        /** Only where the copy has authority. */
        @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
        public void serverOnly() {
            calls += 100;
        }
    }

    // ---- a tree to run on ----

    private static final String SCRIPT_REF = "estest:script_members";

    /** A root carrying a fixture and the script, with a child {@code arm} carrying another fixture. */
    private record Run(Pig pig, ESObject root, Fixture own, Fixture arm, ScriptComponent script) {
        EsScriptRunner runner() {
            return script.runner();
        }

        Object read(String variable) {
            return script.runner().variable(variable);
        }
    }

    private static Run run(GameTestHelper helper, CompoundTag script) {
        ESComponents.register(Fixture.TYPE, Fixture::new);
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(pig, clipBlueprint("idle"),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    root.addComponent(new Fixture());
                    ESObject arm = new ESObject("arm");
                    arm.addComponent(new Fixture());
                    root.addChild(arm);
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        blueprint.setUpdateRateOptimization(false);
        ESObject root = blueprint.owner();
        Fixture own = root.getComponent(Fixture.class);
        Fixture arm = root.findByName("arm").getComponent(Fixture.class);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        ScriptComponent scripted = root.getComponent(ScriptComponent.class);
        assertTrue(helper, "the script ran", scripted != null && scripted.runner() != null);
        return new Run(pig, root, own, arm, scripted);
    }

    /** A graph whose Begin Play runs the nodes {@code build} chains, each after the one before. */
    private static CompoundTag script(Consumer<Chain> build) {
        EsScriptGraph graph = new EsScriptGraph();
        Chain chain = new Chain(graph.graphModel);
        build.accept(chain);
        return graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A graph whose custom event {@code event} runs the nodes {@code build} chains — run when the test calls it. */
    private static CompoundTag onEvent(String event, Consumer<Chain> build) {
        EsScriptGraph graph = new EsScriptGraph();
        NodeModel entry = GraphAuthoring.addNode(graph.graphModel, EsLatentNodes.CustomScriptEvent.class, new Vector2f());
        GraphAuthoring.setOption(entry, "name", event);
        Chain chain = new Chain(graph.graphModel, entry);
        build.accept(chain);
        return graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Builds a straight line of exec nodes from an entry. */
    private static final class Chain {
        final CustomGraphModelImpl model;
        NodeModel last;
        float x = 300;

        Chain(CustomGraphModelImpl model) {
            this(model, GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0)));
        }

        Chain(CustomGraphModelImpl model, NodeModel entry) {
            this.model = model;
            this.last = entry;
        }

        /** Runs {@code node} next. */
        NodeModel then(NodeModel node) {
            GraphAuthoring.wire(model, last, "next", node, "trigger");
            last = node;
            return node;
        }

        NodeModel call(String name) {
            return then(GraphAuthoring.addFunction(model, Fixture.class, name, next()));
        }

        /** A pure node placed off the line, for something to read. */
        NodeModel pure(Class<?> owner, String name) {
            return GraphAuthoring.addFunction(model, owner, name, new Vector2f(x, 200));
        }

        /** Keeps what {@code port} of {@code from} says in the variable. */
        void keep(String variable, NodeModel from, String port) {
            NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, next());
            GraphAuthoring.setOption(set, "varName", variable);
            GraphAuthoring.wire(model, from, port, set, "value");
            then(set);
        }

        Vector2f next() {
            Vector2f at = new Vector2f(x, 0);
            x += 300;
            return at;
        }
    }

    // ---- the tables ----

    /** What this mod annotated, class by class — every table the runtime must be able to read. */
    private static final List<Class<?>> OURS = List.of(ColliderComponent.class, Body.class, CollisionLease.class,
            WorldUIComponent.class, MeshRendererBase.class, FxPlayer.class, FxHandle.class, ESTimers.class,
            Fixture.class);

    /**
     * ⭐ Every table is found, nothing in it was refused a pin, and everything in it says what it does — the doc
     * is the node's description, and a member without one is a node with nothing to say.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourTablesLoadWholeAndDocumented(GameTestHelper helper) {
        List<Class<?>> listed = new ArrayList<>();
        for (ScriptMembers.ClassMembers members : ScriptMembers.all()) {
            listed.add(members.owner());
        }
        for (Class<?> owner : OURS) {
            assertTrue(helper, owner.getSimpleName() + " is among the tables the menu lists", listed.contains(owner));
            ScriptMembers.ClassMembers members = ScriptMembers.of(owner);
            assertTrue(helper, owner.getSimpleName() + " has members", !members.isEmpty());
            List<Member> all = new ArrayList<>(members.functions());
            all.addAll(members.properties());
            for (Member member : all) {
                assertTrue(helper, member.ref() + " says what it does", !member.doc().isBlank());
                if (member instanceof MemberFunction function && owner != Fixture.class) {
                    for (MemberFunction.MemberParam param : function.params()) {
                        assertTrue(helper, member.ref() + "'s " + param.name() + " says what it is", !param.doc().isBlank());
                    }
                }
            }
        }
        assertEq(helper, "no member of any table was refused a pin", List.of(), ScriptMembers.rejected());
        helper.succeed();
    }

    /**
     * ⭐ Every annotated member made it into its table. The processor is the only thing that writes a table, and a
     * class compiled without it would keep its annotations and lose every member to scripts — silently, but for
     * the runtime's warning. Read against the annotations themselves, which are kept at run time for this.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyAnnotatedMemberIsInItsTable(GameTestHelper helper) {
        for (Class<?> owner : OURS) {
            ScriptMembers.ClassMembers members = ScriptMembers.of(owner);
            for (Method method : owner.getDeclaredMethods()) {
                ScriptCallable callable = method.getAnnotation(ScriptCallable.class);
                if (callable != null) {
                    String name = callable.name().isEmpty() ? method.getName() : callable.name();
                    assertTrue(helper, owner.getSimpleName() + "." + method.getName() + " is in the table as " + name,
                            members.function(name) != null);
                }
            }
            for (Field field : owner.getDeclaredFields()) {
                ScriptProperty property = field.getAnnotation(ScriptProperty.class);
                if (property != null) {
                    String name = property.name().isEmpty() ? field.getName() : property.name();
                    assertTrue(helper, owner.getSimpleName() + "." + field.getName() + " is in the table as " + name,
                            members.property(name) != null);
                }
            }
        }
        helper.succeed();
    }

    // ---- the pins ----

    private static List<String> inputs(NodeModel node) {
        List<String> ids = new ArrayList<>();
        for (PortModel port : node.getInputsByDisplayOrder()) {
            ids.add(port.getPortId());
        }
        return ids;
    }

    private static List<String> outputs(NodeModel node) {
        List<String> ids = new ArrayList<>();
        for (PortModel port : node.getOutputsByDisplayOrder()) {
            ids.add(port.getPortId());
        }
        return ids;
    }

    /**
     * ⭐ A node's pins are its member's signature, and its title the member's name: execution pins unless it is
     * pure; a target unless it is static, or its class takes its target from the run (a tree's timers); a body's
     * target is the entity it is picked by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNodesPinsAreItsMembersSignature(GameTestHelper helper) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel size = GraphAuthoring.addFunction(model, WorldUIComponent.class, "setDrawSize", new Vector2f());
        assertEq(helper, "Set Draw Size: exec in, target, its two parameters",
                List.of("trigger", ScriptTargets.PORT, "width", "height"), inputs(size));
        assertEq(helper, "and exec out", List.of("next"), outputs(size));
        assertEq(helper, "titled with the name in words", "Set Draw Size", size.getTitle().getString());

        NodeModel enabled = GraphAuthoring.addFunction(model, ColliderComponent.class, "isCollisionEnabled", new Vector2f());
        assertEq(helper, "a pure function has no execution pins", List.of(ScriptTargets.PORT), inputs(enabled));
        assertEq(helper, "only its result", List.of(MemberNodes.RESULT), outputs(enabled));

        NodeModel sum = GraphAuthoring.addFunction(model, Fixture.class, "sum", new Vector2f());
        assertEq(helper, "a static function has no target", List.of("a", "b"), inputs(sum));

        NodeModel active = GraphAuthoring.addFunction(model, ESTimers.class, "isTimerActive", new Vector2f());
        assertEq(helper, "a tree's timers come from the run, so there is no target pin", List.of("handle"),
                inputs(active));

        NodeModel body = GraphAuthoring.addFunction(model, Body.class, "setActorEnableCollision", new Vector2f());
        assertEq(helper, "a body is aimed at by its entity", KGTypeHandles.ENTITY,
                body.getInputsById().get(ScriptTargets.PORT).getDataTypeHandle());

        NodeModel twoSided = GraphAuthoring.addSetter(model, WorldUIComponent.class, "twoSided", new Vector2f());
        assertEq(helper, "a Set takes the value and hands it back", List.of("trigger", ScriptTargets.PORT, "value"),
                inputs(twoSided));
        assertEq(helper, "titled Set and the property", "Set Two Sided", twoSided.getTitle().getString());
        boolean refused = false;
        try {
            GraphAuthoring.addSetter(model, Fixture.class, "fixed", new Vector2f());
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        assertTrue(helper, "a read-only property has no Set", refused);
        helper.succeed();
    }

    // ---- calls ----

    /** ⭐ A call reaches the script's own component, carries its arguments, and hands back its result. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallRunsOnTheOwnComponentWithItsArguments(GameTestHelper helper) {
        CompoundTag script = script(chain -> {
            NodeModel bump = chain.call("bump");
            chain.keep("count", bump, MemberNodes.RESULT);
            NodeModel say = chain.call("say");
            GraphAuthoring.setInputConstant(say, "word", "hello");
            NodeModel twice = chain.pure(Fixture.class, "twice");
            GraphAuthoring.setInputConstant(twice, "x", 21f);
            chain.keep("twice", twice, MemberNodes.RESULT);
            NodeModel sum = chain.pure(Fixture.class, "sum");
            GraphAuthoring.setInputConstant(sum, "a", 2);
            GraphAuthoring.setInputConstant(sum, "b", 3);
            chain.keep("sum", sum, MemberNodes.RESULT);
            chain.keep("isOwner", chain.pure(Fixture.class, "isOwner"), MemberNodes.RESULT);
            chain.call("serverOnly");
        });
        Run run = run(helper, script);
        assertEq(helper, "Bump ran once on the script's own fixture, and its authority-only call too", 101,
                run.own().calls);
        assertEq(helper, "not on the arm's", 0, run.arm().calls);
        assertEq(helper, "its result reached the next node", 1, run.read("count"));
        assertEq(helper, "Say got its word", "hello", run.own().lastWord);
        assertEq(helper, "a pure call ran when its result was read", 42f, run.read("twice"));
        assertEq(helper, "a static one needs no target", 5, run.read("sum"));
        assertEq(helper, "an object parameter left unwired is the script's own", true, run.read("isOwner"));
        assertTrue(helper, "and the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    /**
     * ⭐ The target: an object wired in is searched at and below for the member's class; an {@code each} function
     * reaches every one of them; wired but empty drops the call and says so, rather than turning into "me".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theTargetIsWhatIsWiredAndEachReachesAll(GameTestHelper helper) {
        WarnOnce.forget();
        CompoundTag script = script(chain -> {
            NodeModel arm = GraphAuthoring.addNode(chain.model, EsScriptNodes.GetObject.class, new Vector2f(0, 300));
            GraphAuthoring.setInputConstant(arm, "path", "arm");
            NodeModel bumpArm = chain.call("bump");
            GraphAuthoring.wire(chain.model, arm, "object", bumpArm, ScriptTargets.PORT);
            NodeModel add = chain.call("add");
            GraphAuthoring.setInputConstant(add, "amount", 10);
            NodeModel nowhere = GraphAuthoring.addNode(chain.model, EsScriptNodes.GetObject.class, new Vector2f(0, 500));
            GraphAuthoring.setInputConstant(nowhere, "path", "no_such_object");
            NodeModel bumpNowhere = chain.call("bump");
            GraphAuthoring.wire(chain.model, nowhere, "object", bumpNowhere, ScriptTargets.PORT);
        });
        Run run = run(helper, script);
        assertEq(helper, "Bump aimed at the arm reached the arm's fixture, then Add reached it too", 11, run.arm().calls);
        assertEq(helper, "the root's got Add alone — each, at and below the owner", 10, run.own().calls);
        assertTrue(helper, "wired to nothing: dropped, and said", WarnOnce.said("member-target-null:Bump:"
                + run.root().name()));
        assertTrue(helper, "and the script went on", !run.runner().hasFailed());
        helper.succeed();
    }

    /** ⭐ A member that throws drops that one call, says so, and the script goes on to the next node. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aThrowingMemberDropsOnlyThatCall(GameTestHelper helper) {
        WarnOnce.forget();
        CompoundTag script = script(chain -> {
            chain.call("explode");
            chain.call("bump");
        });
        Run run = run(helper, script);
        assertEq(helper, "the call after it ran", 1, run.own().calls);
        assertTrue(helper, "the script did not switch itself off", !run.runner().hasFailed());
        assertTrue(helper, "and the throw was said once", WarnOnce.said("member-threw:"
                + ScriptMembers.ref(Fixture.class, "explode") + ":java.lang.IllegalStateException"));
        helper.succeed();
    }

    // ---- properties ----

    /**
     * ⭐ A property is read and written through its accessors when it names them; a field written directly on a
     * component marks its state dirty after, as Unreal marks a replicated property it sets from Blueprint; a colour
     * kind rides as a 0..1 vector and lands packed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void propertiesGoThroughTheirAccessors(GameTestHelper helper) {
        CompoundTag script = script(chain -> {
            NodeModel label = chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "label", chain.next()));
            GraphAuthoring.setInputConstant(label, "value", "named");
            chain.keep("setHandsBack", label, "value");
            chain.keep("label", GraphAuthoring.addGetter(chain.model, Fixture.class, "label", new Vector2f(0, 400)), "value");
            NodeModel counter = chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "counter", chain.next()));
            GraphAuthoring.setInputConstant(counter, "value", 9);
            NodeModel tint = chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "tint", chain.next()));
            GraphAuthoring.setInputConstant(tint, "value", new Vector4f(0f, 1f, 0f, 0.5f));
            chain.keep("tint", GraphAuthoring.addGetter(chain.model, Fixture.class, "tint", new Vector2f(0, 600)), "value");
            chain.keep("fixed", GraphAuthoring.addGetter(chain.model, Fixture.class, "fixed", new Vector2f(0, 800)), "value");
        });
        Run run = run(helper, script);
        Fixture own = run.own();
        assertEq(helper, "Set Label went through the setter", 1, own.labelWrites);
        assertEq(helper, "and set it", "named", own.label());
        assertEq(helper, "the Set node handed back what the property holds after", "named", run.read("setHandsBack"));
        assertEq(helper, "Get Label read it through the getter", "named", run.read("label"));
        assertEq(helper, "Set Counter wrote the field", 9, own.counter);
        assertEq(helper, "the colour landed packed: half-transparent green", 0x8000FF00, own.tint);
        assertTrue(helper, "and read back as a vector: " + run.read("tint"),
                run.read("tint") instanceof Vector4f v && v.y > 0.99f && v.x < 0.01f && Math.abs(v.w - 0.5f) < 0.01f);
        assertEq(helper, "a read-only property reads", 7, run.read("fixed"));
        helper.succeed();
    }

    /**
     * ⭐ A field written straight in, on a component, leaves the component's state dirty for the next sync — what
     * Unreal's compiler inserts after a Blueprint sets a replicated property. A setter method marks its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDirectFieldWriteMarksTheStateDirty(GameTestHelper helper) {
        CompoundTag script = onEvent("write", chain -> {
            NodeModel counter = chain.then(GraphAuthoring.addSetter(chain.model, Fixture.class, "counter", chain.next()));
            GraphAuthoring.setInputConstant(counter, "value", 3);
        });
        Run run = run(helper, script);
        // a fresh component starts dirty — it has never been sent — so the flag is cleared before the write
        run.own().clearStateDirty();
        run.script().callCustomScriptEvent("write");
        assertEq(helper, "the field was written", 3, run.own().counter);
        assertTrue(helper, "and the component's state is dirty for the next sync", run.own().isStateDirty());
        MemberProperty label = ScriptMembers.of(Fixture.class).property("label");
        assertTrue(helper, "a property with a setter is not a direct write", label != null && !label.directWrite());
        helper.succeed();
    }

    // ---- saved graphs ----

    /**
     * What the serializer keeps one level down, under {@code _additional}: a graph's lists, a node's constants.
     * ⚠️ Read at the top, a helper finds nothing in a real save — which is how a retired-pin warning once passed its
     * test while never firing.
     */
    private static CompoundTag saved(CompoundTag tag) {
        return tag.getCompound("_additional");
    }

    /** An option's saved key: the value of its own pin, which LDLib2 names with a prefix. */
    private static String optionKey(String option) {
        return NodeOption.PORT_ID_PREFIX + option;
    }

    /** The saved member node naming {@code ref}. */
    private static CompoundTag savedNode(CompoundTag graph, String ref) {
        ListTag nodes = saved(graph).getList("nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < nodes.size(); i++) {
            CompoundTag member = saved(nodes.getCompound(i)).getCompound("inputConstants")
                    .getCompound(optionKey(MemberNodes.MEMBER_OPTION));
            if (ref.equals(member.getString("value"))) {
                return nodes.getCompound(i);
            }
        }
        throw new IllegalStateException("no saved node names " + ref);
    }

    /** Points a saved member node at another member name, as a rename would leave it. */
    private static void rename(CompoundTag graph, String from, String to) {
        saved(savedNode(graph, from)).getCompound("inputConstants").getCompound(optionKey(MemberNodes.MEMBER_OPTION))
                .putString("value", to);
    }

    /**
     * Turns a saved member node back into what a build with a hand-written node in its place saved: that class's
     * name, no member option. Returns the node's saved constants, for the pins the old node called otherwise.
     */
    private static CompoundTag retire(CompoundTag graph, String ref, String oldClass) {
        CompoundTag node = savedNode(graph, ref);
        node.putString("nodeClass", oldClass);
        CompoundTag constants = saved(node).getCompound("inputConstants");
        constants.remove(optionKey(MemberNodes.MEMBER_OPTION));
        constants.remove(optionKey(MemberNodes.MIRROR_OPTION));
        return constants;
    }

    /**
     * Renames the saved wires leaving {@code ref}'s node by {@code port}, as the old node named that pin — the
     * {@code index}-th such wire, in the order they were made — and forgets the pin's uid, which the old pin's
     * would not have matched.
     */
    private static void renameWireEnd(CompoundTag graph, String ref, String port, int index, String old) {
        String node = savedNode(graph, ref).getString("uid");
        ListTag wires = saved(graph).getList("wires", Tag.TAG_COMPOUND);
        int seen = 0;
        for (int i = 0; i < wires.size(); i++) {
            CompoundTag wire = saved(wires.getCompound(i));
            if (wire.hasUUID("fromNodeUid") && wire.getUUID("fromNodeUid").toString().equals(node)
                    && port.equals(wire.getString("fromPortId")) && seen++ == index) {
                wire.putString("fromPortId", old);
                wire.putUUID("fromPortUid", java.util.UUID.randomUUID());
                return;
            }
        }
        throw new IllegalStateException("no wire " + index + " leaves " + ref + " by " + port);
    }

    /** ⭐ A graph saved against a member's former name finds it by that name — Unreal's redirects, Unity's RenamedFrom. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSavedNodeFindsItsMemberByAFormerName(GameTestHelper helper) {
        CompoundTag script = script(chain -> {
            NodeModel say = chain.call("say");
            GraphAuthoring.setInputConstant(say, "word", "old");
        });
        rename(script, ScriptMembers.ref(Fixture.class, "say"), ScriptMembers.ref(Fixture.class, "speak"));
        Run run = run(helper, script);
        assertEq(helper, "the node saved as Speak ran Say, with its word", "old", run.own().lastWord);
        helper.succeed();
    }

    /**
     * ⭐ A member that is gone keeps its node's pins and wires — drawn from what the node wrote down when it was
     * saved — and the node says so when it runs, rather than vanishing with everything wired to it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMissingMemberKeepsItsPinsAndSaysSo(GameTestHelper helper) {
        WarnOnce.forget();
        CompoundTag script = script(chain -> {
            NodeModel bump = chain.call("bump");
            chain.keep("count", bump, MemberNodes.RESULT);
            NodeModel say = chain.call("say");
            GraphAuthoring.setInputConstant(say, "word", "after");
        });
        String gone = ScriptMembers.ref(Fixture.class, "vanished");
        rename(script, ScriptMembers.ref(Fixture.class, "bump"), gone);

        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), script);
        NodeModel node = GraphAuthoring.require(loaded.graphModel, MemberNodes.CallFunction.class);
        assertEq(helper, "its pins are the ones it was saved with", List.of("trigger", ScriptTargets.PORT), inputs(node));
        assertEq(helper, "outputs too", List.of("next", MemberNodes.RESULT), outputs(node));
        assertTrue(helper, "the wire from its result survived",
                !node.getOutputsById().get(MemberNodes.RESULT).getConnectedWires().isEmpty());
        assertTrue(helper, "and its title says what is missing: " + node.getTitle().getString(),
                node.getTitle().getString().contains("vanished"));

        Run run = run(helper, script);
        assertTrue(helper, "running it said so", WarnOnce.said("member-missing:" + gone));
        assertEq(helper, "it did nothing", 0, run.own().calls);
        assertEq(helper, "and the script went on past it to Say", "after", run.own().lastWord);
        assertTrue(helper, "without switching itself off", !run.runner().hasFailed());
        helper.succeed();
    }

    // ---- retired nodes ----

    /** Classes that do not exist: what a build with hand-written nodes in the members' places saved. */
    private static final String RETIRED_BUMP = ScriptMembersGameTest.class.getName() + "$RetiredBumpNode";
    private static final String RETIRED_SAY = ScriptMembersGameTest.class.getName() + "$RetiredSayNode";

    /**
     * ⭐⭐ A saved node of a retired class loads as the member that replaced it — Unreal's core redirects. Its typed-in
     * value and its wires come along, renamed where the member calls a pin otherwise; a wired pin the member has no
     * counterpart for keeps its wire on a placeholder and says so. Without the redirect LDLib2 finds no class by the
     * saved name and the node is gone, with everything wired to it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRetiredNodeLoadsAsTheMemberThatReplacedIt(GameTestHelper helper) {
        WarnOnce.forget();
        MemberRedirects.register(RETIRED_BUMP, Fixture.class, "bump").pin("count", MemberNodes.RESULT);
        MemberRedirects.register(RETIRED_SAY, Fixture.class, "say").pin("text", "word");
        CompoundTag script = script(chain -> {
            NodeModel bump = chain.call("bump");
            chain.keep("count", bump, MemberNodes.RESULT);
            chain.keep("found", bump, MemberNodes.RESULT);
            NodeModel say = chain.call("say");
            GraphAuthoring.setInputConstant(say, "word", "carried");
        });
        String bump = ScriptMembers.ref(Fixture.class, "bump");
        String say = ScriptMembers.ref(Fixture.class, "say");
        // the first wire leaves by the old node's `count`, the second by a `found` the member has no counterpart for
        renameWireEnd(script, bump, MemberNodes.RESULT, 0, "count");
        renameWireEnd(script, bump, MemberNodes.RESULT, 0, "found");
        retire(script, bump, RETIRED_BUMP);
        CompoundTag sayConstants = retire(script, say, RETIRED_SAY);
        sayConstants.put("text", sayConstants.get("word"));
        sayConstants.remove("word");

        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), script);
        List<NodeModel> members = new ArrayList<>();
        for (var node : loaded.graphModel.getNodeModels()) {
            if (node instanceof NodeModel model && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof MemberNodes.CallFunction) {
                members.add(model);
            }
        }
        assertEq(helper, "both retired nodes loaded as Call Function nodes", 2, members.size());
        NodeModel bumpNode = members.stream().filter(node -> node.getTitle().getString().equals("Bump")).findFirst()
                .orElse(null);
        assertTrue(helper, "one of them is Bump", bumpNode != null);
        assertTrue(helper, "the wire the old node sent from `count` leaves from Return Value",
                !bumpNode.getOutputsById().get(MemberNodes.RESULT).getConnectedWires().isEmpty());
        assertTrue(helper, "the one from `found` waits on a placeholder rather than vanishing",
                bumpNode.getOutputsById().get("found") != null
                        && !bumpNode.getOutputsById().get("found").getConnectedWires().isEmpty());
        assertTrue(helper, "and that was said", WarnOnce.said("member-redirect-pin:" + RETIRED_BUMP + ":found"));

        Run run = run(helper, script);
        assertEq(helper, "the retired Bump ran as Bump", 1, run.own().calls);
        assertEq(helper, "and its result reached the node wired to it", 1, run.read("count"));
        assertEq(helper, "the retired Say ran as Say, with the word typed into the old pin", "carried",
                run.own().lastWord);
        assertTrue(helper, "and the script never gave up", !run.runner().hasFailed());
        helper.succeed();
    }

    /** What a build with hand-written nodes saved: a node aimed through an {@code ES Target} pin. */
    private static final String RETIRED_TARGETED = ScriptMembersGameTest.class.getName() + "$RetiredTargetedNode";

    /**
     * ⭐ A retired node's {@code target} was typed {@code ES Target}; the member's is the component's own class. The pin's
     * uid changes with its type, so the wire from an object finds the pin again by its id, and the member node's
     * target takes an object — the wire survives the retyping instead of waiting on a placeholder.
     *
     * <p>Get User Widget Object stands in for the old node: it still has an {@code ES Target} pin called {@code target}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRetiredNodesTargetWireSurvivesTheRetyping(GameTestHelper helper) {
        MemberRedirects.register(RETIRED_TARGETED, Fixture.class, "bump");
        EsScriptGraph graph = new EsScriptGraph();
        NodeModel owner = GraphAuthoring.addNode(graph.graphModel, EsScriptNodes.GetOwner.class, new Vector2f());
        NodeModel old = GraphAuthoring.addNode(graph.graphModel, EsWorldUINodes.GetUserWidgetObject.class,
                new Vector2f(300, 0));
        GraphAuthoring.wire(graph.graphModel, owner, "object", old, ScriptTargets.PORT);
        CompoundTag script = graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
        ListTag nodes = saved(script).getList("nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.getCompound(i).getString("nodeClass").endsWith("$GetUserWidgetObject")) {
                nodes.getCompound(i).putString("nodeClass", RETIRED_TARGETED);
            }
        }

        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), script);
        NodeModel bump = GraphAuthoring.require(loaded.graphModel, MemberNodes.CallFunction.class);
        PortModel target = bump.getInputsById().get(ScriptTargets.PORT);
        assertTrue(helper, "the node is Bump, aimed through a Fixture pin",
                target != null && !target.getDataTypeHandle().equals(EsScriptTypeHandles.TARGET));
        assertEq(helper, "the wire from Get Owner still lands on its target", 1, target.getConnectedWires().size());
        helper.succeed();
    }

    /**
     * ⭐ Every node this mod retired into a member has somewhere to go: the member exists, every pin it renames exists
     * on the member's node, and the old class is really gone — a redirect for a live class would take its nodes over.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyRetiredNodeHasSomewhereToGo(GameTestHelper helper) {
        assertEq(helper, "every redirect resolves", List.of(), MemberRedirects.unresolved());
        helper.succeed();
    }
}
