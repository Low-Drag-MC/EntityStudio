package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link AbilitySetCodec}: what an ability set's page saves. */
class AbilitySetCodecTest {

    /**
     * Its effects survive a save, each with its numbers, a row not yet picked as well; a set with none writes no list.
     */
    @Test
    void anAbilitySetsEffectsSurviveTheRoundTrip() {
        GameplayTag seconds = GameplayTag.of("data.estest_codec_seconds");
        AbilitySetDef written = new AbilitySetDef(
                "estest:codec_set",
                List.of(new AbilitySetDef.Entry("estest:swing", 2)),
                List.of(
                        EffectEntry.EMPTY.withEffect("es:stamina_regen"),
                        EffectEntry.EMPTY.withEffect("es:timed_state").with(seconds, 4f),
                        EffectEntry.EMPTY));

        AbilitySetDef read = AbilitySetCodec.read("estest:codec_set", AbilitySetCodec.write(written));

        assertEquals(written.abilities(), read.abilities());
        assertEquals(written.effects(), read.effects(), "its effects, numbers and the empty row alike");

        AbilitySetDef plain = new AbilitySetDef("estest:codec_plain", List.of());
        assertFalse(AbilitySetCodec.write(plain).contains("effects"));
        assertTrue(AbilitySetCodec.read("estest:codec_plain", AbilitySetCodec.write(plain))
                .effects()
                .isEmpty());
    }
}
