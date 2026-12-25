package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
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
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.rpc.EsRpcArgTypes;
import com.lowdragmc.entitystudio.runtime.rpc.RpcArgHandles;
import com.lowdragmc.entitystudio.runtime.rpc.RpcArgPins;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.RandomIntNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Remote calls, on the one side a GameTest has (doc 24 §6): a Java component's declared calls and a script's entry
 * nodes, routed by kind, authorised by who sent them, addressed by the runtime's rpc keys. The message is fed back
 * through the receive paths in the same process, so the codec and the addressing are exercised; the owning and the
 * watching client are {@code es_mp_script_rpc}'s.
 *
 * <p>What cannot be tested here:
 *
 * <ol>
 *   <li>The multicast's fan-out is never delivered. {@code ESRpc.call} sends to
 *       {@code ESStateSync.recipients(level, host)}; a GameTest level has no players, and a mock player
 *       ({@code helper.makeMockServerPlayerInLevel}) has a connection that negotiated no channels, so
 *       {@code sendToPlayer} would throw "Payload es:rpc may not be sent to the client!" (the same reason a mock
 *       player cannot carry a prefab). Asserted is everything up to the send: the call runs here, reports itself sent,
 *       and its message decodes into the same call on a receiver.</li>
 *   <li>A real client's Server RPC on its own replicated body: mounting a tree on a mock player syncs a data
 *       attachment, which throws on that connection. The gate is "the sender owns the entity"
 *       ({@code ESEntityRuntime.owningPlayer}), so its accepting side is reached through a body a mock player rides
 *       ({@code aServerCallIsAcceptedFromThePlayerDrivingTheBody}).</li>
 * </ol>
 */
