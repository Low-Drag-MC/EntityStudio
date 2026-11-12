package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.UnknownComponent;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A server tree never carries a client-only component</b>, even when the class is in the
 * registry ({@link ESComponentType#clientOnly()}).
 *
 * <p>Why it exists: a prefab with an FX Player on it, loaded in a single-player world. The
 * integrated server runs in the client's process and shares the client's registry, so it built the
 * real component, enabled it on the server thread, and had it ask Photon for an effect — which
 * compiled shaders off the render thread and broke every Photon material for the session. A
 * dedicated server never had the class and always got an {@link UnknownComponent}; this pins that
 * the integrated one gets the same, and that the client kind's {@code onEnable} never runs there.
 *
 * <p>Both doors: the one {@code PrefabInstance} closes as it builds a tree, and the one
 * {@link ESObject#addComponent} closes for a tree that is <b>already live</b> — an importer, a
 * script or the Inspector adding one afterwards would otherwise walk straight past the first.
 *
 * <p>The probe stands in for the real registration on purpose (a test may not depend on the client
 * having been set up). What pins {@code fx_player} itself, end to end, is the {@code es_fx_player_world}
 * uitest: its server-side check went <b>red</b> against a mutant with the demotion removed, so the
 * production type really is wired to this mechanism and not only the probe.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ClientOnlyComponentGameTest {

    private ClientOnlyComponentGameTest() {}

    /** A stand-in for the FX player: a client kind that would do client work when enabled. */
    public static final class ClientProbe extends ESComponent {
        static final String TYPE = "es_test:client_probe";
        static int enabledOnThisThread;
        public String note = "";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void onEnable() {
            enabledOnThisThread++;
        }

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.putString("note", note);
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            note = tag.getString("note");
        }
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientOnlyKindReadsAsUnknownOnAServerTree(GameTestHelper helper) {
        // registered in this very process, as the client registers the FX player in a single-player game
        ESComponents.register(
                ESComponentType.of(ClientProbe.TYPE, ClientProbe::new).clientOnly());
        ClientProbe.enabledOnThisThread = 0;
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        UUID[] probeId = new UUID[1];
        PrefabInstance tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("Root");
            ClientProbe probe = new ClientProbe();
            probe.note = "keep me";
            root.addComponent(probe);
            probeId[0] = probe.id();
            return root;
        });
        assertTrue(helper, "the tree rides the pig", tree != null && tree.host() == pig);

        List<ESComponent> components = tree.root().components();
        assertEq(helper, "the slot is still there", 1, components.size());
        ESComponent standIn = components.get(0);
        assertTrue(
                helper,
                "it holds the stand-in, not the client's class ("
                        + standIn.getClass().getSimpleName() + ")",
                standIn instanceof UnknownComponent);
        assertEq(helper, "under the client kind's own id", ClientProbe.TYPE, standIn.type());
        assertEq(helper, "with the data intact", "keep me", standIn.serialize().getString("note"));
        // a component reference made on the client names it by id; the server's copy of that
        // reference has to land on the slot the stand-in took, not miss it
        assertEq(helper, "answering to the client component's id", probeId[0], standIn.id());
        assertEq(helper, "and the client kind's onEnable never ran on the server", 0, ClientProbe.enabledOnThisThread);
        helper.succeed();
    }

    /**
     * The same, one step later: the tree is already riding the pig and running when the component
     * is added. {@code PrefabInstance}'s constructor is long past, so if {@code addComponent} did
     * not close the door too, the real class would be attached here and
     * {@code setTreeActive(isActiveInTree())} would enable it on the server thread — the exact
     * failure, arrived at by the other road.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void addingOneToALiveServerTreeStandsInForItToo(GameTestHelper helper) {
        ESComponents.register(
                ESComponentType.of(ClientProbe.TYPE, ClientProbe::new).clientOnly());
        ClientProbe.enabledOnThisThread = 0;
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        PrefabInstance tree = MoverPrefabs.giveBody(pig, () -> new ESObject("Root"));
        assertTrue(helper, "the tree rides the pig", tree != null && tree.host() == pig);
        assertEq(helper, "and starts empty", 0, tree.root().components().size());

        ClientProbe probe = new ClientProbe();
        probe.note = "added late";
        tree.root().addComponent(probe);

        List<ESComponent> components = tree.root().components();
        assertEq(helper, "the object took something", 1, components.size());
        ESComponent standIn = components.get(0);
        assertTrue(
                helper,
                "and it is the stand-in, not the client's class ("
                        + standIn.getClass().getSimpleName() + ")",
                standIn instanceof UnknownComponent);
        assertEq(helper, "under the client kind's own id", ClientProbe.TYPE, standIn.type());
        assertEq(
                helper,
                "with the data intact",
                "added late",
                standIn.serialize().getString("note"));
        assertEq(helper, "answering to the probe's id", probe.id(), standIn.id());
        assertTrue(helper, "the probe itself was never attached", probe.owner() == null);
        assertEq(helper, "and its onEnable never ran on the server", 0, ClientProbe.enabledOnThisThread);
        helper.succeed();
    }
}
