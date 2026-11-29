package com.lowdragmc.entitystudio.runtime.player;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Editor preview behaviour of {@link PlayerSkinComponent} and {@link SkinnedMeshRendererComponent#fallbackWhenHidden()}. */
class PlayerSkinComponentPreviewTest {

    private static final PlayerSkinComponent.Viewer DEFAULT_HEADLESS = new PlayerSkinComponent.Viewer() {
        @Override
        public boolean slimArms(Entity wearer) {
            return false;
        }

        @Override
        public boolean bodyHidden(Entity wearer) {
            return wearer != null && wearer.isInvisible();
        }
    };

    @AfterEach
    void restoreViewer() {
        PlayerSkinComponent.setViewer(DEFAULT_HEADLESS);
    }

    private record Rig(
            PrefabInstance tree,
            PlayerSkinComponent skin,
            ESObject body,
            ESObject armsWide,
            ESObject armsSlim,
            ESObject hat,
            ESObject sleeveWide,
            ESObject sleeveSlim) {}

    private static Rig editorRig() {
        ESObject preview = new ESObject("Preview");
        PrefabInstance tree = PrefabInstance.forEditor(() -> false).adopt(preview);
        ESObject player = new ESObject("Player");
        preview.addChild(player);

        ESObject body = new ESObject("body");
        ESObject armsWide = new ESObject("arms_wide");
        ESObject armsSlim = new ESObject("arms_slim");
        ESObject hat = new ESObject("layer_hat");
        ESObject sleeveWide = new ESObject("layer_sleeve_l");
        ESObject sleeveSlim = new ESObject("layer_sleeve_l_slim");
        player.addChild(body);
        player.addChild(armsWide);
        player.addChild(armsSlim);
        player.addChild(hat);
        player.addChild(sleeveWide);
        player.addChild(sleeveSlim);

        // match PlayerPrefab's initial state: wide arms visible, slim hidden
        armsSlim.setVisible(false);
        sleeveSlim.setVisible(false);

        PlayerSkinComponent skin = player.addComponent(new PlayerSkinComponent());
        skin.skin().add(new ESObjectRef(body));
        skin.skin().add(new ESObjectRef(armsWide));
        skin.skin().add(new ESObjectRef(armsSlim));
        skin.skin().add(new ESObjectRef(hat));
        skin.skin().add(new ESObjectRef(sleeveWide));
        skin.skin().add(new ESObjectRef(sleeveSlim));
        skin.wideArms().add(new ESObjectRef(armsWide));
        skin.wideArms().add(new ESObjectRef(sleeveWide));
        skin.slimArms().add(new ESObjectRef(armsSlim));
        skin.slimArms().add(new ESObjectRef(sleeveSlim));
        skin.part(PlayerModelPart.HAT).add(new ESObjectRef(hat));
        skin.part(PlayerModelPart.LEFT_SLEEVE).add(new ESObjectRef(sleeveWide));
        skin.part(PlayerModelPart.LEFT_SLEEVE).add(new ESObjectRef(sleeveSlim));

        return new Rig(tree, skin, body, armsWide, armsSlim, hat, sleeveWide, sleeveSlim);
    }

    private static PlayerSkinComponent.Viewer fakeViewer(boolean slim, boolean invisible, boolean hatOn) {
        return new PlayerSkinComponent.Viewer() {
            @Override
            public boolean slimArms(Entity wearer) {
                return slim;
            }

            @Override
            public boolean bodyHidden(Entity wearer) {
                return invisible;
            }

            @Override
            public boolean previewSlimArms() {
                return slim;
            }

            @Override
            public boolean previewPartShown(PlayerModelPart part) {
                return part != PlayerModelPart.HAT || hatOn;
            }
        };
    }

    @Test
    void editorPreviewFollowsLocalPlayerSlimArmsAndOuterLayerSettings() {
        PlayerSkinComponent.setViewer(fakeViewer(true, true, false));
        Rig rig = editorRig();

        // Default is FOLLOW_PLAYER for both skin and outer layer
        rig.skin().updateFrame(0.016f);

        assertTrue(rig.body().isVisible(), "invisible local player still shows body in editor preview");
        assertFalse(rig.armsWide().isVisible(), "slim local player hides wide arms");
        assertTrue(rig.armsSlim().isVisible(), "slim local player shows slim arms");
        assertFalse(rig.sleeveWide().isVisible(), "slim local player hides wide sleeve");
        assertTrue(rig.sleeveSlim().isVisible(), "slim local player shows slim sleeve");
        assertFalse(rig.hat().isVisible(), "hat disabled on local player is hidden");

        // Switch local player to wide arms with hat enabled
        PlayerSkinComponent.setViewer(fakeViewer(false, false, true));
        rig.skin().updateFrame(0.016f);

        assertTrue(rig.armsWide().isVisible(), "wide local player shows wide arms");
        assertFalse(rig.armsSlim().isVisible(), "wide local player hides slim arms");
        assertTrue(rig.sleeveWide().isVisible(), "wide local player shows wide sleeve");
        assertFalse(rig.sleeveSlim().isVisible(), "wide local player hides slim sleeve");
        assertTrue(rig.hat().isVisible(), "hat enabled on local player is shown");

        rig.tree().destroy();
    }

    @Test
    void editorPreviewOverridesWideAndSlimArmsAndNeverHidesInvisibleBody() {
        PlayerSkinComponent.setViewer(fakeViewer(false, true, true));
        Rig rig = editorRig();

        // Force SLIM
        rig.skin().setPreviewSkin(PlayerSkinComponent.PreviewSkin.SLIM);
        rig.skin().updateFrame(0.016f);

        assertTrue(rig.body().isVisible(), "editor preview keeps the body visible");
        assertFalse(rig.armsWide().isVisible(), "SLIM hides wide arms");
        assertTrue(rig.armsSlim().isVisible(), "SLIM shows slim arms");
        assertFalse(rig.sleeveWide().isVisible(), "SLIM hides wide sleeve");
        assertTrue(rig.sleeveSlim().isVisible(), "SLIM shows slim sleeve");
        assertTrue(rig.hat().isVisible(), "outer layer defaults to visible");

        // Switch back to WIDE
        rig.skin().setPreviewSkin(PlayerSkinComponent.PreviewSkin.WIDE);
        rig.skin().updateFrame(0.016f);

        assertTrue(rig.armsWide().isVisible(), "WIDE shows wide arms");
        assertFalse(rig.armsSlim().isVisible(), "WIDE hides slim arms");
        assertTrue(rig.sleeveWide().isVisible(), "WIDE shows wide sleeve");
        assertFalse(rig.sleeveSlim().isVisible(), "WIDE hides slim sleeve");

        rig.tree().destroy();
    }

    @Test
    void editorPreviewOuterLayerCanBeHiddenOrShownIndependently() {
        Rig rig = editorRig();
        rig.skin().setPreviewSkin(PlayerSkinComponent.PreviewSkin.SLIM);
        rig.skin().setPreviewOuterLayer(PlayerSkinComponent.PreviewOuterLayer.HIDE);
        rig.skin().updateFrame(0.016f);

        assertTrue(rig.body().isVisible(), "base body stays visible when outer layer is hidden");
        assertTrue(rig.armsSlim().isVisible(), "base slim arms stay visible");
        assertFalse(rig.hat().isVisible(), "hat is hidden");
        assertFalse(rig.sleeveSlim().isVisible(), "slim sleeve is hidden");
        assertFalse(rig.sleeveWide().isVisible(), "wide sleeve stays hidden");

        rig.skin().setPreviewOuterLayer(PlayerSkinComponent.PreviewOuterLayer.SHOW);
        rig.skin().updateFrame(0.016f);

        assertTrue(rig.hat().isVisible(), "hat is shown again");
        assertTrue(rig.sleeveSlim().isVisible(), "slim sleeve is shown again");
        assertFalse(rig.sleeveWide().isVisible(), "wide sleeve still excluded by SLIM");

        rig.tree().destroy();
    }

    @Test
    void nonEditorTreeWithoutHostLeavesVisibilityUntouched() {
        ESObject root = new ESObject("Standalone");
        ESObject armsWide = new ESObject("arms_wide");
        ESObject armsSlim = new ESObject("arms_slim");
        root.addChild(armsWide);
        root.addChild(armsSlim);
        armsSlim.setVisible(false);

        PlayerSkinComponent skin = root.addComponent(new PlayerSkinComponent());
        skin.wideArms().add(new ESObjectRef(armsWide));
        skin.slimArms().add(new ESObjectRef(armsSlim));
        skin.setPreviewSkin(PlayerSkinComponent.PreviewSkin.SLIM);

        // not adopted by an editor PrefabInstance and has no host entity
        skin.updateFrame(0.016f);

        assertTrue(armsWide.isVisible(), "non-editor tree ignores preview override");
        assertFalse(armsSlim.isVisible(), "non-editor tree ignores preview override");
    }

    @Test
    void clothPreviewFallbackFlagDefaultsOffAndTogglesCleanly() {
        SkinnedMeshRendererComponent renderer = new SkinnedMeshRendererComponent();
        assertFalse(renderer.fallbackWhenHidden());
        renderer.setFallbackWhenHidden(true);
        assertTrue(renderer.fallbackWhenHidden());
        renderer.setFallbackWhenHidden(false);
        assertFalse(renderer.fallbackWhenHidden());
    }
}