@GameTestHolder(EntityStudio.MODID)
public final class RpcGameTest {

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "rpc");
    private static final String MOUNT = "body";
    private static final ResourceLocation WEAPON = ResourceLocation.fromNamespaceAndPath("estest", "rpc_weapon");
    /** The same tree as {@link #WEAPON} under another name. */
    private static final ResourceLocation OTHER_WEAPON =
            ResourceLocation.fromNamespaceAndPath("estest", "rpc_other_weapon");

    private static final String WEAPON_MOUNT = "mainhand";
    private static final String SCRIPT_REF = "estest:rpc_script";
    /** Tests that touch what every body in the level shares: its reload, and the age of what is held for it. */
    private static final String ALONE = "esRpcAlone";

    private RpcGameTest() {}

    // ---- a Java component with three calls ----

    static final class PingComponent extends ESComponent {

        static final String TYPE = "es_test:ping";
        static final List<String> CALLS = new ArrayList<>();

        int lastInt;

        @Nullable
        String lastPong;

        boolean allow = true;
        /** Makes the multicast's own handler blow up, without touching its validator. */
        boolean shoutThrows;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
            builder.as(PingComponent.class)
                    .server(
                            "ping",
                            RpcArgs.of(RpcArgTypes.INT),
                            (self, args, call) -> {
                                self.lastInt = (Integer) args[0];
                                CALLS.add("ping:" + args[0] + ":" + (call.local() ? "local" : "remote"));
                            },
                            (self, args, call) -> self.allow)
                    .server("note", RpcArgs.of(RpcArgTypes.STRING), (self, args, call) -> CALLS.add("note:" + args[0]))
                    .client("pong", RpcArgs.of(RpcArgTypes.STRING), (self, args, call) -> {
                        self.lastPong = (String) args[0];
                        CALLS.add("pong:" + args[0]);
                    })
                    // the switch makes the handler itself throw, unlike a validator saying no: the first leaves the
                    // server having decided the event happened, the second having decided nothing
                    .multicast("shout", RpcArgs.of(RpcArgTypes.STRING, RpcArgTypes.VEC3), (self, args, call) -> {
                        if (self.shoutThrows) {
                            throw new IllegalStateException("the shout handler blew up");
                        }
                        CALLS.add("shout:" + args[0] + ":" + ((Vector3f) args[1]).x + ":"
                                + (call.local() ? "local" : "remote"));
                    });
        }
    }

    private record Library(@Nullable CompoundTag script) implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB) {
                if (WEAPON.toString().equals(ref) || OTHER_WEAPON.toString().equals(ref)) {
                    return kind.cast(weapon());
                }
                return kind.cast(PREFAB.toString().equals(ref) ? template() : null);
            }
            return kind == ESAssetKinds.SCRIPT && SCRIPT_REF.equals(ref) ? kind.cast(script) : null;
        }

        /** Two components of a kind the body has as well. */
        private static ESObject weapon() {
            ESObject root = new ESObject("Weapon");
            root.addComponent(new PingComponent());
            ESObject tip = new ESObject("Tip");
            tip.addComponent(new PingComponent());
            root.addChild(tip);
            return root;
        }

        private ESObject template() {
            ESObject root = new ESObject("Root");
            root.addComponent(new PingComponent());
            if (script != null) {
                ScriptComponent component = new ScriptComponent();
                component.setScriptRef(SCRIPT_REF);
                root.addComponent(component);
            }
            return root;
        }
    }

    private static StudioEntity mounted(GameTestHelper helper, @Nullable CompoundTag script) {
        prepare(helper);
        return mountTree(helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2)), script);
    }

    /** The registration, the clean slate and the floor every one of these starts from. */
    private static void prepare(GameTestHelper helper) {
        ESComponents.register(ESComponentType.of(PingComponent.TYPE, PingComponent::new));
        PingComponent.CALLS.clear();
        ESRpc.forgetWarnings();
        ESGameTestHelpers.buildFloor(helper);
    }

    /** Any entity, not only ours: {@code EntityMixin} makes every entity an {@link IESEntity}. */
    private static <T extends Entity> T mountTree(T entity, @Nullable CompoundTag script) {
        return mountTree(entity, script, ESMountFlags.CONTROL_ONLY);
    }

    private static <T extends Entity> T mountTree(T entity, @Nullable CompoundTag script, int flags) {
        ESAssets.installServer(ESAssets.of(new Library(script)));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, flags));
        ESLevelRuntime.tick(entity);
        return entity;
    }

    /** A body that carries the prefab and has no tree yet, not having ticked. */
    private static StudioEntity yetToTick(GameTestHelper helper, int x) {
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(x, 2, 3));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        return entity;
    }

    private static PingComponent pingOf(GameTestHelper helper, StudioEntity entity) {
        PingComponent ping = ESEntityRuntime.find(entity, PingComponent.class);
        assertTrue(helper, "the tree built the ping component", ping != null);
        return ping;
    }

    /** Puts a weapon on the body, for its next tick to build. */
    private static void wear(Entity entity, ResourceLocation weapon) {
        IESEntity.of(entity).addESMount(new ESMount(WEAPON_MOUNT, weapon, ESMountFlags.NONE));
    }

    /** The ping components of one of the body's trees, in tree order. */
    private static List<PingComponent> pingsOf(Entity entity, String mount) {
        List<PingComponent> pings = new ArrayList<>();
        for (ESComponent component : ESEntityRuntime.of(entity).rpcSlots()) {
            if (component instanceof PingComponent ping
                    && ping.owner().tree() == ESEntityRuntime.of(entity).instance(mount)) {
                pings.add(ping);
            }
        }
        return pings;
    }

    /**
     * What the other side's copy of {@code to} would send, were {@code sender} its component: a GameTest has one side,
     * so a second entity stands for the copy.
     */
    private static byte[] callTo(Entity to, PingComponent sender, String call, Object... args) {
        ESStateBytes out = addressed(to, sender, call);
        sender.rpcSchema().byName(call).args().write(out, args);
        return out.toByteArray();
    }

    /** {@link #callTo} without the arguments, for a message forged from there on. */
    private static ESStateBytes addressed(Entity to, PingComponent sender, String call) {
        ESEntityRuntime runtime = ESEntityRuntime.of(sender.owner().hostEntity());
        ESStateBytes out = new ESStateBytes();
        out.varInt(to.getId());
        out.i32(runtime.rpcKey(runtime.rpcSlotOf(sender)));
        out.varInt(sender.rpcSchema().indexOf(call));
        return out;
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

    /**
     * A multicast runs on the server first and reports itself sent, including when its own handler threw — Unreal's
     * rule and doc 24 §6's: once the server's handler was called the event happened, and the copies' handlers are not
     * the one that failed. The return value is the only observable (the send cannot be, see the class note), and a
     * {@code ran != Outcome.RAN} in place of {@code ran == Outcome.REFUSED} would turn it false, swallowing the broadcast
     * whenever one server handler threw.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMulticastRunsHereFirstAndIsStillSentWhenItsOwnHandlerThrows(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        assertTrue(helper, "the multicast ran", ping.rpc("shout", "hi", new Vector3f(1, 2, 3)));
        assertEq(helper, "locally, first", List.of("shout:hi:1.0:local"), PingComponent.CALLS);

        ping.shoutThrows = true;
        PingComponent.CALLS.clear();
        assertTrue(
                helper,
                "a handler that threw is still a broadcast: the server has decided the " + "event happened",
                ping.rpc("shout", "again", new Vector3f(1, 2, 3)));
        assertTrue(
                helper,
                "and nothing was recorded here, because it is this handler that failed: " + PingComponent.CALLS,
                PingComponent.CALLS.isEmpty());

        // the contrast, so "true" above is not what this always returns. Drawn on the SERVER kind because
        // ESRpcSchema.Builder offers no validator overload for multicast: the multicast's `ran == REFUSED` arm cannot
        // be reached and is uncovered (deleting it would let a refused multicast fan out)
        ping.shoutThrows = false;
        ping.allow = false;
        assertTrue(helper, "while a server call the validator refused reports itself not sent", !ping.rpc("ping", 1));
        helper.succeed();
    }

    /** A multicast's message decodes back into the same call, with the same arguments, on a receiver. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMulticastsMessageDecodesToTheSameCallOnAReceiver(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        byte[] message =
                ESRpc.encode(ping, ping.rpcSchema().indexOf("shout"), new Object[] {"hi", new Vector3f(1, 2, 3)});
        assertTrue(helper, "the call encodes", message != null);
        assertTrue(helper, "and encoding it ran nothing: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
        ESRpc.receiveOnClient(message, helper.getLevel());
        assertEq(
                helper,
                "a receiver runs the same handler with the same arguments, as remote",
                List.of("shout:hi:1.0:remote"),
                PingComponent.CALLS);
        helper.succeed();
    }

    /**
     * A server call for an entity the sender does not own is dropped. Two cases in one method, because one alone does
     * not pin the rule:
     *
     * <ol>
     *   <li>the message names this entity, which no player owns;</li>
     *   <li>the message names another player, so the drop is not merely "the named entity is not a player".</li>
     * </ol>
     *
     * <p>Case 2 is weaker than it looks: a mock player cannot carry a tree (see the class note), so without the gate
     * {@code resolve} finds nothing and drops the call as well. Case 1 pins the gate's drop; the cross-player drop is
     * covered only by its outcome (in {@code es_mp_script_rpc} the watcher's call never reaches the server). The
     * accepting side is
     * {@code aServerCallIsAcceptedFromThePlayerDrivingTheBody}.
     */
    @GameTest(template = "empty", batch = "esMockPlayer")
    @PrefixGameTestTemplate(false)
    public static void aServerCallForAnEntityTheSenderIsNotIsDropped(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        byte[] message = ESRpc.encode(ping, ping.rpcSchema().indexOf("ping"), new Object[] {3});
        var stranger = helper.makeMockServerPlayerInLevel();
        var victim = helper.makeMockServerPlayerInLevel();
        try {
            ESRpc.receiveOnServer(message, stranger);
            assertTrue(
                    helper,
                    "a call for an entity that is not the sender ran nothing: " + PingComponent.CALLS,
                    PingComponent.CALLS.isEmpty());
            assertEq(helper, "and the argument never landed", 0, ping.lastInt);

            // the same call, re-addressed to a second player: still not the sender's, still refused, and this time the
            // named entity is a player
            ESRpc.receiveOnServer(callTo(victim, ping, "ping", 5), stranger);
            assertTrue(
                    helper,
                    "nor did one player's call on ANOTHER player's body: " + PingComponent.CALLS,
                    PingComponent.CALLS.isEmpty());
            assertEq(helper, "and that argument never landed either", 0, ping.lastInt);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(stranger);
            helper.getLevel().getServer().getPlayerList().remove(victim);
        }
        helper.succeed();
    }

    /**
     * A player may call a server rpc on the body they are driving, not only on the one they are. Unreal's rule: a client
     * may call one on any actor it owns, and ownership is a walk ({@code AActor::GetNetOwningPlayer} recurses into
     * {@code Owner}; a {@code Pawn} answers with its controller's player). {@code ESEntityRuntime.owningPlayer} is that
     * walk over Minecraft's relationships; the gate was once {@code entity == sender}, its first step alone.
     *
     * <p>A boat because it is the plainest: whoever is aboard controls it, no taming or saddle, and it carries an ES tree
     * like any entity ({@code EntityMixin}).
     */
    @GameTest(template = "empty", batch = "esMockPlayer")
    @PrefixGameTestTemplate(false)
    public static void aServerCallIsAcceptedFromThePlayerDrivingTheBody(GameTestHelper helper) {
        prepare(helper);
        var driver = helper.makeMockServerPlayerInLevel();
        try {
            Boat boat = mountTree(helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2)), null);
            assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
            assertTrue(helper, "and is what drives it", boat.getControllingPassenger() == driver);
            assertTrue(helper, "the walk finds them", ESEntityRuntime.owningPlayer(boat) == driver);
            PingComponent ping = ESEntityRuntime.find(boat, PingComponent.class);
            assertTrue(helper, "the tree built on the boat", ping != null);

            byte[] message = ESRpc.encode(ping, ping.rpcSchema().indexOf("ping"), new Object[] {9});
            assertTrue(helper, "the call encodes", message != null);
            ESRpc.receiveOnServer(message, driver);

            assertEq(
                    helper,
                    "and a call for what they drive is accepted, as remote",
                    List.of("ping:9:remote"),
                    PingComponent.CALLS);
        } finally {
            // as in the drop test above: the mock player and anything held for these ids go with it
            ESRpc.clearPending(false);
            helper.getLevel().getServer().getPlayerList().remove(driver);
        }
        helper.succeed();
    }

    /**
     * The calls of one payload run one by one: a call that cannot be read (a string whose length is negative, which
     * only a forged message carries) is dropped, and the calls after it in the same payload still run, as they did when
     * each call was its own packet.
     */
    @GameTest(template = "empty", batch = "esMockPlayer")
    @PrefixGameTestTemplate(false)
    public static void anUnreadableCallDoesNotTakeTheRestOfItsPayload(GameTestHelper helper) {
        prepare(helper);
        var driver = helper.makeMockServerPlayerInLevel();
        try {
            Boat boat = mountTree(helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2)), null);
            assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
            PingComponent ping = ESEntityRuntime.find(boat, PingComponent.class);
            assertTrue(helper, "the tree built on the boat", ping != null);

            ESStateBytes forged = addressed(boat, ping, "note");
            forged.varInt(-1);
            byte[] before = ESRpc.encode(ping, ping.rpcSchema().indexOf("ping"), new Object[] {1});
            byte[] after = ESRpc.encode(ping, ping.rpcSchema().indexOf("ping"), new Object[] {2});
            assertTrue(helper, "the calls encode", before != null && after != null);

            ESRpc.receiveAll(List.of(before, forged.toByteArray(), after), driver);
            assertEq(
                    helper,
                    "the forged call was dropped and both of its neighbours ran",
                    List.of("ping:1:remote", "ping:2:remote"),
                    PingComponent.CALLS);
        } finally {
            ESRpc.clearPending(false);
            helper.getLevel().getServer().getPlayerList().remove(driver);
        }
        helper.succeed();
    }

    /**
     * Owning the body is the whole gate: a mount that only looks like it — a skin, as the built-in player is — takes
     * its owner's calls as well as one that drives it. A stranger's call on it is still dropped.
     */
    @GameTest(template = "empty", batch = "esMockPlayer")
    @PrefixGameTestTemplate(false)
    public static void aServerCallOnAMountThatDoesNotDriveTheBodyIsAccepted(GameTestHelper helper) {
        prepare(helper);
        var driver = helper.makeMockServerPlayerInLevel();
        var stranger = helper.makeMockServerPlayerInLevel();
        try {
            Boat boat = mountTree(helper.spawn(EntityType.BOAT, new BlockPos(2, 2, 2)), null, ESMountFlags.SKIN);
            assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
            PingComponent ping = ESEntityRuntime.find(boat, PingComponent.class);
            assertTrue(helper, "the tree built on the boat", ping != null);
            assertTrue(
                    helper,
                    "and it does not drive the boat",
                    !ping.owner().tree().controlsHost());

            byte[] message = ESRpc.encode(ping, ping.rpcSchema().indexOf("ping"), new Object[] {4});
            ESRpc.receiveOnServer(message, stranger);
            assertTrue(helper, "a stranger's call ran nothing: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
            ESRpc.receiveOnServer(message, driver);
            assertEq(helper, "⭐ the owner's call ran, as remote", List.of("ping:4:remote"), PingComponent.CALLS);
        } finally {
            ESRpc.clearPending(false);
            helper.getLevel().getServer().getPlayerList().remove(driver);
            helper.getLevel().getServer().getPlayerList().remove(stranger);
        }
        helper.succeed();
    }

    /**
     * A call that lands before this side has built the entity's tree waits for it. Packets are handled before the entity
     * tick, which builds the tree; both sides build theirs from the replicated mount list, so a client whose tick lands
     * first runs Begin Play and calls the server before it has anywhere to put the call (the multi-process suite lost
     * one about a run in three).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallThatArrivesBeforeTheTreeWaitsForItRatherThanVanishing(GameTestHelper helper) {
        // one that has ticked, only to borrow the addressing from: the same prefab gives the same key
        StudioEntity ready = mounted(helper, null);
        PingComponent ping = pingOf(helper, ready);

        StudioEntity fresh = yetToTick(helper, 3);
        assertTrue(helper, "no tree yet: this entity has not ticked", ESEntityRuntime.of(fresh) == null);
        PingComponent.CALLS.clear();

        ESRpc.receiveOnClient(callTo(fresh, ping, "shout", "waited", new Vector3f()), helper.getLevel());
        assertTrue(
                helper,
                "nothing ran yet, and nothing was lost either: " + PingComponent.CALLS,
                PingComponent.CALLS.isEmpty());

        ESLevelRuntime.tick(fresh);
        assertTrue(
                helper,
                "the tick built the tree and the call ran on it: " + PingComponent.CALLS,
                PingComponent.CALLS.stream().anyMatch(line -> line.startsWith("shout:waited")));
        helper.succeed();
    }

    /** The same for a body whose trees stand by for its first tick (doc 97): there to be found, not to be called yet. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallToABodyStandingByWaitsForItsTick(GameTestHelper helper) {
        StudioEntity ready = mounted(helper, null);
        PingComponent ping = pingOf(helper, ready);
        StudioEntity fresh = yetToTick(helper, 3);
        ESLevelRuntime.standByNow(fresh);
        assertTrue(
                helper,
                "built, to stand by",
                ESEntityRuntime.of(fresh) != null && ESEntityRuntime.of(fresh).isStandingBy());
        PingComponent.CALLS.clear();
        ESRpc.receiveOnClient(callTo(fresh, ping, "shout", "stood by", new Vector3f()), helper.getLevel());
        assertTrue(helper, "nothing ran on it yet: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
        ESLevelRuntime.tick(fresh);
        assertTrue(
                helper,
                "its tick ran the call: " + PingComponent.CALLS,
                PingComponent.CALLS.stream().anyMatch(line -> line.startsWith("shout:stood by")));
        helper.succeed();
    }

    /**
     * A level unloading mid-game — a simulation's sandbox (doc 63) — lets go of the calls held for its own entities
     * only: one held here still runs when its tree is built.
     */
    @GameTest(template = "empty", timeoutTicks = 20_000)
    @PrefixGameTestTemplate(false)
    public static void anotherLevelUnloadingKeepsTheCallsHeldHere(GameTestHelper helper) {
        StudioEntity ready = mounted(helper, null);
        PingComponent ping = pingOf(helper, ready);
        StudioEntity fresh = yetToTick(helper, 3);
        PingComponent.CALLS.clear();
        ESRpc.receiveOnClient(callTo(fresh, ping, "shout", "kept", new Vector3f()), helper.getLevel());

        var owner = helper.makeMockServerPlayerInLevel();
        var sandbox = Sandboxes.create(helper.getLevel().getServer(), SimulationStage.FLAT, SimulationMode.PLAY, owner);
        try {
            ESLevelRuntime.of(sandbox);
            // what the sandbox's LevelEvent.Unload runs
            ESLevelRuntime.unload(sandbox);
            ESLevelRuntime.tick(fresh);
            assertTrue(
                    helper,
                    "the call held here survived and ran: " + PingComponent.CALLS,
                    PingComponent.CALLS.stream().anyMatch(line -> line.startsWith("shout:kept")));
        } finally {
            Sandboxes.close(sandbox);
            helper.getLevel().getServer().getPlayerList().remove(owner);
        }
        helper.succeedWhen(() -> assertTrue(
                helper, "the sandbox is gone", helper.getLevel().getServer().getLevel(sandbox.dimension()) == null));
    }

    /**
     * A message for a component this side does not have (or one whose calls differ here, which is another key) is
     * dropped, not delivered to another. Nor held, on a body whose trees are what it declares: the next call runs at
     * once, not behind it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMessageForAComponentNotHereIsDropped(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        ESStateBytes out = new ESStateBytes();
        out.varInt(entity.getId());
        out.i32(runtime.rpcKey(runtime.rpcSlotOf(ping)) + 1);
        out.varInt(ping.rpcSchema().indexOf("pong"));
        ping.rpcSchema().byName("pong").args().write(out, new Object[] {"x"});
        ESRpc.receiveOnClient(out.toByteArray(), helper.getLevel());
        assertTrue(helper, "nothing ran: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());

        ESRpc.receiveOnClient(callTo(entity, ping, "pong", "y"), helper.getLevel());
        assertEq(helper, "and the next call did not wait behind it", List.of("pong:y"), PingComponent.CALLS);
        helper.succeed();
    }

    /**
     * A call to the body arrives while only one side has a weapon's tree, whichever side that is: each builds and drops
     * it on its own tick, and what the two say to each other about the rest of the body meanwhile (an ability started, a
     * dodge ended) was lost when a call was addressed by the whole body's shape.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallToTheBodyArrivesWhileOnlyOneSideHasTheWeapon(GameTestHelper helper) {
        StudioEntity bare = mounted(helper, null);
        StudioEntity armed = mountTree(helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3)), null);
        wear(armed, WEAPON);
        ESLevelRuntime.tick(armed);
        PingComponent bareBody = pingsOf(bare, MOUNT).getFirst();
        PingComponent armedBody = pingsOf(armed, MOUNT).getFirst();
        List<PingComponent> weapon = pingsOf(armed, WEAPON_MOUNT);
        assertEq(helper, "the weapon has calls of its own, on two components", 2, weapon.size());

        ESRpc.receiveOnClient(callTo(bare, armedBody, "pong", "put on"), helper.getLevel());
        assertEq(helper, "a side yet to build the weapon ran it at once", "put on", bareBody.lastPong);
        ESRpc.receiveOnClient(callTo(armed, bareBody, "pong", "taken off"), helper.getLevel());
        assertEq(helper, "and so did a side that still has it", "taken off", armedBody.lastPong);
        assertTrue(
                helper, "the weapon heard neither", weapon.stream().allMatch(component -> component.lastPong == null));

        // two of a kind in one tree
        ESRpc.receiveOnClient(callTo(armed, weapon.get(1), "pong", "second"), helper.getLevel());
        assertEq(helper, "a call to the second of a kind reaches it", "second", weapon.get(1).lastPong);
        assertEq(helper, "and not the first", null, weapon.get(0).lastPong);
        helper.succeed();
    }

    /** A call to a weapon this side has yet to build waits for it, and the calls after it wait behind it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallToAWeaponWaitsForItAndLaterCallsStayBehindIt(GameTestHelper helper) {
        StudioEntity ahead = mounted(helper, null);
        StudioEntity behind = mountTree(helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3)), null);
        wear(ahead, WEAPON);
        ESLevelRuntime.tick(ahead);
        wear(behind, WEAPON);
        try {
            PingComponent weapon = pingsOf(ahead, WEAPON_MOUNT).getFirst();
            PingComponent body = pingsOf(ahead, MOUNT).getFirst();
            ESRpc.receiveOnClient(callTo(behind, body, "pong", "before"), helper.getLevel());
            assertEq(helper, "a call to the body needs no waiting", List.of("pong:before"), PingComponent.CALLS);
            ESRpc.receiveOnClient(callTo(behind, weapon, "pong", "weapon"), helper.getLevel());
            ESRpc.receiveOnClient(callTo(behind, body, "pong", "after"), helper.getLevel());
            assertEq(helper, "the weapon's waits, the next behind it", List.of("pong:before"), PingComponent.CALLS);

            ESLevelRuntime.tick(behind);
            assertEq(
                    helper,
                    "the tick that built it ran both, in order",
                    List.of("pong:before", "pong:weapon", "pong:after"),
                    PingComponent.CALLS);
            assertEq(
                    helper,
                    "the first on the weapon",
                    "weapon",
                    pingsOf(behind, WEAPON_MOUNT).getFirst().lastPong);
            assertEq(
                    helper,
                    "the second on the body",
                    "after",
                    pingsOf(behind, MOUNT).getFirst().lastPong);
        } finally {
            ESRpc.clearPending(false);
        }
        helper.succeed();
    }

    /**
     * A call to a weapon already swapped for another is dropped: the new one's tree may be the same shape, but it is not
     * what was called. The calls behind it still run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallToAWeaponSwappedForAnotherDoesNotReachTheNewOne(GameTestHelper helper) {
        StudioEntity old = mounted(helper, null);
        StudioEntity swapped = mountTree(helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3)), null);
        wear(old, WEAPON);
        ESLevelRuntime.tick(old);
        PingComponent weapon = pingsOf(old, WEAPON_MOUNT).getFirst();
        PingComponent body = pingsOf(old, MOUNT).getFirst();
        wear(swapped, OTHER_WEAPON);
        try {
            // while the new one is yet to be built, and once it is
            for (String when : List.of("before", "after")) {
                PingComponent.CALLS.clear();
                ESRpc.receiveOnClient(callTo(swapped, weapon, "pong", "old"), helper.getLevel());
                ESRpc.receiveOnClient(callTo(swapped, body, "pong", "body"), helper.getLevel());
                ESLevelRuntime.tick(swapped);
                assertEq(helper, "only the body's ran, " + when, List.of("pong:body"), PingComponent.CALLS);
            }
            assertEq(
                    helper,
                    "the new weapon is there",
                    2,
                    pingsOf(swapped, WEAPON_MOUNT).size());
        } finally {
            ESRpc.clearPending(false);
        }
        helper.succeed();
    }

    /**
     * The second of two and the second of three are different names: of a tree that gained a component of a kind on one
     * side alone, nobody can say which the other side meant.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallToOneOfAKindDoesNotReachATreeWithMoreOfThem(GameTestHelper helper) {
        StudioEntity two = mounted(helper, null);
        StudioEntity three = mountTree(helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3)), null);
        for (StudioEntity entity : List.of(two, three)) {
            wear(entity, WEAPON);
            ESLevelRuntime.tick(entity);
        }
        ESObject extra = new ESObject("Extra");
        extra.addComponent(new PingComponent());
        ESEntityRuntime.of(three).instance(WEAPON_MOUNT).root().addChild(extra);
        ESLevelRuntime.tick(three);
        List<PingComponent> grown = pingsOf(three, WEAPON_MOUNT);
        assertEq(helper, "the tree grew", 3, grown.size());

        PingComponent secondOfTwo = pingsOf(two, WEAPON_MOUNT).get(1);
        ESRpc.receiveOnClient(callTo(three, secondOfTwo, "pong", "of two"), helper.getLevel());
        assertTrue(helper, "none of the three took it: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
        ESRpc.receiveOnClient(callTo(three, grown.get(1), "pong", "of three"), helper.getLevel());
        assertEq(helper, "and the second of three has a name of its own", "of three", grown.get(1).lastPong);
        helper.succeed();
    }

    /** What one body has waiting costs another nothing: past the most it may have, its own oldest call goes. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFloodOfCallsToOneBodyLeavesAnothersWaiting(GameTestHelper helper) {
        PingComponent ping = pingOf(helper, mounted(helper, null));
        StudioEntity quiet = yetToTick(helper, 3);
        StudioEntity flooded = yetToTick(helper, 4);
        try {
            ESRpc.receiveOnClient(callTo(quiet, ping, "pong", "quiet"), helper.getLevel());
            List<String> newest = new ArrayList<>();
            for (int i = 0; i < 33; i++) {
                ESRpc.receiveOnClient(callTo(flooded, ping, "pong", "" + i), helper.getLevel());
                if (i > 0) {
                    newest.add("pong:" + i);
                }
            }
            ESLevelRuntime.tick(quiet);
            assertEq(helper, "the other's one is still there", List.of("pong:quiet"), PingComponent.CALLS);
            PingComponent.CALLS.clear();
            ESLevelRuntime.tick(flooded);
            assertEq(helper, "and all but the oldest of its own", newest, PingComponent.CALLS);
        } finally {
            ESRpc.clearPending(false);
        }
        helper.succeed();
    }

    /** A call held for a body that does not tick is let go of after a while, by its own level's ticks. */
    @GameTest(template = "empty", batch = ALONE)
    @PrefixGameTestTemplate(false)
    public static void aCallHeldForABodyThatDoesNotTickIsLetGo(GameTestHelper helper) {
        PingComponent ping = pingOf(helper, mounted(helper, null));
        StudioEntity kept = yetToTick(helper, 3);
        StudioEntity late = yetToTick(helper, 4);
        try {
            ESRpc.receiveOnClient(callTo(kept, ping, "pong", "kept"), helper.getLevel());
            for (int i = 0; i < 100; i++) {
                ESRpc.expirePending(helper.getLevel().getServer().getLevel(Level.NETHER));
            }
            ESLevelRuntime.tick(kept);
            assertEq(helper, "another level's ticks do not count", List.of("pong:kept"), PingComponent.CALLS);

            ESRpc.receiveOnClient(callTo(late, ping, "pong", "late"), helper.getLevel());
            for (int i = 0; i < 100; i++) {
                ESRpc.expirePending(helper.getLevel());
            }
            ESLevelRuntime.tick(late);
            assertEq(helper, "its own level's do", List.of("pong:kept"), PingComponent.CALLS);
        } finally {
            ESRpc.clearPending(false);
        }
        helper.succeed();
    }

    /** A reload takes the trees until the next tick: a call that arrives in between is for the tree that tick builds. */
    @GameTest(template = "empty", batch = ALONE)
    @PrefixGameTestTemplate(false)
    public static void aCallThatArrivesAfterAReloadWaitsForTheTreeBuiltAnew(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent old = pingOf(helper, entity);
        byte[] message = callTo(entity, old, "pong", "reloaded");
        ESLevelRuntime.reloadPrefabs(helper.getLevel());
        try {
            ESRpc.receiveOnClient(message, helper.getLevel());
            assertTrue(helper, "nothing ran yet: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
            ESLevelRuntime.tick(entity);
            assertEq(helper, "it ran once", List.of("pong:reloaded"), PingComponent.CALLS);
            assertEq(helper, "on the new tree", "reloaded", pingOf(helper, entity).lastPong);
            assertEq(helper, "not on the one taken down", null, old.lastPong);
        } finally {
            ESRpc.clearPending(false);
        }
        helper.succeed();
    }

    /**
     * On the server: a player's call to a weapon it has yet to build waits, and the next behind it. One to a body that
     * carries nothing does not, whatever it is given later.
     */
    @GameTest(template = "empty", batch = "esMockPlayer")
    @PrefixGameTestTemplate(false)
    public static void aPlayersCallWaitsOnlyForWhatTheServerIsAboutToBuild(GameTestHelper helper) {
        StudioEntity ahead = mounted(helper, null);
        wear(ahead, WEAPON);
        ESLevelRuntime.tick(ahead);
        PingComponent body = pingsOf(ahead, MOUNT).getFirst();
        PingComponent weapon = pingsOf(ahead, WEAPON_MOUNT).getFirst();
        var driver = helper.makeMockServerPlayerInLevel();
        try {
            Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 2, 3));
            assertTrue(helper, "the player got aboard", driver.startRiding(boat, true));
            ESRpc.receiveOnServer(callTo(boat, body, "ping", 1), driver);
            mountTree(boat, null);
            assertTrue(helper, "the bare boat kept nothing: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());

            wear(boat, WEAPON);
            ESRpc.receiveOnServer(callTo(boat, weapon, "ping", 2), driver);
            ESRpc.receiveOnServer(callTo(boat, body, "ping", 3), driver);
            assertTrue(helper, "both wait: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
            ESLevelRuntime.tick(boat);
            assertEq(
                    helper,
                    "and run as the player's, in order",
                    List.of("ping:2:remote", "ping:3:remote"),
                    PingComponent.CALLS);
            assertEq(
                    helper,
                    "the first on the weapon",
                    2,
                    pingsOf(boat, WEAPON_MOUNT).getFirst().lastInt);
        } finally {
            ESRpc.clearPending(false);
            helper.getLevel().getServer().getPlayerList().remove(driver);
        }
        helper.succeed();
    }

    /** A held call that turns out unreadable is dropped by the tick that runs it, which goes on to the next. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnreadableCallThatWaitedDoesNotEndTheTick(GameTestHelper helper) {
        StudioEntity ready = mounted(helper, null);
        PingComponent ping = pingOf(helper, ready);
        StudioEntity fresh = yetToTick(helper, 3);
        try {
            ESStateBytes forged = addressed(fresh, ping, "pong");
            forged.varInt(-1);
            ESRpc.receiveOnClient(forged.toByteArray(), helper.getLevel());
            ESRpc.receiveOnClient(callTo(fresh, ping, "pong", "next"), helper.getLevel());
            ESLevelRuntime.tick(fresh);
            assertEq(helper, "the one behind it ran", List.of("pong:next"), PingComponent.CALLS);
        } finally {
            ESRpc.clearPending(false);
        }
        helper.succeed();
    }

    /**
     * A client call on an entity no player owns has no client to go to, and runs on the server — Unreal's
     * "role authority object calling a client RPC locally (ie AI owned objects)" ({@code AActor::GetFunctionCallspace}).
     * It was dropped, which was stricter than Unreal.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientCallOnANonPlayerRunsOnTheServer(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        assertTrue(helper, "it went somewhere", ping.rpc("pong", "x"));
        assertEq(helper, "and ran here, on the server, once", List.of("pong:x"), PingComponent.CALLS);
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
     * {@code Begin Play -> Call Server RPC "hello"}; {@code Server RPC "hello" -> local = local}.
     * The call node feeds the entry through the component's own table.
     *
     * <p>{@code hello} declares nothing and so carries nothing, which is a real shape and not a
     * fallback: an entry's arguments are exactly what it declares. {@code shout} declares one, to
     * show a value arriving on a Java {@code callRpc}.
     */
    private static CompoundTag rpcScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var localVar =
                (VariableDeclarationModelBase) model.createVariable("local", Boolean.class, false, VariableKind.LOCAL);
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel call = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(300, 0));
        GraphAuthoring.setOption(call, "name", "hello");
        GraphAuthoring.wire(model, begin, "next", call, "trigger");
        NodeModel sent = setFrom(model, "sent", call, "sent", 600, 0);
        GraphAuthoring.wire(model, call, "next", sent, "trigger");
        // after the call: the call ran the rpc entry on this same runner, and the nodes that follow must still see the
        // run's context (a nested run used to wipe it)
        NodeModel hostAfter =
                GraphAuthoring.addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(800, 100));
        NodeModel hostOk = GraphAuthoring.addNode(model, NotNullNode.class, new Vector2f(850, 200));
        GraphAuthoring.wire(model, hostAfter, MemberNodes.RESULT, hostOk, "in");
        NodeModel after = setFrom(model, "after", hostOk, "out", 900, 0);
        GraphAuthoring.wire(model, sent, "next", after, "trigger");
        // what the entry set, read after the call: a call run on this machine is a plain call, as Unreal's
        // (doc 52 §4.17)
        NodeModel rightAfter = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(1100, 0));
        GraphAuthoring.setOption(rightAfter, "varName", "localRightAfter");
        model.createWire(
                GraphAuthoring.port(rightAfter, "value", true),
                model.createVariableNode(localVar, new Vector2f(1000, 100), null, null)
                        .getOutputPort());
        GraphAuthoring.wire(model, after, "next", rightAfter, "trigger");

        NodeModel entry = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 300));
        GraphAuthoring.setOption(entry, "name", "hello");
        NodeModel local = setFrom(model, "local", entry, "local", 600, 300);
        GraphAuthoring.wire(model, entry, "next", local, "trigger");

        NodeModel shout = GraphAuthoring.addNode(model, EsScriptNodes.MulticastRpc.class, new Vector2f(0, 600));
        GraphAuthoring.setOption(shout, "name", "shout");
        GraphAuthoring.setOption(
                shout,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("who", TypeHandles.STRING))));
        NodeModel shouted = setFrom(model, "shouted", shout, EventParams.portId(0), 300, 600);
        GraphAuthoring.wire(model, shout, "next", shouted, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * An rpc entry declares its parameters, and both ends follow the declaration (it replaced one compound per call,
     * built and taken apart by hand). The declaration is read from the same asset on both sides, so only the values
     * travel, in order, under the wire types the registry gave them. Asserted through the whole path — the caller's
     * pins, the codec, the entry's pins — because a declaration that only agreed with itself would pass less.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEntryDeclaresItsParametersAndTheCallerMirrorsThem(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, typedRpcScript());
        ScriptComponent script = ESEntityRuntime.find(entity, ScriptComponent.class);
        assertTrue(helper, "the tree built the script component", script != null);
        EsScriptRunner runner = script.runner();
        assertTrue(helper, "and its script resolved", runner != null);

        // the schema the wire uses is the declaration, not one compound
        ESRpcSchema.Definition<ESComponent> definition = script.rpcSchema().byName("hit");
        assertTrue(helper, "the entry is declared", definition != null);
        assertEq(helper, "with two parameters", 2, definition.args().size());
        assertEq(helper, "an int", RpcArgTypes.INT, definition.args().types().get(0));
        assertEq(
                helper,
                "and a vec3",
                RpcArgTypes.VEC3,
                definition.args().types().get(1));

        // and the values arrived, through the codec, on the entry's own pins
        assertEq(helper, "the call node reported it ran", true, runner.variable("sent"));
        assertEq(helper, "the entry got the damage", 7, runner.variable("damage"));
        assertEq(helper, "and the point", new Vector3f(1f, 2f, 3f), runner.variable("point"));
        helper.succeed();
    }

    /**
     * {@code Begin Play → Call Server RPC "hit"(7, (1,2,3))}; {@code Server RPC "hit"(damage, point)}
     * writes both into variables. The caller's pins are the entry's declaration, mirrored.
     */
    private static CompoundTag typedRpcScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel entry = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 300));
        GraphAuthoring.setOption(entry, "name", "hit");
        GraphAuthoring.setOption(
                entry,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("damage", TypeHandles.INT),
                        new EventParams.Param("point", KGTypeHandles.VEC3))));
        NodeModel gotDamage = setFrom(model, "damage", entry, EventParams.portId(0), 300, 300);
        GraphAuthoring.wire(model, entry, "next", gotDamage, "trigger");
        NodeModel gotPoint = setFrom(model, "point", entry, EventParams.portId(1), 600, 300);
        GraphAuthoring.wire(model, gotDamage, "next", gotPoint, "trigger");

        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel call = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(300, 0));
        GraphAuthoring.setOption(call, "name", "hit");
        GraphAuthoring.setInputConstant(call, EventParams.portId(0), 7);
        GraphAuthoring.setInputConstant(call, EventParams.portId(1), new Vector3f(1f, 2f, 3f));
        GraphAuthoring.wire(model, begin, "next", call, "trigger");
        NodeModel sent = setFrom(model, "sent", call, "sent", 600, 0);
        GraphAuthoring.wire(model, call, "next", sent, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A script saved against a pin this build deleted says so on load. LDLib2 keeps a vanished port that still has a
     * wire as a placeholder on the canvas, but a pin that only carried a constant is removed with its value, silently:
     * an old {@code Call Server RPC} with a typed-in compound would look fine and send nothing.
     *
     * <p>The graph is saved by this build, then given the pin's value where a build with the pin kept it, under the
     * serializer's {@code _additional}. Not a tag built by hand: this test once passed that way against a reader that
     * found nothing in a real save, both having the nesting wrong alike.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptSavedAgainstADeletedPinSaysSoOnLoad(GameTestHelper helper) {
        ESRpc.forgetWarnings();
        EsScriptGraph graph = new EsScriptGraph();
        GraphAuthoring.addNode(graph.graphModel, EsScriptNodes.CallServerRpc.class, new Vector2f());
        CompoundTag saved = graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
        ListTag nodes = saved.getCompound("_additional").getList("nodes", Tag.TAG_COMPOUND);
        assertEq(helper, "the saved graph's one node", 1, nodes.size());
        CompoundTag node = nodes.getCompound(0).getCompound("_additional");
        CompoundTag constants = node.getCompound("inputConstants");
        // the value a build with an `args` pin saved there
        constants.put("args", new CompoundTag());
        node.put("inputConstants", constants);

        String key = "retired-pin:" + EsScriptNodes.CallServerRpc.class.getName() + ":args";
        assertTrue(helper, "nothing said yet", !WarnOnce.said(key));
        new EsScriptGraph().graphModel.deserializeNBT(Platform.getFrozenRegistry(), saved);
        assertTrue(helper, "loading a script with a retired pin's value said so", WarnOnce.said(key));
        helper.succeed();
    }

    /**
     * The whole owner walk, not just the hop the rpc test uses: deleting the {@code OwnableEntity} step, the
     * {@code Projectile} step or the hop cap once changed nothing anywhere, and each step is a way for a client to gain
     * the right to call a server rpc on a body.
     *
     * <p>The cap matters: these are fields any mod may set, and the walk runs inside the packet handler, so a cycle is a
     * hung server thread. Vanilla cannot make one ({@code startRiding} refuses a loop), so it is built by tying two
     * projectiles' owners to each other, as an unlucky mod would.
     */
    @GameTest(template = "empty", batch = "esMockPlayer")
    @PrefixGameTestTemplate(false)
    public static void everyStepOfTheOwnerWalkFindsThePlayerAndACycleDoesNotHang(GameTestHelper helper) {
        prepare(helper);
        var owner = helper.makeMockServerPlayerInLevel();
        try {
            // 1. a tamed animal: vanilla's own "this belongs to that player"
            var wolf = helper.spawn(EntityType.WOLF, new BlockPos(2, 2, 2));
            wolf.setOwnerUUID(owner.getUUID());
            wolf.setTame(true, false);
            assertTrue(
                    helper,
                    "a tamed animal's owner is found: " + ESEntityRuntime.owningPlayer(wolf),
                    ESEntityRuntime.owningPlayer(wolf) == owner);

            // 2. a projectile, and one thrown by the animal — so the walk really is a walk
            var thrown = helper.spawn(EntityType.SNOWBALL, new BlockPos(3, 2, 2));
            thrown.setOwner(owner);
            assertTrue(helper, "a projectile's thrower is found", ESEntityRuntime.owningPlayer(thrown) == owner);
            var second = helper.spawn(EntityType.SNOWBALL, new BlockPos(4, 2, 2));
            second.setOwner(wolf);
            assertTrue(
                    helper,
                    "and one thrown by something the player owns, two hops up",
                    ESEntityRuntime.owningPlayer(second) == owner);

            // 3. nobody's: the answer is null, not the nearest entity
            var stray = helper.spawn(EntityType.SNOWBALL, new BlockPos(5, 2, 2));
            assertTrue(
                    helper, "an unowned projectile belongs to no player", ESEntityRuntime.owningPlayer(stray) == null);

            // 4. a cycle: answers, rather than spinning
            var a = helper.spawn(EntityType.SNOWBALL, new BlockPos(6, 2, 2));
            var b = helper.spawn(EntityType.SNOWBALL, new BlockPos(7, 2, 2));
            a.setOwner(b);
            b.setOwner(a);
            assertTrue(
                    helper,
                    "a cycle gives up rather than hanging the packet thread",
                    ESEntityRuntime.owningPlayer(a) == null);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(owner);
        }
        helper.succeed();
    }

    /**
     * Every registered argument type has a pin, and that pin resolves back to it — the round trip the declaration path
     * rests on. A declaration is stored as the pin's type; {@code rpcArgsOf} turns it back into a wire type with
     * {@link RpcArgHandles#typeOf}, and on null substitutes a compound behind one log line. A type whose handle maps back
     * to nothing is no error and no crash: a pin that quietly carries nothing.
     *
     * <p>A GameTest because a type handle resolves through the registries.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyArgumentTypeHasAPinThatResolvesBackToIt(GameTestHelper helper) {
        RpcArgTypes.bootstrap();
        EsRpcArgTypes.bootstrap();
        List<String> broken = new ArrayList<>();
        for (RpcArgType type : RpcArgTypes.all()) {
            var handle = RpcArgHandles.handleOf(type);
            if (handle == null) {
                broken.add(type.id() + " has no pin, so it cannot be declared in a blueprint at all");
                continue;
            }
            RpcArgType back = RpcArgHandles.typeOf(handle);
            if (back != type) {
                broken.add(type.id() + "'s pin (" + handle + ") resolves back to "
                        + (back == null ? "nothing" : back.id()));
            }
        }
        // the half whose omission is silent: a type that says "my pin is the live thing" but never says how the address
        // becomes one hands the handler the address (an ESObjectRef off a pin declared as an ESObject). Nothing else
        // would go red, so it is asserted structurally: a declared carrier that arrives as itself has no way back.
        for (var declared : RpcArgPins.declared().entrySet()) {
            RpcArgType type = declared.getKey();
            Object carrier = type.fallback();
            if (RpcArgPins.arrive(carrier, RpcArgPins.Side.NONE) == carrier) {
                broken.add(type.id() + " declares the pin " + declared.getValue()
                        + " but its carrier arrives unchanged, so a handler is handed the address");
            }
        }
        assertTrue(helper, "every type's pin maps back to it: " + broken, broken.isEmpty());
        assertEq(
                helper,
                "and the picker offers exactly one pin per type",
                RpcArgTypes.count(),
                RpcArgHandles.pickable().size());

        // and the conversion a unit test cannot make: a live entity handed to the pin, coerced to the id it travels as
        // (a unit test can only start from an EntityRef)
        var pig = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        RpcArgs one = RpcArgs.of(EsRpcArgTypes.ENTITY);
        ESStateBytes out = new ESStateBytes();
        one.write(out, new Object[] {pig});
        Object back = one.read(ESStateBytes.reading(out.toByteArray()))[0];
        assertTrue(helper, "an entity travels as a reference: " + back, back instanceof EsRpcArgTypes.EntityRef);
        assertTrue(
                helper,
                "which resolves to the same entity in the receiver's level",
                ((EsRpcArgTypes.EntityRef) back).resolve(helper.getLevel()) == pig);
        // and back out through the table an entry actually uses, rather than by resolving it here:
        // this is the step that hands the graph the live thing instead of the address
        assertTrue(
                helper,
                "and arrives at the entry as the entity itself",
                RpcArgPins.arrive(back, new RpcArgPins.Side(helper.getLevel(), null)) == pig);
        helper.succeed();
    }

    /**
     * A Call node saved before its entry keeps its pins, its wires and its constants. The load builds one node at a time,
     * each defining itself as it arrives, so a call node whose pins are read off another node has none when built first,
     * and their wires and constants are dropped silently. Load order is the order the author made them, and dropping a
     * Call before writing the entry is how an author follows the execution flow.
     *
     * <p>Answered as custom events answer it, with a mirror the caller writes down before the save
     * ({@code EsScriptNodes.mirrorRpcCallers}, beside {@code EventParams.mirrorCallers}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallSavedBeforeItsEntryKeepsItsPinsWiresAndConstantsThroughALoad(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        // the call first: that is the order this is about
        NodeModel call = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(0, 0));
        NodeModel entry = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 300));
        GraphAuthoring.setOption(entry, "name", "hit");
        GraphAuthoring.setOption(
                entry,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("damage", TypeHandles.INT),
                        new EventParams.Param("label", TypeHandles.STRING))));
        GraphAuthoring.setOption(call, "name", "hit");
        NodeModel source = GraphAuthoring.addNode(model, RandomIntNode.class, new Vector2f(-200, 0));
        GraphAuthoring.wire(model, source, "out", call, EventParams.portId(0));
        GraphAuthoring.setInputConstant(call, EventParams.portId(1), "x");
        int wires = model.getWireModels().size();
        CompoundTag saved = model.serializeNBT(Platform.getFrozenRegistry());

        EsScriptGraph loaded = new EsScriptGraph();
        loaded.graphModel.deserializeNBT(Platform.getFrozenRegistry(), saved);
        NodeModel callAgain = null;
        for (var node : loaded.graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom
                    && node instanceof NodeModel nodeModel
                    && custom.getNode() instanceof EsScriptNodes.CallServerRpc) {
                callAgain = nodeModel;
            }
        }
        assertTrue(helper, "the call loaded", callAgain != null);
        assertTrue(
                helper,
                "its pins are back: " + callAgain.getInputsById().keySet(),
                callAgain.getInputsById().containsKey(EventParams.portId(0))
                        && callAgain.getInputsById().containsKey(EventParams.portId(1)));
        assertEq(
                helper,
                "no wire was lost on the way",
                wires,
                loaded.graphModel.getWireModels().size());
        var constant = callAgain.getInputsById().get(EventParams.portId(1)).getEmbeddedValue();
        assertEq(helper, "and the constant is back", "x", constant == null ? null : constant.getValue());
        helper.succeed();
    }

    /**
     * An object crosses the wire as an address and arrives as the receiver's own object. The reference types
     * ({@code entity}, {@code object_ref}, {@code component_ref}) are those whose pin is not what travels: an author
     * wires an {@code ESObject}, the wire carries a uuid, and the entry hands the graph the object that uuid names on
     * this side. Both conversions go through the real path: {@code ESRpc.encode} coerces, {@code receiveOnClient}
     * decodes, and the entry's own pin feeds Get Object Name.
     *
     * <p>Encoded and received rather than called locally: a local call does go through the codec ({@code ESRpc.copy}),
     * but never builds the frame, which is where a uuid survives or does not.
     *
     * <p>The object sent is a child, not the owner: a target pin that resolves to nothing falls back to the owner
     * ({@code ScriptTargets}), so the owner would look right whether or not the uuid survived.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObjectArgumentArrivesAsTheReceiversOwnObject(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, objectArgumentScript());
        ScriptComponent script = ESEntityRuntime.find(entity, ScriptComponent.class);
        assertTrue(helper, "the tree built the script component", script != null);
        EsScriptRunner runner = script.runner();
        assertTrue(helper, "and its script resolved", runner != null);

        ESRpcSchema.Definition<ESComponent> definition = script.rpcSchema().byName("aim");
        assertTrue(helper, "the entry is declared", definition != null);
        assertEq(helper, "as one object reference", 1, definition.args().size());
        assertEq(
                helper,
                "which is the registered object_ref",
                EsRpcArgTypes.OBJECT_REF,
                definition.args().types().get(0));

        ESObject root = script.owner().root();
        ESObject child = new ESObject("Elbow");
        root.addChild(child);

        byte[] message = ESRpc.encode(script, script.rpcSchema().indexOf("aim"), new Object[] {child});
        assertTrue(helper, "the call encodes with an object in it", message != null);
        ESRpc.receiveOnClient(message, helper.getLevel());

        assertEq(helper, "the entry was handed this tree's own object, by name", "Elbow", runner.variable("aimedAt"));
        helper.succeed();
    }

    /** {@code Multicast RPC "aim"(who: ESObject) -> aimedAt = Get Object Name(who)}. */
    private static CompoundTag objectArgumentScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel entry = GraphAuthoring.addNode(model, EsScriptNodes.MulticastRpc.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(entry, "name", "aim");
        GraphAuthoring.setOption(
                entry,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("who", EsScriptTypeHandles.OBJECT))));
        NodeModel info = GraphAuthoring.addFunction(model, ESObject.class, "getObjectName", new Vector2f(300, 150));
        GraphAuthoring.wire(model, entry, EventParams.portId(0), info, ScriptTargets.PORT);
        NodeModel aimedAt = setFrom(model, "aimedAt", info, MemberNodes.RESULT, 600, 0);
        GraphAuthoring.wire(model, entry, "next", aimedAt, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel setFrom(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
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
        assertTrue(
                helper,
                "the script has an rpc slot after the ping component: " + runtime.rpcSlots(),
                runtime.rpcSlotOf(script) == 1);

        // Begin Play ran on enable and called "hello" on the server, which runs at once, and the entry recorded what it
        // was given
        assertEq(helper, "the call node reported it ran", true, runner.variable("sent"));
        assertEq(helper, "as a local call", true, runner.variable("local"));
        assertEq(
                helper,
                "and the nodes after the call node still saw the run's context",
                true,
                runner.variable("after"));
        assertEq(
                helper,
                "⭐ the entry had run before the nodes after the call: what it set was there to read",
                true,
                runner.variable("localRightAfter"));

        assertTrue(
                helper,
                "a multicast from Java on the script's table runs its entry",
                script.callRpc("shout", RpcKind.MULTICAST, "test"));
        assertEq(helper, "with the argument it declared", "test", runner.variable("shouted"));
        assertTrue(helper, "and a call of the wrong kind is refused", !script.callRpc("shout", RpcKind.SERVER, "test"));
        assertTrue(helper, "as is a name the script does not declare", !script.callRpc("nope", RpcKind.SERVER, "test"));

        // a switched-off script keeps its slot (the table is the graph's) but its entries are silent
        script.setEnabled(false);
        script.callRpc("shout", RpcKind.MULTICAST, "nobody home");
        assertEq(helper, "a switched-off script's entry did not run", "test", runner.variable("shouted"));
        script.setEnabled(true);
        script.callRpc("shout", RpcKind.MULTICAST, "nobody home");
        assertEq(helper, "switched back on, it runs again", "nobody home", runner.variable("shouted"));
        helper.succeed();
    }

    // ---- the first tick ----

    /**
     * Multicasts on its first tick. A script's {@code Begin Play} runs before that, at the start of the tree's first tick
     * ({@code BeginPlayTimingGameTest} covers its slot); a component's own tick calling straight away is covered here.
     */
    static final class FirstTickComponent extends ESComponent {

        static final String TYPE = "es_test:first_tick";

        @Nullable
        Boolean sentOnFirstTick;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
            builder.as(FirstTickComponent.class)
                    .multicast("hello", RpcArgs.of(RpcArgTypes.STRING), (self, args, call) -> {});
        }

        @Override
        public void updateTick(float deltaSeconds) {
            if (sentOnFirstTick == null) {
                sentOnFirstTick = rpc("hello", "first");
            }
        }
    }

    private record FirstTickLibrary() implements AssetSource {

        @Nullable
        @Override
        public <T> T find(ESAssetKind<T> kind, String ref) {
            if (kind == ESAssetKinds.PREFAB && PREFAB.toString().equals(ref)) {
                ESObject root = new ESObject("Root");
                root.addComponent(new FirstTickComponent());
                return kind.cast(root);
            }
            return null;
        }
    }

    /**
     * A call made in a tree's first tick is addressable. The slots were once rebuilt only after the pump, so a remote
     * call made in the first tick (then where a script's {@code Begin Play} ran) from a client found no slot and was
     * dropped, failing every multi-client scenario whose script calls the server from {@code Begin Play}; on the server
     * the same gap is a multicast that runs here and tells nobody.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallMadeInTheTreesFirstTickHasItsSlot(GameTestHelper helper) {
        prepare(helper);
        ESComponents.register(ESComponentType.of(FirstTickComponent.TYPE, FirstTickComponent::new));
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        ESAssets.installServer(ESAssets.of(new FirstTickLibrary()));
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        ESLevelRuntime.tick(entity);
        FirstTickComponent component = ESEntityRuntime.find(entity, FirstTickComponent.class);
        assertTrue(helper, "the tree built the component", component != null);
        assertEq(
                helper,
                "and its first tick's multicast was sent, not stopped for want of a slot",
                Boolean.TRUE,
                component.sentOnFirstTick);
        helper.succeed();
    }
}
