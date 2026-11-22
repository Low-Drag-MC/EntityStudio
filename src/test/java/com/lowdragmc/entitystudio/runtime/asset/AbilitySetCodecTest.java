package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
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

    /** A row's input tags survive a save beside its input id; a row with none writes no list. */
    @Test
    void aRowsInputTagsSurviveTheRoundTrip() {
        GameplayTag attack = GameplayTag.of("input.estest_codec.attack");
        GameplayTag heavy = GameplayTag.of("input.estest_codec.attack.heavy");
        AbilitySetDef written = new AbilitySetDef(
                "estest:codec_inputs",
                List.of(
                        new AbilitySetDef.Entry("estest:combo", 3, GameplayTagContainer.of(attack, heavy)),
                        new AbilitySetDef.Entry("estest:block", attack),
                        new AbilitySetDef.Entry("estest:plain", 2)));

        AbilitySetDef read = AbilitySetCodec.read("estest:codec_inputs", AbilitySetCodec.write(written));

        assertEquals(written.abilities(), read.abilities());
        assertTrue(read.abilities().get(0).inputTags().hasTagExact(heavy));
        assertEquals(3, read.abilities().get(0).inputId(), "the id kept beside the tags");
        assertFalse(AbilitySetCodec.writeEntry(written.abilities().get(2)).contains("inputTags"));
    }
}
