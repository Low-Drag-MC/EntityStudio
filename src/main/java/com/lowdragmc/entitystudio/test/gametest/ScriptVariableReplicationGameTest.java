package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsScriptVariableDeclarationModel;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.VariableReplication;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A prefab script's replicated variables (doc 68 §14), between two copies of one prefab on the server a GameTest has:
 * what the authority's component writes is read into the other's, as the wire does, and the other answers as a
 * client's would. Which slots a change moves is read off the authority's own capture — what its next message would
 * carry. The real connection, the owner's client and a watcher's, is {@code es_mp_script_variables}'.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScriptVariableReplicationGameTest {

    private static final String BATCH = "script_variable_replication";
    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "repvar");
    private static final String SCRIPT = "estest:repvar_script";
    /** The same script with one replicated variable more: another layout of the watchers' slots. */
    private static final String OTHER_SCRIPT = "estest:repvar_script_other";

    private static final String OVERFLOW_SCRIPT = "estest:repvar_overflow";
    private static final String MOUNT = "body";
    private static final float EPS = 1e-4f;

    private ScriptVariableReplicationGameTest() {}

    /** One prefab, built once so both trees take its uuids — an object variable names one by uuid. */
    private static final class Library implements AssetSource {
        private final Map<String, CompoundTag> scripts = new HashMap<>();
        private final ESObject template;

        Library(String script) {
            scripts.put(SCRIPT, script(false));
            scripts.put(OTHER_SCRIPT, script(true));
            scripts.put(OVERFLOW_SCRIPT, overflowScript());
            template = new ESObject("Root");
            template.addChild(new ESObject("Elbow"));
            ScriptComponent component = new ScriptComponent();
            component.setScriptRef(script);
            template.addComponent(component);
        }

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                return kind.cast(PREFAB.toString().equals(ref) ? template : null);
            }
            return kind == ESAssetKinds.SCRIPT ? kind.cast(scripts.get(ref)) : null;
        }
    }

    /** The authority's copy and another, the second a client's stand-in. */
    private record Pair(ScriptComponent server, ScriptComponent copy, Library library) {}

    private static Pair pair(GameTestHelper helper, String script) {
        Library library = new Library(script);
        ESAssets.installServer(ESAssets.of(library));
        StudioEntity first = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        StudioEntity second = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 1));
        for (StudioEntity entity : new StudioEntity[] {first, second}) {
            IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
            ESLevelRuntime.tick(entity);
        }
        ScriptComponent server = ESEntityRuntime.find(first, ScriptComponent.class);
        ScriptComponent copy = ESEntityRuntime.find(second, ScriptComponent.class);
        assertTrue(helper, "both trees built their script", server != null && copy != null);
        assertTrue(helper, "and both resolved it", server.runner() != null && copy.runner() != null);
        // what is already published is not this test's: the next capture sees only what the test changes
        changed(server, server.stateSchema().allMask());
        server.clearStateDirty();
        return new Pair(server, copy, library);
    }

    /** Which fields moved since the last capture — what the authority's next message carries. */
    private static long changed(ScriptComponent server, long candidates) {
        var schema = server.stateSchema();
        return schema.capture(server, candidates, server.stateShadow(schema), new ESStateBytes());
    }

    /**
     * {@code mask} of the authority's state, read into {@code copy} as a message is, then the copy's tick, which tells
     * its notifies what arrived.
     */
    private static void send(ScriptComponent from, ScriptComponent to, long mask) {
        receive(from, to, mask);
        to.updateTick(0.05f);
    }

    /** {@link #send} without the tick. */
    private static void receive(ScriptComponent from, ScriptComponent to, long mask) {
        var schema = from.stateSchema();
        ESStateBytes bytes = new ESStateBytes();
        schema.write(from, mask, bytes);
        schema.read(to, mask, ESStateBytes.reading(bytes.toByteArray()));
        to.stateReceived(0L);
    }

    private static float number(ScriptComponent script, String name) {
        EsScriptRunner runner = script.runner();
        return runner != null && runner.variable(name) instanceof Number number ? number.floatValue() : Float.NaN;
    }

    /** The watchers' slots are fields 0 to 7, the owner's 8 to 15; within a channel, by the variables' names. */
    private static long watcherSlot(int slot) {
        return 1L << slot;
    }

    private static long ownerSlot(int slot) {
        return 1L << (8 + slot);
    }

    /**
     * <b>A Set sends the one slot it changed and runs the variable's On Rep Notify where it set it</b> — Unreal's
     * per-property replication and its Blueprint Set w/ Notify. The copy takes the value and runs its own notify once;
     * the same value sent again runs nothing. A variable that does not replicate moves no slot, and an On Rep Notify
     * naming it never runs.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSetSendsTheSlotItChangedAndRunsItsNotify(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();

        assertTrue(helper, "the script declares heal", server.callCustomScriptEvent("heal", Map.of()));
        assertEq(helper, "the server's Health", 42f, number(server, "Health"), EPS);
        assertTrue(helper, "the Set said the component changed", server.isStateDirty());
        assertEq(helper, "the server ran its own notify, as the Set did it", 1f, number(server, "Notified"), EPS);
        long moved = changed(server, server.stateSchema().allMask());
        assertEq(helper, "only Health's slot moved", watcherSlot(0), moved);

        receive(server, copy, moved);
        assertEq(helper, "the copy has the server's Health", 42f, number(copy, "Health"), EPS);
        assertTrue(
                helper,
                "its notify waits for its tick, when every slot of the message is in",
                Float.isNaN(number(copy, "Notified")));
        copy.updateTick(0.05f);
        assertEq(helper, "and runs then, once", 1f, number(copy, "Notified"), EPS);
        send(server, copy, server.stateSchema().netMask());
        assertEq(helper, "sent again, the same value runs nothing", 1f, number(copy, "Notified"), EPS);

        server.clearStateDirty();
        server.callCustomScriptEvent("local", Map.of());
        assertEq(helper, "a variable that does not replicate is set", 1f, number(server, "Local"), EPS);
        assertTrue(helper, "and says nothing to the wire", !server.isStateDirty());
        assertEq(
                helper,
                "nor moves a slot",
                0L,
                changed(server, server.stateSchema().allMask()));
        assertTrue(helper, "and its On Rep Notify never runs", Float.isNaN(number(server, "LocalNotified")));
        helper.succeed();
    }

    /** <b>An owner-only variable is in the owner's message alone</b>: a watcher is never sent it; the owner is. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOwnerOnlyVariableIsInTheOwnersMessageAlone(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();

        server.callCustomScriptEvent("reload", Map.of());
        var schema = server.stateSchema();
        long moved = changed(server, schema.allMask());
        assertEq(helper, "only the owner's first slot moved", ownerSlot(0), moved);
        assertEq(helper, "which is not in what watchers are sent", 0L, moved & schema.netMask());

        send(server, copy, moved & schema.netMask());
        assertTrue(helper, "a watcher's copy has no Ammo", Float.isNaN(number(copy, "Ammo")));
        send(server, copy, moved & schema.ownerMask());
        assertEq(helper, "the owner's has the server's", 30f, number(copy, "Ammo"), EPS);
        assertEq(helper, "and ran its notify", 1f, number(copy, "AmmoNotified"), EPS);
        helper.succeed();
    }

    /**
     * <b>A copy's own write stays until the server sends that variable again</b> — another variable's change does not
     * carry it, as Unreal sends only the properties that moved.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopysOwnWriteStaysUntilTheServerSendsThatVariable(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();

        copy.callCustomScriptEvent("wound", Map.of());
        assertEq(helper, "the copy set its own Health", 7f, number(copy, "Health"), EPS);
        assertEq(helper, "and ran its notify as it did", 1f, number(copy, "Notified"), EPS);

        server.callCustomScriptEvent("rename", Map.of());
        long renamed = changed(server, server.stateSchema().allMask());
        assertEq(helper, "the rename moved Title's slot alone", watcherSlot(2), renamed);
        send(server, copy, renamed);
        assertEq(helper, "the title arrived", "Boss", copy.runner().variable("Title"));
        assertEq(helper, "the copy's own Health stayed", 7f, number(copy, "Health"), EPS);

        server.callCustomScriptEvent("heal", Map.of());
        send(server, copy, changed(server, server.stateSchema().allMask()));
        assertEq(helper, "the server's Health, once it is sent", 42f, number(copy, "Health"), EPS);
        assertEq(helper, "which the copy is told of", 2f, number(copy, "Notified"), EPS);
        helper.succeed();
    }

    /**
     * <b>An object variable arrives as the copy's own object</b>: it travels as the uuid, and each tree resolves it
     * against itself. Written through Set Script Variable, which notifies as a Set does.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anObjectVariableArrivesAsTheCopysOwnObject(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        ESObject serverElbow = server.owner().root().findByName("Elbow");
        ESObject copyElbow = copy.owner().root().findByName("Elbow");
        assertTrue(helper, "both trees have the elbow", serverElbow != null && copyElbow != null);

        assertTrue(helper, "Set Script Variable takes it", server.writeVariable("Target", serverElbow));
        assertEq(helper, "and runs the notify", 1f, number(server, "TargetNotified"), EPS);
        long moved = changed(server, server.stateSchema().allMask());
        assertEq(helper, "Target's slot moved", watcherSlot(1), moved);
        send(server, copy, moved);
        assertTrue(helper, "the copy holds its own elbow", copy.runner().variable("Target") == copyElbow);
        assertEq(helper, "and was told", 1f, number(copy, "TargetNotified"), EPS);
        helper.succeed();
    }

    /**
     * <b>Variables past the slots share the last one</b>: V7 to V9 travel together, V0 to V6 each alone. One carried
     * along beside another's change is not taken: the copy's own V8 stays, as the server never changed it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void variablesPastTheSlotsShareTheLast(GameTestHelper helper) {
        Pair pair = pair(helper, OVERFLOW_SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();

        server.callCustomScriptEvent("bump", Map.of());
        send(server, copy, changed(server, server.stateSchema().allMask()));
        copy.callCustomScriptEvent("mine", Map.of());
        assertEq(helper, "the copy set its own V8", 3f, number(copy, "V8"), EPS);

        server.callCustomScriptEvent("bumpAgain", Map.of());
        long moved = changed(server, server.stateSchema().allMask());
        assertEq(helper, "V9 is in the last slot", watcherSlot(7), moved);
        send(server, copy, moved);
        assertEq(helper, "and arrives", 6f, number(copy, "V9"), EPS);
        assertEq(helper, "V8 travelled beside it and was not taken", 3f, number(copy, "V8"), EPS);
        assertTrue(helper, "nor was V7, equal to what the copy holds", Float.isNaN(number(copy, "V7")));
        helper.succeed();
    }

    /**
     * <b>A copy whose script resolves anew keeps what the server sent</b> — the asset saved over during play, same
     * layout. The new runner starts from the defaults, and the server will not send a value it has not changed, so
     * the copy puts back what arrived, and is told of it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptResolvedAnewKeepsWhatTheServerSent(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        server.callCustomScriptEvent("heal", Map.of());
        send(server, copy, changed(server, server.stateSchema().allMask()));
        EsScriptRunner before = copy.runner();

        pair.library().scripts.put(SCRIPT, script(false));
        assertTrue(helper, "the server resolved the saved-over script", server.runner() != null);
        server.callCustomScriptEvent("heal", Map.of());
        assertEq(
                helper,
                "and set Health to what it last sent, so sends nothing",
                0L,
                changed(server, server.stateSchema().allMask()));
        assertTrue(helper, "the copy resolved it too", copy.runner() != before);
        assertEq(helper, "and still has the server's Health", 42f, number(copy, "Health"), EPS);
        copy.updateTick(0.05f);
        assertEq(helper, "told on its next tick, as a value arriving is", 1f, number(copy, "Notified"), EPS);
        helper.succeed();
    }

    /**
     * <b>What arrives for another layout is held until the copy has it</b> — a copy still on another version of the
     * script reads nothing into the wrong variables, and takes the value once its script matches, notify and all.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatArrivesForAnotherLayoutIsHeldUntilTheCopyHasIt(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        copy.setScriptRef(OTHER_SCRIPT);
        assertTrue(helper, "the copy runs the other version", copy.runner() != null);

        server.callCustomScriptEvent("heal", Map.of());
        send(server, copy, changed(server, server.stateSchema().allMask()));
        assertTrue(helper, "nothing was read into the other layout", Float.isNaN(number(copy, "Health")));
        assertTrue(helper, "nor into Armor, first in it", Float.isNaN(number(copy, "Armor")));

        copy.setScriptRef(SCRIPT);
        assertTrue(helper, "the copy takes the server's version", copy.runner() != null);
        assertEq(helper, "and the value it held", 42f, number(copy, "Health"), EPS);
        copy.updateTick(0.05f);
        assertEq(helper, "told on its next tick", 1f, number(copy, "Notified"), EPS);
        helper.succeed();
    }

    /**
     * <b>The setting is kept by the asset, and only a prefab script has it</b>: an ability's graph declares plain
     * variables, which cannot replicate.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theSettingIsKeptAndOnlyAPrefabScriptHasIt(GameTestHelper helper) {
        EsScriptRunner runner = EsScriptRunner.of(script(false));
        assertTrue(helper, "the script loads", runner != null);
        Map<String, VariableReplication> found = new HashMap<>();
        for (VariableDeclarationModelBase declaration :
                runner.graph().graphModel.getGraphVariableModels()) {
            if (declaration != null) {
                found.put(declaration.getName(), EsScriptVariableDeclarationModel.replicationOf(declaration));
            }
        }
        assertEq(helper, "Health came back watched", VariableReplication.WATCHERS, found.get("Health"));
        assertEq(helper, "Ammo came back owner only", VariableReplication.OWNER, found.get("Ammo"));
        assertEq(helper, "Local came back unreplicated", VariableReplication.NONE, found.get("Local"));

        EsAbilityGraph ability = new EsAbilityGraph();
        var plain = (VariableDeclarationModelBase)
                ability.graphModel.createVariable("Charge", float.class, 0f, VariableKind.LOCAL);
        assertTrue(
                helper,
                "an ability's variable cannot carry it",
                !EsScriptVariableDeclarationModel.setReplication(plain, VariableReplication.WATCHERS));
        helper.succeed();
    }

    // ---- the scripts ----

    /**
     * Health (float), Target (object, exposed) and Title (text) to every watcher; Ammo (int) to the owner; Local not
     * at all. Custom events set each; an On Rep Notify per variable counts its runs. {@code other} adds Armor, a
     * watched variable that sorts first and so moves every watcher slot.
     */
    private static CompoundTag script(boolean other) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        VariableDeclarationModelBase health = variable(model, "Health", float.class, 0f, VariableReplication.WATCHERS);
        VariableDeclarationModelBase target =
                variable(model, "Target", ESObject.class, null, VariableReplication.WATCHERS);
        target.setScope(VariableScope.EXPOSED);
        variable(model, "Title", String.class, "", VariableReplication.WATCHERS);
        VariableDeclarationModelBase ammo = variable(model, "Ammo", int.class, 0, VariableReplication.OWNER);
        VariableDeclarationModelBase local = variable(model, "Local", float.class, 0f, VariableReplication.NONE);
        if (other) {
            variable(model, "Armor", float.class, 0f, VariableReplication.WATCHERS);
        }

        setter(model, "heal", "Health", 42f, 0);
        setter(model, "wound", "Health", 7f, 1);
        setter(model, "rename", "Title", "Boss", 2);
        setter(model, "reload", "Ammo", 30, 3);
        setter(model, "local", "Local", 1f, 4);

        counter(model, health, "Notified", 5);
        counter(model, ammo, "AmmoNotified", 6);
        counter(model, local, "LocalNotified", 7);
        counter(model, target, "TargetNotified", 8);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** V0 to V9, all watched; {@code bump} and {@code bumpAgain} set V9, {@code mine} V8. */
    private static CompoundTag overflowScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        for (int i = 0; i < 10; i++) {
            variable(model, "V" + i, float.class, 0f, VariableReplication.WATCHERS);
        }
        setter(model, "bump", "V9", 5f, 0);
        setter(model, "bumpAgain", "V9", 6f, 1);
        setter(model, "mine", "V8", 3f, 2);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static VariableDeclarationModelBase variable(
            CustomGraphModelImpl model, String name, Type type, @Nullable Object initial, VariableReplication to) {
        var declaration = (VariableDeclarationModelBase) model.createVariable(name, type, initial, VariableKind.LOCAL);
        EsScriptVariableDeclarationModel.setReplication(declaration, to);
        return declaration;
    }

    /** {@code Custom Script Event event → Set variable = value}. */
    private static void setter(CustomGraphModelImpl model, String event, String variable, Object value, int row) {
        NodeModel entry =
                GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, row * 200));
        GraphAuthoring.setOption(entry, "name", event);
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(300, row * 200));
        GraphAuthoring.setOption(set, "varName", variable);
        GraphAuthoring.setInputConstant(set, "value", value);
        GraphAuthoring.wire(model, entry, "next", set, "trigger");
    }

    /** {@code On Rep Notify(watched) → Set count = count + 1}; the count is a plain float, NaN until the first run. */
    private static void counter(
            CustomGraphModelImpl model, VariableDeclarationModelBase watched, String count, int row) {
        VariableDeclarationModelBase counted = variable(model, count, float.class, 0f, VariableReplication.NONE);
        NodeModel entry = GraphAuthoring.addNode(model, EsScriptNodes.OnRepNotify.class, new Vector2f(0, row * 200));
        GraphAuthoring.setOption(
                entry,
                EsScriptNodes.OnRepNotify.VARIABLE_OPTION,
                watched.getUid().toString());
        var read = model.createVariableNode(counted, new Vector2f(150, row * 200 + 100), null, null);
        NodeModel add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(300, row * 200 + 100));
        model.createWire(GraphAuthoring.port(add, "in1", true), read.getOutputPort());
        GraphAuthoring.setInputConstant(add, "in2", 1f);
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(500, row * 200));
        GraphAuthoring.setOption(set, "varName", count);
        GraphAuthoring.wire(model, add, "out", set, "value");
        GraphAuthoring.wire(model, entry, "next", set, "trigger");
    }
}
