package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.core.rpc.RpcArgs;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.ESStatePayload;
import com.lowdragmc.entitystudio.runtime.entity.ESStateReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.far.FarBodies;
import com.lowdragmc.entitystudio.runtime.far.FarBodiesPayload;
import com.lowdragmc.entitystudio.runtime.far.FarBodyWire;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpcPayload;
import com.lowdragmc.minebox3d.physics.Body;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.entity.decoration.PaintingVariants;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Bodies seen from further than Minecraft sends them (doc 99 §2.3): who is told of one and what, through its chunk
 * going, a restart, its chunk coming back and its end. What a player's client then draws is the uitest's
 * ({@code es_far_visibility}).
 */
@GameTestHolder(EntityStudio.MODID)
public final class FarVisibilityGameTest {

    private static final String BATCH = "es_far_visibility";
    /** Alone: it puts what was read from the disk in place of what the level has. */
    private static final String RESTART = "es_far_visibility_restart";

    /** Alone: it sets how far the server lets any be seen. */
    private static final String LIMIT = "es_far_visibility_limit";

    /** Alone: it sets the server's view distance. */
    private static final String VIEW_DISTANCE = "es_far_visibility_view_distance";

    /** Alone: others have the prefabs read again, and what is told of one is then not ready for up to ten ticks. */
    private static final String AT_ONCE = "es_far_visibility_at_once";

    private static final ResourceLocation SEEN = ResourceLocation.fromNamespaceAndPath("estest", "far_seen");
    /** One that a test takes away and puts back. */
    private static final ResourceLocation PASSING = ResourceLocation.fromNamespaceAndPath("estest", "far_passing");
    /** A crate the physics moves. */
    private static final ResourceLocation CRATE = ResourceLocation.fromNamespaceAndPath("estest", "far_crate");

    /** One seen from no further than its chunk is loaded at a view distance of eight. */
    private static final ResourceLocation NEAR = ResourceLocation.fromNamespaceAndPath("estest", "far_near");

    private static final float DISTANCE = 400f;

    static {
        ESComponents.register(ESComponentType.of(Held.TYPE, Held::new));
        Prefabs.register(SEEN, FarVisibilityGameTest::seen);
        Prefabs.register(PASSING, FarVisibilityGameTest::seen);
        Prefabs.register(NEAR, () -> {
            ESObject root = seen();
            root.setVisibleDistance(100f);
            return root;
        });
        Prefabs.register(CRATE, () -> {
            ESObject root = seen();
            ColliderComponent box = new ColliderComponent();
            box.shape().kind = EsShape.Kind.BOX;
            box.shape().halfExtents.set(0.5f, 0.5f, 0.5f);
            box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            root.addComponent(box);
            RigidBodyComponent body = new RigidBodyComponent();
            body.setEnableGravity(false);
            root.addComponent(body);
            return root;
        });
    }

    private static ESObject seen() {
        ESObject root = new ESObject("seen");
        root.setVisibleDistance(DISTANCE);
        root.addComponent(new Held());
        return root;
    }

    private FarVisibilityGameTest() {}

    /** Holds a number, and bytes to take up room, that are saved and sent; and calls out. */
    static final class Held extends ESComponent {
        static final String TYPE = "estest:far_held";

        int held;
        byte[] room = {};
        int ticks;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {
            builder.as(Held.class).multicast("call", RpcArgs.of(RpcArgTypes.INT), (self, args, call) -> {});
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            super.defineState(builder);
            builder.as(Held.class)
                    .varInt(
                            "held",
                            ESStateField.NET | ESStateField.SAVE,
                            each -> each.held,
                            (each, next) -> each.held = next)
                    .custom(
                            "room",
                            ESStateField.NET | ESStateField.SAVE,
                            (each, out) -> out.bytes(each.room, 0, each.room.length),
                            (each, in) -> each.room = in.bytes());
        }

        void hold(int value) {
            held = value;
            markStateDirty();
        }

        @Override
        public void updateTick(float deltaSeconds) {
            ticks++;
        }
    }

    /** A chunk far from everything, loaded and ticking only while it is forced. */
    private record Ground(ServerLevel level, ChunkPos chunk, int y) {

        static Ground of(GameTestHelper helper, int apart) {
            BlockPos far = helper.absolutePos(new BlockPos(0, 60, 0)).offset(6000 + 1200 * apart, 0, 3000);
            return new Ground(helper.getLevel(), new ChunkPos(far), far.getY());
        }

        void force(boolean on) {
            level.setChunkForced(chunk.x, chunk.z, on);
        }

        Vec3 middle() {
            return new Vec3(chunk.getMinBlockX() + 8.5, y, chunk.getMinBlockZ() + 8.5);
        }

        boolean ticks() {
            return level.isPositionEntityTicking(BlockPos.containing(middle()));
        }

        /** The chunk next to it, loaded by it and not ticked. */
        Ground beside() {
            return new Ground(level, new ChunkPos(chunk.x + 1, chunk.z), y);
        }

        StudioEntity put(Vec3 at) {
            return put(at, UUID.randomUUID());
        }

        StudioEntity put(Vec3 at, UUID id) {
            return put(at, id, SEEN);
        }

        StudioEntity put(Vec3 at, UUID id, ResourceLocation prefab) {
            return put(ESEntities.STUDIO_ENTITY.get().create(level), at, id, prefab);
        }

        StudioEntity put(StudioEntity body, Vec3 at, UUID id, ResourceLocation prefab) {
            body.setUUID(id);
            body.setPos(at);
            body.setPrefabRef(prefab);
            level.addFreshEntity(body);
            return body;
        }
    }

    /** One looked at in the same tick of the ten between two looks as every other such. */
    private static UUID idInSlot(int slot) {
        UUID id = UUID.randomUUID();
        while (Math.floorMod(id.hashCode(), 10) != slot) {
            id = UUID.randomUUID();
        }
        return id;
    }

    /** What one player's client was told. */
    private static final class Watcher {
        ServerPlayer player;
        private final EmbeddedChannel channel;
        private final Map<UUID, FarBodiesPayload.Body> bodies = new HashMap<>();
        /** How many times it was told the state of a body. */
        int states;
        /** How often one was told from the start. */
        int looks;

        /** How many packets each removed a body and told of one from the start, with its state. */
        int handedOver;

        int clears;
        int calls;
        /** The most one payload took, and how many told of any body. */
        int mostBytes;

        int payloads;

        Watcher(GameTestHelper helper, Vec3 at) {
            player = helper.makeMockServerPlayerInLevel();
            channel = (EmbeddedChannel) player.connection.getConnection().channel();
            var channels = ChannelAttributes.getOrCreateCommonChannels(
                    player.connection.getConnection(), ConnectionProtocol.PLAY);
            channels.add(FarBodiesPayload.TYPE.id());
            channels.add(ESStatePayload.TYPE.id());
            channels.add(ESRpcPayload.TYPE.id());
            channels.add(SyncAttachmentsPayload.TYPE.id());
            stand(at);
        }

