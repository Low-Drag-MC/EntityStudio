package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.util.Subscription;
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
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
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
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.lang.reflect.Type;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2d;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4d;
import org.joml.Vector4f;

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
    /** The same script with Health an int. */
    private static final String INT_SCRIPT = "estest:repvar_script_int";

    private static final String OVERFLOW_SCRIPT = "estest:repvar_overflow";
    private static final String FORMS_SCRIPT = "estest:repvar_forms";
    private static final String DOUBLES_SCRIPT = "estest:repvar_doubles";
    private static final String MOUNT = "body";
    private static final float EPS = 1e-4f;

    private ScriptVariableReplicationGameTest() {}

    /** One prefab, built once so both trees take its uuids — an object variable names one by uuid. */
    private static final class Library implements AssetSource {
        private final Map<String, CompoundTag> scripts = new HashMap<>();
        private final ESObject template;

        Library(String script) {
            scripts.put(SCRIPT, script(Variant.BASE));
            scripts.put(OTHER_SCRIPT, script(Variant.ARMOR));
            scripts.put(INT_SCRIPT, script(Variant.INT_HEALTH));
            scripts.put(OVERFLOW_SCRIPT, overflowScript());
            scripts.put(FORMS_SCRIPT, formsScript());
            scripts.put(DOUBLES_SCRIPT, doublesScript());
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
        ScriptComponent server = ESEntityRuntime.find(wearer(helper, 1), ScriptComponent.class);
        ScriptComponent copy = ESEntityRuntime.find(wearer(helper, 3), ScriptComponent.class);
        assertTrue(helper, "both trees built their script", server != null && copy != null);
        assertTrue(helper, "and both resolved it", server.runner() != null && copy.runner() != null);
        // what is already published is not this test's: the next capture sees only what the test changes
        changed(server, server.stateSchema().allMask());
        server.clearStateDirty();
        return new Pair(server, copy, library);
    }

    private static StudioEntity wearer(GameTestHelper helper, int x) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(x, 2, 1));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        return entity;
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
        to.stateSchema().read(to, mask, ESStateBytes.reading(message(from, mask)));
        to.stateReceived(0L);
    }

    private static byte[] message(ScriptComponent from, long mask) {
        ESStateBytes bytes = new ESStateBytes();
        from.stateSchema().write(from, mask, bytes);
        return bytes.toByteArray();
    }

    /** A message written earlier, read into {@code to}, then its tick. */
    private static void deliver(ScriptComponent to, long mask, byte[] message) {
        to.stateSchema().read(to, mask, ESStateBytes.reading(message));
        to.stateReceived(0L);
        to.updateTick(0.05f);
    }

    private static float number(ScriptComponent script, String name) {
        EsScriptRunner runner = script.runner();
        return runner != null && runner.variable(name) instanceof Number number ? number.floatValue() : Float.NaN;
    }

    /**
     * The watchers' slots are the fields {@code vars.0} to {@code vars.7}, the owner's {@code ownerVars.0} to
     * {@code ownerVars.7}, after whatever every component declares first; within a channel, by the variables' names.
     */
    private static long watcherSlot(int slot) {
        return fieldBit("vars." + slot);
    }

    private static long ownerSlot(int slot) {
        return fieldBit("ownerVars." + slot);
    }

    private static long fieldBit(String name) {
        var schema = new ScriptComponent().stateSchema();
        for (int i = 0; i < schema.size(); i++) {
            if (schema.field(i).name().equals(name)) {
                return 1L << i;
            }
        }
        throw new IllegalArgumentException(name);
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
        assertEq(helper, "and the chain went on after it", 42f, number(server, "Echo"), EPS);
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

        pair.library().scripts.put(SCRIPT, script(Variant.BASE));
        assertTrue(helper, "the server resolved the saved-over script", server.runner() != null);
        server.updateTick(0.05f); // where the saved graph begins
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
        EsScriptRunner runner = EsScriptRunner.of(script(Variant.BASE));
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

    /**
     * <b>An object of another entity arrives as that entity's object</b>, not the one at the same place in the copy's
     * own tree. While that entity's tree is not there — gone from under it, or not yet there when it arrives — it reads
     * as null, and is filled in, and told, once the tree is back.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anObjectOfAnotherEntityArrivesAsThatEntitysObject(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        StudioEntity third = wearer(helper, 5);
        ESObject thirdElbow = ESEntityRuntime.of(third).instance(MOUNT).root().findByName("Elbow");

        assertTrue(helper, "the server takes the other's elbow", server.writeVariable("Target", thirdElbow));
        send(server, copy, changed(server, server.stateSchema().allMask()));
        assertTrue(helper, "the copy holds that entity's elbow", copy.runner().variable("Target") == thirdElbow);
        assertEq(helper, "and was told", 1f, number(copy, "TargetNotified"), EPS);

        unmount(third);
        copy.updateTick(0.05f);
        assertTrue(
                helper, "its tree gone, the copy lets go of it", copy.runner().variable("Target") == null);
        assertEq(helper, "untold: nothing was sent", 1f, number(copy, "TargetNotified"), EPS);
        ESObject rebuilt = remount(third);
        copy.updateTick(0.05f);
        assertTrue(helper, "back, it is found again", copy.runner().variable("Target") == rebuilt);
        assertEq(helper, "and told", 2f, number(copy, "TargetNotified"), EPS);

        server.writeVariable("Target", null);
        send(server, copy, changed(server, server.stateSchema().allMask()));
        assertTrue(helper, "cleared, it is cleared", copy.runner().variable("Target") == null);
        server.writeVariable("Target", rebuilt);
        long mask = changed(server, server.stateSchema().allMask());
        byte[] message = message(server, mask);
        unmount(third);
        deliver(copy, mask, message);
        assertTrue(
                helper,
                "arriving while that tree is gone, it is nothing",
                copy.runner().variable("Target") == null);
        assertEq(helper, "and untold: nothing changed", 3f, number(copy, "TargetNotified"), EPS);
        ESObject again = remount(third);
        copy.updateTick(0.05f);
        assertTrue(helper, "and is filled in when it is back", copy.runner().variable("Target") == again);
        assertEq(helper, "told", 4f, number(copy, "TargetNotified"), EPS);
        helper.succeed();
    }

    private static void unmount(StudioEntity entity) {
        IESEntity.of(entity).removeESMount(MOUNT);
        ESLevelRuntime.tick(entity);
    }

    /** The mount worn again: a new tree, the same ids. Its elbow. */
    private static ESObject remount(StudioEntity entity) {
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        return ESEntityRuntime.of(entity).instance(MOUNT).root().findByName("Elbow");
    }

    /**
     * <b>A reference whose object is destroyed becomes null on the server, and that is sent</b> — declared, so the
     * audit finds nothing undeclared; until the server's next tick its slot is written as it was, though the object can
     * no longer be named. The copy, which let go of it on its own, is not told again.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReferenceWhoseObjectIsDestroyedBecomesNullAndIsSent(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        StudioEntity third = wearer(helper, 5);
        server.writeVariable(
                "Target", ESEntityRuntime.of(third).instance(MOUNT).root().findByName("Elbow"));
        send(server, copy, changed(server, server.stateSchema().allMask()));
        server.clearStateDirty();

        unmount(third);
        assertEq(
                helper,
                "before the server's next tick its slot reads as it did",
                0L,
                changed(server, server.stateSchema().allMask()));
        server.updateTick(0.05f);
        assertTrue(
                helper,
                "on it the server lets go of the object",
                server.runner().variable("Target") == null);
        assertTrue(helper, "and declares the change", server.isStateDirty());
        long moved = changed(server, server.stateSchema().allMask());
        assertEq(helper, "Target's slot is what moves", watcherSlot(1), moved);
        send(server, copy, moved);
        assertTrue(helper, "the copy holds nothing", copy.runner().variable("Target") == null);
        assertEq(helper, "and is not told again", 1f, number(copy, "TargetNotified"), EPS);
        helper.succeed();
    }

    /**
     * <b>An object the copy's tree does not have yet is filled in when it turns up</b> — unless the server has since
     * sent another value.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anObjectNotInTheCopysTreeYetIsFilledInWhenItTurnsUp(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        ESObject late = new ESObject("Late");
        server.owner().root().addChild(late);

        server.writeVariable("Target", late);
        send(server, copy, changed(server, server.stateSchema().allMask()));
        assertTrue(helper, "the copy has no such object yet", copy.runner().variable("Target") == null);
        assertTrue(helper, "and is not told", Float.isNaN(number(copy, "TargetNotified")));
        ESObject copysLate = late.copy();
        copy.owner().root().addChild(copysLate);
        copy.updateTick(0.05f);
        assertTrue(helper, "once it is there, it is filled in", copy.runner().variable("Target") == copysLate);
        assertEq(helper, "and told", 1f, number(copy, "TargetNotified"), EPS);

        ESObject later = new ESObject("Later");
        server.owner().root().addChild(later);
        server.writeVariable("Target", later);
        send(server, copy, changed(server, server.stateSchema().allMask()));
        assertEq(helper, "pointed at one not there, the copy is told it went", 2f, number(copy, "TargetNotified"), EPS);
        server.writeVariable("Target", null);
        send(server, copy, changed(server, server.stateSchema().allMask()));
        copy.owner().root().addChild(later.copy());
        copy.updateTick(0.05f);
        assertTrue(
                helper,
                "one the server has since cleared is not filled in",
                copy.runner().variable("Target") == null);
        assertEq(helper, "nor told", 2f, number(copy, "TargetNotified"), EPS);
        helper.succeed();
    }

    /**
     * <b>A Set inside a subgraph is the subgraph's</b>: its variables are its own, so a name the script replicates is
     * neither sent nor told.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSetInASubgraphIsNotTheScripts(GameTestHelper helper) {
        ScriptComponent server = pair(helper, SCRIPT).server();
        assertTrue(helper, "the script declares inner", server.callCustomScriptEvent("inner", Map.of()));
        assertEq(helper, "the subgraph ran through", 1f, number(server, "Reached"), EPS);
        assertTrue(helper, "the script's Health is untouched", Float.isNaN(number(server, "Health")));
        assertTrue(helper, "its notify did not run", Float.isNaN(number(server, "Notified")));
        assertEq(
                helper,
                "and no slot moved",
                0L,
                changed(server, server.stateSchema().allMask()));
        helper.succeed();
    }

    /**
     * <b>A copy that starts watching late is sent everything at once, and told each change once</b> — what a client
     * gets when the entity comes into view. A variable still at its default is not a change.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopyThatStartsWatchingLateIsToldEachChangeOnce(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        server.callCustomScriptEvent("heal", Map.of());
        server.callCustomScriptEvent("rename", Map.of());
        server.callCustomScriptEvent("reload", Map.of());
        long everything = server.stateSchema().netMask() | server.stateSchema().ownerMask();

        send(server, copy, everything);
        assertEq(helper, "Health arrived", 42f, number(copy, "Health"), EPS);
        assertEq(helper, "Title arrived", "Boss", copy.runner().variable("Title"));
        assertEq(helper, "Ammo arrived", 30f, number(copy, "Ammo"), EPS);
        assertEq(helper, "Health's notify ran once", 1f, number(copy, "Notified"), EPS);
        assertEq(helper, "Ammo's once", 1f, number(copy, "AmmoNotified"), EPS);
        assertTrue(helper, "Target, never set, was not told", Float.isNaN(number(copy, "TargetNotified")));
        send(server, copy, everything);
        assertEq(helper, "sent again, nothing runs again", 1f, number(copy, "Notified"), EPS);
        helper.succeed();
    }

    /**
     * <b>A copy whose script is briefly gone gets the server's values back with it</b> — the library handing out no
     * script for a moment. The server would not send them again: it has not changed them.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopyWhoseScriptIsBrieflyGoneGetsTheServersValuesBack(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        server.callCustomScriptEvent("heal", Map.of());
        send(server, copy, changed(server, server.stateSchema().allMask()));

        CompoundTag saved = pair.library().scripts.remove(SCRIPT);
        assertTrue(helper, "the copy has no script while it is gone", copy.runner() == null);
        pair.library().scripts.put(SCRIPT, saved);
        assertTrue(helper, "and has it again", copy.runner() != null);
        assertEq(helper, "with the server's Health", 42f, number(copy, "Health"), EPS);
        helper.succeed();
    }

    /**
     * <b>What the server sent outlives the copy's tree changing shape</b>: the instance's own saved value for the
     * variable is not put back over it, as the server would not send its value again.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatTheServerSentOutlivesTheTreeChangingShape(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        ESObject serverRoot = server.owner().root();
        ESObject copyRoot = copy.owner().root();
        server.setVariable("Target", serverRoot.findByName("Elbow"));
        copy.setVariable("Target", copyRoot.findByName("Elbow"));
        send(server, copy, changed(server, server.stateSchema().allMask()));

        server.writeVariable("Target", serverRoot);
        send(server, copy, changed(server, server.stateSchema().allMask()));
        assertTrue(helper, "the copy took the server's root", copy.runner().variable("Target") == copyRoot);
        copyRoot.addChild(new ESObject("Extra"));
        copy.updateTick(0.05f);
        assertTrue(
                helper,
                "and keeps it once its tree changed shape",
                copy.runner().variable("Target") == copyRoot);
        helper.succeed();
    }

    /**
     * <b>A variable that changed type is not handed what arrived for the old one</b>: the copy saved over with Health
     * an int keeps its own, and takes the server's back with the version that matches.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVariableThatChangedTypeIsNotHandedTheOldValue(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        server.callCustomScriptEvent("heal", Map.of());
        send(server, copy, changed(server, server.stateSchema().allMask()));

        copy.setScriptRef(INT_SCRIPT);
        assertTrue(helper, "the copy runs the int version", copy.runner() != null);
        assertTrue(helper, "and its Health is its own", Float.isNaN(number(copy, "Health")));
        copy.setScriptRef(SCRIPT);
        assertTrue(helper, "back on the server's version", copy.runner() != null);
        assertEq(helper, "it has the server's Health", 42f, number(copy, "Health"), EPS);
        helper.succeed();
    }

    /** <b>A value this side cannot read leaves the variable as it was</b>, and tells nothing. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aValueThisSideCannotReadLeavesTheVariableAsItWas(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        ESObject copyElbow = copy.owner().root().findByName("Elbow");
        copy.writeVariable("Target", copyElbow);

        server.writeVariable("Target", server.owner().root());
        long mask = changed(server, server.stateSchema().allMask());
        byte[] message = message(server, mask);
        UUID id = server.owner().root().uuid();
        byte[] uuid = ByteBuffer.allocate(16)
                .putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits())
                .array();
        int at = indexOf(message, uuid);
        assertTrue(helper, "the message carries the object's uuid", at > 0);
        message[at - 1] = 0x7F; // the form byte ahead of it: one nobody writes
        deliver(copy, mask, message);
        assertTrue(helper, "the copy kept its own", copy.runner().variable("Target") == copyElbow);
        assertEq(helper, "and was not told", 1f, number(copy, "TargetNotified"), EPS);
        helper.succeed();
    }

    /**
     * <b>Vectors, a rotation, a component and a type only its NBT can carry reach the copy as they were</b>; a vector
     * as its bare floats, not a saved variable's NBT, which spent seventy bytes on three floats every time it moved.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void everyFormOfValueReachesTheCopy(GameTestHelper helper) {
        Pair pair = pair(helper, FORMS_SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        EsScriptRunner runner = server.runner();
        Quaternionf turn = new Quaternionf().rotateY(1f);
        runner.setVariable("Aim", new Vector3f(1.5f, -2f, 3.25f));
        runner.setVariable("Part", server);
        runner.setVariable("Size", new Vector2f(4f, 5f));
        runner.setVariable("Spot", new BlockPos(7, 8, 9));
        runner.setVariable("Tint", new Vector4f(0.1f, 0.2f, 0.3f, 0.4f));
        runner.setVariable("Turn", turn);
        long moved = changed(server, server.stateSchema().allMask());
        assertEq(helper, "each moved its own slot", 0b111111L * watcherSlot(0), moved);
        // a count, the layout's digest, the value's length, its form and twelve bytes of floats
        assertEq(helper, "a Vector3 travels as its three floats", 17, message(server, watcherSlot(0)).length);

        send(server, copy, moved);
        EsScriptRunner got = copy.runner();
        assertEq(helper, "Aim", new Vector3f(1.5f, -2f, 3.25f), got.variable("Aim"));
        assertTrue(helper, "Part is the copy's own component", got.variable("Part") == copy);
        assertEq(helper, "Size", new Vector2f(4f, 5f), got.variable("Size"));
        assertEq(helper, "Spot, through its NBT", new BlockPos(7, 8, 9), got.variable("Spot"));
        assertEq(helper, "Tint", new Vector4f(0.1f, 0.2f, 0.3f, 0.4f), got.variable("Tint"));
        assertEq(helper, "Turn", turn, got.variable("Turn"));
        helper.succeed();
    }

    /**
     * <b>A double vector reaches the copy as its doubles</b>: a place twenty million blocks out, where a float is two
     * blocks apart, arrives to the last digit.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aDoubleVectorTravelsAsItsDoubles(GameTestHelper helper) {
        Pair pair = pair(helper, DOUBLES_SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        EsScriptRunner runner = server.runner();
        Vector3d far = new Vector3d(20_000_000.37, 64.25, -19_999_999.81);
        runner.setVariable("Far", new Vector3d(far));
        runner.setVariable("FarSize", new Vector2d(20_000_000.37, -0.125));
        runner.setVariable("FarTint", new Vector4d(20_000_000.37, 1, 2, 3));
        long moved = changed(server, server.stateSchema().allMask());
        assertEq(helper, "each moved its own slot", 0b111L * watcherSlot(0), moved);
        // a count, the layout's digest, the value's length, its form and twenty-four bytes of doubles
        assertEq(helper, "a double Vector3 travels as its three doubles", 29, message(server, watcherSlot(0)).length);

        send(server, copy, moved);
        EsScriptRunner got = copy.runner();
        assertEq(helper, "Far, to the last digit", far, got.variable("Far"));
        assertEq(helper, "FarSize", new Vector2d(20_000_000.37, -0.125), got.variable("FarSize"));
        assertEq(helper, "FarTint", new Vector4d(20_000_000.37, 1, 2, 3), got.variable("FarTint"));
        helper.succeed();
    }

    /**
     * <b>Java reads a replicated variable whatever its scope, and hears it when the script's On Rep Notify would</b>:
     * Health is not exposed, so no script reaches it, but Java does. A listener hears a Set where it ran, and a copy's
     * the server's value on the tick after it arrived, once; closed, nothing more; it outlives the script resolving
     * again. One on a variable that does not replicate is never told.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void javaReadsAndHearsAReplicatedVariable(GameTestHelper helper) {
        Pair pair = pair(helper, SCRIPT);
        ScriptComponent server = pair.server();
        ScriptComponent copy = pair.copy();
        List<Object> serverHeard = new ArrayList<>();
        List<Object> copyHeard = new ArrayList<>();
        List<Object> localHeard = new ArrayList<>();
        server.onRepNotify("Health", serverHeard::add);
        Subscription listening = copy.onRepNotify("Health", copyHeard::add);
        server.onRepNotify("Local", localHeard::add);

        server.callCustomScriptEvent("heal", Map.of());
        assertEq(helper, "the server's listener heard the Set", "[42.0]", serverHeard.toString());
        receive(server, copy, changed(server, server.stateSchema().allMask()));
        assertEq(helper, "Java reads what arrived", 42f, asFloat(copy.variable("Health")), EPS);
        assertTrue(helper, "where a script's read is held to exposed ones", copy.readVariable("Health") == null);
        assertTrue(helper, "the copy's listener waits for its tick", copyHeard.isEmpty());
        copy.updateTick(0.05f);
        assertEq(helper, "and hears it then", "[42.0]", copyHeard.toString());
        send(server, copy, server.stateSchema().netMask());
        assertEq(helper, "once", 1, copyHeard.size());

        listening.close();
        server.callCustomScriptEvent("wound", Map.of());
        send(server, copy, changed(server, server.stateSchema().allMask()));
        assertEq(helper, "the copy took the next value", 7f, asFloat(copy.variable("Health")), EPS);
        assertEq(helper, "and the closed listener heard nothing of it", 1, copyHeard.size());

        pair.library().scripts.put(SCRIPT, script(Variant.BASE));
        assertTrue(helper, "the server resolved the saved-over script", server.runner() != null);
        server.callCustomScriptEvent("heal", Map.of());
        assertEq(helper, "held until the saved graph begins", "[42.0, 7.0]", serverHeard.toString());
        server.updateTick(0.05f);
        assertEq(helper, "and its listener still hears", "[42.0, 7.0, 42.0]", serverHeard.toString());

        server.callCustomScriptEvent("local", Map.of());
        assertTrue(helper, "a variable that does not replicate is never heard", localHeard.isEmpty());
        assertTrue(helper, "a name the script does not declare reads as nothing", copy.variable("Nope") == null);
        helper.succeed();
    }

    private static float asFloat(@Nullable Object value) {
        return value instanceof Number number ? number.floatValue() : Float.NaN;
    }

    private static int indexOf(byte[] in, byte[] part) {
        for (int i = 0; i + part.length <= in.length; i++) {
            if (Arrays.equals(in, i, i + part.length, part, 0, part.length)) {
                return i;
            }
        }
        return -1;
    }

    // ---- the scripts ----

    private enum Variant {
        BASE,
        /** Armor, a watched variable that sorts first and so moves every watcher slot. */
        ARMOR,
        INT_HEALTH
    }

    /**
     * Health (float), Target (object, exposed) and Title (text) to every watcher; Ammo (int) to the owner; Local not
     * at all. Custom events set each, {@code heal} going on to copy Health into Echo; an On Rep Notify per variable
     * counts its runs; {@code inner} calls a subgraph that sets a Health of its own, then sets Reached.
     */
    private static CompoundTag script(Variant variant) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        VariableDeclarationModelBase health = variant == Variant.INT_HEALTH
                ? variable(model, "Health", int.class, 0, VariableReplication.WATCHERS)
                : variable(model, "Health", float.class, 0f, VariableReplication.WATCHERS);
        VariableDeclarationModelBase target =
                variable(model, "Target", ESObject.class, null, VariableReplication.WATCHERS);
        target.setScope(VariableScope.EXPOSED);
        variable(model, "Title", String.class, "", VariableReplication.WATCHERS);
        VariableDeclarationModelBase ammo = variable(model, "Ammo", int.class, 0, VariableReplication.OWNER);
        VariableDeclarationModelBase local = variable(model, "Local", float.class, 0f, VariableReplication.NONE);
        if (variant == Variant.ARMOR) {
            variable(model, "Armor", float.class, 0f, VariableReplication.WATCHERS);
        }

        boolean whole = variant == Variant.INT_HEALTH;
        NodeModel heal = setter(model, "heal", "Health", whole ? (Object) 42 : (Object) 42f, 0);
        if (!whole) {
            echo(model, heal, health, "Echo", 0);
        }
        setter(model, "wound", "Health", whole ? (Object) 7 : (Object) 7f, 1);
        setter(model, "rename", "Title", "Boss", 2);
        setter(model, "reload", "Ammo", 30, 3);
        setter(model, "local", "Local", 1f, 4);

        counter(model, health, "Notified", 5);
        counter(model, ammo, "AmmoNotified", 6);
        counter(model, local, "LocalNotified", 7);
        counter(model, target, "TargetNotified", 8);
        subgraphSetter(model, "inner", 9);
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

    /** One watched variable of each form that is neither a number nor a text, by name: Aim, Part, Size, Spot, Tint, Turn. */
    private static CompoundTag formsScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        variable(model, "Aim", Vector3f.class, null, VariableReplication.WATCHERS);
        variable(model, "Part", ESComponent.class, null, VariableReplication.WATCHERS);
        variable(model, "Size", Vector2f.class, null, VariableReplication.WATCHERS);
        variable(model, "Spot", BlockPos.class, null, VariableReplication.WATCHERS);
        variable(model, "Tint", Vector4f.class, null, VariableReplication.WATCHERS);
        variable(model, "Turn", Quaternionf.class, null, VariableReplication.WATCHERS);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** One watched double vector of each width: Far, FarSize, FarTint. */
    private static CompoundTag doublesScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        variable(model, "Far", Vector3d.class, null, VariableReplication.WATCHERS);
        variable(model, "FarSize", Vector2d.class, null, VariableReplication.WATCHERS);
        variable(model, "FarTint", Vector4d.class, null, VariableReplication.WATCHERS);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static VariableDeclarationModelBase variable(
            CustomGraphModelImpl model, String name, Type type, @Nullable Object initial, VariableReplication to) {
        var declaration = (VariableDeclarationModelBase) model.createVariable(name, type, initial, VariableKind.LOCAL);
        EsScriptVariableDeclarationModel.setReplication(declaration, to);
        return declaration;
    }

    /** {@code Custom Script Event event → Set variable = value}; the Set. */
    private static NodeModel setter(CustomGraphModelImpl model, String event, String variable, Object value, int row) {
        NodeModel entry =
                GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, row * 200));
        GraphAuthoring.setOption(entry, "name", event);
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(300, row * 200));
        GraphAuthoring.setOption(set, "varName", variable);
        GraphAuthoring.setInputConstant(set, "value", value);
        GraphAuthoring.wire(model, entry, "next", set, "trigger");
        return set;
    }

    /** {@code after → Set copy = source}, a plain float. */
    private static void echo(
            CustomGraphModelImpl model, NodeModel after, VariableDeclarationModelBase source, String copy, int row) {
        variable(model, copy, float.class, 0f, VariableReplication.NONE);
        var read = model.createVariableNode(source, new Vector2f(450, row * 200 + 100), null, null);
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, row * 200));
        GraphAuthoring.setOption(set, "varName", copy);
        model.createWire(GraphAuthoring.port(set, "value", true), read.getOutputPort());
        GraphAuthoring.wire(model, after, "next", set, "trigger");
    }

    /** {@code Custom Script Event event → subgraph [a local Health; Set Health = 99] → Set Reached = 1}. */
    private static void subgraphSetter(CustomGraphModelImpl model, String event, int row) {
        CustomGraphModelImpl inner = model.createLocalSubgraphInstance();
        model.addLocalSubgraph(inner);
        var execIn = (VariableDeclarationModelBase)
                inner.createVariable("execIn", TypeHandles.EXECUTION_FLOW, null, VariableKind.INPUT);
        var execOut = (VariableDeclarationModelBase)
                inner.createVariable("execOut", TypeHandles.EXECUTION_FLOW, null, VariableKind.OUTPUT);
        inner.createVariable("Health", float.class, 0f, VariableKind.LOCAL);
        var enter = inner.createVariableNode(execIn, new Vector2f(0, 0), null, null);
        var leave = inner.createVariableNode(execOut, new Vector2f(400, 0), null, null);
        NodeModel innerSet = GraphAuthoring.addNode(inner, SetVarNode.class, new Vector2f(200, 0));
        GraphAuthoring.setOption(innerSet, "varName", "Health");
        GraphAuthoring.setInputConstant(innerSet, "value", 99f);
        inner.createWire(GraphAuthoring.port(innerSet, "trigger", true), enter.getOutputPort());
        inner.createWire(leave.getInputPort(), GraphAuthoring.port(innerSet, "next", false));

        SubgraphNodeModel call = model.createNodeWithType(
                SubgraphNodeModel.class,
                event,
                new Vector2f(300, row * 200),
                null,
                n -> n.setLocalSubgraph(inner),
                SpawnFlags.DEFAULT);
        call.defineNode();
        NodeModel entry =
                GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, row * 200));
        GraphAuthoring.setOption(entry, "name", event);
        model.createWire(
                call.getInputsById().get(execIn.getUid().toString()), GraphAuthoring.port(entry, "next", false));
        variable(model, "Reached", float.class, 0f, VariableReplication.NONE);
        NodeModel reached = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, row * 200));
        GraphAuthoring.setOption(reached, "varName", "Reached");
        GraphAuthoring.setInputConstant(reached, "value", 1f);
        model.createWire(
                GraphAuthoring.port(reached, "trigger", true),
                call.getOutputsById().get(execOut.getUid().toString()));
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
