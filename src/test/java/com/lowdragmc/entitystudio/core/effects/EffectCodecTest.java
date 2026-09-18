package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.runtime.asset.EffectCodec;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link EffectCodec}: what an {@code es_effect} file holds, and what it must survive. */
class EffectCodecTest {

    private static final float EPS = 1e-5f;

    @Test
    void anEffectSurvivesTheRoundTrip() {
        EffectDef written = EffectDef.builder("es:complicated").lasting(12f).every(2f, true)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -3.5f))
                .modifier(EffectModifier.of(AttributeSets.MOVE_SPEED, ModOp.MULTIPLY_ADDITIVE, 1.5f))
                .modifier(EffectModifier.of(AttributeSets.ARMOR, ModOp.OVERRIDE, 0f))
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantTagsToTarget(
                        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse("state.poisoned")))
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.ChanceToApply(0.25f))
                .stacking(com.lowdragmc.entitystudio.core.effects.Stacking.Type.AGGREGATE_BY_TARGET, 5)
                .build();
        EffectDef read = EffectCodec.read("es:complicated", EffectCodec.write(written));
        assertEquals(written, read);
    }

    /** The author's first effect: one line, one attribute, one number. */
    @Test
    void theSmallestEffectIsFourStringsAndAFloat() {
        EffectDef damage = EffectDef.instant("es:damage_one",
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
        CompoundTag tag = EffectCodec.write(damage);
        assertFalse(tag.contains("duration"), "instant is the default and is not written");
        assertFalse(tag.getList("modifiers", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).contains("op"),
                "and so is the plain add");
        assertEquals(damage, EffectCodec.read("es:damage_one", tag));
    }

    /**
     * ⚠️ The operator is stored by <b>name</b>. Unreal stores its ordinal and is stuck with
     * {@code Override = 3} in the middle of the multiplies because the enum was reordered after
     * assets existed. This asserts the name is what is on disk, so that reordering ours is harmless.
     */
    @Test
    void theOperatorIsOnDiskAsAName() {
        CompoundTag tag = EffectCodec.write(EffectDef.instant("es:x",
                EffectModifier.of(AttributeSets.HEALTH, ModOp.MULTIPLY_COMPOUND, 2f)));
        assertEquals("MULTIPLY_COMPOUND",
                tag.getList("modifiers", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).getString("op"));
    }

    /** An empty file is an effect that does nothing, not a failure to load. */
    @Test
    void anEmptyFileReadsAsAnEffectWithNoLines() {
        EffectDef read = EffectCodec.read("es:blank", new CompoundTag());
        assertEquals(EffectDuration.INSTANT, read.duration());
        assertTrue(read.modifiers().isEmpty());
    }

    /**
     * ⚠️ A file written by a build that knew an operator this one does not keeps the rest of its
     * modifier rather than failing to load — the same rule an unregistered tag follows.
     */
    @Test
    void anUnknownOperatorDegradesToThePlainAddRatherThanLosingTheLine() {
        CompoundTag tag = new CompoundTag();
        net.minecraft.nbt.ListTag modifiers = new net.minecraft.nbt.ListTag();
        CompoundTag line = new CompoundTag();
        line.putString("attribute", AttributeSets.HEALTH);
        line.putString("op", "SOME_FUTURE_OP");
        CompoundTag magnitude = new CompoundTag();
        magnitude.putFloat("value", -2f);
        line.put("magnitude", magnitude);
        modifiers.add(line);
        tag.put("modifiers", modifiers);

        EffectDef read = EffectCodec.read("es:from_the_future", tag);
        assertEquals(1, read.modifiers().size());
        assertEquals(ModOp.ADD_BASE, read.modifiers().getFirst().op());
        assertEquals(-2f, read.modifiers().getFirst().magnitude().value(), EPS);
    }
}