        void stand(Vec3 at) {
            player.teleportTo((ServerLevel) player.level(), at.x, at.y, at.z, 0f, 0f);
            ((ServerLevel) player.level()).getChunkSource().move(player);
        }

        /** Takes in what was sent since; a chunk batch is acknowledged as a client does, or it is sent no other. */
        Watcher read() {
            channel.flushOutbound();
            for (Object sent; (sent = channel.readOutbound()) != null; ) {
                int looksBefore = looks, statesBefore = states;
                boolean removes = take(sent);
                if (sent instanceof ClientboundBundlePacket bundle) {
                    for (Object part : bundle.subPackets()) {
                        removes |= take(part);
                    }
                }
                handedOver += removes && looks > looksBefore && states > statesBefore ? 1 : 0;
            }
            return this;
        }

        /** @return whether it removes an entity */
        private boolean take(Object sent) {
            if (sent instanceof ClientboundChunkBatchFinishedPacket) {
                player.connection.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(64f));
            } else if (sent instanceof ClientboundCustomPayloadPacket packet) {
                if (packet.payload() instanceof ESStatePayload state) {
                    // one goes out every tick, for its frame number alone when there is nothing to tell
                    ESStateBytes in = ESStateBytes.reading(state.message());
                    in.varLong();
                    states += in.varInt();
                } else if (packet.payload() instanceof FarBodiesPayload far) {
                    take(overTheWire(far));
                } else if (packet.payload() instanceof ESRpcPayload call) {
                    calls += call.messages().size();
                }
            }
            return sent instanceof ClientboundRemoveEntitiesPacket;
        }

        private void take(FarBodiesPayload far) {
            if (far.clear()) {
                clears++;
                bodies.clear();
            }
            far.gone().forEach(bodies::remove);
            for (FarBodiesPayload.Body body : far.bodies()) {
                looks += body.look() == null ? 0 : 1;
                FarBodiesPayload.Body before = bodies.get(body.id());
                bodies.put(
                        body.id(),
                        new FarBodiesPayload.Body(
                                body.id(),
                                body.entityId(),
                                body.look() != null || before == null ? body.look() : before.look(),
                                body.state() != null || before == null ? body.state() : before.state(),
                                body.motion() != null || before == null ? body.motion() : before.motion()));
            }
        }

        private FarBodiesPayload overTheWire(FarBodiesPayload payload) {
            RegistryFriendlyByteBuf buffer =
                    new RegistryFriendlyByteBuf(Unpooled.buffer(), player.registryAccess(), ConnectionType.NEOFORGE);
            try {
                FarBodiesPayload.STREAM_CODEC.encode(buffer, payload);
                mostBytes = Math.max(mostBytes, buffer.readableBytes());
                payloads += payload.bodies().isEmpty() ? 0 : 1;
                return FarBodiesPayload.STREAM_CODEC.decode(buffer);
            } finally {
                buffer.release();
            }
        }

        /** What it was told of {@code id} so far, each part as it was told last; null while it sees nothing of it. */
        FarBodiesPayload.@Nullable Body of(UUID id) {
            return read().bodies.get(id);
        }

        /** Told of it as it was when it left. */
        boolean isAway(UUID id) {
            FarBodiesPayload.Body told = of(id);
            return told != null && told.entityId() == FarBodiesPayload.Body.NOT_LOADED;
        }

        /** Told of it as it is, by its number. */
        boolean isLive(Entity body) {
            FarBodiesPayload.Body told = of(body.getUUID());
            return told != null && told.entityId() == body.getId();
        }

        FarBodyWire.Motion motion(UUID id) {
            return FarBodyWire.Motion.read(of(id).motion());
        }

        boolean tracks(Entity body) {
            return ((ServerLevel) body.level())
                    .getChunkSource()
                    .chunkMap
                    .getPlayersWatching(body)
                    .contains(player);
        }

