package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/** An {@code es_ability_set}: which abilities, in which order, bound to which input. */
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
        // ⚠️ 0 is an input like any other — the first one — and must not be read back as "none"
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
}
