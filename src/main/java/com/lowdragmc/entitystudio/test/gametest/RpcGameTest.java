package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>Remote calls, on the one side a GameTest has</b> (doc 24 §6): a Java component's declared
 * calls and a script's entry nodes, routed by kind, authorised by who sent them, addressed by the
 * runtime's rpc slots. The message is fed back through the receive paths on the same process, so
 * the codec and the addressing are exercised; the other two copies — the client that owns the
 * entity and the one that only watches — are {@code es_mp_script_rpc}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RpcGameTest {

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "rpc");
    private static final String MOUNT = "body";
    private static final String SCRIPT_REF = "estest:rpc_script";

    private RpcGameTest() {
    }

    // ---- a Java component with three calls ----

    static final class PingComponent extends ESComponent {

        static final String TYPE = "es_test:ping";
        static final List<String> CALLS = new ArrayList<>();

        int lastInt;
        boolean allow = true;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
            builder.as(PingComponent.class)
                    .server("ping", RpcArgs.of(RpcArgType.INT), (self, args, call) -> {
                        self.lastInt = (Integer) args[0];
                        CALLS.add("ping:" + args[0] + ":" + (call.local() ? "local" : "remote"));
                    }, (self, args, call) -> self.allow)
                    .client("pong", RpcArgs.of(RpcArgType.STRING),
                            (self, args, call) -> CALLS.add("pong:" + args[0]))
                    .multicast("shout", RpcArgs.of(RpcArgType.STRING, RpcArgType.VEC3), (self, args, call) ->
                            CALLS.add("shout:" + args[0] + ":" + ((Vector3f) args[1]).x
                                    + ":" + (call.local() ? "local" : "remote")));
        }
    }

    private record Library(@Nullable CompoundTag script) implements PrefabAssets.Resolver {

        @Nullable
        @Override
        public ESObject prefabTemplate(ResourceLocation ref) {
            if (!PREFAB.equals(ref)) {
                return null;
            }
            ESObject root = new ESObject("Root");
            root.addComponent(new PingComponent());
            if (script != null) {
                ScriptComponent component = new ScriptComponent();
                component.setScriptRef(SCRIPT_REF);
                root.addComponent(component);
            }
            return root;
        }

        @Nullable
        @Override
        public CompoundTag script(String ref) {
            return SCRIPT_REF.equals(ref) ? script : null;
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
            return null;
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
            return null;
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.clip.Clip clip(String ref) {
            return null;
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
            return null;
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintIr(String ref) {
            return null;
        }

        @Nullable
        @Override
        public CompoundTag blueprintEventGraph(String ref) {
            return null;
        }
    }

    private static StudioEntity mounted(GameTestHelper helper, @Nullable CompoundTag script) {
        ESComponents.register(ESComponentType.of(PingComponent.TYPE, PingComponent::new));
        PingComponent.CALLS.clear();
        ESRpc.forgetWarnings();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        PrefabAssets.installServer(new Library(script));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        return entity;
    }

    private static PingComponent pingOf(GameTestHelper helper, StudioEntity entity) {
        PingComponent ping = ESEntityRuntime.find(entity, PingComponent.class);
        assertTrue(helper, "the tree built the ping component", ping != null);
        return ping;
    }

    // ---- tests: the Java side ----

    /** A server call made on the server runs at once, locally, and the component has an rpc slot. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerCallOnTheServerRunsAtOnce(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        assertTrue(helper, "the component declares calls", ping.hasRpcs());
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        assertTrue(helper, "and holds an rpc slot on its entity", runtime.rpcSlotOf(ping) == 0);
        assertTrue(helper, "the call ran", ping.rpc("ping", 7));
        assertEq(helper, "with its argument", 7, ping.lastInt);
        assertEq(helper, "as a local call", List.of("ping:7:local"), PingComponent.CALLS);
        assertTrue(helper, "an unknown name is refused", !ping.rpc("nope"));
        helper.succeed();
    }

    /** A multicast runs on the server, and its message decodes back to the same call on a receiver. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMulticastRunsLocallyAndItsMessageDecodesToTheSameCall(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        assertTrue(helper, "the multicast ran", ping.rpc("shout", "hi", new Vector3f(1, 2, 3)));
        assertEq(helper, "locally, first", List.of("shout:hi:1.0:local"), PingComponent.CALLS);

        byte[] message = ESRpc.encode(ping, ping.rpcSchema().indexOf("shout"), new Object[]{"hi", new Vector3f(1, 2, 3)});
        assertTrue(helper, "the call encodes", message != null);
        ESRpc.receiveOnClient(message, helper.getLevel());
        assertEq(helper, "and a receiver runs the same handler with the same arguments, as remote",
                List.of("shout:hi:1.0:local", "shout:hi:1.0:remote"), PingComponent.CALLS);
        helper.succeed();
    }

    /**
     * A server call is accepted only from the player the entity <b>is</b>. A mock player is not this
     * entity, so the message is dropped before any handler sees it.
     */
    @GameTest(template = "empty", batch = "esMockPlayer")
    @PrefixGameTestTemplate(false)
    public static void aServerCallFromAnotherPlayerIsRejected(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        byte[] message = ESRpc.encode(ping, ping.rpcSchema().indexOf("ping"), new Object[]{3});
        var stranger = helper.makeMockServerPlayerInLevel();
        try {
            ESRpc.receiveOnServer(message, stranger);
            assertTrue(helper, "nothing ran: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
            assertEq(helper, "and the argument never landed", 0, ping.lastInt);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(stranger);
        }
        helper.succeed();
    }

    /**
     * A call that lands before this side has built the entity's tree <b>waits for it</b>.
     *
     * <p>⚠️ The case the multi-process suite kept losing a call to, about one run in three: packets
     * are handled before the entity tick, and the tree a call addresses is built by that tick. Both
     * sides build their own from the replicated mount list, so a client whose tick lands first runs
     * its Begin Play and calls the server before the server has anywhere to put it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallThatArrivesBeforeTheTreeWaitsForItRatherThanVanishing(GameTestHelper helper) {
        // one that has ticked, only to borrow the addressing from: the same prefab gives the same shape
        StudioEntity ready = mounted(helper, null);
        PingComponent ping = pingOf(helper, ready);
        ESEntityRuntime runtime = ESEntityRuntime.of(ready);
        short shape = runtime.rpcShapeHash();
        int slot = runtime.rpcSlotOf(ping);
        int index = ping.rpcSchema().indexOf("shout");

        StudioEntity fresh = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        IESEntity.of(fresh).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        assertTrue(helper, "no tree yet: this entity has not ticked", ESEntityRuntime.of(fresh) == null);
        PingComponent.CALLS.clear();

        ESStateBytes out = new ESStateBytes();
        out.varInt(fresh.getId());
        out.i16(shape);
        out.varInt(slot);
        out.varInt(index);
        ping.rpcSchema().byName("shout").args().write(out, new Object[]{"waited", new Vector3f()});
        ESRpc.receiveOnClient(out.toByteArray(), helper.getLevel());
        assertTrue(helper, "nothing ran yet, and nothing was lost either: " + PingComponent.CALLS,
                PingComponent.CALLS.isEmpty());

        ESLevelRuntime.tick(fresh);
        assertTrue(helper, "the tick built the tree and the call ran on it: " + PingComponent.CALLS,
                PingComponent.CALLS.stream().anyMatch(line -> line.startsWith("shout:waited")));
        helper.succeed();
    }

    /** A message from a copy whose rpc shape differs is dropped, not delivered to whatever is at that slot. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMessageWithAnotherShapeIsDropped(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        ESStateBytes out = new ESStateBytes();
        out.varInt(entity.getId());
        out.i16(runtime.rpcShapeHash() + 1);
        out.varInt(runtime.rpcSlotOf(ping));
        out.varInt(ping.rpcSchema().indexOf("shout"));
        ping.rpcSchema().byName("shout").args().write(out, new Object[]{"x", new Vector3f()});
        ESRpc.receiveOnClient(out.toByteArray(), helper.getLevel());
        assertTrue(helper, "nothing ran: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
        helper.succeed();
    }

    /** A client call on an entity that is not a player has no client to go to. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientCallOnANonPlayerIsDropped(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        assertTrue(helper, "dropped", !ping.rpc("pong", "x"));
        assertTrue(helper, "and not run here either", PingComponent.CALLS.isEmpty());
        helper.succeed();
    }

    /** A validator that says no drops the call — with a log line, without disconnecting anybody. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aValidatorThatSaysNoDropsTheCall(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        ping.allow = false;
        assertTrue(helper, "refused", !ping.rpc("ping", 9));
        assertTrue(helper, "the handler never ran", PingComponent.CALLS.isEmpty());
        ping.allow = true;
        assertTrue(helper, "and the same call goes through once allowed", ping.rpc("ping", 9));
        assertEq(helper, "argument", 9, ping.lastInt);
        helper.succeed();
    }

    // ---- tests: the script side ----

    /**
     * {@code Begin Play -> Call Server RPC "hello"}; {@code Server RPC "hello" -> got = args, local = local}.
     * The call node feeds the entry through the component's own table.
     */
    private static CompoundTag rpcScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel call = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(300, 0));
        GraphAuthoring.setOption(call, "name", "hello");
        GraphAuthoring.wire(model, begin, "next", call, "trigger");
        NodeModel sent = setFrom(model, "sent", call, "sent", 600, 0);
        GraphAuthoring.wire(model, call, "next", sent, "trigger");
        // ⚠️ AFTER the call: the call ran the rpc entry on this same runner, and the nodes that
        // follow must still see the run's context — a nested run used to wipe it, so `ok` read false
        NodeModel hostAfter = GraphAuthoring.addNode(model, EsScriptNodes.GetHostEntity.class, new Vector2f(800, 100));
        NodeModel after = setFrom(model, "after", hostAfter, "ok", 900, 0);
        GraphAuthoring.wire(model, sent, "next", after, "trigger");

        NodeModel entry = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 300));
        GraphAuthoring.setOption(entry, "name", "hello");
        NodeModel got = setFrom(model, "got", entry, "args", 300, 300);
        GraphAuthoring.wire(model, entry, "next", got, "trigger");
        NodeModel local = setFrom(model, "local", entry, "local", 600, 300);
        GraphAuthoring.wire(model, got, "next", local, "trigger");

        NodeModel shout = GraphAuthoring.addNode(model, EsScriptNodes.MulticastRpc.class, new Vector2f(0, 600));
        GraphAuthoring.setOption(shout, "name", "shout");
        NodeModel shouted = setFrom(model, "shouted", shout, "args", 300, 600);
        GraphAuthoring.wire(model, shout, "next", shouted, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from, String port,
                                     float x, float y) {
        NodeModel set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptsEntriesAreItsCallsAndACallNodeReachesThem(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, rpcScript());
        ScriptComponent script = ESEntityRuntime.find(entity, ScriptComponent.class);
        assertTrue(helper, "the tree built the script component", script != null);
        EsScriptRunner runner = script.runner();
        assertTrue(helper, "and its script resolved", runner != null);

        ESRpcSchema<ESComponent> table = script.rpcSchema();
        assertEq(helper, "two entries, by name", 2, table.size());
        assertEq(helper, "hello first", 0, table.indexOf("hello"));
        assertEq(helper, "of the server kind", RpcKind.SERVER, table.get(0).kind());
        assertEq(helper, "shout second", 1, table.indexOf("shout"));
        assertEq(helper, "a multicast", RpcKind.MULTICAST, table.get(1).kind());

        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        assertTrue(helper, "the script has an rpc slot after the ping component: " + runtime.rpcSlots(),
                runtime.rpcSlotOf(script) == 1);

        // Begin Play ran on enable, called "hello" on the server — which runs at once — and the
        // entry recorded what it was given
        assertEq(helper, "the call node reported it ran", true, runner.variable("sent"));
        assertTrue(helper, "the entry got a compound", runner.variable("got") instanceof CompoundTag);
        assertEq(helper, "as a local call", true, runner.variable("local"));
        assertEq(helper, "and the nodes after the call node still saw the run's context",
                true, runner.variable("after"));

        CompoundTag args = new CompoundTag();
        args.putString("who", "test");
        assertTrue(helper, "a multicast from Java on the script's table runs its entry",
                script.callRpc("shout", RpcKind.MULTICAST, args));
        assertTrue(helper, "with the arguments",
                runner.variable("shouted") instanceof CompoundTag t && "test".equals(t.getString("who")));
        assertTrue(helper, "and a call of the wrong kind is refused",
                !script.callRpc("shout", RpcKind.SERVER, args));
        assertTrue(helper, "as is a name the script does not declare",
                !script.callRpc("nope", RpcKind.SERVER, args));

        // a switched-off script keeps its slot (the table is the graph's) but its entries are silent
        script.setEnabled(false);
        CompoundTag later = new CompoundTag();
        later.putString("who", "nobody home");
        script.callRpc("shout", RpcKind.MULTICAST, later);
        assertTrue(helper, "a switched-off script's entry did not run",
                runner.variable("shouted") instanceof CompoundTag t && "test".equals(t.getString("who")));
        script.setEnabled(true);
        script.callRpc("shout", RpcKind.MULTICAST, later);
        assertTrue(helper, "switched back on, it runs again",
                runner.variable("shouted") instanceof CompoundTag t && "nobody home".equals(t.getString("who")));
        helper.succeed();
    }
}
