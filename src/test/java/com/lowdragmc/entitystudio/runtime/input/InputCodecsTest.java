package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.input.modifiers.DeadZoneModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier;
import com.lowdragmc.entitystudio.runtime.input.modifiers.SwizzleModifier;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.HoldTrigger;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.EnumSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * What an author typed has to come back exactly, including the numbers inside a trigger.
 *
 * <p>Every failure this can catch is silent. A hold time that comes back as its default is an action that fires
 * immediately; a dropped {@code Negate} is a key that walks the wrong way; a dropped dead zone is a stick that never
 * quite centres. In every one of those the character still moves, the log says nothing, and the asset on disk still
 * looks right in the editor — because the editor re-encodes what it decoded.
 *
 * <p>The chain is only exercised end-to-end by the UI scenarios, and those would report every one of
 * these as "the movement feels wrong".
 */
class InputCodecsTest {

    /**
     * Without this every test here fails with {@code "No payload found for class float"} — a message about LDLib2
     * having no accessor for a primitive, which says nothing about whether the field was written. In a launched game
     * the accessors are registered at mod init, which is why the chain works there while this file could not encode a
     * single trigger.
     */
    @BeforeAll
    static void registerAccessors() {
        HeadlessAccessors.registerAll();
    }

    @Test
    void anActionKeepsItsTypeAndItsChains() {
        HoldTrigger hold = new HoldTrigger();
        hold.holdSeconds = 0.42f;
        hold.oneShot = true;
        hold.actuationThreshold = 0.25f;

        DeadZoneModifier zone = new DeadZoneModifier();
        zone.lower = 0.15f;
        zone.upper = 0.9f;
        zone.shape = DeadZoneModifier.Shape.UNSCALED_RADIAL;

        InputActionDef written = new InputActionDef()
                .valueType(InputValueType.AXIS2)
                .accumulation(ActionAccumulation.CUMULATIVE)
                .trigger(hold)
                .modifier(zone);

        InputActionDef read = InputCodecs.readAction(InputCodecs.writeAction(written));

        assertEquals(InputValueType.AXIS2, read.valueType());
        assertEquals(ActionAccumulation.CUMULATIVE, read.accumulation());

        assertEquals(1, read.triggers().size());
        HoldTrigger readHold =
                assertInstanceOf(HoldTrigger.class, read.triggers().get(0));
        assertEquals(0.42f, readHold.holdSeconds, 1e-6f);
        assertTrue(readHold.oneShot);
        // the inherited field too: it lives on InputTrigger, and a parser that only walked the
        // declared class would drop every threshold an author ever set
        assertEquals(0.25f, readHold.actuationThreshold, 1e-6f);

        assertEquals(1, read.modifiers().size());
        DeadZoneModifier readZone =
                assertInstanceOf(DeadZoneModifier.class, read.modifiers().get(0));
        assertEquals(0.15f, readZone.lower, 1e-6f);
        assertEquals(0.9f, readZone.upper, 1e-6f);
        assertEquals(DeadZoneModifier.Shape.UNSCALED_RADIAL, readZone.shape);
    }

    /** The default-valued case, which is the one a naive "only write what differs" codec breaks. */
    @Test
    void anActionWithNothingOnItRoundTrips() {
        InputActionDef read = InputCodecs.readAction(InputCodecs.writeAction(new InputActionDef()));
        assertEquals(InputValueType.BOOL, read.valueType());
        assertEquals(ActionAccumulation.HIGHEST_ABSOLUTE, read.accumulation());
        assertTrue(read.triggers().isEmpty());
        assertTrue(read.modifiers().isEmpty());
        assertTrue(read.inputTags().isEmpty());
    }

    /** An action's input tags survive the round trip; an action with none writes no list. */
    @Test
    void anActionKeepsItsInputTags() {
        GameplayTag attack = GameplayTag.of("input.estest_codec.attack");
        GameplayTag charge = GameplayTag.of("input.estest_codec.attack.charge");
        InputActionDef read =
                InputCodecs.readAction(InputCodecs.writeAction(new InputActionDef().inputTags(attack, charge)));
        assertEquals(GameplayTagContainer.of(attack, charge), read.inputTags());
        assertTrue(!InputCodecs.writeAction(new InputActionDef()).contains("inputTags"));
    }

    /**
     * A context keeps its keys, its priority, and each mapping's own chain.
     *
     * <p>The per-mapping chain is the half worth asserting: it is what makes four keys feed one action, and a codec
     * that hung the modifiers off the action instead would produce a Move that negates and swizzles everything — so W
     * would strafe.
     */
    @Test
    void aContextKeepsItsBindingsAndTheirChains() {
        NegateModifier negate = new NegateModifier();
        negate.y = false;
        negate.z = false;

        InputContextDef written = new InputContextDef().priority(7);
        written.bind(new InputBinding(KeySpec.vanilla("key.forward"), new InputMappingDef("estest:move")));
        written.bind(
                new InputBinding(KeySpec.vanilla("key.back"), new InputMappingDef("estest:move").modifier(negate)));
        written.bind(new InputBinding(
                KeySpec.raw("key.keyboard.c"), new InputMappingDef("estest:prone").modifier(new SwizzleModifier())));

        InputContextDef read = InputCodecs.readContext(InputCodecs.writeContext(written));

        assertEquals(7, read.priority());
        assertEquals(3, read.bindings().size());

        // the whole spec, so that the kind is asserted to have survived and not merely the name —
        // the two are separate fields on disk now, and a codec that wrote only the name would leave
        // every binding reading as a key mapping
        assertEquals(KeySpec.vanilla("key.forward"), read.bindings().get(0).key());
        assertEquals("estest:move", read.bindings().get(0).actionId());
        assertTrue(
                read.bindings().get(0).mapping().modifiers().isEmpty(),
                "the first binding had none, and must not inherit the second's");

        NegateModifier readNegate = assertInstanceOf(
                NegateModifier.class,
                read.bindings().get(1).mapping().modifiers().get(0));
        assertTrue(readNegate.x);
        assertTrue(!readNegate.y, "and the axes it was told NOT to flip stay off");

        assertEquals(KeySpec.raw("key.keyboard.c"), read.bindings().get(2).key());
        assertEquals("estest:prone", read.bindings().get(2).actionId());
    }

