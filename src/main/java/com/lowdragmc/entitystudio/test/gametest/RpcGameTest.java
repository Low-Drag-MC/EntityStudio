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
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.RandomIntNode;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>Remote calls, on the one side a GameTest has</b> (doc 24 §6): a Java component's declared
 * calls and a script's entry nodes, routed by kind, authorised by who sent them, addressed by the
 * runtime's rpc slots. The message is fed back through the receive paths on the same process, so
 * the codec and the addressing are exercised; the other two copies — the client that owns the
 * entity and the one that only watches — are {@code es_mp_script_rpc}'s.
 *
 * <h2>⚠️ Two things here provably cannot be, and are not silently skipped</h2>
 *
 * <ol>
 *   <li><b>The multicast's fan-out is never delivered.</b> {@code ESRpc.call} ends a multicast with
 *       {@code for (ServerPlayer watcher : ESStateSync.recipients(level, host)) sendToPlayer(..)},
 *       and neither half of that can run here. A GameTest level has no players, so the list is
 *       empty; and the only players one can make, {@code helper.makeMockServerPlayerInLevel},
 *       carry a connection that has negotiated no channels, so the first {@code sendToPlayer}
 *       would throw {@code Payload entitystudio:rpc may not be sent to the client!}
 *       ({@code NetworkRegistry.checkPacket} → {@code ServerCommonPacketListenerImpl.send}). The
 *       same fact is why {@code VanillaMovementGameTest} and {@code OrientationGameTest} both say
 *       a mock player cannot carry a prefab. What is asserted below is therefore everything up to
 *       the send — that the call runs here, that it reports itself sent, and that its message
 *       decodes back into the same call on a receiver. That the copies really get it is
 *       {@code es_mp_script_rpc}'s, on two real connections.</li>
 *   <li><b>The accepting side of the owner gate is reachable now, and reached.</b> It used to
 *       accept only when the entity the message names <i>was</i> the sender, which needed a tree
 *       mounted on a {@code ServerPlayer} — and mounting is a replicated data attachment, whose
 *       sync throws on a mock player's connection for the reason above. Since the gate became
 *       "the sender <b>owns</b> the entity" ({@code ESEntityRuntime.owningPlayer}) it can be
 *       satisfied by a body a mock player merely rides, which
 *       {@code aServerCallIsAcceptedFromThePlayerDrivingTheBody} does with a boat. Both ways the
 *       gate <b>rejects</b> are pinned here too; what remains only in {@code es_mp_script_rpc} is
 *       a real client's Server RPC on its own replicated body.</li>
 * </ol>
 */
