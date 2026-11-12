package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot.Status;
import com.lowdragmc.entitystudio.core.debug.ScriptDebugSnapshot.Variable;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptReading;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.list.ListGetNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The debugger's script reading</b> — {@link ScriptReading}: where a copy of a script stands, every variable its
 * graph declares with what it holds, and what it waits on.
 *
 * <p>A GameTest for the reason {@code ScriptContextGameTest} is one: building a graph needs the node registry, which
 * comes from the ModList annotation scan. The client half — the same reading taken off a client's copy, laid beside
 * the server's — is {@code ScriptDebuggerTest}'s, from plain data.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScriptDebugGameTest {

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "script_debug");
    private static final String MOUNT = "body";
    private static final String SCRIPT_REF = "estest:debug_script";
    /** Long enough that Begin Play's wait is still pending whenever a test looks. */
    private static final float WAIT = 30f;

    private ScriptDebugGameTest() {}

    // ---- the scripts ----

    /**
     * Begin Play → Delay(30); Tick → ticks = ticks + 1. Declares {@code speed} (exposed, 2), {@code hidden} (1),
     * {@code ticks} (0), {@code weapon} (exposed, an object) and {@code note} (a string of {@code note}).
     */
    private static CompoundTag script(String note) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var speed = (VariableDeclarationModelBase) model.createVariable("speed", float.class, 2f, VariableKind.LOCAL);
        speed.setScope(VariableScope.EXPOSED);
        model.createVariable("hidden", float.class, 1f, VariableKind.LOCAL);
        var ticks = (VariableDeclarationModelBase) model.createVariable("ticks", float.class, 0f, VariableKind.LOCAL);
        var weapon =
                (VariableDeclarationModelBase) model.createVariable("weapon", ESObject.class, null, VariableKind.LOCAL);
        weapon.setScope(VariableScope.EXPOSED);
        model.createVariable("note", String.class, note, VariableKind.LOCAL);

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel delay = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
        GraphAuthoring.setInputConstant(delay, "duration", WAIT);
        GraphAuthoring.wire(model, begin, "next", delay, "trigger");

        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 300));
        var readTicks = model.createVariableNode(ticks, new Vector2f(100, 400), null, null);
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 400));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), readTicks.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(300, 300));
        GraphAuthoring.setOption(set, "varName", "ticks");
        GraphAuthoring.wire(model, add, "out", set, "value");
        GraphAuthoring.wire(model, tick, "next", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Tick → seen = List Get(nothing, 0): the get is out of bounds and throws, and the runner gives up. */
    private static CompoundTag throwingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel get = GraphAuthoring.addNode(model, ListGetNode.class, new Vector2f(200, 150));
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(400, 0));
        GraphAuthoring.setOption(set, "varName", "seen");
        if (GraphAuthoring.connect(model, get, "value", set, "value") == null) {
            throw new IllegalStateException("the script graph refused List Get's value into Set Var's");
        }
        GraphAuthoring.wire(model, tick, "next", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- an entity wearing it ----

    /** One prefab — a mover, the script, and an object called {@code sword} — and the script, when there is one. */
    private record Library(@Nullable CompoundTag script) implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                return kind.cast(PREFAB.toString().equals(ref) ? template() : null);
            }
            if (kind == ESAssetKinds.SCRIPT) {
                return kind.cast(SCRIPT_REF.equals(ref) ? script : null);
            }
            return null;
        }

        private static ESObject template() {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            ScriptComponent component = new ScriptComponent();
            component.setScriptRef(SCRIPT_REF);
            root.addComponent(component);
            root.addChild(new ESObject("sword"));
            return root;
        }
    }

    /**
     * A body wearing the prefab, ticked a few times, handed to {@code test} with its script — the library put back
     * and the body gone afterwards, so nothing after this resolves against a library that is not its own.
     */
    private static void withScript(
            GameTestHelper helper, @Nullable CompoundTag script, Consumer<ScriptComponent> test) {
        ESAssets previous = ESAssets.server();
        StudioEntity entity = null;
        try {
            ESGameTestHelpers.buildFloor(helper);
            entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
            ESAssets.installServer(ESAssets.of(new Library(script)));
            IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
            for (int i = 0; i < 3; i++) {
                ESLevelRuntime.tick(entity);
            }
            ScriptComponent component = ESEntityRuntime.find(entity, ScriptComponent.class);
            assertTrue(helper, "the tree built a script component", component != null);
            test.accept(component);
        } finally {
            if (entity != null) {
                entity.discard();
            }
            ESAssets.installServer(previous);
        }
    }

    private static Variable variable(GameTestHelper helper, ScriptDebugSnapshot reading, String name) {
        Variable found = reading.variable(name);
        assertTrue(helper, "the reading has '" + name + "': " + reading.variables(), found != null);
        return found;
    }

    // ---- tests ----

    /**
     * ⭐ The watch values: every variable the graph declares — exposed or not — with what the next node to read it
     * would get: a value the instance gave, one the graph set, the declaration's default, an object by its name.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingCarriesEveryVariableAndWhetherTheScriptBegan(GameTestHelper helper) {
        withScript(helper, script("plain"), component -> {
            ESObject sword = component.owner().findByName("sword");
            assertTrue(helper, "the prefab has its sword", sword != null);
            component.setVariable("speed", 5f);
            component.setVariable("weapon", sword);
            EsScriptRunner runner = component.resolvedRunner();
            ScriptDebugSnapshot reading = ScriptReading.INSTANCE.read(component);

            assertEq(helper, "the reading names the script", SCRIPT_REF, reading.script());
            assertEq(helper, "Begin Play has run", Status.BEGUN, reading.status());
            assertTrue(helper, "and it is switched on", reading.active());
            assertEq(
                    helper,
                    "every declared variable is in it: " + reading.variables(),
                    5,
                    reading.variables().size());
            assertEq(helper, "and counted", 5, reading.variableCount());

            Variable speed = variable(helper, reading, "speed");
            assertTrue(helper, "speed is exposed", speed.exposed());
            assertEq(helper, "and reads the instance's value", "5", speed.value());
            Variable hidden = variable(helper, reading, "hidden");
            assertTrue(helper, "hidden is not exposed", !hidden.exposed());
            assertEq(helper, "and, set by nobody, reads its declaration's default", "1", hidden.value());
            Object ticks = runner.variable("ticks");
            assertTrue(
                    helper,
                    "the graph has counted its ticks: " + ticks,
                    ticks instanceof Number n && n.floatValue() > 0f);
            assertEq(
                    helper,
                    "and the reading says what the graph set",
                    ScriptReading.text(ticks, false),
                    variable(helper, reading, "ticks").value());
            assertEq(
                    helper,
                    "an object variable reads as the object's name",
                    "sword",
                    variable(helper, reading, "weapon").value());
            assertEq(
                    helper,
                    "a string as itself",
                    "plain",
                    variable(helper, reading, "note").value());
            helper.succeed();
        });
    }

    /**
     * ⭐ Unreal's latent actions: Begin Play's Delay is waiting, under its node — which is how a client names it,
     * from its own copy of the same asset.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingNamesTheNodeEachWaitIsUnder(GameTestHelper helper) {
        withScript(helper, script("plain"), component -> {
            ScriptDebugSnapshot reading = ScriptReading.INSTANCE.read(component);
            assertEq(
                    helper,
                    "one wait pending: " + reading.latent(),
                    1,
                    reading.latent().size());
            UUID node = UUID.fromString(reading.latent().getFirst());
            assertTrue(
                    helper,
                    "the component is waiting under that node",
                    component.pendingLatentNodes().contains(node));
            assertTrue(
                    helper,
                    "and it is a node of the script's graph",
                    component.resolvedRunner().graph().graphModel.getModel(node) instanceof NodeModel);
            assertEq(helper, "no task is running", 0, reading.tasks());
            assertEq(helper, "nothing was bound", 0, reading.boundEvents());
            helper.succeed();
        });
    }

    /** A script this side's library does not have: said, rather than a section with nothing in it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnresolvedScriptSaysSo(GameTestHelper helper) {
        withScript(helper, null, component -> {
            assertTrue(helper, "nothing resolved", component.resolvedRunner() == null);
            ScriptDebugSnapshot reading = ScriptReading.INSTANCE.read(component);
            assertEq(helper, "the reading says it did not resolve", Status.UNRESOLVED, reading.status());
            assertEq(helper, "and still names what it looked for", SCRIPT_REF, reading.script());
            assertTrue(
                    helper, "with no variables to show", reading.variables().isEmpty() && reading.variableCount() == 0);
            helper.succeed();
        });
    }

    /** A node that threw: the runner gave up, and the reading says so — the one state a quiet panel would hide. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptThatThrewSaysItFailed(GameTestHelper helper) {
        withScript(helper, throwingScript(), component -> {
            EsScriptRunner runner = component.resolvedRunner();
            assertTrue(
                    helper, "the fixture's script threw and its runner gave up", runner != null && runner.hasFailed());
            assertEq(
                    helper,
                    "the reading says it failed",
                    Status.FAILED,
                    ScriptReading.INSTANCE.read(component).status());
            helper.succeed();
        });
    }

    /** ⚠️ A reading is a panel's width: a value is cut at a line, and the list at what a packet should carry. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aValueIsCutToTheWidthOfALine(GameTestHelper helper) {
        withScript(helper, script("x".repeat(200)), component -> {
            String note = variable(helper, ScriptReading.INSTANCE.read(component), "note")
                    .value();
            assertEq(helper, "cut to the cap", ScriptDebugSnapshot.TEXT_CAP, note.length());
            assertTrue(helper, "and says it was cut: " + note, note.endsWith("…"));
            helper.succeed();
        });
    }

    /**
     * ⚠️⚠️ Written by hand — eight fields — so a field out of order decodes into a plausible reading rather than an
     * error. Both ways, alone and in the envelope every reading of a component travels in; the envelope needs the
     * reading registered ({@code ComponentReadings.bootstrap}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptReadingSurvivesTheWire(GameTestHelper helper) {
        withScript(helper, script("plain"), component -> {
            component.setVariable("speed", 5f);
            ScriptDebugSnapshot sent = ScriptReading.INSTANCE.read(component);
            RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), helper.getLevel().registryAccess());
            ScriptDebugSnapshot.STREAM_CODEC.encode(buffer, sent);
            assertEq(helper, "the reading came back whole", sent, ScriptDebugSnapshot.STREAM_CODEC.decode(buffer));
            assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());

            ComponentAddress address = ComponentAddress.of(component);
            ComponentReport report = ComponentReadings.collect(address, component);
            assertTrue(
                    helper,
                    "a script's component reading includes it — registered in ComponentReadings.bootstrap",
                    report.get(ScriptReading.INSTANCE) != null);
            RegistryFriendlyByteBuf envelope = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), helper.getLevel().registryAccess());
            ComponentReport.STREAM_CODEC.encode(envelope, report);
            assertEq(helper, "and the envelope came back whole", report, ComponentReport.STREAM_CODEC.decode(envelope));
            helper.succeed();
        });
    }
}
