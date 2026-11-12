package com.lowdragmc.entitystudio.runtime.cue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.effects.GameplayCueDocument;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link GameplayCueNotifyCodec}: what an {@code es_gameplay_cue} file holds, and the editor's form of it. */
class GameplayCueNotifyCodecTest {

    private static GameplayCueNotifyDef everything() {
        CueParticle spark = new CueParticle(
                "photon:spark",
                "hand.R",
                true,
                new Vector3f(0f, 0.5f, 0f),
                new Vector3f(0f, 90f, 0f),
                new Vector3f(2f),
                0.25f,
                CueParticle.LocallyControlledSource.TARGET,
                CueParticle.LocallyControlledPolicy.NOT_LOCAL);
        CueSound hum = new CueSound(
                "minecraft:block.beacon.ambient",
                "head",
                true,
                0.5f,
                1.5f,
                2f,
                0.25f,
                0.75f,
                CueParticle.LocallyControlledSource.TARGET,
                CueParticle.LocallyControlledPolicy.LOCAL_ONLY);
        return new GameplayCueNotifyDef(
                GameplayTag.of("gameplaycue.test.everything"),
                GameplayCueNotifyDef.Style.LOOPING,
                false,
                CueEffects.of(List.of(CueParticle.of("photon:a", "", false))),
                new CueEffects(
                        List.of(CueParticle.of("photon:b", "", false)),
                        List.of(CueSound.of("minecraft:entity.player.levelup"))),
                new CueEffects(List.of(spark), List.of(hum)),
                CueEffects.of(List.of(CueParticle.of("photon:c", "", true))),
                new CueEffects(null, List.of(CueSound.of("minecraft:block.beacon.deactivate"))));
    }

    @Test
    void aNotifySurvivesTheRoundTrip() {
        GameplayCueNotifyDef written = everything();
        assertEquals(written, GameplayCueNotifyCodec.read(GameplayCueNotifyCodec.write(written)));
    }

    @Test
    void theDefaultsLeaveNothingInTheFile() {
        CompoundTag plain = GameplayCueNotifyCodec.write(new GameplayCueNotifyDef(
                GameplayTag.of("gameplaycue.test.plain"),
                GameplayCueNotifyDef.Style.BURST,
                true,
                new CueEffects(
                        List.of(CueParticle.of("photon:a", "", false)),
                        List.of(CueSound.of("minecraft:entity.player.levelup"))),
                null,
                null,
                null,
                null));
        CompoundTag burst = plain.getCompound("burst");
        CompoundTag particle = burst.getList("particles", 10).getCompound(0);
        assertEquals(List.of("fx"), List.copyOf(particle.getAllKeys()), particle.toString());
        CompoundTag sound = burst.getList("sounds", 10).getCompound(0);
        assertEquals(List.of("sound"), List.copyOf(sound.getAllKeys()), sound.toString());
        assertFalse(plain.contains("override"));
        assertFalse(plain.contains("looping"), "a moment with nothing in it is left out");
    }

    @Test
    void theEditorsFormGivesBackWhatItWasMadeFromAndDropsAHalfFilledRow() {
        GameplayCueNotifyDef def = everything();
        GameplayCueDocument document = GameplayCueDocument.of(def);
        assertEquals(def, document.toDef());

        document.looping().particles().add(new GameplayCueDocument.ParticleRow()); // added, and no FX picked yet
        GameplayCueDocument.SoundRow cleared = new GameplayCueDocument.SoundRow();
        cleared.sound = ""; // and a sound cleared
        document.removal().sounds().add(cleared);
        assertEquals(def, document.toDef(), "a half-filled row does not reach the asset");
    }
}
