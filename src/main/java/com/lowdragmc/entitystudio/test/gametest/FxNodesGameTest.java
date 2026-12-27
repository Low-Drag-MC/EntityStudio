package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.list.ListSizeNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * The FX nodes off the server: they run, they answer "nothing here draws", and nothing breaks —
 * and, with a stand-in {@link FxPlayback} installed as a client would install its own, they hand
 * the playback exactly what the script said and find it back by its tag.
 *
 * <p>What is pinned here is the seam the nodes go through and the split the design promises: a server-side script that
 * plays an effect gets a null handle, not an exception and not a silent half-effect.
 */
@GameTestHolder(EntityStudio.MODID)
public final class FxNodesGameTest {

    private static final String SCRIPT_REF = "estest:fx_nodes";
    private static final String TAG = "swing";

    /**
     * What the script tells {@code Spawn FX} to place the effect with. None of it is a default and none of it survives
     * being truncated to an int: a node that dropped the fraction, forgot the rotation or forgot the scale would be
     * caught by exactly one of these numbers.
     */
    private static final Vector3f OFFSET = new Vector3f(0.25f, 1.5f, -0.5f);

    private static final Vector3f ROTATION = new Vector3f(0f, 90f, 0f);
    private static final Vector3f SCALE = new Vector3f(2f, 2f, 2f);
    private static final String PLACED = "(0.25,1.5,-0.5) r(0.0,90.0,0.0) s(2.0,2.0,2.0)";

    private FxNodesGameTest() {}

