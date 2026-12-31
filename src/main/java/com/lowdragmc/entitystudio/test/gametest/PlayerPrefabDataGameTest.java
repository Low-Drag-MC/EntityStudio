package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.material.EquippedElytraMaterial;
import com.lowdragmc.entitystudio.runtime.material.PlayerCapeMaterial;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlueprintJavaUpdates;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

/**
 * The built-in player's data (doc 71): the Java updates a blueprint asset names, the Player Skin component's lists and
 * what they show, the cape and elytra materials, Worn As, and what a server finds of the model. What the update does
 * with a player is {@code PlayerPrefabGameTest}'s.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerPrefabDataGameTest {

    private PlayerPrefabDataGameTest() {}

    private static final List<PlayerModelPart> PARTS = List.of(
            PlayerModelPart.HAT,
            PlayerModelPart.JACKET,
            PlayerModelPart.LEFT_SLEEVE,
            PlayerModelPart.RIGHT_SLEEVE,
            PlayerModelPart.LEFT_PANTS_LEG,
            PlayerModelPart.RIGHT_PANTS_LEG);

    // ---- Java updates named by a blueprint asset

    private static final String ORDER = "Order";
    private static final String UPDATES_BLUEPRINT = "es_test_java_updates_in_order";
    private static final ResourceLocation FIRST =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test_update_first");
    private static final ResourceLocation SECOND =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test_update_second");
    private static final ResourceLocation NOT_REGISTERED =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test_update_never_registered");

    /** Writes {@code Order * 10 + digit}: the digits read in the order the updates ran. */
    private record AppendsDigit(int digit) implements EventGraphRunner {
        @Override
        public void run(AnimGraphInstance instance, float deltaSeconds) {
            int slot = BlueprintJavaUpdates.slot(instance, ORDER, VarType.FLOAT);
            if (slot >= 0) {
                instance.setParamRaw(slot, instance.getParam(slot) * 10f + digit);
            }
        }
    }

    /** Through the editor's save of the asset and the component's own load of it, as a client plays one. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlueprintRunsTheUpdatesItNamesInOrderAndSkipsOneNotRegistered(GameTestHelper helper) {
        List<BlueprintJavaUpdates.Variable> writes = List.of(new BlueprintJavaUpdates.Variable(ORDER, VarType.FLOAT));
        BlueprintJavaUpdates.register(FIRST, () -> new AppendsDigit(1), writes);
        BlueprintJavaUpdates.register(SECOND, () -> new AppendsDigit(2), writes);

        AnimationBlueprint blueprint = ESGameTestHelpers.blueprint(new AnimGraph(true));
        blueprint.setJavaUpdates(List.of(FIRST.toString(), NOT_REGISTERED.toString(), SECOND.toString()));
        assertTrue(helper, "picking them declared what they write", blueprint.variable(ORDER) != null);
        CompoundTag asset = AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
        ESAssets library = ESGameTestHelpers.clipAssets(ref -> null, ref -> null, ref -> null)
                .put(ESAssetKinds.BLUEPRINT, UPDATES_BLUEPRINT, asset)
                .build();

        ESObject root = new ESObject("Root");
        PrefabInstance tree = PrefabInstance.in(library).editor(true).adopt(root);
        try {
            AnimationBlueprintComponent component = new AnimationBlueprintComponent();
            component.setBlueprintRef(UPDATES_BLUEPRINT);
            component.setSkeletonRef("s");
            root.addComponent(component);
            component.resolveNow();
            AnimGraphInstance instance = component.instance();
            assertTrue(helper, "the blueprint built", instance != null && instance.paramIndex(ORDER) >= 0);
            instance.setHost(root);
            instance.runEventGraphs(0.05f);
            assertEq(
                    helper,
                    "the first ran, then the second, the one not registered left out",
                    12f,
                    instance.getParam(instance.paramIndex(ORDER)),
                    1e-4f);
            assertTrue(helper, "the one not registered is said", WarnOnce.said("abp-java-update-" + NOT_REGISTERED));
        } finally {
            tree.destroy();
        }
        helper.succeed();
    }

    // ---- Player Skin

    /**
     * Each list's object shows when its condition holds, on a tree of one object per list; the arms by the skin's
     * width (slim only where a viewer says so: on a dedicated server, a test viewer for this player, as nothing else
     * installs one there).
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlayerSkinShowsThePartsTheWearersSettingsAskFor(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ESObject root = new ESObject("Root");
        PlayerSkinComponent skin = root.addComponent(new PlayerSkinComponent());
        Map<String, ESObject> objects = new LinkedHashMap<>();
        for (String name : List.of(
                "Body",
                "WideArm",
                "SlimArm",
                "Hat",
                "Jacket",
                "LeftSleeve",
                "RightSleeve",
                "LeftPants",
                "RightPants",
                "SlimLeftSleeve",
                "Loose")) {
            ESObject object = new ESObject(name);
            root.addChild(object);
            objects.put(name, object);
        }
        skin.skin().add(new ESObjectRef(objects.get("Body")));
        skin.skin().add(new ESObjectRef(objects.get("WideArm")));
        skin.skin().add(new ESObjectRef(objects.get("SlimArm")));
        skin.wideArms().add(new ESObjectRef(objects.get("WideArm")));
        skin.slimArms().add(new ESObjectRef(objects.get("SlimArm")));
        skin.slimArms().add(new ESObjectRef(objects.get("SlimLeftSleeve")));
        skin.part(PlayerModelPart.HAT).add(new ESObjectRef(objects.get("Hat")));
        skin.part(PlayerModelPart.JACKET).add(new ESObjectRef(objects.get("Jacket")));
        skin.part(PlayerModelPart.LEFT_SLEEVE).add(new ESObjectRef(objects.get("LeftSleeve")));
        skin.part(PlayerModelPart.LEFT_SLEEVE).add(new ESObjectRef(objects.get("SlimLeftSleeve")));
        skin.part(PlayerModelPart.RIGHT_SLEEVE).add(new ESObjectRef(objects.get("RightSleeve")));
        skin.part(PlayerModelPart.LEFT_PANTS_LEG).add(new ESObjectRef(objects.get("LeftPants")));
        skin.part(PlayerModelPart.RIGHT_PANTS_LEG).add(new ESObjectRef(objects.get("RightPants")));
        objects.get("Loose").setVisible(false);
        List<String> partObjects = List.of("Hat", "Jacket", "LeftSleeve", "RightSleeve", "LeftPants", "RightPants");

        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).adopt(root);
        try {
            showParts(player, 0);
            skin.updateFrame(0f);
            assertEq(helper, "no part switched on, none shows", List.of(), shownParts(objects, partObjects));
            assertTrue(helper, "the skin shows", objects.get("Body").isVisible());
            assertTrue(
                    helper,
                    "a wide skin shows the wide arms",
                    objects.get("WideArm").isVisible());
            assertTrue(helper, "and not the slim ones", !objects.get("SlimArm").isVisible());
            assertTrue(
                    helper,
                    "an object in no list is left as it was",
                    !objects.get("Loose").isVisible());

            int all = 0;
            for (int i = 0; i < PARTS.size(); i++) {
                PlayerModelPart part = PARTS.get(i);
                all |= part.getMask();
                showParts(player, part.getMask());
                skin.updateFrame(0f);
                assertEq(
                        helper,
                        "only " + part + " switched on shows its list alone",
                        List.of(partObjects.get(i)),
                        shownParts(objects, partObjects));
            }
            showParts(player, all);
            skin.updateFrame(0f);
            assertEq(helper, "all switched on, all show", partObjects, shownParts(objects, partObjects));
            assertTrue(
                    helper,
                    "the slim left sleeve still waits for a slim skin",
                    !objects.get("SlimLeftSleeve").isVisible());

            player.setInvisible(true);
            skin.updateFrame(0f);
            assertTrue(
                    helper,
                    "an invisible wearer's skin is hidden",
                    !objects.get("Body").isVisible() && !objects.get("WideArm").isVisible());
            assertEq(
                    helper,
                    "and a part in no other list is its part's alone",
                    partObjects,
                    shownParts(objects, partObjects));
            player.setInvisible(false);
            skin.updateFrame(0f);
            assertTrue(
                    helper,
                    "seen again, it shows again",
                    objects.get("Body").isVisible() && objects.get("WideArm").isVisible());

            if (FMLEnvironment.dist.isDedicatedServer()) {
                PlayerSkinComponent.setViewer(slimFor(player));
                try {
                    showParts(player, PlayerModelPart.LEFT_SLEEVE.getMask());
                    skin.updateFrame(0f);
                    assertTrue(
                            helper,
                            "a slim skin shows the slim arms",
                            objects.get("SlimArm").isVisible());
                    assertTrue(
                            helper,
                            "and not the wide ones",
                            !objects.get("WideArm").isVisible());
                    assertTrue(
                            helper,
                            "and the slim left sleeve with the left sleeve on",
                            objects.get("SlimLeftSleeve").isVisible());
                    showParts(player, PlayerModelPart.RIGHT_SLEEVE.getMask());
                    skin.updateFrame(0f);
                    assertTrue(
                            helper,
                            "but not with only the right one on",
                            !objects.get("SlimLeftSleeve").isVisible());
                } finally {
                    PlayerSkinComponent.setViewer(headless());
                }
            }
        } finally {
            tree.destroy();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * A mob is drawn in the skin of whoever is looking, and has that skin's arms with it; its arms dressed in a
     * material of their own, it has the wide ones whoever looks.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobInTheLookersSkinHasTheLookersArms(GameTestHelper helper) {
        if (!FMLEnvironment.dist.isDedicatedServer()) {
            helper.succeed(); // the client's own viewer is installed
            return;
        }
        Zombie mob = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 1));
        PrefabInstance tree = PrefabInstance.forEntity(mob, () -> false).instantiate(PlayerPrefab.ID);
        PlayerSkinComponent.setViewer(slimFor(mob));
        try {
            PlayerSkinComponent skin = tree.root().getComponent(PlayerSkinComponent.class);
            List<ESObject> wide = resolved(tree.root(), skin.wideArms());
            List<ESObject> slim = resolved(tree.root(), skin.slimArms());
            assertTrue(helper, "it has arms of both widths", !wide.isEmpty() && !slim.isEmpty());

            skin.updateFrame(0f);
            assertTrue(helper, "a slim skin: the slim arms", slim.stream().allMatch(ESObject::isVisible));
            assertTrue(helper, "and none of the wide", wide.stream().noneMatch(ESObject::isVisible));

            Map<MeshRendererBase, String[]> own = new LinkedHashMap<>();
            for (ESObject arm : wide) {
                MeshRendererBase renderer = arm.getComponent(MeshRendererBase.class);
                own.put(renderer, renderer.materials());
                renderer.setMaterials(new String[] {"es_test:cloth", "es_test:cloth"});
            }
            skin.updateFrame(0f);
            assertTrue(
                    helper,
                    "a material of their own: the wide arms",
                    wide.stream().allMatch(ESObject::isVisible));
            assertTrue(helper, "and none of the slim", slim.stream().noneMatch(ESObject::isVisible));

            own.forEach(MeshRendererBase::setMaterials);
            skin.updateFrame(0f);
            assertTrue(helper, "the skin again: the slim arms", slim.stream().allMatch(ESObject::isVisible));

            skin.slimArms().clear();
            skin.onEnable();
            skin.updateFrame(0f);
            assertTrue(
                    helper, "no slim arms to show: the wide ones", wide.stream().allMatch(ESObject::isVisible));
        } finally {
            PlayerSkinComponent.setViewer(headless());
            tree.destroy();
            mob.discard();
        }
        helper.succeed();
    }

    private static List<ESObject> resolved(ESObject root, List<ESObjectRef> refs) {
        List<ESObject> out = new ArrayList<>();
        for (ESObjectRef ref : refs) {
            ESObject object = ref.resolve(root);
            if (object != null) {
                out.add(object);
            }
        }
        return out;
    }

    /** The parts switched on in Skin Customisation, as a client sends them. */
    private static void showParts(ServerPlayer player, int mask) {
        ClientInformation sent = ClientInformation.createDefault();
        player.updateOptions(new ClientInformation(
                sent.language(),
                sent.viewDistance(),
                sent.chatVisibility(),
                sent.chatColors(),
                mask,
                sent.mainHand(),
                sent.textFilteringEnabled(),
                sent.allowsListing()));
    }

    private static List<String> shownParts(Map<String, ESObject> objects, List<String> partObjects) {
        List<String> shown = new ArrayList<>();
        for (String name : partObjects) {
            if (objects.get(name).isVisible()) {
                shown.add(name);
            }
        }
        return shown;
    }

    private static PlayerSkinComponent.Viewer slimFor(Entity slim) {
        return new PlayerSkinComponent.Viewer() {
            @Override
            public boolean slimArms(Entity wearer) {
                return wearer == slim;
            }

            @Override
            public boolean bodyHidden(Entity wearer) {
                return wearer.isInvisible();
            }
        };
    }

    /** What a dedicated server has. */
    private static PlayerSkinComponent.Viewer headless() {
        return new PlayerSkinComponent.Viewer() {
            @Override
            public boolean slimArms(Entity wearer) {
                return false;
            }

            @Override
            public boolean bodyHidden(Entity wearer) {
                return wearer.isInvisible();
            }
        };
    }

    /** Skin, wide arms, slim arms, then the parts in {@link #PARTS}' order. */
    private static List<List<ESObjectRef>> lists(PlayerSkinComponent skin) {
        List<List<ESObjectRef>> out = new ArrayList<>();
        out.add(skin.skin());
        out.add(skin.wideArms());
        out.add(skin.slimArms());
        for (PlayerModelPart part : PARTS) {
            out.add(skin.part(part));
        }
        return out;
    }

    private static List<String> names(ESObject root, List<ESObjectRef> refs) {
        List<String> out = new ArrayList<>();
        for (ESObjectRef ref : refs) {
            ESObject object = ref.resolve(root);
            out.add(object == null ? "?" : object.name());
        }
        return out;
    }

    /** Every list a different set, so one written under another's name reads back wrong. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayerSkinKeepsItsListsThroughASave(GameTestHelper helper) {
        ESCommonComponents.register();
        List<List<String>> expected = List.of(
                List.of("InSkin", "InWideArms"),
                List.of("InWideArms"),
                List.of("InSlimArms", "SlimLeftSleeve"),
                List.of("InHat"),
                List.of("InJacket"),
                List.of("InLeftSleeve", "SlimLeftSleeve"),
                List.of("InRightSleeve"),
                List.of("InLeftPants"),
                List.of("InRightPants"));
        List<String> listNames = List.of(
                "skin",
                "wide arms",
                "slim arms",
                "hat",
                "jacket",
                "left sleeve",
                "right sleeve",
                "left pants",
                "right pants");
        ESObject root = new ESObject("Root");
        PlayerSkinComponent skin = root.addComponent(new PlayerSkinComponent());
        Map<String, ESObject> objects = new LinkedHashMap<>();
        List<List<ESObjectRef>> lists = lists(skin);
        for (int i = 0; i < expected.size(); i++) {
            for (String name : expected.get(i)) {
                ESObject object = objects.computeIfAbsent(name, ESObject::new);
                if (object.parent() == null) {
                    root.addChild(object);
                }
                lists.get(i).add(new ESObjectRef(object));
            }
        }

        CompoundTag tag = skin.serialize();
        PlayerSkinComponent back = (PlayerSkinComponent) ESComponents.create(PlayerSkinComponent.TYPE);
        back.deserialize(tag);
        assertEq(helper, "it writes back what it read", tag, back.serialize());
        List<List<ESObjectRef>> backLists = lists(back);
        for (int i = 0; i < expected.size(); i++) {
            assertEq(
                    helper,
                    "the " + listNames.get(i) + " list names the same objects",
                    expected.get(i),
                    names(root, backLists.get(i)));
        }

        ESObject reloaded = PrefabFile.fromTag(PrefabFile.toTag(root));
        PlayerSkinComponent saved = reloaded == null ? null : reloaded.getComponent(PlayerSkinComponent.class);
        assertTrue(helper, "the prefab read back has its Player Skin", saved != null);
        List<List<ESObjectRef>> savedLists = lists(saved);
        for (int i = 0; i < expected.size(); i++) {
            assertEq(
                    helper,
                    "saved as a prefab, the " + listNames.get(i) + " list names its objects in the prefab read back",
                    expected.get(i),
                    names(reloaded, savedLists.get(i)));
        }
        helper.succeed();
    }

    /**
     * Each list filled beforehand with what does not belong (an object of another list twice, a bone, nothing): what
     * comes out is what the meshes say, and only that. The names are the built-in player's by hand.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void autoDetectReplacesWhatTheListsHeld(GameTestHelper helper) {
        ESObject root = PlayerPrefab.build();
        PlayerSkinComponent skin = root.getComponent(PlayerSkinComponent.class);
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        for (List<ESObjectRef> list : lists(skin)) {
            list.add(new ESObjectRef(byName.get("head")));
            list.add(ESObjectRef.of(UUID.randomUUID()));
            list.add(new ESObjectRef(byName.get("body")));
            list.add(new ESObjectRef(byName.get("body")));
        }
        assertEq(helper, "the meshes drawn with the skin", 11, skin.autoDetect());
        List<List<String>> expected = List.of(
                List.of(
                        "arms_slim",
                        "arms_wide",
                        "body",
                        "layer_hat",
                        "layer_jacket",
                        "layer_pants_l",
                        "layer_pants_r",
                        "layer_sleeve_l_slim",
                        "layer_sleeve_l_wide",
                        "layer_sleeve_r_slim",
                        "layer_sleeve_r_wide"),
                List.of("arms_wide", "layer_sleeve_l_wide", "layer_sleeve_r_wide"),
                List.of("arms_slim", "layer_sleeve_l_slim", "layer_sleeve_r_slim"),
                List.of("layer_hat"),
                List.of("layer_jacket"),
                List.of("layer_sleeve_l_slim", "layer_sleeve_l_wide"),
                List.of("layer_sleeve_r_slim", "layer_sleeve_r_wide"),
                List.of("layer_pants_l"),
                List.of("layer_pants_r"));
        List<List<ESObjectRef>> lists = lists(skin);
        for (int i = 0; i < expected.size(); i++) {
            List<String> got = names(root, lists.get(i));
            got.sort(null);
            assertEq(helper, "list " + i + " (skin, wide, slim, then the parts)", expected.get(i), got);
        }
        helper.succeed();
    }

    // ---- the cape and elytra materials

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theCapeAndElytraMaterialsKeepTheirSettingsThroughTheirFile(GameTestHelper helper) {
        CompoundTag capeFile = MaterialCodec.write(new PlayerCapeMaterial().withName("my_cape"));
        assertEq(helper, "the cape says its kind", "es:player_cape", capeFile.getString("type"));
        Material cape = MaterialCodec.read(capeFile);
        assertTrue(helper, "and reads back as a cape", cape instanceof PlayerCapeMaterial);
        assertEq(helper, "under its name", "my_cape", cape.name());

        CompoundTag settings = new EquippedElytraMaterial().save();
        settings.putBoolean("showGlint", false);
        EquippedElytraMaterial wings = EquippedElytraMaterial.TYPE.read("my_wings", settings);
        assertTrue(helper, "the setting took (its key is showGlint)", !wings.showGlint());
        CompoundTag file = MaterialCodec.write(wings);
        assertEq(helper, "the elytra says its kind", "es:equipped_elytra", file.getString("type"));
        Material read = MaterialCodec.read(file);
        assertTrue(helper, "and reads back as an elytra", read instanceof EquippedElytraMaterial);
        assertEq(helper, "under its name", "my_wings", read.name());
        assertTrue(helper, "with its glint still off", !((EquippedElytraMaterial) read).showGlint());
        Material fresh = MaterialCodec.read(MaterialCodec.write(new EquippedElytraMaterial()));
        assertTrue(
                helper,
                "and one left alone still shows it",
                fresh instanceof EquippedElytraMaterial elytra && elytra.showGlint());
        helper.succeed();
    }

    // ---- Worn As, through /es mount

    private static final String SLOT = "worn";
    private static final String MOUNT_COMMAND_ALONE = "es_player_mount_command";

    private static final ResourceLocation WORN_AS_LOGIC =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test_worn_as_logic");
    private static final ResourceLocation WORN_AS_NOTHING =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test_worn_as_nothing");
    private static final ResourceLocation WORN_AS_STEERED =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test_worn_as_steered");

    /**
     * The players are given the attachment channel (as {@code SimulationGameTest} does): a mock player negotiated none,
     * and a mount is sent to its own player and those tracking it. Alone in its batch, so no test's player logs in
     * after the channels are given. Unmounted in the same tick, before anything builds its tree.
     */
    @GameTest(template = "empty", batch = MOUNT_COMMAND_ALONE)
    @PrefixGameTestTemplate(false)
    public static void mountingWithoutFlagsWearsThePrefabAsItsRootSays(GameTestHelper helper) {
        Prefabs.register(WORN_AS_LOGIC, () -> {
            ESObject root = new ESObject("Logic");
            root.setWornAs(ESMountFlags.LOGIC);
            return root;
        });
        Prefabs.register(WORN_AS_NOTHING, () -> new ESObject("Plain"));
        Prefabs.register(WORN_AS_STEERED, () -> {
            ESObject root = new ESObject("Steered");
            root.addComponent(new PlayerInputComponent());
            return root;
        });
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // the mount is sent to every player tracking this one: mock players other tests left at the login spot too
        for (ServerPlayer each : helper.getLevel().getServer().getPlayerList().getPlayers()) {
            ChannelAttributes.getOrCreateCommonChannels(each.connection.getConnection(), ConnectionProtocol.PLAY)
                    .add(SyncAttachmentsPayload.TYPE.id());
        }
        CommandSourceStack source =
                player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        try {
            assertEq(
                    helper,
                    "the built-in player is worn as a skin",
                    ESMountFlags.SKIN,
                    mountedAs(helper, source, player, PlayerPrefab.ID_STRING));
            assertEq(
                    helper,
                    "unless the command says how",
                    ESMountFlags.ADDITIVE,
                    mountedAs(helper, source, player, PlayerPrefab.ID_STRING + " additive"));
            assertEq(
                    helper,
                    "a prefab saying logic is worn so",
                    ESMountFlags.LOGIC,
                    mountedAs(helper, source, player, WORN_AS_LOGIC.toString()));
            assertEq(
                    helper,
                    "and one saying nothing is added",
                    ESMountFlags.ADDITIVE,
                    mountedAs(helper, source, player, WORN_AS_NOTHING.toString()));
            assertEq(
                    helper,
                    "unless the player steers it: replaced, as Play as Player wears it",
                    ESMountFlags.REPLACE,
                    mountedAs(helper, source, player, WORN_AS_STEERED.toString()));
            assertEq(
                    helper,
                    "with no mount ID it goes on the body",
                    ESMountFlags.SKIN,
                    mounted(helper, source, player, PlayerPrefab.ID_STRING, ESMount.BODY));
            assertEq(
                    helper,
                    "flags and all",
                    ESMountFlags.ADDITIVE,
                    mounted(helper, source, player, PlayerPrefab.ID_STRING + " additive", ESMount.BODY));
            assertEq(
                    helper,
                    "and naming the body still reads the next word as the prefab",
                    ESMountFlags.LOGIC,
                    mounted(helper, source, player, "body " + WORN_AS_LOGIC, ESMount.BODY));
        } finally {
            IESEntity.of(player).removeESMount(SLOT);
            IESEntity.of(player).removeESMount(ESMount.BODY);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** The flags of the mount {@code /es mount @s worn <prefab> [flags]} left on the player. */
    private static int mountedAs(
            GameTestHelper helper, CommandSourceStack source, ServerPlayer player, String prefabAndFlags) {
        return mounted(helper, source, player, SLOT + " " + prefabAndFlags, SLOT);
    }

    /** The flags of the mount {@code /es mount @s <arguments>} left under {@code id} on the player. */
    private static int mounted(
            GameTestHelper helper, CommandSourceStack source, ServerPlayer player, String arguments, String id) {
        String command = "es mount @s " + arguments;
        try {
            int mounted = source.getServer().getCommands().getDispatcher().execute(command, source);
            assertEq(helper, command + " mounts on the player", 1, mounted);
        } catch (CommandSyntaxException e) {
            throw new GameTestAssertException("refused: " + command + ": " + e.getMessage());
        }
        ESMount mount = IESEntity.of(player).esMount(id);
        return mount == null ? -1 : mount.flags();
    }

    // ---- what a server finds of the model

    /** Through the side's installed library, which every component asks, not the model's own source. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerFindsThePlayersSkeletonAndClipsThroughItsLibrary(GameTestHelper helper) {
        ESAssets server = ESAssets.server();
        Skeleton skeleton = server.get(ESAssetKinds.SKELETON, PlayerModelAssets.SKELETON);
        assertTrue(helper, "the skeleton", skeleton != null);
        assertEq(helper, "with every joint", 25, skeleton.jointCount());
        Clip idle = server.get(ESAssetKinds.CLIP, PlayerModelAssets.clipRef("idle"));
        assertTrue(helper, "and a clip", idle != null && idle.duration() > 0f);
        helper.succeed();
    }
}
