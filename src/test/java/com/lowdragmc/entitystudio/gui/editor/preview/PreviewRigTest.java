package com.lowdragmc.entitystudio.gui.editor.preview;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** What a character keeps when it is put in an animation editor's viewport: its body, and nothing that acts or shows. */
class PreviewRigTest {

    /** An item the character carries; the stock item renderer needs the item registry to be built at all. */
    static final class Carried extends ItemRendererBase {
        @Override
        public String type() {
            return "test_carried";
        }

        @Override
        public ItemStack stackFor(@Nullable Entity host) {
            return null;
        }
    }

    /**
     * An effect plays when it is switched on and a world UI draws a panel: neither is the body, and every animation,
     * blueprint and rig preview would show them. A block or an item the character carries is the body's.
     */
    @Test
    void aPreviewKeepsTheBodyAndWhatItCarriesAndDropsEffectsAndWorldUi() {
        ESObject root = new ESObject("Character");
        root.addComponent(new AnimationComponent());
        root.addComponent(new PlayerSkinComponent());
        ESObject hand = new ESObject("Hand");
        root.addChild(hand);
        hand.addComponent(new BlockRendererComponent());
        hand.addComponent(new Carried());
        ESObject aura = new ESObject("Aura");
        root.addChild(aura);
        aura.addComponent(new PhotonFxPlayerComponent());
        ESObject nameplate = new ESObject("Nameplate");
        root.addChild(nameplate);
        nameplate.addComponent(new WorldUIComponent());

        PreviewRig.stripToRig(root);

        assertNotNull(root.getComponent(AnimationComponent.class), "the pose source");
        assertNotNull(root.getComponent(PlayerSkinComponent.class), "the player skin parts switcher");
        assertNotNull(hand.getComponent(BlockRendererComponent.class), "the block it carries");
        assertNotNull(hand.getComponent(Carried.class), "the item it carries");
        assertNull(aura.getComponent(PhotonFxPlayerComponent.class), "no effect playing in every preview");
        assertNull(nameplate.getComponent(WorldUIComponent.class), "no world UI");
    }
}