    /**
     * Begin Play: Spawn FX(photon:test, bone, tag) → spawned = its playback is not null; Play FX; Get Tagged FX(tag)
     * → tagged = how many; Set FX Float(playback, "emitter", "rate", 0.5) → setOk; Stop FX Instance(playback, force)
     * → Stop All FX. Every body pin unwired: the script's own object.
     *
     * @param bone empty for the {@code spawnAt} branch, a name for the {@code spawnAtBone} one
     */
    private static CompoundTag script(String bone) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel spawn = GraphAuthoring.addFunction(model, FxPlaybacks.class, "spawnFX", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(spawn, "fx", "photon:test");
        GraphAuthoring.setInputConstant(spawn, "tag", TAG);
        GraphAuthoring.setInputConstant(spawn, "bone", bone);
        GraphAuthoring.setInputConstant(spawn, "offset", new Vector3f(OFFSET));
        GraphAuthoring.setInputConstant(spawn, "rotation", new Vector3f(ROTATION));
        GraphAuthoring.setInputConstant(spawn, "scale", new Vector3f(SCALE));
        GraphAuthoring.wire(model, begin, "next", spawn, "trigger");
        // a function has no ok of its own, as Unreal's have none: its result, asked whether there is one
        NodeModel some = GraphAuthoring.addNode(model, NotNullNode.class, new Vector2f(600, 200));
        GraphAuthoring.wire(model, spawn, MemberNodes.RESULT, some, "in");
        NodeModel spawned = setFrom(model, "spawned", some, "out", 600, 0);
        GraphAuthoring.wire(model, spawn, "next", spawned, "trigger");

        NodeModel play = GraphAuthoring.addFunction(model, FxPlayer.class, "playFX", new Vector2f(900, 0));
        GraphAuthoring.wire(model, spawned, "next", play, "trigger");

        NodeModel tagged = GraphAuthoring.addFunction(model, FxPlaybacks.class, "getTaggedFX", new Vector2f(1200, 200));
        GraphAuthoring.setInputConstant(tagged, "tag", TAG);
        NodeModel howMany = GraphAuthoring.addNode(model, ListSizeNode.class, new Vector2f(1500, 200));
        GraphAuthoring.wire(model, tagged, MemberNodes.RESULT, howMany, "list");
        NodeModel taggedCount = setFrom(model, "tagged", howMany, "size", 1500, 0);
        GraphAuthoring.wire(model, play, "next", taggedCount, "trigger");

        NodeModel set = GraphAuthoring.addFunction(model, FxHandle.class, "setFXFloat", new Vector2f(1800, 0));
        GraphAuthoring.wire(model, spawn, MemberNodes.RESULT, set, ScriptTargets.PORT);
        GraphAuthoring.setInputConstant(set, "object", "emitter");
        GraphAuthoring.setInputConstant(set, "path", "rate");
        GraphAuthoring.setInputConstant(set, "value", 0.5f);
        GraphAuthoring.wire(model, taggedCount, "next", set, "trigger");
        NodeModel setOk = setFrom(model, "setOk", set, MemberNodes.RESULT, 2100, 0);
        GraphAuthoring.wire(model, set, "next", setOk, "trigger");

        // a colour past 1, so the intensity has to travel too
        NodeModel color = GraphAuthoring.addFunction(model, FxHandle.class, "setFXColor", new Vector2f(2250, 0));
        GraphAuthoring.wire(model, spawn, MemberNodes.RESULT, color, ScriptTargets.PORT);
        GraphAuthoring.setInputConstant(color, "object", "emitter");
        GraphAuthoring.setInputConstant(color, "path", "color");
        GraphAuthoring.setInputConstant(color, "value", new HDRColor(1f, 0.5f, 0.25f, 0.75f, 2f));
        GraphAuthoring.wire(model, setOk, "next", color, "trigger");

        // the body pin unwired: the script's own object, whose pose the copy takes
        NodeModel pose = GraphAuthoring.addFunction(model, FxHandle.class, "copyPoseToFX", new Vector2f(2300, 0));
        GraphAuthoring.wire(model, spawn, MemberNodes.RESULT, pose, ScriptTargets.PORT);
        GraphAuthoring.setInputConstant(pose, "emitter", "Frozen pose");
        GraphAuthoring.wire(model, color, "next", pose, "trigger");
        NodeModel posedOk = setFrom(model, "posedOk", pose, MemberNodes.RESULT, 2350, 0);
        GraphAuthoring.wire(model, pose, "next", posedOk, "trigger");

        NodeModel stop = GraphAuthoring.addFunction(model, FxHandle.class, "stopFXInstance", new Vector2f(2400, 0));
        GraphAuthoring.wire(model, spawn, MemberNodes.RESULT, stop, ScriptTargets.PORT);
        GraphAuthoring.setInputConstant(stop, "force", true);
        GraphAuthoring.wire(model, posedOk, "next", stop, "trigger");
        NodeModel stopAll = GraphAuthoring.addFunction(model, FxPlaybacks.class, "stopAllFX", new Vector2f(2700, 0));
        GraphAuthoring.wire(model, stop, "next", stopAll, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** The script component the graph is running on — its {@code owner()} is what an unwired target means. */
    private static ScriptComponent runScript(GameTestHelper helper, String bone) {
        CompoundTag script = script(bone);
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        var component = giveBlueprint(
                pig,
                clipBlueprint("idle"),
                clipLibrary(
                        ref -> constX("idle", "spine", 1f, 1f, true), ref -> SCRIPT_REF.equals(ref) ? script : null),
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
        assertTrue(helper, "the script ran", scripted.runner() != null);
        return scripted;
    }

    /** The shape a dedicated server has: no playback installed, so every FX node answers "nothing". */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerRunsTheFxNodesAndDrawsNothing(GameTestHelper helper) {
        FxPlayback before = FxPlaybacks.current();
        FxPlaybacks.install(null);
        try {
            ScriptComponent scripted = runScript(helper, "");
            EsScriptRunner runner = scripted.runner();
            assertEq(helper, "Spawn FX handed back nothing", false, runner.variable("spawned"));
            // a server has an UnknownComponent where the FX Player is, and that is normal rather than a mistake
            // the key's format is held positively by ScriptMembersGameTest.theTargetIsWhatIsWiredAndEachReachesAll
            assertTrue(
                    helper,
                    "Play FX found no FX Player, and said nothing about it",
                    !WarnOnce.said("target-no-component:Play FX:" + FxPlayer.class.getSimpleName() + ":"
                            + scripted.owner().name()));
            assertEq(helper, "nothing is tagged", 0, runner.variable("tagged"));
            assertEq(helper, "and a slot on nothing takes no value", false, runner.variable("setOk"));
            assertEq(helper, "nor a pose", false, runner.variable("posedOk"));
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
            ScriptComponent scripted = runScript(helper, "");
            EsScriptRunner runner = scripted.runner();
            assertEq(helper, "Spawn FX spawned", true, runner.variable("spawned"));
            assertEq(
                    helper,
                    "with the fx, the tag and the follow flag the script gave",
                    "photon:test|" + TAG + "|attached",
                    playback.spawned);
            assertEq(helper, "and the offset, the rotation and the scale, to the number", PLACED, playback.placed);
            assertTrue(
                    helper,
                    "at the script's own object, since no target was wired (" + playback.spawnedAt + ")",
                    playback.spawnedAt == scripted.owner());
            assertEq(helper, "Get Tagged FX found the one it spawned", 1, runner.variable("tagged"));
            assertEq(helper, "Set FX Float reached the handle", true, runner.variable("setOk"));
            assertEq(helper, "with the object, the path and the value", "emitter|rate|0.5", playback.handle.set);
            assertEq(
                    helper,
                    "Set FX Color drove the colour slot, the intensity as a fifth channel",
                    "emitter|config.color|[1.0, 0.5, 0.25, 0.75, 2.0]|5",
                    playback.handle.driven);
            assertEq(
                    helper,
                    "Copy Pose To FX reached the handle, with the emitter and the script's own object for the body",
                    "Frozen pose|" + scripted.owner().name(),
                    playback.handle.posed);
            assertEq(helper, "and said it copied", true, runner.variable("posedOk"));
            assertEq(
                    helper,
                    "Stop FX Instance stopped it, dropping what was in the air",
                    "force",
                    playback.handle.stopped);
            assertEq(helper, "and Stop All FX went to the body", "drain", playback.stoppedAll);
            assertTrue(helper, "the script never gave up", !runner.hasFailed());
        } finally {
            FxPlaybacks.install(before);
        }
        helper.succeed();
    }

    /**
     * The other branch of {@code Spawn FX}: a bone name means the pose's bone rather than the
     * object, and it is the node that chooses — the playback is told which one it is being asked
     * for. Left unexercised, {@code spawnAtBone} was a stub nothing in this file could reach.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBoneNameSendsTheSpawnToTheBoneBranch(GameTestHelper helper) {
        FxPlayback before = FxPlaybacks.current();
        Recording playback = new Recording();
        FxPlaybacks.install(playback);
        try {
            ScriptComponent scripted = runScript(helper, "spine");
            EsScriptRunner runner = scripted.runner();
            assertEq(helper, "Spawn FX spawned", true, runner.variable("spawned"));
            assertEq(
                    helper,
                    "the bone branch, with the bone the script named",
                    "bone:spine|photon:test|" + TAG + "|attached",
                    playback.spawned);
            assertEq(helper, "placed the same way as the object branch", PLACED, playback.placed);
            assertTrue(
                    helper,
                    "off the script's own object (" + playback.spawnedAt + ")",
                    playback.spawnedAt == scripted.owner());
            assertEq(helper, "and it is found back by its tag like any other", 1, runner.variable("tagged"));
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
        String driven = "";
        boolean alive = true;
        float rate = 1f;
        boolean forcedDeath;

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
        public void setPlayRate(float rate) {
            this.rate = rate;
        }

        @Override
        public void setForcedDeath(boolean forced) {
            forcedDeath = forced;
        }

        @Override
        public void setFirstPerson(FirstPersonEffect shown) {}

        @Override
        public boolean set(String object, String path, Object value) {
            set = object + "|" + path + "|" + value;
            return true;
        }

        @Override
        public boolean drive(String object, String property, float[] values, int channels) {
            // a notify's window drives properties, and owns its own tests; the one script node is Set FX Color
            driven = object + "|" + property + "|" + Arrays.toString(values) + "|" + channels;
            return true;
        }

        @Override
        public boolean clear(String object, String path) {
            return true;
        }

        @Override
        public boolean copyPose(String emitter, @Nullable ESTarget body) {
            ESObject object = body == null ? null : body.targetObject();
            posed = emitter + "|" + (object == null ? "none" : object.name());
            return object != null;
        }

        String posed = "";
    }

    /**
     * A playback that remembers what the nodes asked of it, and keeps the one handle it hands out.
     *
     * <p>The vectors are recorded verbatim. They used to be truncated to int, which made every offset between −1 and 1
     * read as {@code (0,0,0)}: a node that dropped the fraction, or one that handed the playback a zero vector, would
     * have passed.
     */
    private static final class Recording implements FxPlayback {
        final Handle handle = new Handle();
        String spawned = "";
        String placed = "";

        @Nullable
        ESObject spawnedAt;

        String stoppedAll = "";

        @Nullable
        PrefabInstance tree;

        @Override
        public FxHandle spawnAt(
                ESObject object,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            spawned = fx + "|" + tag + "|" + (attached ? "attached" : "loose");
            placed = place(offset, rotationDegrees, scale);
            spawnedAt = object;
            tree = object.tree();
            return handle;
        }

        @Override
        public FxHandle spawnAtBone(
                ESObject body,
                String bone,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            spawned = "bone:" + bone + "|" + fx + "|" + tag + "|" + (attached ? "attached" : "loose");
            placed = place(offset, rotationDegrees, scale);
            spawnedAt = body;
            tree = body.tree();
            return handle;
        }

        @Override
        public FxHandle spawnAbove(
                PrefabInstance tree,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            return handle;
        }

        @Override
        public FxHandle spawnAround(
                PrefabInstance tree,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            return handle;
        }

        @Override
        public FxHandle spawnAtLocation(
                PrefabInstance tree,
                String fx,
                Vec3 position,
                Vector3f normal,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            spawned = "at:" + position + "|" + fx + "|" + tag;
            placed = place(offset, rotationDegrees, scale);
            this.tree = tree;
            return handle;
        }

        private static String place(Vector3f offset, Vector3f rotationDegrees, Vector3f scale) {
            return vec(offset) + " r" + vec(rotationDegrees) + " s" + vec(scale);
        }

        private static String vec(Vector3f v) {
            return "(" + v.x + "," + v.y + "," + v.z + ")";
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
        public void stopAll(PrefabInstance tree, boolean force) {
            stoppedAll = force ? "force" : "drain";
        }
    }
}
