package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BindPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SlotNode;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.AnimBlueprints;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabGroup;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab with Pre-mounts in an animation editor's preview (doc 76 §10.8, §10.27): put up with them, one tree a mount,
 * the asset playing on the tree whose rig it is made for. A GameTest because building a preview copies prefabs, which
 * needs the registries a game has.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PreviewWornGameTest {

    private static final ResourceLocation BODY = id("preview_worn_body");
    private static final ResourceLocation SWORD = id("preview_worn_sword");
    private static final ResourceLocation BOW = id("preview_worn_bow");
    private static final String WORN_AS = "mainhand";
    private static final String FROM_MAIN_BP = "estest:preview_worn_from_main_bp";

    private PreviewWornGameTest() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    /** A body on {@code body_rig} with a hand; a sword with no rig, its blade in that hand; a bow with a rig of its own. */
    private static void registerPrefabs() {
        if (Prefabs.has(BODY)) {
            return;
        }
        Prefabs.register(BODY, () -> {
            ESObject root = new ESObject("Body");
            root.addComponent(new AnimationBlueprintComponent()).setSkeletonRef("body_rig");
            ESObject hand = new ESObject("hand");
            root.addChild(hand);
            ESObject nameplate = new ESObject("Nameplate");
            root.addChild(nameplate);
            nameplate.addComponent(new WorldUIComponent());
            return root;
        });
        Prefabs.register(SWORD, () -> wornOnTheBody("Sword"));
        Prefabs.register(BOW, () -> {
            ESObject root = wornOnTheBody("Bow");
            root.addComponent(new AnimationComponent()).setSkeletonRef("bow_rig");
            return root;
        });
    }

    private static ESObject wornOnTheBody(String name) {
        ESObject root = new ESObject(name);
        root.setPreMounts(List.of(new PreMount(ESMount.BODY, BODY.toString(), ESMountFlags.REPLACE)));
        root.setPreMountedAs(WORN_AS);
        ESObject blade = new ESObject("Blade");
        root.addChild(blade);
        blade.setAttachment(ESMount.BODY, "hand");
        return root;
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSwordWithNoRigIsShownInTheBodysHandAndTheAssetPlaysOnTheBody(GameTestHelper helper) {
        registerPrefabs();
        PreviewSubject sword = PreviewSubject.prefab(SWORD.toString());
        assertEq(helper, "the rig it is shown on is the body's", "body_rig", PreviewRig.skeletonRefOf(sword));

        for (String override : new String[] {"", "body_rig"}) {
            PreviewRig.Built built = PreviewRig.build(sword, override, () -> true);
            assertTrue(helper, "built: '" + override + "'", built != null);
            PrefabGroup group = built.tree().group();
            assertTrue(helper, "the body and the sword, together", group != null);
            assertEq(helper, "the asset plays on the body", "Body", built.root().name());
            assertTrue(helper, "the root is the prefab's, as on an entity", built.root() == built.modelRoot());
            assertTrue(helper, "the body's blueprint is what the editor takes over", built.poseSource() != null);
            assertEq(helper, "on the body's rig", "body_rig", built.skeletonRef());
            assertEq(helper, "under the body's id", ESMount.BODY, built.root().mountId());
            ESObject nameplate = built.root().findByName("Nameplate");
            assertTrue(helper, "stripped to its rig too", nameplate.getComponent(WorldUIComponent.class) == null);

            PrefabInstance swordTree = group.get(WORN_AS);
            assertTrue(helper, "the sword under the id it is worn as", swordTree != null);
            ESObject blade = swordTree.root().findByName("Blade");
            assertTrue(
                    helper,
                    "its blade in the body's hand",
                    blade.attachTarget() == built.root().findByName("hand"));

            built.tree().destroy();
            assertTrue(helper, "and it goes with the body", swordTree.isDestroyed());
        }
        ESObject standIn = PreviewRig.standIn(sword, "");
        assertEq(helper, "a sequence's stand-in is the body the clip plays on", "Body", standIn.name());
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAssetOfTheWornPrefabsOwnRigOrOfNoneOfThemPlaysOnIt(GameTestHelper helper) {
        registerPrefabs();
        PreviewSubject bow = PreviewSubject.prefab(BOW.toString());
        assertEq(helper, "its own rig first", "bow_rig", PreviewRig.skeletonRefOf(bow));
        for (String override : new String[] {"", "bow_rig", "nobodys_rig"}) {
            PreviewRig.Built built = PreviewRig.build(bow, override, () -> true);
            assertTrue(helper, "built: '" + override + "'", built != null);
            assertEq(
                    helper,
                    "on the bow: '" + override + "'",
                    "Bow",
                    built.root().name());
            assertEq(helper, "under the id it is worn as", WORN_AS, built.root().mountId());
            assertTrue(helper, "the body beside it", built.tree().group().get(ESMount.BODY) != null);
            built.tree().destroy();
        }
        PreviewRig.Built onBody = PreviewRig.build(bow, "body_rig", () -> true);
        assertEq(
                helper,
                "an asset of the body's rig plays on the body",
                "Body",
                onBody.root().name());
        onBody.tree().destroy();
        helper.succeed();
    }

    /**
     * A blueprint of the weapon's own showing the main blueprint's montages, as a bow's string might: in a preview the
     * main is the body's, found through the group as an entity finds it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSlotShowingTheMainsMontagesFindsTheBodyInAPreview(GameTestHelper helper) {
        AnimBlueprints.register(FROM_MAIN_BP, new AnimBlueprintSource() {
            @Override
            public CompiledAnimGraph compile(@Nullable RootMotionMode rootMotionOverride) {
                AnimGraphBuilder builder = new AnimGraphBuilder();
                builder.mainRoot(new OutputPoseNode(
                        new SlotNode(MontageSlotTrack.DEFAULT_SLOT, new BindPoseNode(), true, builder.nextStateSlot()),
                        builder.nextStateSlot()));
                return builder.build();
            }

            @Override
            public EventGraphRunner newEventRunner(CompiledAnimGraph graph) {
                return null;
            }
        });
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "rig", ESGameTestHelpers.skeleton3())
                .build();
        AnimationBlueprintComponent body = rigged(library, "Body");
        AnimationBlueprintComponent weapon = rigged(library, "Weapon");
        weapon.owner().setAttachment(ESMount.BODY, "");
        PrefabGroup group = new PrefabGroup();
        group.join(
                new ESMount(WORN_AS, SWORD, ESMountFlags.NONE), weapon.owner().tree());
        group.join(
                new ESMount(ESMount.BODY, BODY, ESMountFlags.NONE), body.owner().tree());

        frames(group);
        assertTrue(helper, "the weapon's graph built", weapon.instance() != null);
        assertTrue(helper, "⭐ the body's montages", weapon.instance().mainMontages() == body.montages());

        body.setEnabled(false);
        frames(group);
        assertTrue(helper, "the body off: its own", weapon.instance().mainMontages() == weapon.montages());
        body.setEnabled(true);
        frames(group);
        assertTrue(helper, "the body back on: the body's", weapon.instance().mainMontages() == body.montages());
        helper.succeed();
    }

    private static AnimationBlueprintComponent rigged(ESAssets library, String name) {
        ESObject root = new ESObject(name);
        PrefabInstance.in(library).editor(true).adopt(root);
        ESObject spine = new ESObject("spine");
        root.addChild(spine);
        ESObject arm = new ESObject("arm");
        spine.addChild(arm);
        AnimationBlueprintComponent abp = root.addComponent(new AnimationBlueprintComponent());
        abp.setBones(new ESObject[] {null, spine, arm});
        abp.setSkeletonRef("rig");
        abp.setBlueprintRef(FROM_MAIN_BP);
        return abp;
    }

    private static void frames(PrefabGroup group) {
        for (int i = 0; i < 2; i++) {
            for (PrefabInstance tree : group.inFrameOrder()) {
                tree.updateFrame(1 / 20f, true);
                tree.afterFrame(1 / 20f);
            }
        }
    }
}
