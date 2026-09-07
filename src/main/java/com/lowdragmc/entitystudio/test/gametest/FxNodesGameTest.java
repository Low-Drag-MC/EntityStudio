package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsFxNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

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
 * The FX nodes off the server: they run, they answer "nothing here draws", and nothing breaks —
 * and, with a stand-in {@link FxPlayback} installed as a client would install its own, they hand
 * the playback exactly what the script said and find it back by its tag.
 *
 * <p>The client's real playback is exercised by the editor scenarios ({@code es_fx_player},
 * {@code es_notify_tracks}); what is pinned here is the seam the nodes go through and the split
 * the design promises: a server-side script that plays an effect gets {@code ok = false} and a
 * null handle, not an exception and not a silent half-effect.
 */
@GameTestHolder(EntityStudio.MODID)
public final class FxNodesGameTest {

    private static final String SCRIPT_REF = "estest:fx_nodes";
    private static final String TAG = "swing";

    private FxNodesGameTest() {
    }

    /**
     * Begin Play: Spawn FX(photon:test, tag) → spawned = ok; Play FX → played = ok;
     * Get Tagged FX(tag) → tagged = count; Set FX Float(instance, "emitter", "rate", 0.5) → setOk = ok;
     * Stop FX Instance(instance, force) → Stop All FX.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel spawn = GraphAuthoring.addNode(model, EsFxNodes.SpawnFx.class, new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(spawn, "fx", "photon:test");
        GraphAuthoring.setInputConstant(spawn, "tag", TAG);
        GraphAuthoring.setInputConstant(spawn, "offset", new Vector3f(0f, 1f, 0f));
        GraphAuthoring.wire(model, begin, "next", spawn, "trigger");
        NodeModel spawned = setFrom(model, "spawned", spawn, "ok", 600, 0);
        GraphAuthoring.wire(model, spawn, "next", spawned, "trigger");

        NodeModel play = GraphAuthoring.addNode(model, EsFxNodes.PlayFx.class, new Vector2f(900, 0));
        GraphAuthoring.wire(model, spawned, "next", play, "trigger");
        NodeModel played = setFrom(model, "played", play, "ok", 1200, 0);
        GraphAuthoring.wire(model, play, "next", played, "trigger");

        NodeModel tagged = GraphAuthoring.addNode(model, EsFxNodes.GetTaggedFx.class, new Vector2f(1500, 200));
        GraphAuthoring.setInputConstant(tagged, "tag", TAG);
        NodeModel taggedCount = setFrom(model, "tagged", tagged, "count", 1500, 0);
        GraphAuthoring.wire(model, played, "next", taggedCount, "trigger");

        NodeModel set = GraphAuthoring.addNode(model, EsFxNodes.SetFxFloat.class, new Vector2f(1800, 0));
        GraphAuthoring.wire(model, spawn, "instance", set, "instance");
        GraphAuthoring.setInputConstant(set, "object", "emitter");
        GraphAuthoring.setInputConstant(set, "path", "rate");
        GraphAuthoring.setInputConstant(set, "value", 0.5f);
        GraphAuthoring.wire(model, taggedCount, "next", set, "trigger");
        NodeModel setOk = setFrom(model, "setOk", set, "ok", 2100, 0);
        GraphAuthoring.wire(model, set, "next", setOk, "trigger");

        NodeModel stop = GraphAuthoring.addNode(model, EsFxNodes.StopFxInstance.class, new Vector2f(2400, 0));
        GraphAuthoring.wire(model, spawn, "instance", stop, "instance");
        GraphAuthoring.setInputConstant(stop, "force", true);
        GraphAuthoring.wire(model, setOk, "next", stop, "trigger");
        NodeModel stopAll = GraphAuthoring.addNode(model, EsFxNodes.StopAllFx.class, new Vector2f(2700, 0));
        GraphAuthoring.wire(model, stop, "next", stopAll, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from, String port,
                                     float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    private static EsScriptRunner runScript(GameTestHelper helper) {
        CompoundTag script = script();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(pig, clipBlueprint("idle"),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);
        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }
        EsScriptRunner runner = scripted.runner();
        assertTrue(helper, "the script ran", runner != null);
        return runner;
    }

    /** The shape a dedicated server has: no playback installed, so every FX node answers "nothing". */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerRunsTheFxNodesAndDrawsNothing(GameTestHelper helper) {
        FxPlayback before = FxPlaybacks.current();
        FxPlaybacks.install(null);
        try {
            EsScriptRunner runner = runScript(helper);
            assertEq(helper, "Spawn FX handed back nothing", false, runner.variable("spawned"));
            assertEq(helper, "Play FX found no FX Player — a server has an UnknownComponent there", false, runner.variable("played"));
            assertEq(helper, "nothing is tagged", 0, runner.variable("tagged"));
            assertEq(helper, "and a slot on nothing takes no value", false, runner.variable("setOk"));
            assertTrue(helper, "and the script never gave up", !runner.hasFailed());
        } finally {
            FxPlaybacks.install(before);
        }
        helper.succeed();
    }

