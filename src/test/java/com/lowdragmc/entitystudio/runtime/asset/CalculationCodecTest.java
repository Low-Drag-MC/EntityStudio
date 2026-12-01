package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.CalculationDef;
import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/** A calculation is a document: a graph and the class defaults beside it (doc 33 §24). */
class CalculationCodecTest {

    private static CompoundTag graphLike() {
        // not a real graph model, just a tag that is plainly not empty and plainly not settings
        CompoundTag graph = new CompoundTag();
        graph.putString("nodes", "pretend");
        return graph;
    }

    @Test
    void theClassDefaultsSurviveTheRoundTrip() {
        CalculationSettings settings = new CalculationSettings(
                List.of(
                        AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.TARGET, false),
                        AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, true)),
                true,
                List.of(AttributeCapture.of(AttributeSets.MAX_HEALTH, AttributeCapture.Side.TARGET, false)),
                GameplayTagContainer.parse("calc.bonus"));

        CalculationDef read = CalculationCodec.read(
                "es:formula", CalculationCodec.write(new CalculationDef("es:formula", graphLike(), settings)));

        assertEquals(2, read.settings().capture().size());
        assertEquals(
                AttributeSets.ATTACK_POWER,
                read.settings().capture().get(1).attribute().id());
        assertEquals(
                AttributeCapture.Side.SOURCE, read.settings().capture().get(1).side());
        assertTrue(read.settings().requiresPassedInTags());
        assertEquals(1, read.settings().invalidScopedModifiers().size());
        assertEquals(1, read.settings().transientNames().explicit().size());
        assertTrue(read.hasGraph());
        assertEquals(settings.capture(), read.settings().capture());
    }

    /**
     * A declaration names an attribute and a side and nothing else: how the formula reads it is its Capture Attribute
     * node's. A value kind or snapshot handed in is dropped, and the file holds only the two.
     */
    @Test
    void aDeclarationKeepsOnlyItsAttributeAndSide() {
        AttributeCapture bonus = new AttributeCapture(
                AttributeRef.of(AttributeSets.ARMOR),
                AttributeCapture.Side.SOURCE,
                AttributeCapture.Calculation.BONUS_MAGNITUDE,
                true);
        CalculationSettings settings =
                new CalculationSettings(List.of(bonus), false, List.of(bonus), GameplayTagContainer.EMPTY);

        for (AttributeCapture kept : List.of(
                settings.capture().getFirst(), settings.invalidScopedModifiers().getFirst())) {
            assertEquals(AttributeSets.ARMOR, kept.attribute().id());
            assertEquals(AttributeCapture.Calculation.MAGNITUDE, kept.calculation());
            assertFalse(kept.snapshot());
        }
        assertEquals(AttributeCapture.Side.SOURCE, settings.capture().getFirst().side());
        // the scoped-modifier refusal compares the attribute alone, so its side is dropped too
        assertEquals(
                AttributeCapture.Side.TARGET,
                settings.invalidScopedModifiers().getFirst().side());

        CompoundTag written = CalculationCodec.writeSettings(settings);
        assertEquals(
                Set.of("attribute", "side"),
                written.getList("capture", Tag.TAG_COMPOUND).getCompound(0).getAllKeys());
        assertEquals(
                Set.of("attribute"),
                written.getList("invalidScoped", Tag.TAG_COMPOUND)
                        .getCompound(0)
                        .getAllKeys());
    }

    /**
     * A file saved while the rows still had Capture Value and Snapshot (and Not Adjustable By Effects a side) loads,
     * those read past.
     */
    @Test
    void anOldFileWithValueKindAndSnapshotStillLoads() {
        CompoundTag old = new CompoundTag();
        old.putString("attribute", AttributeSets.ATTACK_POWER);
        old.putString("side", "SOURCE");
        old.putString("calculation", "BASE_VALUE");
        old.putBoolean("snapshot", true);
        ListTag rows = new ListTag();
        rows.add(old);
        CompoundTag settingsTag = new CompoundTag();
        settingsTag.put("capture", rows);
        settingsTag.put("invalidScoped", rows.copy());

        CalculationSettings read = CalculationCodec.readSettings(settingsTag);

        assertEquals(
                List.of(CalculationSettings.declaration(
                        AttributeRef.of(AttributeSets.ATTACK_POWER), AttributeCapture.Side.SOURCE)),
                read.capture());
        assertEquals(
                List.of(CalculationSettings.declaration(
                        AttributeRef.of(AttributeSets.ATTACK_POWER), AttributeCapture.Side.TARGET)),
                read.invalidScopedModifiers());
        assertTrue(read.allows(AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, false)));
    }

    /** The graph is handed out as the same instance every time — what a calculation's cache is keyed on. */
    @Test
    void theGraphIsTheSameInstanceEachTime() {
        CompoundTag payload =
                CalculationCodec.write(new CalculationDef("es:drawn", graphLike(), CalculationSettings.NONE));

        assertSame(CalculationCodec.graphOf(payload), CalculationCodec.graphOf(payload));
    }

    /** And the other direction: a document with only settings is not mistaken for a graph. */
    @Test
    void aDocumentWithNoGraphIsNotReadAsOne() {
        CompoundTag payload = CalculationCodec.write(new CalculationDef(
                "es:blank", null, new CalculationSettings(List.of(), true, List.of(), GameplayTagContainer.EMPTY)));

        assertTrue(CalculationCodec.graphOf(payload).isEmpty());
        assertNull(CalculationCodec.read("es:blank", payload).graph());
        assertTrue(CalculationCodec.read("es:blank", payload).settings().requiresPassedInTags());
    }

    /**
     * An empty declaration allows everything: a deliberate deviation from Unreal, whose empty list means "reads
     * nothing". Taking it literally would have zeroed every formula written before the field existed. See
     * {@code CalculationSettings.allows}.
     */
    @Test
    void anEmptyDeclarationAllowsEverythingAndANonEmptyOneDoesNot() {
        AttributeCapture armour = AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.TARGET, false);
        AttributeCapture power = AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, true);

        assertTrue(CalculationSettings.NONE.allows(power));

        CalculationSettings declared =
                new CalculationSettings(List.of(armour), false, List.of(), GameplayTagContainer.EMPTY);
        assertTrue(declared.allows(armour));
        assertFalse(declared.allows(power));
        // The side is part of the permission: the same attribute off the other body is a different capture, which
        // is why Unreal's definition carries the side.
        assertFalse(declared.allows(AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.SOURCE, false)));
    }
}