        void leave() {
            player.server.getPlayerList().remove(player);
        }
    }

    private static Held held(Entity body) {
        ESEntityRuntime trees = ESEntityRuntime.of(body);
        List<Held> all = trees == null ? List.of() : trees.findAllCached(Held.class);
        if (all.isEmpty()) {
            throw new GameTestAssertException("no trees on " + body);
        }
        return all.getFirst();
    }

    private static ESObject root(Entity body) {
        return ESEntityRuntime.of(body).all().getFirst().root();
    }

    /** The number in a whole state, as a client's trees of the same prefab take it. */
    private static int heldIn(byte @Nullable [] state, Entity sameKind) {
        if (state == null || !ESStateReceiver.applyWhole(ESEntityRuntime.of(sameKind), state, 0)) {
            throw new GameTestAssertException("no state that its trees take: " + (state == null ? "none" : "other"));
        }
        return held(sameKind).held;
    }

    /** One body: told of from afar, its state and its place as they change; no further than it says; told when it ends. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aFarBodyIsToldOfAndItsStateAsItChanges(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 0);
        StudioEntity[] body = new StudioEntity[1];
        Watcher[] watcher = new Watcher[2];
        int[] states = new int[1], looks = new int[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    body[0] = ground.put(ground.middle());
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                    watcher[1] = new Watcher(helper, ground.middle().add(500, 0, 0));
                })
                .thenWaitUntil(() -> {
                    FarBodiesPayload.Body told = watcher[0].of(body[0].getUUID());
                    assertTrue(
                            helper,
                            "⭐ told of it, and its state after it",
                            told != null && told.entityId() == body[0].getId() && watcher[0].states > 0);
                })
                .thenExecute(() -> {
                    FarBodiesPayload.Body told = watcher[0].of(body[0].getUUID());
                    assertTrue(helper, "not by Minecraft", !watcher[0].tracks(body[0]));
                    assertTrue(helper, "what it is and where", told.look() != null && told.motion() != null);
                    assertTrue(
                            helper,
                            "⭐ one of its watchers",
                            ESStateSync.isTold(ground.level(), body[0], watcher[0].player));
                    assertTrue(helper, "⭐ who stands past its distance is not", watcher[1].of(told.id()) == null);
                    states[0] = watcher[0].states;
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ nothing sent while nothing changes", states[0], watcher[0].read().states);
                    held(body[0]).hold(5);
                    body[0].setPos(body[0].position().add(3, 1, 0));
                })
                .thenIdle(4)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ its number sent once", states[0] + 1, watcher[0].read().states);
                    assertEq(
                            helper,
                            "⭐ and where it is",
                            body[0].getX(),
                            watcher[0].motion(body[0].getUUID()).x(),
                            1e-9);
                    root(body[0]).setVisibleDistance(200f);
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "⭐ seen less far, no longer told", watcher[0].of(body[0].getUUID()) == null))
                .thenExecute(() -> {
                    assertTrue(
                            helper, "nor its state", !ESStateSync.isTold(ground.level(), body[0], watcher[0].player));
                    assertTrue(helper, "kept: it is still seen from afar", has(ground, body[0].getUUID()));
                    root(body[0]).setVisibleDistance(DISTANCE);
                })
                .thenWaitUntil(() -> assertTrue(helper, "⭐ and again", watcher[0].of(body[0].getUUID()) != null))
                .thenExecute(() -> root(body[0]).setEnabled(false))
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "⭐ switched off, it is forgotten",
                        watcher[0].of(body[0].getUUID()) == null && !has(ground, body[0].getUUID())))
                .thenExecute(() -> root(body[0]).setEnabled(true))
                .thenWaitUntil(() ->
                        assertTrue(helper, "⭐ switched on, told of again", watcher[0].of(body[0].getUUID()) != null))
                // no further than Minecraft sends anything anyway
                .thenExecute(() -> root(body[0]).setVisibleDistance(32f))
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "⭐ seen from near alone, forgotten",
                        watcher[0].of(body[0].getUUID()) == null && !has(ground, body[0].getUUID())))
                .thenExecute(() -> root(body[0]).setVisibleDistance(DISTANCE))
                .thenWaitUntil(() -> assertTrue(
                        helper, "⭐ at some distance again, told of again", watcher[0].of(body[0].getUUID()) != null))
                .thenExecute(() -> {
                    // as when it goes where the level is not up yet, alive
                    body[0].setSaved(false);
                    looks[0] = watcher[0].read().looks;
                    FarBodies.left(ground.level(), body[0]);
                    assertTrue(helper, "not saved, nothing kept", !has(ground, body[0].getUUID()));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "⭐ back, told of anew",
                        watcher[0].of(body[0].getUUID()) != null && watcher[0].looks == looks[0] + 1))
                .thenExecute(() -> body[0].discard())
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ ended, told at once", watcher[0].of(body[0].getUUID()) == null);
                    assertTrue(helper, "⭐ and nothing kept", !has(ground, body[0].getUUID()));
                    watcher[0].leave();
                    watcher[1].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    private static boolean has(Ground ground, UUID id) {
        return saved(ground.level(), id) != null;
    }

    /** What the level's file would hold of {@code id}; null when it is not one of those seen from afar. */
    @Nullable
    private static CompoundTag saved(ServerLevel level, UUID id) {
        ListTag bodies =
                all(level).save(new CompoundTag(), level.registryAccess()).getList("bodies", Tag.TAG_COMPOUND);
        for (int i = 0; i < bodies.size(); i++) {
            if (bodies.getCompound(i).getUUID("uuid").equals(id)) {
                return bodies.getCompound(i);
            }
        }
        return null;
    }

    /** Walking away from it and back: at every moment the client has it from Minecraft or from here, never both. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void oneWhoWalksAwayIsToldOfItAllTheWhile(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 1);
        StudioEntity[] body = new StudioEntity[1];
        Watcher[] watcher = new Watcher[1];
        Runnable one = () -> {
            boolean near = watcher[0].tracks(body[0]);
            boolean far = watcher[0].of(body[0].getUUID()) != null;
            assertTrue(helper, "⭐ by one of the two: near " + near + ", far " + far, near != far);
        };
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    body[0] = ground.put(ground.middle());
                    watcher[0] = new Watcher(helper, ground.middle().add(4, 0, 0));
                })
                .thenWaitUntil(() -> {
                    watcher[0].read();
                    assertTrue(helper, "sent by Minecraft", watcher[0].tracks(body[0]));
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    one.run();
                    assertEq(helper, "not told of from afar yet", 0, watcher[0].handedOver);
                    watcher[0].stand(ground.middle().add(300, 0, 0));
                    assertTrue(helper, "away", !watcher[0].tracks(body[0]));
                    one.run();
                    assertEq(helper, "⭐ removed and told of from afar in one packet", 1, watcher[0].handedOver);
                })
                .thenExecuteFor(25, one)
                .thenExecute(() -> watcher[0].stand(ground.middle().add(4, 0, 0)))
                .thenExecuteFor(30, one)
                .thenWaitUntil(() -> {
                    one.run();
                    assertTrue(helper, "sent by Minecraft again", watcher[0].tracks(body[0]));
                })
                .thenExecute(() -> {
                    body[0].discard();
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    /**
     * Its chunk back, its trees run a tick before they have what it was saved with, and till then it is told of as it
     * was. One of ten looked at in each of the ten ticks between two looks.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itIsToldOfAsItIsOnceItHasItsSavedState(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 4);
        ServerLevel level = ground.level();
        List<StudioEntity> put = new ArrayList<>();
        List<UUID> ids = new ArrayList<>();
        Watcher[] watcher = new Watcher[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    for (int i = 0; i < 10; i++) {
                        UUID id = idInSlot(i);
                        ids.add(id);
                        put.add(ground.put(ground.middle(), id));
                    }
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(() -> {
                    for (StudioEntity body : put) {
                        assertTrue(
                                helper, "told of each", watcher[0].of(body.getUUID()) != null && held(body).ticks > 1);
                    }
                })
                .thenExecute(() -> {
                    put.forEach(body -> held(body).hold(7));
                    ground.force(false);
                })
                .thenWaitUntil(() -> {
                    for (UUID id : ids) {
                        FarBodiesPayload.Body told = watcher[0].of(id);
                        assertTrue(
                                helper,
                                "each told of as not loaded",
                                told != null && told.entityId() == FarBodiesPayload.Body.NOT_LOADED);
                    }
                })
                .thenExecute(() -> ground.force(true))
                .thenWaitUntil(() -> {
                    int back = 0;
                    for (UUID id : ids) {
                        FarBodiesPayload.Body told = watcher[0].of(id);
                        assertTrue(helper, "told of all the while", told != null);
                        if (told.entityId() != FarBodiesPayload.Body.NOT_LOADED) {
                            back++;
                            if (held(level.getEntity(id)).held != 7) {
                                helper.fail("⭐ told of as it is before it has its saved state");
                            }
                        }
                    }
                    assertEq(helper, "each back", 10, back);
                })
                .thenExecute(() -> {
                    ids.forEach(id -> level.getEntity(id).discard());
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    /**
     * Its chunk goes, and it is told of as it was; the server starts again, and still; its chunk comes back, and it is
     * told of as it is; and one whose chunk is back without it is forgotten.
     */
    @GameTest(template = "empty", batch = RESTART, timeoutTicks = 2400)
    @PrefixGameTestTemplate(false)
    public static void itIsSeenAsItWasWhileItsChunkIsAway(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 2);
        ServerLevel level = ground.level();
        Ground beside = new Ground(level, new ChunkPos(ground.chunk().x + 40, ground.chunk().z), ground.y());
        StudioEntity[] body = new StudioEntity[1];
        // of the same prefab, to read a state with
        StudioEntity[] reader = new StudioEntity[1];
        UUID[] id = new UUID[1];
        UUID nobody = UUID.randomUUID();
        byte[][] look = new byte[1][];
        Watcher[] watcher = new Watcher[1];
        ground.force(true);
        beside.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "both chunks tick", ground.ticks() && beside.ticks()))
                .thenExecute(() -> {
                    body[0] = ground.put(ground.middle());
                    id[0] = body[0].getUUID();
                    reader[0] = beside.put(beside.middle());
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 200));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "told of it",
                        watcher[0].of(id[0]) != null && held(body[0]).ticks > 1 && held(reader[0]).ticks > 1))
                .thenExecute(() -> {
                    held(body[0]).hold(7);
                    ground.force(false);
                })
                .thenWaitUntil(() -> assertTrue(helper, "its chunk went", body[0].isRemoved()))
                .thenWaitUntil(() -> {
                    FarBodiesPayload.Body told = watcher[0].of(id[0]);
                    assertTrue(helper, "⭐ told of all the while", told != null);
                    assertEq(helper, "⭐ as not loaded", FarBodiesPayload.Body.NOT_LOADED, told.entityId());
                })
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ with its number",
                            7,
                            heldIn(watcher[0].of(id[0]).state(), reader[0]));
                    assertEq(
                            helper,
                            "where it was",
                            ground.middle().x,
                            watcher[0].motion(id[0]).x(),
                            1e-9);
                    // the server starts again: all that is kept is what the file holds
                    CompoundTag file = all(level).save(new CompoundTag(), level.registryAccess());
                    assertTrue(helper, "⭐ in the file", has(ground, id[0]));
                    // and one more, of a chunk that is loaded and does not have it
                    CompoundTag gone = saved(level, id[0]).copy();
                    gone.putUUID("uuid", nobody);
                    gone.putLong("chunk", beside.chunk().toLong());
                    file.getList("bodies", Tag.TAG_COMPOUND).add(gone);
                    level.getDataStorage().set(FarBodies.ID, FarBodies.load(file, level.registryAccess()));
                    assertTrue(helper, "both read", has(ground, id[0]) && has(ground, nobody));
                    held(reader[0]).hold(0);
                    watcher[0].clears = 0;
                })
                .thenWaitUntil(() -> assertTrue(helper, "told by the new one", watcher[0].read().clears == 1))
                .thenWaitUntil(() -> assertTrue(helper, "⭐ told of it again", watcher[0].of(id[0]) != null))
                .thenIdle(12)
                .thenExecute(() -> {
                    FarBodiesPayload.Body told = watcher[0].of(id[0]);
                    assertEq(helper, "⭐ still not loaded", FarBodiesPayload.Body.NOT_LOADED, told.entityId());
                    assertEq(helper, "⭐ its number off the disk", 7, heldIn(told.state(), reader[0]));
                    assertEq(
                            helper,
                            "⭐ its prefab with it",
                            SEEN,
                            mountsIn(told, level).getFirst().prefab());
                    assertTrue(
                            helper,
                            "⭐ the one its chunk does not have, forgotten",
                            !has(ground, nobody) && watcher[0].of(nobody) == null);
                    look[0] = told.look();
                    FarBodies.reloaded(level);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "⭐ its prefabs read again, told anew",
                        watcher[0].of(id[0]).look() != look[0]))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "with its number still",
                            7,
                            heldIn(watcher[0].of(id[0]).state(), reader[0]));
                    ground.force(true);
                })
                .thenWaitUntil(() -> {
                    assertTrue(helper, "⭐ told of it as it loads", watcher[0].of(id[0]) != null);
                    assertTrue(
                            helper,
                            "back",
                            level.getEntity(id[0]) != null
                                    && watcher[0].of(id[0]).entityId()
                                            == level.getEntity(id[0]).getId());
                })
                .thenExecute(() -> {
                    Entity back = level.getEntity(id[0]);
                    assertEq(helper, "with its number", 7, held(back).held);
                    assertTrue(helper, "⭐ and its watcher again", ESStateSync.isTold(level, back, watcher[0].player));
                    back.discard();
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    assertTrue(helper, "ended", !has(ground, id[0]) && watcher[0].of(id[0]) == null);
                    reader[0].discard();
                    watcher[0].leave();
                    ground.force(false);
                    beside.force(false);
                })
                .thenSucceed();
    }

    /**
     * A painting of four blocks, whose middle is where they meet, stands for itself where it hangs: while its chunk is
     * here, away, and after the server started again; and it is seen from as far then, for how big it is.
     */
    @GameTest(template = "empty", batch = RESTART + "_hanging", timeoutTicks = 2400)
    @PrefixGameTestTemplate(false)
    public static void whatHangsOnABlockIsWhereItHangs(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 16);
        ServerLevel level = ground.level();
        BlockPos at = BlockPos.containing(ground.middle());
        Painting[] painting = new Painting[1];
        UUID[] id = new UUID[1];
        AABB[] covers = new AABB[1];
        Watcher[] watcher = new Watcher[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    for (BlockPos each : BlockPos.betweenClosed(at.offset(-2, -2, 1), at.offset(2, 2, 1))) {
                        level.setBlockAndUpdate(each, Blocks.STONE.defaultBlockState());
                    }
                    painting[0] = new Painting(
                            level,
                            at,
                            Direction.NORTH,
                            level.registryAccess()
                                    .registryOrThrow(Registries.PAINTING_VARIANT)
                                    .getHolderOrThrow(PaintingVariants.MATCH));
                    IESEntity.of(painting[0]).addESMount(new ESMount("far", SEEN, ESMountFlags.ADDITIVE));
                    level.addFreshEntity(painting[0]);
                    id[0] = painting[0].getUUID();
                    covers[0] = painting[0].getBoundingBox();
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(() -> assertTrue(helper, "told of it", watcher[0].isLive(painting[0])))
                .thenExecute(() -> {
                    assertEq(helper, "⭐ where it hangs", covers[0], hungAsTold(watcher[0], id[0], level));
                    ground.force(false);
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "its chunk went", painting[0].isRemoved() && watcher[0].isAway(id[0])))
                .thenExecute(() -> {
                    assertEq(helper, "⭐ and so with it away", covers[0], hungAsTold(watcher[0], id[0], level));
                    CompoundTag before = saved(level, id[0]);
                    CompoundTag file = all(level).save(new CompoundTag(), level.registryAccess());
                    level.getDataStorage().set(FarBodies.ID, FarBodies.load(file, level.registryAccess()));
                    assertTrue(helper, "⭐ its size with it", before.getDouble("size") > 1);
                    assertEq(helper, "⭐ read as it was written", before, saved(level, id[0]));
                    watcher[0].clears = 0;
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "told of it by the new one", watcher[0].read().clears == 1 && watcher[0].isAway(id[0])))
                .thenExecute(() -> {
                    assertEq(helper, "⭐ and off the disk", covers[0], hungAsTold(watcher[0], id[0], level));
                    ground.force(true);
                })
                .thenWaitUntil(() -> assertTrue(helper, "back", level.getEntity(id[0]) != null))
                .thenExecute(() -> {
                    level.getEntity(id[0]).discard();
                    for (BlockPos each : BlockPos.betweenClosed(at.offset(-2, -2, 1), at.offset(2, 2, 1))) {
                        level.setBlockAndUpdate(each, Blocks.AIR.defaultBlockState());
                    }
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    /** What a painting made as a client makes it of what it was told covers. */
    private static AABB hungAsTold(Watcher watcher, UUID id, ServerLevel level) {
        FarBodyWire.Look look = FarBodyWire.Look.read(watcher.of(id).look(), level.registryAccess());
        FarBodyWire.Motion motion = watcher.motion(id);
        Entity copy = look.type().create(level);
        copy.recreateFromPacket(new ClientboundAddEntityPacket(
                0,
                id,
                motion.x(),
                motion.y(),
                motion.z(),
                motion.xRot(),
                motion.yRot(),
                look.type(),
                look.data(),
                Vec3.ZERO,
                motion.headYaw()));
        look.applyTo(copy, true);
        return copy.getBoundingBox();
    }

    private static FarBodies all(ServerLevel level) {
        FarBodies all = level.getDataStorage()
                .get(
                        new SavedData.Factory<>(
                                () -> {
                                    throw new IllegalStateException("it has one");
                                },
                                FarBodies::load),
                        FarBodies.ID);
        if (all == null) {
            throw new GameTestAssertException("no far bodies in the level");
        }
        return all;
    }

    private static List<ESMount> mountsIn(FarBodiesPayload.Body told, ServerLevel level) {
        StudioEntity copy = ESEntities.STUDIO_ENTITY.get().create(level);
        FarBodyWire.Look.read(told.look(), level.registryAccess()).applyTo(copy, true);
        return ESMounts.of(copy).mounts();
    }

    /** One read from the disk into a chunk that does not tick: walked away from, it is told of at once, as it was saved. */
    @GameTest(template = "empty", batch = AT_ONCE, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void oneThatDoesNotTickIsToldOfAtOnceToo(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 5);
        ServerLevel level = ground.level();
        Ground beside = ground.beside();
        StudioEntity[] reader = new StudioEntity[1];
        Entity[] body = new Entity[1];
        Watcher[] watcher = new Watcher[1];
        boolean[] dropped = new boolean[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> reader[0] = ground.put(ground.middle()))
                .thenWaitUntil(() -> assertTrue(helper, "it runs", held(reader[0]).ticks > 1))
                .thenExecute(() -> {
                    held(reader[0]).hold(7);
                    CompoundTag saved = new CompoundTag();
                    reader[0].save(saved);
                    saved.putUUID(Entity.UUID_TAG, UUID.randomUUID());
                    held(reader[0]).hold(0);
                    body[0] = EntityType.create(saved, level).orElseThrow();
                    body[0].setPos(beside.middle());
                    level.addFreshEntity(body[0]);
                    watcher[0] = new Watcher(helper, ground.middle());
                })
                .thenWaitUntil(() -> {
                    watcher[0].read();
                    assertTrue(helper, "sent by Minecraft", watcher[0].tracks(body[0]));
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "it stands by",
                            !beside.ticks() && ESEntityRuntime.of(body[0]).isStandingBy());
                    watcher[0].stand(ground.middle().add(300, 0, 0));
                    assertTrue(helper, "away", !watcher[0].tracks(body[0]));
                    FarBodiesPayload.Body told = watcher[0].of(body[0].getUUID());
                    assertTrue(helper, "⭐ told of at once", told != null);
                    assertEq(helper, "as it was", FarBodiesPayload.Body.NOT_LOADED, told.entityId());
                    assertEq(helper, "⭐ with what it was saved with", 7, heldIn(told.state(), reader[0]));
                    beside.force(true);
                })
                .thenWaitUntil(() -> {
                    boolean live = watcher[0].isLive(body[0]);
                    // a client would take it off the screen, and make it again
                    dropped[0] |= watcher[0].of(body[0].getUUID()) == null;
                    assertTrue(helper, "⭐ and as it is once it ticks", live);
                })
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ told of all the while", !dropped[0]);
                    assertEq(helper, "with its number", 7, held(body[0]).held);
                    body[0].discard();
                    reader[0].discard();
                    watcher[0].leave();
                    beside.force(false);
                    ground.force(false);
                })
                .thenSucceed();
    }

    /**
     * Its prefab missing for a while, by a reload or as the server starts: seen by nobody and not forgotten; there
     * again, seen again as it was. Its prefab there and without the component, forgotten.
     */
    @GameTest(template = "empty", batch = RESTART + "_missing", timeoutTicks = 2400)
    @PrefixGameTestTemplate(false)
    public static void oneWhosePrefabIsMissingIsNotForgotten(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 6);
        ServerLevel level = ground.level();
        Ground beside = new Ground(level, new ChunkPos(ground.chunk().x + 40, ground.chunk().z), ground.y());
        StudioEntity[] body = new StudioEntity[1];
        StudioEntity[] reader = new StudioEntity[1];
        UUID id = UUID.randomUUID();
        Watcher[] watcher = new Watcher[1];
        ground.force(true);
        beside.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "both chunks tick", ground.ticks() && beside.ticks()))
                .thenExecute(() -> {
                    body[0] = ground.put(ground.middle(), id, PASSING);
                    reader[0] = beside.put(beside.middle());
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 200));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "told of it",
                        watcher[0].of(id) != null && held(body[0]).ticks > 1 && held(reader[0]).ticks > 1))
                .thenExecute(() -> {
                    held(body[0]).hold(7);
                    ground.force(false);
                })
                .thenWaitUntil(() -> assertTrue(helper, "its chunk went", body[0].isRemoved() && watcher[0].isAway(id)))
                .thenExecute(() -> {
                    Prefabs.unregister(PASSING);
                    FarBodies.reloaded(level);
                })
                .thenWaitUntil(() -> assertTrue(helper, "⭐ no longer told of", watcher[0].of(id) == null))
                .thenIdle(12)
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ kept", has(ground, id));
                    CompoundTag file = all(level).save(new CompoundTag(), level.registryAccess());
                    level.getDataStorage().set(FarBodies.ID, FarBodies.load(file, level.registryAccess()));
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ kept as the server starts too", has(ground, id));
                    assertTrue(helper, "told of to nobody", watcher[0].of(id) == null);
                    Prefabs.register(PASSING, FarVisibilityGameTest::seen);
                    FarBodies.reloaded(level);
                })
                .thenWaitUntil(() -> assertTrue(helper, "⭐ there again, told of again", watcher[0].of(id) != null))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ with its number",
                            7,
                            heldIn(watcher[0].of(id).state(), reader[0]));
                    Prefabs.unregister(PASSING);
                    Prefabs.register(PASSING, () -> new ESObject("plain"));
                    FarBodies.reloaded(level);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "⭐ without the component, forgotten", !has(ground, id) && watcher[0].of(id) == null))
                .thenExecute(() -> {
                    Prefabs.unregister(PASSING);
                    Prefabs.register(PASSING, FarVisibilityGameTest::seen);
                    reader[0].discard();
                    watcher[0].leave();
                    beside.force(false);
                })
                .thenSucceed();
    }

    private static void assertRides(
            GameTestHelper helper, String what, Watcher watcher, UUID rider, Entity vehicle, Vec3 sat) {
        FarBodyWire.Ride ride = watcher.motion(rider).ride();
        assertTrue(helper, what + ": " + ride, ride != null && ride.vehicle().equals(vehicle.getUUID()));
        assertEq(helper, what + ", where it sat", 0.0, ride.on(vehicle).distanceTo(sat), 1e-3);
    }

    /** Minecraft saves one that rides in the middle of what it rides; from afar it is where it sat. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void oneThatRodeIsWhereItSat(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 7);
        ServerLevel level = ground.level();
        Boat[] boat = new Boat[1];
        StudioEntity[] body = new StudioEntity[1];
        Watcher[] watcher = new Watcher[1];
        byte[][] look = new byte[1][];
        Vec3[] sat = new Vec3[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    boat[0] = new Boat(level, ground.middle().x, ground.middle().y, ground.middle().z);
                    boat[0].setNoGravity(true);
                    level.addFreshEntity(boat[0]);
                    ArmorStand first = EntityType.ARMOR_STAND.create(level);
                    first.setPos(ground.middle());
                    level.addFreshEntity(first);
                    first.startRiding(boat[0], true);
                    body[0] = ground.put(ground.middle());
                    assertTrue(helper, "it rides", body[0].startRiding(boat[0], true));
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "told of it", watcher[0].of(body[0].getUUID()) != null && held(body[0]).ticks > 5))
                .thenExecute(() -> {
                    sat[0] = body[0].position();
                    assertTrue(
                            helper,
                            "it sits aside of the middle: " + sat[0].subtract(boat[0].position()),
                            Math.abs(sat[0].z - boat[0].getZ()) > 0.3);
                    assertRides(helper, "⭐ told what it rides", watcher[0], body[0].getUUID(), boat[0], sat[0]);
                    ground.force(false);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "its chunk went", body[0].isRemoved() && watcher[0].isAway(body[0].getUUID())))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "where it sat",
                            sat[0].z,
                            watcher[0].motion(body[0].getUUID()).z(),
                            1e-6);
                    assertRides(helper, "⭐ riding it still", watcher[0], body[0].getUUID(), boat[0], sat[0]);
                    look[0] = watcher[0].of(body[0].getUUID()).look();
                    FarBodies.reloaded(level);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "made from its save",
                        watcher[0].of(body[0].getUUID()).look() != look[0]))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ where it sat still",
                            sat[0].z,
                            watcher[0].motion(body[0].getUUID()).z(),
                            1e-6);
                    assertRides(helper, "⭐ made from its save too", watcher[0], body[0].getUUID(), boat[0], sat[0]);
                    ground.force(true);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "back",
                        level.getEntity(body[0].getUUID()) != null && level.getEntity(boat[0].getUUID()) != null))
                .thenExecute(() -> level.getEntity(body[0].getUUID()).stopRiding())
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "⭐ told that it got off",
                        watcher[0].isLive(level.getEntity(body[0].getUUID()))
                                && watcher[0].motion(body[0].getUUID()).ride() == null))
                .thenExecute(() -> {
                    level.getEntity(body[0].getUUID()).discard();
                    Entity back = level.getEntity(boat[0].getUUID());
                    List.copyOf(back.getPassengers()).forEach(Entity::discard);
                    back.discard();
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    /** A crate lies as the physics turned it: seen from afar, its chunk gone, and made from its save. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void oneThePhysicsTurnedIsToldOfAsItLies(GameTestHelper helper) {
        if (LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        Ground ground = Ground.of(helper, 8);
        ServerLevel level = ground.level();
        UUID id = UUID.randomUUID();
        StudioEntity[] body = new StudioEntity[1];
        Watcher[] watcher = new Watcher[1];
        byte[][] look = new byte[1][];
        Quaternionf lies = new Quaternionf().rotationXYZ(1.2f, 0.3f, -0.7f);
        Runnable turned = () -> {
            Quaternionf told = watcher[0].motion(id).turn();
            assertTrue(helper, "⭐ as it lies: " + told, told != null && Math.abs(told.dot(lies)) > 0.9999f);
        };
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    body[0] = ground.put(ground.middle(), id, CRATE);
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "told of it", watcher[0].of(id) != null && held(body[0]).ticks > 1))
                .thenExecute(() -> {
                    Body crate = ESEntityRuntime.of(body[0])
                            .findAllCached(RigidBodyComponent.class)
                            .getFirst()
                            .currentBody();
                    crate.setTransform(body[0].getX(), body[0].getY(), body[0].getZ(), lies, false);
                    crate.setAngularVelocity(0, 0, 0);
                })
                .thenIdle(4)
                .thenExecute(() -> {
                    turned.run();
                    ground.force(false);
                })
                .thenWaitUntil(() -> assertTrue(helper, "its chunk went", body[0].isRemoved() && watcher[0].isAway(id)))
                .thenExecute(() -> {
                    turned.run();
                    look[0] = watcher[0].of(id).look();
                    FarBodies.reloaded(level);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "made from its save", watcher[0].of(id).look() != look[0]))
                .thenExecute(() -> {
                    turned.run();
                    ground.force(true);
                })
                .thenWaitUntil(() -> assertTrue(helper, "back", level.getEntity(id) != null))
                .thenExecute(() -> {
                    level.getEntity(id).discard();
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    /** Put where the level is not loaded, it is told of there, and is itself again once that is. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void oneThatGoesWhereNothingIsLoadedIsToldOfThere(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 9);
        ServerLevel level = ground.level();
        Ground there = new Ground(level, new ChunkPos(ground.chunk().x + 12, ground.chunk().z), ground.y());
        UUID id = UUID.randomUUID();
        StudioEntity[] body = new StudioEntity[1];
        Watcher[] watcher = new Watcher[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    body[0] = ground.put(ground.middle(), id);
                    watcher[0] = new Watcher(helper, ground.middle().add(0, 0, 300));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "told of it", watcher[0].of(id) != null && held(body[0]).ticks > 1))
                .thenExecute(() -> {
                    held(body[0]).hold(7);
                    body[0].setPos(there.middle());
                    assertTrue(helper, "not in the level", level.getEntity(id) == null);
                })
                .thenWaitUntil(() -> {
                    assertTrue(helper, "⭐ told of all the while", watcher[0].of(id) != null);
                    assertTrue(
                            helper,
                            "⭐ there",
                            watcher[0].isAway(id) && watcher[0].motion(id).x() == there.middle().x);
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    assertTrue(helper, "still", watcher[0].of(id) != null);
                    there.force(true);
                })
                .thenWaitUntil(() -> {
                    Entity back = level.getEntity(id);
                    assertTrue(helper, "⭐ itself again", back != null && watcher[0].isLive(back));
                })
                .thenExecute(() -> {
                    assertEq(helper, "with its number", 7, held(level.getEntity(id)).held);
                    level.getEntity(id).discard();
                    watcher[0].leave();
                    there.force(false);
                    ground.force(false);
                })
                .thenSucceed();
    }

    /** Whom it hides itself from does not see it from afar either; and what it calls out reaches who does. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void whoIsNotToSeeItIsNotToldAndItsCallsReachWhoIs(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 10);
        UUID id = UUID.randomUUID();
        boolean[] hidden = {true};
        StudioEntity[] body = new StudioEntity[1];
        Watcher[] watcher = new Watcher[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    StudioEntity shy = new StudioEntity(ESEntities.STUDIO_ENTITY.get(), ground.level()) {
                        @Override
                        public boolean broadcastToPlayer(ServerPlayer player) {
                            return !hidden[0];
                        }
                    };
                    body[0] = ground.put(shy, ground.middle(), id, SEEN);
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(() -> assertTrue(helper, "it runs", held(body[0]).ticks > 15))
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ not told of", watcher[0].of(id) == null);
                    hidden[0] = false;
                })
                .thenWaitUntil(() -> assertTrue(helper, "⭐ told of", watcher[0].of(id) != null))
                .thenIdle(2)
                .thenExecute(() -> {
                    assertEq(helper, "nothing called yet", 0, watcher[0].read().calls);
                    held(body[0]).rpc("call", 3);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    assertEq(helper, "⭐ heard from afar", 1, watcher[0].read().calls);
                    hidden[0] = true;
                })
                .thenWaitUntil(() -> assertTrue(helper, "⭐ no longer told of", watcher[0].of(id) == null))
                .thenExecute(() -> {
                    body[0].discard();
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    /** One that goes to another level is gone from this and seen in that; one born again is told of all anew. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void anotherLevelAndAnotherLife(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 11);
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        assertTrue(helper, "there is a Nether", nether != null);
        Ground below = new Ground(nether, ground.chunk(), 130);
        UUID id = UUID.randomUUID();
        StudioEntity[] body = new StudioEntity[1];
        Watcher[] watcher = new Watcher[1];
        ServerPlayer[] before = new ServerPlayer[1];
        ground.force(true);
        below.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "both tick", ground.ticks() && below.ticks()))
                .thenExecute(() -> {
                    body[0] = ground.put(ground.middle(), id);
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "told of it", watcher[0].of(id) != null && held(body[0]).ticks > 1))
                .thenExecute(() -> {
                    watcher[0].clears = 0;
                    before[0] = watcher[0].player;
                    before[0].setHealth(0f);
                    before[0].connection.handleClientCommand(
                            new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                    watcher[0].player = before[0].connection.player;
                    assertTrue(helper, "another player", watcher[0].player != before[0]);
                    watcher[0].stand(ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "⭐ born again, told of all anew",
                        watcher[0].read().clears == 1 && watcher[0].of(id) != null))
                .thenExecute(() -> {
                    held(body[0]).hold(7);
                    assertTrue(
                            helper,
                            "⭐ and its state from there on",
                            // by ==: the two have one id, and to Minecraft are equal
                            ESStateSync.watchers(ground.level(), body[0]).stream()
                                    .allMatch(each -> each == watcher[0].player));
                    body[0].changeDimension(new DimensionTransition(
                            nether, below.middle(), Vec3.ZERO, 0f, 0f, DimensionTransition.DO_NOTHING));
                })
                .thenIdle(1)
                .thenExecute(() ->
                        assertTrue(helper, "⭐ gone from this level", watcher[0].of(id) == null && !has(ground, id)))
                .thenWaitUntil(() -> assertTrue(
                        helper, "it runs there", nether.getEntity(id) != null && held(nether.getEntity(id)).ticks > 1))
                .thenExecute(() -> {
                    watcher[0].clears = 0;
                    watcher[0].player.teleportTo(
                            nether, below.middle().x + 300, below.middle().y, below.middle().z, 0f, 0f);
                })
                .thenWaitUntil(
                        () -> assertTrue(helper, "⭐ and seen in that one", watcher[0].isLive(nether.getEntity(id))))
                .thenExecute(() -> {
                    assertEq(helper, "told to start over there", 1, watcher[0].clears);
                    nether.getEntity(id).discard();
                    watcher[0].leave();
                    below.force(false);
                    ground.force(false);
                })
                .thenSucceed();
    }

    /** More than one payload holds goes in several, in one tick; a state too long to send is left out, not the body. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void moreThanOnePayloadHoldsGoesInSeveral(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 12);
        List<UUID> ids = new ArrayList<>();
        List<StudioEntity> put = new ArrayList<>();
        Watcher[] watcher = new Watcher[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    for (int i = 0; i < 5; i++) {
                        ids.add(idInSlot(3));
                        put.add(ground.put(ground.middle(), ids.get(i)));
                    }
                })
                .thenWaitUntil(() -> {
                    for (StudioEntity each : put) {
                        assertTrue(helper, "each runs", held(each).ticks > 1);
                    }
                })
                .thenExecute(() -> {
                    for (int i = 0; i < 5; i++) {
                        held(put.get(i)).room = new byte[i == 4 ? 600_000 : 100_000];
                    }
                    ground.force(false);
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "their chunk went", put.stream().allMatch(Entity::isRemoved)))
                .thenExecute(
                        () -> watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0)))
                .thenWaitUntil(() -> {
                    for (UUID id : ids) {
                        assertTrue(helper, "⭐ told of each", watcher[0].of(id) != null);
                    }
                })
                .thenExecute(() -> {
                    for (int i = 0; i < 5; i++) {
                        byte[] state = watcher[0].of(ids.get(i)).state();
                        assertTrue(helper, "⭐ with its state if that can be sent", (state == null) == (i == 4));
                    }
                    assertTrue(helper, "⭐ in several: " + watcher[0].payloads, watcher[0].payloads >= 2);
                    assertTrue(
                            helper,
                            "⭐ none past what one holds: " + watcher[0].mostBytes,
                            watcher[0].mostBytes <= 260 * 1024);
                    ground.force(true);
                })
                .thenWaitUntil(() -> {
                    for (UUID id : ids) {
                        assertTrue(helper, "back", ground.level().getEntity(id) != null);
                    }
                })
                .thenExecute(() -> {
                    ids.forEach(id -> ground.level().getEntity(id).discard());
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    /** No further than the server lets any be seen, changed while it runs; at 0 none is. */
    @GameTest(template = "empty", batch = LIMIT, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void noFurtherThanTheServerLets(GameTestHelper helper) {
        ModConfigSpec.IntValue limit = ESServerConfig.SPEC.getValues().get("farVisibility.maxDistance");
        int was = limit.get();
        Ground ground = Ground.of(helper, 13);
        UUID id = UUID.randomUUID();
        Watcher[] watcher = new Watcher[1];
        StudioEntity[] body = new StudioEntity[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    body[0] = ground.put(ground.middle(), id);
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(() -> assertTrue(helper, "told of it", watcher[0].of(id) != null))
                .thenExecute(() -> limit.set(200))
                .thenWaitUntil(() -> assertTrue(helper, "⭐ no longer", watcher[0].of(id) == null))
                .thenExecute(() -> watcher[0].stand(ground.middle().add(180, 0, 0)))
                .thenWaitUntil(() -> assertTrue(helper, "⭐ within it, told of", watcher[0].of(id) != null))
                .thenExecute(() -> limit.set(0))
                .thenWaitUntil(() -> assertTrue(helper, "⭐ none", watcher[0].of(id) == null))
                .thenExecute(() -> {
                    limit.set(was);
                    body[0].discard();
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }

    /** Seen from less far than chunks are loaded round every player, it is not kept while its chunk is away, nor saved. */
    @GameTest(template = "empty", batch = VIEW_DISTANCE, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void oneSeenFromCloseByIsNotKept(GameTestHelper helper) {
        PlayerList players = helper.getLevel().getServer().getPlayerList();
        int was = players.getViewDistance();
        Ground ground = Ground.of(helper, 15);
        ServerLevel level = ground.level();
        UUID far = UUID.randomUUID(), near = UUID.randomUUID();
        Entity[] left = new Entity[1];
        Watcher[] watcher = new Watcher[1];
        players.setViewDistance(8);
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    ground.put(ground.middle(), far);
                    left[0] = ground.put(ground.middle(), near, NEAR);
                    // its own view distance is two chunks: Minecraft sends it neither
                    watcher[0] = new Watcher(helper, ground.middle().add(60, 0, 0));
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "⭐ told of both", watcher[0].isLive(left[0]) && watcher[0].of(far) != null))
                .thenExecute(() -> {
                    assertTrue(helper, "one in the file", has(ground, far));
                    assertTrue(helper, "⭐ the other not", !has(ground, near));
                    root(level.getEntity(far)).setVisibleDistance(100f);
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    FarBodies all = all(level);
                    all.setDirty(false);
                    assertTrue(helper, "⭐ seen from less far now, to be taken out of the file", all.isDirty());
                    assertTrue(helper, "and is", !has(ground, far));
                    assertTrue(helper, "⭐ nothing to be written then", !all.isDirty());
                    root(level.getEntity(far)).setVisibleDistance(DISTANCE);
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    watcher[0].stand(ground.middle().add(300, 0, 0));
                    ground.force(false);
                })
                .thenWaitUntil(() -> assertTrue(
                        helper, "⭐ their chunk went, one told of still", left[0].isRemoved() && watcher[0].isAway(far)))
                .thenExecute(() -> {
                    assertTrue(helper, "one kept", has(ground, far));
                    assertTrue(helper, "⭐ the other not", !has(ground, near) && watcher[0].of(near) == null);
                    ground.force(true);
                    watcher[0].stand(ground.middle().add(60, 0, 0));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "⭐ told of again with its chunk",
                        level.getEntity(near) != null && watcher[0].isLive(level.getEntity(near))))
                .thenExecute(() -> {
                    level.getEntity(far).discard();
                    level.getEntity(near).discard();
                    watcher[0].leave();
                    ground.force(false);
                    players.setViewDistance(was);
                })
                .thenSucceed();
    }

    /** A living body: what it wears, its attributes, name and age; and a kind made with a number, which that is. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void whatItLooksLikeIsToldWhole(GameTestHelper helper) {
        Ground ground = Ground.of(helper, 3);
        ServerLevel level = ground.level();
        Zombie[] zombie = new Zombie[1];
        FallingBlockEntity[] block = new FallingBlockEntity[1];
        Watcher[] watcher = new Watcher[1];
        ground.force(true);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "its chunk ticks", ground.ticks()))
                .thenExecute(() -> {
                    zombie[0] = EntityType.ZOMBIE.create(level);
                    zombie[0].setPos(ground.middle());
                    zombie[0].setNoAi(true);
                    zombie[0].setNoGravity(true);
                    zombie[0].setPersistenceRequired();
                    zombie[0].setBaby(true);
                    zombie[0].setCustomName(Component.literal("Far"));
                    zombie[0].setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
                    zombie[0].getAttribute(Attributes.SCALE).setBaseValue(3.0);
                    level.addFreshEntity(zombie[0]);
                    block[0] = new FallingBlockEntity(EntityType.FALLING_BLOCK, level);
                    CompoundTag gold = new CompoundTag();
                    gold.put("BlockState", NbtUtils.writeBlockState(Blocks.GOLD_BLOCK.defaultBlockState()));
                    gold.putInt("Time", -100000);
                    block[0].load(gold);
                    block[0].setPos(ground.middle().add(3, 0, 0));
                    block[0].setNoGravity(true);
                    level.addFreshEntity(block[0]);
                    for (Entity each : List.of(zombie[0], block[0])) {
                        IESEntity.of(each).addESMount(new ESMount("far", SEEN, ESMountFlags.ADDITIVE));
                    }
                    watcher[0] = new Watcher(helper, ground.middle().add(300, 0, 0));
                })
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "told of both",
                        watcher[0].of(zombie[0].getUUID()) != null && watcher[0].of(block[0].getUUID()) != null))
                .thenExecute(() -> {
                    FarBodyWire.Look look = FarBodyWire.Look.read(
                            watcher[0].of(zombie[0].getUUID()).look(), level.registryAccess());
                    assertEq(helper, "its kind", EntityType.ZOMBIE, look.type());
                    Zombie copy = EntityType.ZOMBIE.create(level);
                    look.applyTo(copy, true);
                    assertTrue(helper, "⭐ a baby", copy.isBaby());
                    assertEq(helper, "⭐ its name", "Far", copy.getName().getString());
                    assertTrue(
                            helper,
                            "⭐ its helmet",
                            copy.getItemBySlot(EquipmentSlot.HEAD).is(Items.GOLDEN_HELMET));
                    assertEq(helper, "⭐ its size", 3.0, copy.getAttributeValue(Attributes.SCALE), 1e-9);
                    assertEq(helper, "⭐ what it wears", ESMounts.of(zombie[0]), ESMounts.of(copy));
                    FarBodyWire.Look falling = FarBodyWire.Look.read(
                            watcher[0].of(block[0].getUUID()).look(), level.registryAccess());
                    assertEq(
                            helper,
                            "⭐ the block it is",
                            Block.getId(Blocks.GOLD_BLOCK.defaultBlockState()),
                            falling.data());
                    zombie[0].setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
                })
                .thenWaitUntil(() -> {
                    Zombie copy = EntityType.ZOMBIE.create(level);
                    FarBodyWire.Look.read(watcher[0].of(zombie[0].getUUID()).look(), level.registryAccess())
                            .applyTo(copy, true);
                    assertTrue(
                            helper,
                            "⭐ another helmet, told again",
                            copy.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET));
                })
                .thenExecute(() -> {
                    zombie[0].discard();
                    block[0].discard();
                    watcher[0].leave();
                    ground.force(false);
                })
                .thenSucceed();
    }
}
