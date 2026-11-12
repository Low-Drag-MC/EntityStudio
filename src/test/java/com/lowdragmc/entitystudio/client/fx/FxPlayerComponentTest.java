package com.lowdragmc.entitystudio.client.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.UnknownComponent;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * {@link PhotonFxPlayerComponent} where there is no client: the type is not registered here, as on a
 * dedicated server, so a prefab carrying one loads it as an {@link UnknownComponent} with its data
 * intact — and the component itself, built by hand, means to play without ever reaching Photon.
 */
class FxPlayerComponentTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    /** What a saved prefab carries: an object with one {@code fx_player} component and its settings. */
    private static CompoundTag objectWithFxPlayer() {
        CompoundTag data = new CompoundTag();
        data.putString("effect", "photon:test");
        data.putBoolean("loop", true);
        CompoundTag component = new CompoundTag();
        component.putString("type", PhotonFxPlayerComponent.TYPE);
        component.put("data", data);
        ListTag components = new ListTag();
        components.add(component);
        CompoundTag object = new ESObject("Emitter").serialize();
        object.put("components", components);
        return object;
    }

    @Test
    void aServerLoadsItAsAnUnknownComponentAndWritesItBackIntact() {
        assertFalse(
                ESComponents.of(PhotonFxPlayerComponent.TYPE).isRegistered(),
                "nothing here registered the client's type — as on a dedicated server");
        ESObject loaded = ESObject.deserialize(objectWithFxPlayer());
        assertEquals(1, loaded.components().size());
        ESComponent component = loaded.components().get(0);
        assertTrue(component instanceof UnknownComponent, "stood in for, not dropped: " + component);
        assertEquals(PhotonFxPlayerComponent.TYPE, component.type());
        assertFalse(
                component instanceof com.lowdragmc.entitystudio.runtime.fx.FxPlayer,
                "and a script's Play FX node finds nothing to drive");
        CompoundTag written = loaded.serialize();
        CompoundTag back = written.getList("components", 10).getCompound(0);
        assertEquals(PhotonFxPlayerComponent.TYPE, back.getString("type"));
        assertEquals("photon:test", back.getCompound("data").getString("effect"));
        assertTrue(back.getCompound("data").getBoolean("loop"), "every byte of the client's settings survived");
    }

    @Test
    void itMeansToPlayWhetherOrNotThereIsAnythingToPlayInto() {
        ESObject root = new ESObject("Root");
        PrefabInstance tree = PrefabInstance.in(ESAssets.NONE).editor(true).adopt(root);
        PhotonFxPlayerComponent player = new PhotonFxPlayerComponent();
        player.setPlayOnEnable(false);
        root.addComponent(player);
        assertFalse(player.isPlaying());
        assertNull(player.instance());
        assertNull(FxSpawns.levelOf(tree), "a tree that rides nothing and that no preview bound has no level");

        player.setFx("photon:test");
        player.play();
        assertTrue(player.isPlaying(), "the intent is kept even where nothing draws");
        assertNull(player.instance(), "and no runtime was conjured without a level");
        player.updateFrame(0.05f);
        assertTrue(player.isPlaying(), "a frame with nothing to reconcile changes nothing");

        player.stop(true);
        assertFalse(player.isPlaying());
        assertNull(player.instance());
        // ⚠️ existing(), not of(): of() would MAKE the registry and then report it empty, which is
        // the same answer for "nothing registered" and for "nothing ever asked"
        assertNull(LivePhotonFx.existing(tree), "no registry was ever made for this tree");
    }

    @Test
    void theSettingsRoundTripThroughTheComponentsOwnSerialization() {
        PhotonFxPlayerComponent player = new PhotonFxPlayerComponent();
        player.setFx("photon:test");
        player.setLoop(true);
        player.setAttached(false);
        player.setPlayOnEnable(false);
        CompoundTag tag = player.serialize();
        PhotonFxPlayerComponent back = new PhotonFxPlayerComponent();
        back.deserialize(tag);
        assertEquals("photon:test", back.fx());
        assertTrue(back.loop());
        assertFalse(back.attached());
        assertFalse(back.playOnEnable());
    }
}