    /** The seam itself: a playback installed, the nodes hand it what the script said and find the result back. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withAPlaybackInstalledTheNodesSpawnFindAndStop(GameTestHelper helper) {
        FxPlayback before = FxPlaybacks.current();
        Recording playback = new Recording();
        FxPlaybacks.install(playback);
        try {
            EsScriptRunner runner = runScript(helper);
            assertEq(helper, "Spawn FX spawned", true, runner.variable("spawned"));
            assertEq(helper, "with the fx, the tag and the offset the script gave", "photon:test|" + TAG + "|(0,1,0)|attached",
                    playback.spawned);
            assertEq(helper, "at the script's owner, since no target was wired", true, playback.spawnedAtOwner);
            assertEq(helper, "Play FX still finds no FX Player: that component is not on this side", false, runner.variable("played"));
            assertEq(helper, "Get Tagged FX found the one it spawned", 1, runner.variable("tagged"));
            assertEq(helper, "Set FX Float reached the handle", true, runner.variable("setOk"));
            assertEq(helper, "with the object, the path and the value", "emitter|rate|0.5", playback.handle.set);
            assertEq(helper, "Stop FX Instance stopped it, dropping what was in the air", "force", playback.handle.stopped);
            assertEq(helper, "and Stop All FX went to the body", "drain", playback.stoppedAll);
            assertTrue(helper, "the script never gave up", !runner.hasFailed());
        } finally {
            FxPlaybacks.install(before);
        }
        helper.succeed();
    }

    /** A handle that remembers what was done to it. */
    private static final class Handle implements FxHandle {
        String stopped = "";
        String set = "";
        boolean alive = true;

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public void stop(boolean force) {
            stopped = force ? "force" : "drain";
            alive = false;
        }

        @Override
        public void restart() {
            alive = true;
        }

        @Override
        public int durationTicks() {
            return 50;
        }

        @Override
        public boolean set(String object, String path, Object value) {
            set = object + "|" + path + "|" + value;
            return true;
        }

        @Override
        public boolean clear(String object, String path) {
            return true;
        }
    }

    /** A playback that remembers what the nodes asked of it, and keeps the one handle it hands out. */
    private static final class Recording implements FxPlayback {
        final Handle handle = new Handle();
        String spawned = "";
        boolean spawnedAtOwner;
        String stoppedAll = "";
        @Nullable
        PrefabInstance tree;

        @Override
        public FxHandle spawnAt(ESObject object, String fx, boolean attached, Vector3f offset,
                                Vector3f rotationDegrees, Vector3f scale, String tag) {
            spawned = fx + "|" + tag + "|(" + (int) offset.x + "," + (int) offset.y + "," + (int) offset.z + ")|"
                    + (attached ? "attached" : "loose");
            spawnedAtOwner = object.getComponent(ScriptComponent.class) != null;
            tree = object.tree();
            return handle;
        }

        @Override
        public FxHandle spawnAtBone(ESObject body, String bone, String fx, boolean attached, Vector3f offset,
                                    Vector3f rotationDegrees, Vector3f scale, String tag) {
            spawned = "bone:" + bone;
            return handle;
        }

        @Override
        public List<FxHandle> ofNotify(PrefabInstance tree, String label) {
            return List.of();
        }

        @Override
        public List<FxHandle> ofTag(PrefabInstance tree, String tag) {
            List<FxHandle> found = new ArrayList<>();
            if (tree == this.tree && TAG.equals(tag) && handle.alive) {
                found.add(handle);
            }
            return found;
        }

        @Override
        public FxHandle ofComponent(ESComponent component) {
            return null;
        }

        @Override
        public void stopAll(PrefabInstance tree, boolean force) {
            stoppedAll = force ? "force" : "drain";
        }
    }
}
