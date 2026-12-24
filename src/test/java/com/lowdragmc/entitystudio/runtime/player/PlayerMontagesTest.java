package com.lowdragmc.entitystudio.runtime.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlayerMontagesTest {

    private static Montage montage(String name) {
        Montage montage = PlayerModelAssets.INSTANCE.find(ESAssetKinds.MONTAGE, PlayerModelAssets.montageRef(name));
        assertNotNull(montage, name);
        return montage;
    }

    @Test
    void eachIsOfClipsTheBundleHasAndIsMadeOnce() {
        List<String> listed = PlayerModelAssets.INSTANCE.refs(ESAssetKinds.MONTAGE);
        for (String name : PlayerMontages.NAMES) {
            Montage montage = montage(name);
            assertTrue(listed.contains(PlayerModelAssets.montageRef(name)), name);
            assertSame(montage, montage(name));
            assertFalse(montage.slotTrack(0).segments().isEmpty(), name);
            for (MontageSegment segment : montage.slotTrack(0).segments()) {
                assertNotNull(
                        PlayerModelAssets.INSTANCE.find(ESAssetKinds.CLIP, segment.clipName()), segment.clipName());
            }
        }
    }

    @Test
    void aFlinchIsLaidOverTheBodyAndStopsNothing() {
        for (String name : PlayerMontages.NAMES.subList(0, 4)) {
            Montage montage = montage(name);
            assertEquals(PlayerAnimLayers.SLOT_HIT_REACTION, montage.group(), name);
            assertEquals(
                    PlayerAnimLayers.SLOT_HIT_REACTION, montage.slotTrack(0).slot(), name);
            Clip clip = PlayerModelAssets.INSTANCE.find(ESAssetKinds.CLIP, PlayerModelAssets.clipRef(name));
            assertTrue(clip.additive().type().isAdditive(), name);
        }
    }

    @Test
    void theOthersAreHeldAndEndInTimeForTheBuiltInEffects() {
        for (String name : List.of(PlayerMontages.STAGGERED, PlayerMontages.KNOCKED_DOWN, PlayerMontages.AIRBORNE)) {
            Montage montage = montage(name);
            assertEquals(Montage.DEFAULT_GROUP, montage.group(), name);
            assertEquals(1, montage.sectionIndex(PlayerMontages.HELD), name);
            assertEquals(1, montage.nextSectionIndex(0), name + " goes on to be held");
            assertEquals(1, montage.nextSectionIndex(1), name + " is held");
        }
        assertEquals(2, montage(PlayerMontages.STAGGERED).sectionCount(), "nothing to get up from");
        assertTrue(montage(PlayerMontages.STAGGERED).sectionLength(0) < 0.5f);
        Montage down = montage(PlayerMontages.KNOCKED_DOWN);
        assertEquals(2, down.sectionIndex(PlayerMontages.END));
        assertTrue(down.sectionLength(0) + down.sectionLength(2) <= 1.5f, "falls and gets up in the 1.5 seconds");
        assertEquals(2, montage(PlayerMontages.AIRBORNE).sectionIndex(PlayerMontages.END));
    }
}
