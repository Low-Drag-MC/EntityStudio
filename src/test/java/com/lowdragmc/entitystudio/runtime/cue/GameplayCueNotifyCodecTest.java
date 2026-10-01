package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.effects.GameplayCueDocument;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** {@link GameplayCueNotifyCodec}: what an {@code es_gameplay_cue} file holds, and the editor's form of it. */
class GameplayCueNotifyCodecTest {

    private static GameplayCueNotifyDef everything() {
        CueParticle spark = new CueParticle("photon:spark", "hand.R", true, new Vector3f(0f, 0.5f, 0f),
                new Vector3f(0f, 90f, 0f), new Vector3f(2f), 0.25f, CueParticle.LocallyControlledSource.TARGET,
                CueParticle.LocallyControlledPolicy.NOT_LOCAL);
        return new GameplayCueNotifyDef(GameplayTag.of("gameplaycue.test.everything"),
                GameplayCueNotifyDef.Style.LOOPING, false, List.of(CueParticle.of("photon:a", "", false)),
                List.of(CueParticle.of("photon:b", "", false)), List.of(spark),
                List.of(CueParticle.of("photon:c", "", true)), List.of(CueParticle.of("photon:d", "head", false)));
    }

    @Test
    void aNotifySurvivesTheRoundTrip() {
        GameplayCueNotifyDef written = everything();
        assertEquals(written, GameplayCueNotifyCodec.read(GameplayCueNotifyCodec.write(written)));
    }

    @Test
    void theDefaultsLeaveNothingInTheFile() {
        CompoundTag plain = GameplayCueNotifyCodec.write(GameplayCueNotifyDef.burst(GameplayTag.of("gameplaycue.test.plain"),
                List.of(CueParticle.of("photon:a", "", false))));
        CompoundTag particle = plain.getList("burst", 10).getCompound(0);
        assertEquals(List.of("fx"), List.copyOf(particle.getAllKeys()), particle.toString());
        assertFalse(plain.contains("override"));
    }

    @Test
    void theEditorsFormGivesBackWhatItWasMadeFromAndDropsAnFxlessRow() {
        GameplayCueNotifyDef def = everything();
        GameplayCueDocument document = GameplayCueDocument.of(def);
        assertEquals(def, document.toDef());

        document.looping().add(new GameplayCueDocument.ParticleRow());   // added, and no FX picked yet
        assertEquals(def, document.toDef(), "a half-filled row does not reach the asset");
    }
}
