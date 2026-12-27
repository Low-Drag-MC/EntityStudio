package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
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
import com.lowdragmc.entitystudio.runtime.far.FarVisibilityComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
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
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.jetbrains.annotations.Nullable;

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

    private static final ResourceLocation SEEN = ResourceLocation.fromNamespaceAndPath("estest", "far_seen");
    private static final float DISTANCE = 400f;

    static {
        ESComponents.register(ESComponentType.of(Held.TYPE, Held::new));
        Prefabs.register(SEEN, () -> {
            ESObject root = new ESObject("seen");
            FarVisibilityComponent far = new FarVisibilityComponent();
            far.setDistance(DISTANCE);
            root.addComponent(far);
            root.addComponent(new Held());
            return root;
        });
    }

    private FarVisibilityGameTest() {}

    /** Holds a number that is saved and sent. */
    static final class Held extends ESComponent {
        static final String TYPE = "estest:far_held";

        int held;
        int ticks;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            super.defineState(builder);
            builder.as(Held.class)
                    .varInt(
                            "held",
                            ESStateField.NET | ESStateField.SAVE,
                            each -> each.held,
                            (each, next) -> each.held = next);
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

        StudioEntity put(Vec3 at) {
            return put(at, UUID.randomUUID());
        }

        StudioEntity put(Vec3 at, UUID id) {
            StudioEntity body = ESEntities.STUDIO_ENTITY.get().create(level);
            body.setUUID(id);
            body.setPos(at);
            body.setPrefabRef(SEEN);
            level.addFreshEntity(body);
            return body;
        }
    }

    /** What one player's client was told. */
    private static final class Watcher {
        final ServerPlayer player;
        private final EmbeddedChannel channel;
        private final Map<UUID, FarBodiesPayload.Body> bodies = new HashMap<>();
        /** How many times it was told the state of a body. */
        int states;
        /** How often one was told from the start. */
        int looks;

        int clears;

        Watcher(GameTestHelper helper, Vec3 at) {
            player = helper.makeMockServerPlayerInLevel();
            channel = (EmbeddedChannel) player.connection.getConnection().channel();
            var channels = ChannelAttributes.getOrCreateCommonChannels(
                    player.connection.getConnection(), ConnectionProtocol.PLAY);
            channels.add(FarBodiesPayload.TYPE.id());
            channels.add(ESStatePayload.TYPE.id());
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
                    }
                }
            }
            return this;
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
                return FarBodiesPayload.STREAM_CODEC.decode(buffer);
            } finally {
                buffer.release();
            }
        }

        /** What it was told of {@code id} so far, each part as it was told last; null while it sees nothing of it. */
        FarBodiesPayload.@Nullable Body of(UUID id) {
            return read().bodies.get(id);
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

    private static FarVisibilityComponent visibility(Entity body) {
        return ESEntityRuntime.of(body)
                .findAllCached(FarVisibilityComponent.class)
                .getFirst();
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
                    visibility(body[0]).setDistance(100f);
                })
                .thenWaitUntil(() ->
                        assertTrue(helper, "⭐ seen less far, no longer told", watcher[0].of(body[0].getUUID()) == null))
                .thenExecute(() -> {
                    assertTrue(
                            helper, "nor its state", !ESStateSync.isTold(ground.level(), body[0], watcher[0].player));
                    assertTrue(helper, "kept: it is still seen from afar", has(ground, body[0].getUUID()));
                    visibility(body[0]).setDistance(DISTANCE);
                })
                .thenWaitUntil(() -> assertTrue(helper, "⭐ and again", watcher[0].of(body[0].getUUID()) != null))
                .thenExecute(() -> visibility(body[0]).setEnabled(false))
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "⭐ switched off, it is forgotten",
                        watcher[0].of(body[0].getUUID()) == null && !has(ground, body[0].getUUID())))
                .thenExecute(() -> visibility(body[0]).setEnabled(true))
                .thenWaitUntil(() ->
                        assertTrue(helper, "⭐ switched on, told of again", watcher[0].of(body[0].getUUID()) != null))
                .thenExecute(() -> visibility(body[0]).setDistance(0f))
                .thenWaitUntil(() -> assertTrue(
                        helper,
                        "at no distance, forgotten",
                        watcher[0].of(body[0].getUUID()) == null && !has(ground, body[0].getUUID())))
                .thenExecute(() -> visibility(body[0]).setDistance(DISTANCE))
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
        return FarBodies.has(ground.level(), id);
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
            boolean far = FarBodies.isTold(ground.level(), body[0].getUUID(), watcher[0].player);
            assertTrue(helper, "⭐ by one of the two: near " + near + ", far " + far, near != far);
            assertEq(helper, "⭐ and its client was told so", far, watcher[0].of(body[0].getUUID()) != null);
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
                    watcher[0].stand(ground.middle().add(300, 0, 0));
                    assertTrue(helper, "away", !watcher[0].tracks(body[0]));
                    one.run();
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
                        UUID id = UUID.randomUUID();
                        while (Math.floorMod(id.hashCode(), 10) != i) {
                            id = UUID.randomUUID();
                        }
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
                    ListTag bodies = file.getList("bodies", Tag.TAG_COMPOUND);
                    CompoundTag gone = null;
                    for (int i = 0; i < bodies.size(); i++) {
                        if (bodies.getCompound(i).getUUID("uuid").equals(id[0])) {
                            gone = bodies.getCompound(i).copy();
                        }
                    }
                    assertTrue(helper, "⭐ in the file", gone != null);
                    // and one more, of a chunk that is loaded and does not have it
                    gone.putUUID("uuid", nobody);
                    gone.putLong("chunk", beside.chunk().toLong());
                    bodies.add(gone);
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