@GameTestHolder(EntityStudio.MODID)
public final class RpcGameTest {

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "rpc");
    private static final String MOUNT = "body";
    private static final String SCRIPT_REF = "estest:rpc_script";

    private RpcGameTest() {}

    // ---- a Java component with three calls ----

    static final class PingComponent extends ESComponent {

        static final String TYPE = "es_test:ping";
        static final List<String> CALLS = new ArrayList<>();

        int lastInt;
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
                    .client("pong", RpcArgs.of(RpcArgTypes.STRING), (self, args, call) -> CALLS.add("pong:" + args[0]))
                    // ⚠️ The switch makes the handler itself blow up, which is a different outcome
                    // from a validator saying no: one leaves the server having decided the event
                    // happened, the other leaves it having decided nothing.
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
                return kind.cast(PREFAB.toString().equals(ref) ? template() : null);
            }
            return kind == ESAssetKinds.SCRIPT && SCRIPT_REF.equals(ref) ? kind.cast(script) : null;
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

    /** ⚠️ Any entity, not only ours — {@code EntityMixin} makes every entity an {@link IESEntity}. */
    private static <T extends Entity> T mountTree(T entity, @Nullable CompoundTag script) {
        ESAssets.installServer(ESAssets.of(new Library(script)));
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

    /**
     * A multicast runs on the server first, and reports itself sent — <b>including when its own
     * handler threw</b>.
     *
     * <p>Unreal's rule and doc 24 §6's: once the server's handler has been called the event has
     * happened, and the copies' handlers are not the one that failed, so they are still told. The
     * return value is the whole observable here (see the class note on why the send itself cannot
     * be), and it is not a formality: it is exactly what a {@code ran != Outcome.RAN} in place of
     * {@code ran == Outcome.REFUSED} would turn from true into false, silently swallowing the
     * broadcast for every copy whenever one server-side handler had a bad day.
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

        // The contrast, so "true" above is not simply what this method always returns. ⚠️ It is
        // drawn on the SERVER kind, because it cannot be drawn on this one: ESRpcSchema.Builder
        // offers no validator overload for multicast, so no multicast in the mod has one and the
        // `ran == REFUSED` arm of the multicast case has nothing anywhere that can reach it. That
        // arm is therefore uncovered — a mutation deleting it would let a refused multicast fan
        // out — and it is uncovered because there is no way to declare the validator it guards.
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
     * A server call is accepted only from the player the entity the message names <b>is</b>. Two
     * senders, two different reasons the gate says no, and they are two tests in one method because
     * one of them alone does not pin the rule.
     *
     * <ol>
     *   <li>the message names <b>this pig-shaped entity</b>, which is not a player at all;</li>
     *   <li>the message names <b>another player</b>, so the drop is not merely "the named entity
     *       is not a player".</li>
     * </ol>
     *
     * <p>⚠️ Case 2 is weaker than it looks and is written down as such. A GameTest cannot give a
     * mock player a tree (see the class note), so a message naming one resolves to no component
     * either way: with the gate, it is dropped at the gate; without it, {@code resolve} finds
     * nothing and the call is <b>held</b> for a tree that will never come. Both leave the handler
     * unrun, so this pins the outcome an author cares about — one player's call on another's body
     * runs nothing — and not the line that produces it. The line itself is covered where the
     * accepting side exists, in {@code es_mp_script_rpc}.
     *
     * <p>The accepting side is not here and cannot be — see the class note: a tree cannot be
     * mounted on a mock player, so no message a GameTest can build ever names its own sender's
     * body. {@code es_mp_script_rpc} accepts one, from a real client.
     */
    @GameTest(template = "empty", batch = "esMockPlayer")
    @PrefixGameTestTemplate(false)
    public static void aServerCallForAnEntityTheSenderIsNotIsDropped(GameTestHelper helper) {
        StudioEntity entity = mounted(helper, null);
        PingComponent ping = pingOf(helper, entity);
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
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

            // the same call, re-addressed to a second player: still not the sender, still refused,
            // and this time the named entity IS a player
            ESStateBytes out = new ESStateBytes();
            out.varInt(victim.getId());
            out.i16(runtime.rpcShapeHash());
            out.varInt(runtime.rpcSlotOf(ping));
            out.varInt(ping.rpcSchema().indexOf("ping"));
            ping.rpcSchema().byName("ping").args().write(out, new Object[] {5});
            ESRpc.receiveOnServer(out.toByteArray(), stranger);
            assertTrue(
                    helper,
                    "nor did one player's call on ANOTHER player's body: " + PingComponent.CALLS,
                    PingComponent.CALLS.isEmpty());
            assertEq(helper, "and that argument never landed either", 0, ping.lastInt);
        } finally {
            // ⚠️ …and the held call with them. A message for an entity with no tree is parked in
            // ESRpc's static pending map, keyed by entity id, and these two entities are about to
            // stop existing — leaving it there would hand the next test in this batch a call
            // waiting on an id the level may hand out again.
            ESRpc.clearPending(false);
            helper.getLevel().getServer().getPlayerList().remove(stranger);
            helper.getLevel().getServer().getPlayerList().remove(victim);
        }
        helper.succeed();
    }

    /**
     * <b>A player may call a server rpc on the body they are driving, not only on the one they are.</b>
     *
     * <p>Unreal's rule: a client may call a server rpc on any actor it <i>owns</i>, and ownership is
     * a walk — {@code AActor::GetNetOwningPlayer} recurses into {@code Owner}, and a {@code Pawn}
     * answers with its controller's player. The gate here used to be {@code entity == sender}, which
     * is the walk with its first step and nothing else, so a script on anything but a player's own
     * body could never send one. {@code ESEntityRuntime.owningPlayer} is that walk over the
     * relationships Minecraft has.
     *
     * <p>A boat because it is the plainest of them: its controlling passenger is whoever is aboard,
     * with no taming or saddle in the way, and a boat carries an ES tree like anything else does
     * ({@code EntityMixin}). What is asserted is the <b>gate</b>, so the entity only has to be one a
     * player can own.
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
        ping.rpcSchema().byName("shout").args().write(out, new Object[] {"waited", new Vector3f()});
        ESRpc.receiveOnClient(out.toByteArray(), helper.getLevel());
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

    /**
     * A level unloading mid-game — a simulation's sandbox (doc 63) — lets go of the calls held for its own entities
     * only: one held here still runs when its tree is built.
     */
    @GameTest(template = "empty", timeoutTicks = 20_000)
    @PrefixGameTestTemplate(false)
    public static void anotherLevelUnloadingKeepsTheCallsHeldHere(GameTestHelper helper) {
        StudioEntity ready = mounted(helper, null);
        PingComponent ping = pingOf(helper, ready);
        ESEntityRuntime runtime = ESEntityRuntime.of(ready);
        StudioEntity fresh = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        IESEntity.of(fresh).addESMount(new ESMount(MOUNT, PREFAB, ESMountFlags.CONTROL_ONLY));
        PingComponent.CALLS.clear();
        ESStateBytes out = new ESStateBytes();
        out.varInt(fresh.getId());
        out.i16(runtime.rpcShapeHash());
        out.varInt(runtime.rpcSlotOf(ping));
        out.varInt(ping.rpcSchema().indexOf("shout"));
        ping.rpcSchema().byName("shout").args().write(out, new Object[] {"kept", new Vector3f()});
        ESRpc.receiveOnClient(out.toByteArray(), helper.getLevel());

        var owner = helper.makeMockServerPlayerInLevel();
        var sandbox = Sandboxes.create(helper.getLevel().getServer(), SimulationStage.FLAT, owner);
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
        ping.rpcSchema().byName("shout").args().write(out, new Object[] {"x", new Vector3f()});
        ESRpc.receiveOnClient(out.toByteArray(), helper.getLevel());
        assertTrue(helper, "nothing ran: " + PingComponent.CALLS, PingComponent.CALLS.isEmpty());
        helper.succeed();
    }

    /**
     * A client call on an entity no player owns has no client to go to, and runs on the server — Unreal's
     * "role authority object calling a client RPC locally (ie AI owned objects)" ({@code Actor.cpp:5627}). It
     * was dropped, which was stricter than Unreal.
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
        var localVar = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "local",
                        Boolean.class,
                        false,
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel call = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(300, 0));
        GraphAuthoring.setOption(call, "name", "hello");
        GraphAuthoring.wire(model, begin, "next", call, "trigger");
        NodeModel sent = setFrom(model, "sent", call, "sent", 600, 0);
        GraphAuthoring.wire(model, call, "next", sent, "trigger");
        // ⚠️ AFTER the call: the call ran the rpc entry on this same runner, and the nodes that
        // follow must still see the run's context — a nested run used to wipe it, so `ok` read false
        NodeModel hostAfter =
                GraphAuthoring.addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(800, 100));
        NodeModel hostOk = GraphAuthoring.addNode(model, NotNullNode.class, new Vector2f(850, 200));
        GraphAuthoring.wire(model, hostAfter, MemberNodes.RESULT, hostOk, "in");
        NodeModel after = setFrom(model, "after", hostOk, "out", 900, 0);
        GraphAuthoring.wire(model, sent, "next", after, "trigger");
        // what the entry set, read after the call: a call run on this machine is a plain call, as Unreal's (doc 52
        // §4.17)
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
     * <b>An rpc entry declares its parameters, and both ends follow the declaration.</b> Before this
     * every call carried one compound, which the caller built with the {@code mc/nbt} nodes and the
     * receiver took apart with them — the keys agreed only because one author typed both, and the
     * types agreed with nothing at all.
     *
     * <p>The declaration is read out of the same asset on both sides, so nothing about it travels;
     * what travels is the values, in order, under the wire types the registry gave them. Asserted
     * through the whole path — the caller's pins, the codec, the entry's pins — because a
     * declaration that only agreed with itself would pass a shallower test.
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
     * <b>A script saved against a pin this build deleted says so on load.</b>
     *
     * <p>⚠️ The half nothing else reports. LDLib2 keeps a vanished port that still has a <b>wire</b>
     * as a placeholder on the node, so that case announces itself on the canvas — but a pin that
     * only carried a <b>constant</b> is removed outright and the value goes with it, silently. An
     * author who had typed a compound into an old {@code Call Server RPC} would open the script, see
     * a node that looks fine, and find the call sending nothing.
     *
     * <p>The graph is saved by this build and then given the pin's value where a build with the pin
     * kept it — one level down, under the serializer's {@code _additional}. ⚠️ A tag built by hand
     * from nothing is how this test once passed against a reader that found nothing in a real save:
     * both had the nesting wrong the same way.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptSavedAgainstADeletedPinSaysSoOnLoad(GameTestHelper helper) {
        ESRpc.forgetWarnings();
        EsScriptGraph graph = new EsScriptGraph();
        GraphAuthoring.addNode(graph.graphModel, EsScriptNodes.CallServerRpc.class, new Vector2f());
        CompoundTag saved = graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
        net.minecraft.nbt.ListTag nodes =
                saved.getCompound("_additional").getList("nodes", net.minecraft.nbt.Tag.TAG_COMPOUND);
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
     * <b>The whole owner walk, not just the hop the rpc test happens to use.</b>
     *
     * <p>The gate above rides on {@code ESEntityRuntime.owningPlayer}, and only its
     * {@code getControllingPassenger} step had a test — deleting the {@code OwnableEntity} step or
     * the {@code Projectile} step, or the hop cap, changed nothing anywhere. They are three
     * different ways for a client to acquire the right to call a server rpc on a body, so each is
     * worth its own line.
     *
     * <p>⚠️ The cap is not a nicety. These are three fields any mod may set, and the walk runs
     * <b>inside the packet handler</b>: a cycle is a hung server thread, not a refused call. Vanilla
     * cannot make one — {@code startRiding} refuses a loop — so the cycle here is built by hand, by
     * tying two projectiles' owners to each other, which is exactly what an unlucky mod would do.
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
     * <b>Every registered argument type has a pin, and that pin resolves back to it.</b>
     *
     * <p>⚠️ This round trip is what the whole declaration path rests on and nothing asserted it. A
     * declaration is stored as the <b>pin's</b> type; {@code rpcArgsOf} turns that back into a wire
     * type with {@link RpcArgHandles#typeOf}, and when that answers null it substitutes a compound
     * behind one log line — a float pin whose value crosses as an empty {@code CompoundTag} and
     * arrives as null. A type registered with a handle nothing maps back is therefore not a
     * compile error, not a crash, and not a red test: it is a pin that quietly carries nothing.
     *
     * <p>A GameTest because a type handle resolves through the registries, which exist once the
     * game does.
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
        // ⚠️ The half whose omission is SILENT. A type that says "my pin is the live thing" but
        // never says how the address becomes one hands the handler the address: the graph reads an
        // ESObjectRef off a pin declared as an ESObject and quietly does nothing. Nothing else in
        // the suite would go red for it, so it is asserted structurally — a declared carrier that
        // arrives as itself has no way back.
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

        // ⚠️ And the conversion a unit test cannot make: a LIVE entity handed to the pin, coerced to
        // the id it travels as. The unit test can only start from an EntityRef, which skips the
        // very step "an author hands over the live thing" names.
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
     * <b>A Call node saved before its entry keeps its pins, its wires and its constants.</b>
     *
     * <p>⚠️ The load builds one node at a time and each defines itself as it arrives, so a call node
     * whose pins are read off <i>another</i> node has none of them when it is built first — and the
     * wires and embedded constants on those pins are dropped, silently, on every load. Which node
     * comes first is the order they were saved in, which is the order the author happened to make
     * them: dropping a Call and then writing the entry is the way round an author follows the
     * execution flow.
     *
     * <p>The custom event answered this with a mirror the caller writes down before the save
     * ({@code EventParams.mirrorCallers}) and its own test; the rpc entries inherited the mechanism
     * but not the mirror. Three built-in blueprints work around it by declaring every entry before
     * anything calls one, which is the workaround this makes unnecessary.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCallSavedBeforeItsEntryKeepsItsPinsWiresAndConstantsThroughALoad(GameTestHelper helper) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        // ⚠️ the CALL first: that is the order this is about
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
     * <b>An object crosses the wire as an address and arrives as the receiver's own object.</b>
     *
     * <p>The three reference types ({@code entity}, {@code object_ref}, {@code component_ref}) are
     * the ones whose pin is not what travels: an author wires an {@code ESObject}, the wire carries
     * a uuid, and the entry hands the graph the object <b>that uuid names on this side</b>. Both
     * conversions are asserted through the real path — {@code ESRpc.encode} coerces on the way out,
     * {@code receiveOnClient} decodes, and the entry's own pin feeds Get ESObject Info.
     *
     * <p>⚠️ Encoded and received rather than called locally, so that the <b>message</b> is what the
     * entry is fed. A local call is not a shortcut past the codec — {@code ESRpc.copy} puts even a
     * local run's arguments through it on purpose — but it never builds the frame, and the frame is
     * where a uuid either survives or does not.
     *
     * <p>⚠️⚠️ The object sent is a <b>child</b>, not the owner. Resolving against the receiver's tree
     * would look right for the owner whether or not the uuid survived the trip, because a target pin
     * that resolves to nothing falls back to the owner ({@code ScriptTargets}). A child has no such
     * second way of being found.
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

        // Begin Play ran on enable, called "hello" on the server — which runs at once — and the
        // entry recorded what it was given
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

    /** Multicasts on its first tick, which is when a script's {@code Begin Play} runs. */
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
     * ⭐ A call made in a tree's first tick is addressable. The slots used to be rebuilt only after the pump,
     * so a {@code Begin Play} remote call from a client found no slot and was dropped ("no rpc slot on its
     * entity yet") — every multi-client scenario whose script calls the server from {@code Begin Play} went
     * red on it. On the server the same gap shows as a multicast that runs here and tells nobody.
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
