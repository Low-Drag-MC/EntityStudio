package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Wolf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Owner-only state</b> ({@code ESStateField.OWNER}, Unreal's {@code COND_OwnerOnly}): what the
 * owning player's client is told and nobody else is — an ability list, which predictions the server
 * has settled.
 */
@GameTestHolder(EntityStudio.MODID)
public final class OwnerStateGameTest {

    private static final String BATCH = "owner_state";

    private OwnerStateGameTest() {}

    /** One field every watcher is told and one only the owner is. */
    public static final class OwnerProbe extends ESComponent {
        public String shared = "";
        public String secret = "";

        @Override
        public String type() {
            return "owner_probe";
        }

        @Override
        protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
            super.defineState(builder);
            builder.as(OwnerProbe.class)
                    .utf("shared", ESStateField.NET, probe -> probe.shared, (probe, next) -> probe.shared = next)
                    .utf("secret", ESStateField.OWNER, probe -> probe.secret, (probe, next) -> probe.secret = next);
        }

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.putString("shared", shared);
            tag.putString("secret", secret);
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            shared = tag.getString("shared");
            secret = tag.getString("secret");
        }
    }

    @Nullable
    private static OwnerProbe mount(Entity entity) {
        ESComponents.register("owner_probe", OwnerProbe::new);
        var instance = MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("owner_probe");
            OwnerProbe probe = new OwnerProbe();
            probe.shared = "everyone";
            probe.secret = "just you";
            root.addComponent(probe);
            return root;
        });
        return instance == null ? null : instance.root().getComponent(OwnerProbe.class);
    }

    /** The field mask each entity message in {@code message} carries for {@code component}, in order. */
    private static List<Long> masks(byte @Nullable [] message, boolean counted, Entity entity, ESComponent component) {
        List<Long> masks = new ArrayList<>();
        if (message == null) {
            return masks;
        }
        int slot = ESEntityRuntime.of(entity).replicating().indexOf(component);
        ESStateBytes in = ESStateBytes.reading(message);
        if (counted) {
            in.varLong(); // the frame a whole message is true at
        }
        int records = counted ? in.varInt() : 1;
        for (int r = 0; r < records; r++) {
            in.varInt(); // the entity id
            in.i16(); // the shape hash
            int header = in.varInt();
            boolean full = (header & 1) != 0;
            long found = 0L;
            for (int n = 0; n < header >>> 1; n++) {
                int index = in.varInt();
                int length = in.varInt();
                int end = in.readerIndex() + length;
                if (index == slot) {
                    if (full) {
                        in.varInt();
                        in.i16();
                    }
                    found = in.varLong();
                }
                in.readerIndex(end);
            }
            masks.add(found);
        }
        return masks;
    }

    /** What the entity tick does with state, without ticking a mock player's connection. */
    private static void publish(Entity entity) {
        var handle = ESLevelRuntime.tick(entity);
        if (handle != null) {
            ESStateSync.tick(entity, handle);
        }
    }

    private static long queuedMask(Entity entity, ESComponent component) {
        List<Long> masks = masks(ESStateSync.queued(entity), false, entity, component);
        return masks.isEmpty() ? 0L : masks.getFirst();
    }

    private static long ownerMask(Entity entity, ESComponent component) {
        List<Long> masks = masks(ESStateSync.queuedForOwner(entity), false, entity, component);
        return masks.isEmpty() ? 0L : masks.getFirst();
    }

    private static long bit(ESComponent component, String name) {
        ESStateSchema<ESComponent> schema = component.stateSchema();
        for (int i = 0; i < schema.size(); i++) {
            if (schema.field(i).name().equals(name)) {
                return 1L << i;
            }
        }
        throw new IllegalArgumentException(name);
    }

    /**
     * The owner is told the owner's field, and the message every watcher gets does not carry it.
     *
     * <p>⚠️ A wolf tamed by a mock player rather than a prefab on the player: mounting on a mock
     * player sends NeoForge's attachment sync down a connection that cannot carry it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOwnerOnlyFieldGoesToTheOwnerAndNobodyElse(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Wolf wolf = helper.spawn(EntityType.WOLF, new BlockPos(1, 2, 1));
        try {
            wolf.tame(player);
            OwnerProbe probe = mount(wolf);
            assertTrue(helper, "the probe is on the wolf", probe != null);
            probe.markStateDirty();
            publish(wolf);
            long shared = queuedMask(wolf, probe);
            assertTrue(helper, "watchers are told the shared field", (shared & bit(probe, "shared")) != 0L);
            assertEq(helper, "and not the owner's", 0L, shared & bit(probe, "secret"));
            assertEq(helper, "the owner alone is told the secret", bit(probe, "secret"), ownerMask(wolf, probe));

            ESStateSync.flush(wolf.level());
            publish(wolf);
            assertEq(helper, "and only once", 0L, ownerMask(wolf, probe));
            probe.secret = "still just you";
            probe.markStateDirty();
            publish(wolf);
            assertEq(helper, "a change is told again", bit(probe, "secret"), ownerMask(wolf, probe));
            assertEq(helper, "still to nobody else", 0L, queuedMask(wolf, probe) & bit(probe, "secret"));
        } finally {
            ESStateSync.flush(wolf.level());
            wolf.discard();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * <b>A tick where only the owner's field moved still reaches the owner</b> — a prediction acknowledged, an
     * owner's count: the flush used to return on "nothing shared", leaving the owner's message queued (and piling
     * up) until something shared moved in the same level.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOwnerOnlyChangeGoesOutOnItsOwn(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Wolf wolf = helper.spawn(EntityType.WOLF, new BlockPos(1, 2, 1));
        try {
            wolf.tame(player);
            OwnerProbe probe = mount(wolf);
            assertTrue(helper, "the probe is on the wolf", probe != null);
            probe.markStateDirty();
            publish(wolf);
            ESStateSync.flush(wolf.level());

            probe.secret = "only this moved";
            probe.markStateDirty();
            publish(wolf);
            assertTrue(helper, "nothing shared is queued", ESStateSync.queued(wolf) == null);
            assertEq(helper, "the owner's change is", bit(probe, "secret"), ownerMask(wolf, probe));
            ESStateSync.flush(wolf.level());
            assertTrue(helper, "and goes out on its own", ESStateSync.queuedForOwner(wolf) == null);
        } finally {
            ESStateSync.flush(wolf.level());
            wolf.discard();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** With nobody owning the body there is nobody to tell, and the message nobody owns stays unsent. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anUnownedBodyTellsNobodyItsOwnerFields(GameTestHelper helper) {
        Entity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        OwnerProbe probe = mount(body);
        assertTrue(helper, "the probe is on the body", probe != null);
        probe.markStateDirty();
        publish(body);
        assertTrue(helper, "the watchers' half goes out", (queuedMask(body, probe) & bit(probe, "shared")) != 0L);
        assertTrue(helper, "and nothing is queued for an owner", ESStateSync.queuedForOwner(body) == null);
        ESStateSync.flush(body.level());
        body.discard();
        helper.succeed();
    }

    /**
     * <b>A new owner is told everything, changed or not.</b> What the last owner was told is not
     * something the new one knows — a tamed wolf handed to another player is the case Minecraft has.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNewOwnerIsToldEverythingTheLastOneWas(GameTestHelper helper) {
        ServerPlayer first = helper.makeMockServerPlayerInLevel();
        ServerPlayer second = helper.makeMockServerPlayerInLevel();
        Wolf wolf = helper.spawn(EntityType.WOLF, new BlockPos(1, 2, 1));
        try {
            wolf.tame(first);
            OwnerProbe probe = mount(wolf);
            assertTrue(helper, "the probe is on the wolf", probe != null);
            probe.markStateDirty();
            publish(wolf);
            assertEq(helper, "its owner is told", bit(probe, "secret"), ownerMask(wolf, probe));
            ESStateSync.flush(wolf.level());
            publish(wolf);
            assertEq(helper, "once", 0L, ownerMask(wolf, probe));

            wolf.setOwnerUUID(second.getUUID());
            publish(wolf);
            assertEq(
                    helper,
                    "the next owner is told the same value again",
                    bit(probe, "secret"),
                    ownerMask(wolf, probe));
        } finally {
            ESStateSync.flush(wolf.level());
            wolf.discard();
            helper.getLevel().getServer().getPlayerList().remove(first);
            helper.getLevel().getServer().getPlayerList().remove(second);
        }
        helper.succeed();
    }

    /** A player who starts watching is sent the owner's half with the snapshot — if they are the owner. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theSnapshotCarriesTheOwnerFieldsToTheOwnerAlone(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
        Wolf wolf = helper.spawn(EntityType.WOLF, new BlockPos(1, 2, 1));
        try {
            wolf.tame(player);
            OwnerProbe probe = mount(wolf);
            assertTrue(helper, "the probe is on the wolf", probe != null);
            List<Long> own = masks(ESStateSync.fullMessage(wolf, player), true, wolf, probe);
            assertEq(helper, "the owner's snapshot is two messages", 2, own.size());
            assertEq(helper, "the first is what everybody gets", 0L, own.get(0) & bit(probe, "secret"));
            assertEq(helper, "the second is the owner's", bit(probe, "secret"), own.get(1));
            List<Long> theirs = masks(ESStateSync.fullMessage(wolf, stranger), true, wolf, probe);
            assertEq(helper, "anybody else's is one", 1, theirs.size());
            assertEq(helper, "without the secret", 0L, theirs.getFirst() & bit(probe, "secret"));
        } finally {
            ESStateSync.flush(wolf.level());
            wolf.discard();
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.getLevel().getServer().getPlayerList().remove(stranger);
        }
        helper.succeed();
    }
}
