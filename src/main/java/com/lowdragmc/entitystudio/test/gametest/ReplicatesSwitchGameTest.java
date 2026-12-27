package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.entity.ESStateWire;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimLayerOverlayComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.UnknownComponent;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The Replicates switch on components and objects (doc 76 §9.19): what the server alone changes about a component's
 * switch and what it shows, and about an object's switches and place, reaches a watching copy — and with the switch
 * off, nothing is sent at all.
 *
 * <p>Two bodies wear the same prefab: one is the server's, the other stands in for a client's copy and is handed the
 * bytes the first queued, read as a client reads them ({@link ESStateWire#apply}). The bytes are checked as well as the
 * values: "only the field that moved" is a claim about the wire.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ReplicatesSwitchGameTest {

    private static final String BATCH = "replicates_switch";

    private ReplicatesSwitchGameTest() {}

    /** A root with a block, an item and a mesh renderer, and one child object; all opted in, or none. */
    private static ESObject build(boolean replicates) {
        ESObject root = new ESObject("root");
        BlockRendererComponent block = new BlockRendererComponent();
        block.setBlockState(Blocks.STONE.defaultBlockState());
        block.setReplicated(replicates);
        root.addComponent(block);
        ItemRendererComponent item = new ItemRendererComponent();
        item.setStack(new ItemStack(Items.IRON_SWORD));
        item.setReplicated(replicates);
        root.addComponent(item);
        MeshRendererComponent mesh = new MeshRendererComponent();
        mesh.setMeshName("estest:replicated_mesh_a");
        mesh.setReplicated(replicates);
        root.addComponent(mesh);
        ESObject prop = new ESObject("prop");
        prop.setReplicated(replicates);
        root.addChild(prop);
        return root;
    }

    private record Body(Entity entity, PrefabInstance tree) {
        BlockRendererComponent block() {
            return tree.root().getComponent(BlockRendererComponent.class);
        }

        ItemRendererComponent item() {
            return tree.root().getComponent(ItemRendererComponent.class);
        }

        MeshRendererComponent mesh() {
            return tree.root().getComponent(MeshRendererComponent.class);
        }

        ESObject prop() {
            return tree.root().childObjects().getFirst();
        }

        void discard() {
            ESStateSync.flush(entity.level());
            entity.discard();
        }
    }

    @Nullable
    private static Body wear(GameTestHelper helper, BlockPos at, boolean replicates) {
        Entity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        PrefabInstance tree = MoverPrefabs.giveBody(entity, () -> build(replicates));
        return tree == null ? null : new Body(entity, tree);
    }

    /** What the entity tick does with state, without a connection to send it down. */
    private static void publish(Entity entity) {
        var handle = ESLevelRuntime.tick(entity);
        if (handle != null) {
            ESStateSync.tick(entity, handle);
        }
    }

    /** Publishes what is pending and forgets it, so the next publish carries only what changed after. */
    private static void settle(Entity entity) {
        publish(entity);
        ESStateSync.flush(entity.level());
    }

    /** {@code message} read into {@code copy}'s slots, as its client would. */
    private static void deliver(byte[] message, boolean counted, Entity copy) {
        ESStateBytes in = ESStateBytes.reading(message);
        if (counted) {
            in.varLong(); // the frame
            in.varInt(); // how many entities
        }
        in.varInt(); // the entity
        in.i16(); // the shape
        ESStateWire.apply(ESEntityRuntime.of(copy).replicating(), in);
    }

    /** The field mask the queued message carries for {@code slot}; 0 when it carries none. */
    private static long queuedMask(Entity entity, ESComponent slot) {
        byte[] message = ESStateSync.queued(entity);
        if (message == null) {
            return 0L;
        }
        int index = ESEntityRuntime.of(entity).replicating().indexOf(slot);
        ESStateBytes in = ESStateBytes.reading(message);
        in.varInt();
        in.i16();
        int header = in.varInt();
        for (int n = 0; n < header >>> 1; n++) {
            int at = in.varInt();
            int length = in.varInt();
            int end = in.readerIndex() + length;
            if (at == index) {
                return in.varLong();
            }
            in.readerIndex(end);
        }
        return 0L;
    }

    /** The queued message's size past the entity id, which is a varint of whatever id the test world handed out. */
    private static int queuedBytes(Entity entity) {
        byte[] message = ESStateSync.queued(entity);
        if (message == null) {
            return 0;
        }
        ESStateBytes in = ESStateBytes.reading(message);
        in.varInt();
        return message.length - in.readerIndex();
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

    private static float degreesBetween(Quaternionf a, Quaternionf b) {
        float dot = Math.min(1f, Math.abs(a.dot(b)));
        return (float) Math.toDegrees(2.0 * Math.acos(dot));
    }

    /**
     * Off, as everything is unless ticked: no slot of its own, and nothing the server changes goes anywhere. The mesh
     * renderer keeps the slot its morph weights always had, without its mesh in it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void leftOffNothingIsSent(GameTestHelper helper) {
        Body body = wear(helper, new BlockPos(1, 2, 1), false);
        assertTrue(helper, "the prefab is on", body != null);
        try {
            List<ESComponent> slots = ESEntityRuntime.of(body.entity()).replicating();
            assertTrue(helper, "⭐ no slot for the block", !slots.contains(body.block()));
            assertTrue(helper, "⭐ nor the item", !slots.contains(body.item()));
            assertTrue(helper, "⭐ nor the object", body.prop().replicatedState() == null);
            assertEq(helper, "the mesh's slot is its morphs'", List.of(body.mesh()), slots);
            settle(body.entity());
            body.block().setEnabled(false);
            body.block().setBlockState(Blocks.GOLD_BLOCK.defaultBlockState());
            body.item().setStack(new ItemStack(Items.GOLD_INGOT));
            body.mesh().setEnabled(false);
            body.mesh().setMeshName("estest:replicated_mesh_b");
            body.prop().transform().localPosition(1f, 0f, 0f);
            body.prop().setVisible(false);
            publish(body.entity());
            assertTrue(helper, "⭐ nothing is queued", ESStateSync.queued(body.entity()) == null);
        } finally {
            body.discard();
        }
        helper.succeed();
    }

    /**
     * A component's switch and the block it draws, each sent alone when it alone changes, in a few bytes, and read
     * into the copy.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aComponentSendsItsSwitchAndWhatItShows(GameTestHelper helper) {
        Body server = wear(helper, new BlockPos(1, 2, 1), true);
        Body copy = wear(helper, new BlockPos(4, 2, 1), true);
        assertTrue(helper, "both wear it", server != null && copy != null);
        try {
            var handle = ESEntityRuntime.of(server.entity());
            assertTrue(helper, "⭐ the renderer is a slot", handle.replicating().contains(server.block()));
            assertEq(
                    helper,
                    "both sides number the slots alike",
                    handle.shapeHash(),
                    ESEntityRuntime.of(copy.entity()).shapeHash());
            settle(server.entity());

            server.block().setEnabled(false);
            publish(server.entity());
            assertEq(
                    helper,
                    "⭐ only the switch",
                    bit(server.block(), "enabled"),
                    queuedMask(server.entity(), server.block()));
            int size = queuedBytes(server.entity());
            assertTrue(helper, "⭐ in a few bytes, not " + size, size <= 7);
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertTrue(helper, "⭐ the copy switched off", !copy.block().isEnabled());
            ESStateSync.flush(server.entity().level());

            BlockState log = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
            server.block().setBlockState(log);
            publish(server.entity());
            assertEq(
                    helper,
                    "⭐ only the block",
                    bit(server.block(), "block"),
                    queuedMask(server.entity(), server.block()));
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertEq(
                    helper,
                    "⭐ the copy draws it, turned the same way",
                    log,
                    copy.block().blockState());
            ESStateSync.flush(server.entity().level());

            server.block().setBlockState(null);
            publish(server.entity());
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertTrue(helper, "and none is none", copy.block().blockState() == null);
        } finally {
            server.discard();
            copy.discard();
        }
        helper.succeed();
    }

    /** An item goes with its data components, and a mesh by its reference. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anItemAndAMeshAreSentWhole(GameTestHelper helper) {
        Body server = wear(helper, new BlockPos(1, 2, 1), true);
        Body copy = wear(helper, new BlockPos(4, 2, 1), true);
        assertTrue(helper, "both wear it", server != null && copy != null);
        try {
            settle(server.entity());
            ItemStack named = new ItemStack(Items.DIAMOND_SWORD, 2);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Edge"));
            server.item().setStack(named);
            server.mesh().setMeshName("estest:replicated_mesh_b");
            publish(server.entity());
            assertEq(helper, "the item alone", bit(server.item(), "item"), queuedMask(server.entity(), server.item()));
            assertEq(helper, "the mesh alone", bit(server.mesh(), "mesh"), queuedMask(server.entity(), server.mesh()));
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertTrue(
                    helper,
                    "⭐ the copy draws the named diamond sword",
                    ItemStack.matches(named, copy.item().stack()));
            assertEq(
                    helper,
                    "⭐ and the other mesh",
                    "estest:replicated_mesh_b",
                    copy.mesh().meshName());
        } finally {
            server.discard();
            copy.discard();
        }
        helper.succeed();
    }

    /**
     * An object's switches and place, each alone, at a millimetre and a third of a degree; a move under that sends
     * nothing at all.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anObjectSendsItsSwitchesAndPlace(GameTestHelper helper) {
        Body server = wear(helper, new BlockPos(1, 2, 1), true);
        Body copy = wear(helper, new BlockPos(4, 2, 1), true);
        assertTrue(helper, "both wear it", server != null && copy != null);
        try {
            ESComponent slot = server.prop().replicatedState();
            assertTrue(
                    helper,
                    "⭐ the object has a slot",
                    ESEntityRuntime.of(server.entity()).replicating().contains(slot));
            settle(server.entity());

            server.prop().transform().localPosition(0.25f, 0f, -1.5f);
            publish(server.entity());
            assertEq(helper, "⭐ only the position", bit(slot, "position"), queuedMask(server.entity(), slot));
            int size = queuedBytes(server.entity());
            assertTrue(helper, "⭐ in a few bytes, not " + size, size <= 11);
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertTrue(
                    helper,
                    "⭐ the copy is there: " + copy.prop().transform().localPosition(),
                    copy.prop().transform().localPosition().distance(0.25f, 0f, -1.5f) < 1f / 1024f);
            ESStateSync.flush(server.entity().level());

            server.prop().transform().localPosition(0.25f + 0.0002f, 0f, -1.5f);
            publish(server.entity());
            assertTrue(helper, "⭐ a move under the quantum sends nothing", ESStateSync.queued(server.entity()) == null);
            ESStateSync.flush(server.entity().level());

            server.prop().transform().setLocalRotationDegrees(new Vector3f(10f, 37f, -5f));
            publish(server.entity());
            assertEq(helper, "only the rotation", bit(slot, "rotation"), queuedMask(server.entity(), slot));
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            float off = degreesBetween(
                    server.prop().transform().localRotation(),
                    copy.prop().transform().localRotation());
            assertTrue(helper, "⭐ the copy turned the same, within a third of a degree: " + off, off < 1f / 3f);
            ESStateSync.flush(server.entity().level());

            server.prop().setVisibleDistance(24f);
            publish(server.entity());
            assertEq(
                    helper,
                    "only how far away it is seen",
                    bit(slot, "visibleDistance"),
                    queuedMask(server.entity(), slot));
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertEq(helper, "⭐ the copy is seen from as far", 24f, copy.prop().visibleWithin());
            ESStateSync.flush(server.entity().level());

            server.prop().transform().localScale(2f, 0.5f, 1f);
            server.prop().setVisible(false);
            server.prop().setEnabled(false);
            publish(server.entity());
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertTrue(
                    helper,
                    "the copy is scaled the same",
                    copy.prop().transform().localScale().distance(2f, 0.5f, 1f) < 1f / 1024f);
            assertTrue(helper, "⭐ hidden", !copy.prop().isVisible());
            assertTrue(helper, "⭐ and off", !copy.prop().isEnabled());
        } finally {
            server.discard();
            copy.discard();
        }
        helper.succeed();
    }

    /**
     * What an object is attached to (doc 76 §10.3) goes with its place: the mount and the object, then taken off. The
     * mount need not be on the copy for it to be told; it goes on when the mount comes.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anObjectSendsWhatItIsAttachedTo(GameTestHelper helper) {
        Body server = wear(helper, new BlockPos(1, 2, 1), true);
        Body copy = wear(helper, new BlockPos(4, 2, 1), true);
        assertTrue(helper, "both wear it", server != null && copy != null);
        try {
            ESComponent slot = server.prop().replicatedState();
            settle(server.entity());

            server.prop().setAttachment("body", "hand_r");
            publish(server.entity());
            assertEq(
                    helper,
                    "⭐ the attachment alone",
                    bit(slot, "attachMount") | bit(slot, "attachObject"),
                    queuedMask(server.entity(), slot));
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertEq(helper, "⭐ the copy's mount", "body", copy.prop().attachedMount());
            assertEq(helper, "⭐ and object", "hand_r", copy.prop().attachedObjectName());
            ESStateSync.flush(server.entity().level());

            server.prop().setAttachment("", "");
            publish(server.entity());
            deliver(ESStateSync.queued(server.entity()), false, copy.entity());
            assertEq(helper, "⭐ taken off on the copy too", "", copy.prop().attachedMount());
            assertEq(helper, "with its object", "", copy.prop().attachedObjectName());
        } finally {
            server.discard();
            copy.discard();
        }
        helper.succeed();
    }

    /** A client arriving after the server changed everything is told all of it at once. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLateWatcherIsToldWhatTheServerChanged(GameTestHelper helper) {
        Body server = wear(helper, new BlockPos(1, 2, 1), true);
        Body late = wear(helper, new BlockPos(4, 2, 1), true);
        assertTrue(helper, "both wear it", server != null && late != null);
        try {
            settle(server.entity());
            server.block().setEnabled(false);
            server.block().setBlockState(Blocks.GOLD_BLOCK.defaultBlockState());
            server.prop().transform().localPosition(0f, 2f, 0f);
            server.prop().setVisible(false);
            settle(server.entity());

            byte[] full = ESStateSync.fullMessage(server.entity());
            assertTrue(helper, "there is something to tell", full != null);
            deliver(full, true, late.entity());
            assertTrue(helper, "⭐ the renderer is off", !late.block().isEnabled());
            assertEq(
                    helper,
                    "⭐ drawing gold",
                    Blocks.GOLD_BLOCK.defaultBlockState(),
                    late.block().blockState());
            assertTrue(
                    helper,
                    "⭐ the object is up there",
                    late.prop().transform().localPosition().distance(0f, 2f, 0f) < 1f / 1024f);
            assertTrue(helper, "⭐ and hidden", !late.prop().isVisible());
        } finally {
            server.discard();
            late.discard();
        }
        helper.succeed();
    }

    /** Switched in the prefab on a running tree (both sides at once), the slots are numbered again on the next tick. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void switchingItRenumbersTheSlots(GameTestHelper helper) {
        Body body = wear(helper, new BlockPos(1, 2, 1), true);
        assertTrue(helper, "the prefab is on", body != null);
        try {
            var handle = ESEntityRuntime.of(body.entity());
            ESComponent objectSlot = body.prop().replicatedState();
            body.block().setReplicated(false);
            body.prop().setReplicated(false);
            ESLevelRuntime.tick(body.entity());
            List<ESComponent> slots = handle.replicating();
            assertTrue(helper, "⭐ the renderer left the slots", !slots.contains(body.block()));
            assertTrue(helper, "⭐ and the object", !slots.contains(objectSlot));
            body.prop().setReplicated(true);
            ESLevelRuntime.tick(body.entity());
            assertTrue(
                    helper, "back in", handle.replicating().contains(body.prop().replicatedState()));
        } finally {
            body.discard();
        }
        helper.succeed();
    }

    /**
     * A copy predicting its own mover takes none of what the server sends of it but whether it runs: the server
     * switching off the mover a player drives reaches that player too.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPredictingCopyStillTakesItsSwitch(GameTestHelper helper) {
        Pig server = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig copy = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 1));
        MovementComponent authority = MoverPrefabs.give(server, mover -> mover.setReplicated(true));
        MovementComponent predicting = MoverPrefabs.give(copy, mover -> mover.setReplicated(true));
        assertTrue(helper, "both move", authority != null && predicting != null);
        try {
            predicting.assumeRole(MovementRole.AUTONOMOUS);
            assertTrue(helper, "predicting, it refuses the server's values", !predicting.acceptsState());
            settle(server);
            authority.setEnabled(false);
            publish(server);
            deliver(ESStateSync.queued(server), false, copy);
            assertTrue(helper, "⭐ switched off all the same", !predicting.isEnabled());
        } finally {
            ESStateSync.flush(server.level());
            server.discard();
            copy.discard();
        }
        helper.succeed();
    }

    /**
     * A server's stand-in for a client-only kind holds that kind's slot, so it says on and off, and whether it
     * replicates, as the real one does on the client — the same first field, read from the same saved bytes.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aStandInSaysWhatTheRealOneDoes(GameTestHelper helper) {
        ItemRendererComponent real = new ItemRendererComponent();
        real.setReplicated(true);
        real.setEnabled(false);
        UnknownComponent standIn = new UnknownComponent(real.type());
        standIn.deserialize(real.serialize());
        assertTrue(helper, "⭐ replicates", standIn.isReplicated());
        assertTrue(helper, "⭐ and is off", !standIn.isEnabled());
        assertEq(
                helper,
                "⭐ its switch is the same first field",
                real.stateSchema().digest(1),
                standIn.stateSchema().digest(1));
        helper.succeed();
    }

    /** An overlay is off like any other kind, sending nothing; ticked, its switch and its blueprint. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anOverlayReplicatesOnlyWhenTicked(GameTestHelper helper) {
        AnimLayerOverlayComponent overlay = new AnimLayerOverlayComponent();
        ESStateSchema<ESComponent> schema = overlay.stateSchema();
        assertTrue(helper, "⭐ off by default", !overlay.isReplicated());
        assertEq(helper, "sending nothing", 0L, overlay.watcherMask(schema));
        assertTrue(helper, "and no slot", !overlay.replicatesState());
        overlay.setReplicated(true);
        assertEq(
                helper,
                "⭐ ticked, its switch and its blueprint",
                bit(overlay, "enabled") | bit(overlay, "blueprint"),
                overlay.watcherMask(schema));
        helper.succeed();
    }
}
