package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.Arrays;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/** {@link AbilitySetCodec}: what an ability set's page saves. */
class AbilitySetCodecTest {

    @Test
    void theRowsSurviveTheRoundTripInOrder() {
        AbilitySetDef set = AbilitySetDef.of(
                "demo:moves",
                new AbilitySetDef.Entry("demo:light_1", 1),
                new AbilitySetDef.Entry("demo:light_2", 1),
                new AbilitySetDef.Entry("demo:dodge", AbilitySpec.NO_INPUT),
                new AbilitySetDef.Entry("demo:block", 11));

        AbilitySetDef read = AbilitySetCodec.read("demo:moves", AbilitySetCodec.write(set));

        assertEquals(set, read);
        assertEquals("demo:light_2", read.abilities().get(1).ability());
        assertEquals(11, read.abilities().get(3).inputId());
    }

    /** "Bound to nothing" is the absence of a binding, not a {@code -1} in the file. */
    @Test
    void aRowWithNoInputWritesNoInput() {
        CompoundTag written = AbilitySetCodec.write(AbilitySetDef.of(
                "demo:moves",
                new AbilitySetDef.Entry("demo:dodge", AbilitySpec.NO_INPUT),
                new AbilitySetDef.Entry("demo:block", 0)));

        CompoundTag dodge = written.getList("abilities", Tag.TAG_COMPOUND).getCompound(0);
        CompoundTag block = written.getList("abilities", Tag.TAG_COMPOUND).getCompound(1);
        assertFalse(dodge.contains("input"));
        // 0 is an input like any other (the first one) and must not be read back as "none"
        assertTrue(block.contains("input"));
        assertEquals(
                0,
                AbilitySetCodec.read("demo:moves", written).abilities().get(1).inputId());
    }

    /** Anything below zero is one answer, not many: the spec knows only "an input" or "none". */
    @Test
    void aNegativeInputIsNone() {
        assertEquals(AbilitySpec.NO_INPUT, new AbilitySetDef.Entry("demo:dodge", -7).inputId());
    }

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

    /**
     * Its attribute sets survive a save in order; a row still being filled in or named twice is not written, and a set
     * with none writes no list.
     */
    @Test
    void anAbilitySetsAttributeSetsSurviveTheRoundTrip() {
        AbilitySetDef written = new AbilitySetDef(
                "estest:codec_kit",
                List.of(new AbilitySetDef.Entry("estest:swing", 2)),
                List.of(),
                Arrays.asList("estest:ammo", "", null, "es:stamina", "estest:ammo"));

        assertEquals(List.of("estest:ammo", "es:stamina"), written.attributeSets());
        AbilitySetDef read = AbilitySetCodec.read("estest:codec_kit", AbilitySetCodec.write(written));
        assertEquals(written, read);

        AbilitySetDef plain = new AbilitySetDef("estest:codec_plain", List.of());
        assertFalse(AbilitySetCodec.write(plain).contains("attributeSets"));
        assertTrue(AbilitySetCodec.read("estest:codec_plain", AbilitySetCodec.write(plain))
                .attributeSets()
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