    /**
     * What the context suppresses, and the perspective it is live in, survive the file.
     *
     * <p>The two halves of the vanilla-interaction feature are asset fields, so a codec that forgot them would present
     * as an author's suppression working until they reopened the world — and as vanilla's left click quietly coming
     * back, which is indistinguishable from the feature not existing.
     */
    @Test
    void aContextKeepsItsPerspectiveAndWhatItSuppresses() {
        InputContextDef written = new InputContextDef()
                .perspective(PerspectiveFilter.THIRD_PERSON)
                .suppressing(VanillaInteraction.BREAK_BLOCK, VanillaInteraction.ATTACK_ENTITY);

        InputContextDef read = InputCodecs.readContext(InputCodecs.writeContext(written));

        assertEquals(PerspectiveFilter.THIRD_PERSON, read.perspective());
        assertEquals(EnumSet.of(VanillaInteraction.BREAK_BLOCK, VanillaInteraction.ATTACK_ENTITY), read.suppressed());
        // The other side of the same assertion: a codec that wrote "all of them" or "none of them"
        // would satisfy the line above on a fixture that happened to suppress everything
        assertTrue(
                !read.suppressed().contains(VanillaInteraction.USE_ITEM),
                "and an interaction it never named is still vanilla's");
    }

    /** A context that says nothing arrives saying nothing, rather than with a default guessed for it. */
    @Test
    void aContextWithNothingSuppressedRoundTripsEmpty() {
        InputContextDef read = InputCodecs.readContext(InputCodecs.writeContext(new InputContextDef()));
        assertEquals(PerspectiveFilter.ANY, read.perspective());
        assertTrue(read.suppressed().isEmpty());
    }

    /**
     * A suppression name this build does not know is dropped, not guessed — an asset authored against a later
     * version, or a mod that added an interaction and went away. Falling back to any value at all would take a vanilla
     * behaviour away somewhere nobody asked, which is the one failure mode this whole feature has to avoid.
     */
    @Test
    void anUnknownSuppressionNameIsDroppedAndTheRestSurvives() {
        CompoundTag tag = InputCodecs.writeContext(new InputContextDef().suppressing(VanillaInteraction.USE_BLOCK));
        tag.getList("suppress", Tag.TAG_STRING).add(StringTag.valueOf("RIDE_A_DRAGON"));

        InputContextDef read = InputCodecs.readContext(tag);
        assertEquals(EnumSet.of(VanillaInteraction.USE_BLOCK), read.suppressed());
    }

    /** An unknown perspective falls back to "always live", which is what every old asset means. */
    @Test
    void anUnknownPerspectiveFallsBackToAny() {
        CompoundTag tag = InputCodecs.writeContext(new InputContextDef().perspective(PerspectiveFilter.FIRST_PERSON));
        tag.putString("perspective", "OVER_THE_SHOULDER");
        assertEquals(PerspectiveFilter.ANY, InputCodecs.readContext(tag).perspective());
    }

    /** A binding may qualify itself, and the qualifier survives with its reference intact. */
    @Test
    void aMappingsOwnTriggerRoundTripsWithItsReference() {
        ChordTrigger chord = new ChordTrigger();
        chord.chordAction = AssetRef.of("estest:sneak");

        InputContextDef written = new InputContextDef();
        written.bind(new InputBinding(KeySpec.vanilla("key.jump"), new InputMappingDef("estest:dodge").trigger(chord)));

        InputContextDef read = InputCodecs.readContext(InputCodecs.writeContext(written));
        ChordTrigger readChord = assertInstanceOf(
                ChordTrigger.class, read.bindings().get(0).mapping().triggers().get(0));
        assertEquals("estest:sneak", readChord.chordAction.ref());
    }

    /**
     * An id nothing registered is dropped, and the rest survives.
     *
     * <p>A context authored against a mod that is no longer installed must still load: the other bindings are still
     * meaningful, and refusing the whole asset would take a character's movement with it. Asserted by editing the tag
     * directly, because there is no way to build an unregistered trigger through the API — which is the point.
     */
    @Test
    void anUnknownTriggerIsDroppedAndTheRestLoads() {
        InputActionDef written = new InputActionDef().trigger(new HoldTrigger());
        CompoundTag tag = InputCodecs.writeAction(written);

        ListTag triggers = tag.getList("triggers", Tag.TAG_COMPOUND);
        CompoundTag ghost = new CompoundTag();
        ghost.putString("id", "somemod:trigger_from_a_mod_that_is_gone");
        triggers.add(0, ghost);

        InputActionDef read = InputCodecs.readAction(tag);
        assertEquals(1, read.triggers().size(), "the ghost is gone");
        assertInstanceOf(HoldTrigger.class, read.triggers().get(0), "and the real one is not");
    }

    /** Likewise for a value the enum no longer has: fall back, do not throw. */
    @Test
    void anUnknownValueTypeFallsBackRatherThanThrowing() {
        CompoundTag tag = InputCodecs.writeAction(new InputActionDef());
        tag.putString("valueType", "AXIS7D");
        assertEquals(InputValueType.BOOL, InputCodecs.readAction(tag).valueType());
    }
}
