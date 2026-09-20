package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.CalculationDef;
import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>A calculation is a document now</b> — a graph <i>and</i> the class defaults beside it
 * (doc 33 §24) — and the two things that must be true of that change are here.
 */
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
                List.of(AttributeCapture.of(AttributeSets.ARMOR, AttributeCapture.Side.TARGET, false),
                        AttributeCapture.of(AttributeSets.ATTACK_POWER, AttributeCapture.Side.SOURCE, true)),
                true,
                List.of(AttributeCapture.of(AttributeSets.MAX_HEALTH, AttributeCapture.Side.TARGET, false)),
                GameplayTagContainer.parse("calc.bonus"));

        CalculationDef read = CalculationCodec.read("es:formula",
                CalculationCodec.write(new CalculationDef("es:formula", graphLike(), settings)));

        assertEquals(2, read.settings().capture().size());
        assertEquals(AttributeSets.ATTACK_POWER, read.settings().capture().get(1).attribute().id());
        assertEquals(AttributeCapture.Side.SOURCE, read.settings().capture().get(1).side());
        assertTrue(read.settings().capture().get(1).snapshot());
        assertFalse(read.settings().capture().getFirst().snapshot());
        assertTrue(read.settings().requiresPassedInTags());
        assertEquals(1, read.settings().invalidScopedModifiers().size());
        assertEquals(1, read.settings().transientNames().explicit().size());
        assertTrue(read.hasGraph());
    }

    /**
     * ⚠️⚠️⚠️ <b>A file written before the payload had a second half still reads.</b>
     *
     * <p>Every {@code es_calculation} on disk today <i>is</i> the graph, with no {@code graph} key
     * around it. Reading one of those as "a document with no graph" would make every weapon that
     * names it deal nothing — and that failure looks exactly like a balance decision, which is why
     * it gets its own test rather than being trusted to the shape of the code.
     */
    @Test
    void aFileWrittenAsABareGraphStillReadsAsOne() {
        CompoundTag old = graphLike();

        assertSame(old, CalculationCodec.graphOf(old));
        assertTrue(CalculationCodec.read("es:old", old).hasGraph());
    }

    /** And the other direction: a document with only settings is not mistaken for a graph. */
    @Test
    void aDocumentWithNoGraphIsNotReadAsOne() {
        CompoundTag payload = CalculationCodec.write(new CalculationDef("es:blank", null,
                new CalculationSettings(List.of(), true, List.of(), GameplayTagContainer.EMPTY)));

        assertTrue(CalculationCodec.graphOf(payload).isEmpty());
        assertNull(CalculationCodec.read("es:blank", payload).graph());
        assertTrue(CalculationCodec.read("es:blank", payload).settings().requiresPassedInTags());
    }

    /**
     * ⚠️ An empty declaration allows everything — the stated deviation from Unreal, whose empty list
     * means "reads nothing". Taking it literally would have zeroed every formula written before the
     * field existed. See {@code CalculationSettings.allows}.
     */
    @Test
    void anEmptyDeclarationAllowsEverythingAndANonEmptyOneDoesNot() {
        AttributeCapture armour = AttributeCapture.of(AttributeSets.ARMOR,
                AttributeCapture.Side.TARGET, false);
        AttributeCapture power = AttributeCapture.of(AttributeSets.ATTACK_POWER,
                AttributeCapture.Side.SOURCE, true);

        assertTrue(CalculationSettings.NONE.allows(power));

        CalculationSettings declared = new CalculationSettings(List.of(armour), false, List.of(),
                GameplayTagContainer.EMPTY);
        assertTrue(declared.allows(armour));
        assertFalse(declared.allows(power));
        // ⚠️ The side is part of the permission: the same attribute off the other body is a
        // different capture, and Unreal's definition carries the side for exactly this reason.
        assertFalse(declared.allows(AttributeCapture.of(AttributeSets.ARMOR,
                AttributeCapture.Side.SOURCE, false)));
    }
}
