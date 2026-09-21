package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The kind picker's side of the modifier channel</b> — that an author can name what they picked.
 *
 * <p>⚠️⚠️ The label key is <b>built from the id</b> — {@code es:scaled_speed} →
 * {@code es.movement.modifier.es_scaled_speed} — so a kind another mod registers gets one with no
 * edit to {@link ModifierKinds}. The price is that {@code LangCoverageTest} cannot see these at
 * all: it scans string literals and a concatenated key is invisible to it. A shipped kind with no
 * entry would draw its raw id in the dropdown, which reads as a broken build rather than as a
 * missing translation.
 *
 * <p>The pins themselves are proved by {@code MovementModifierNodesGameTest}, which is where they
 * can be: deriving them touches the graph type registry, and that wants a game.
 *
 * <p>⚠️ {@link ModifierKinds#parameters} is only asked here about a kind <b>nothing registered</b>,
 * which answers before it would resolve a pin type. Asking it about a real one would fail in a bare
 * JVM for a reason that has nothing to do with what was being checked.
 */
class ModifierKindsTest {

    private static final Path LANG =
            Path.of("src/main/resources/assets/entitystudio/lang/en_us.json");

    /**
     * ⚠️ Against what {@code bootstrap()} <b>listed</b>, not against the live registry, and the
     * distinction is not pedantry: registration is a side effect of class-loading, and a test
     * elsewhere in this suite registers a throwaway kind to count its own start and end events.
     * Asking the registry makes this test's result depend on which other tests ran first, which is
     * how it first failed — in the full run and not on its own.
     */
    @Test
    void everyShippedKindHasALabel() throws IOException {
        MovementModifiers.bootstrap();
        String lang = Files.readString(LANG, StandardCharsets.UTF_8);

        List<String> unnamed = new ArrayList<>();
        for (String id : MovementModifiers.bootstrapped()) {
            String key = ModifierKinds.label(id);
            if (!lang.contains('"' + key + '"')) {
                unnamed.add(id + " wants " + key);
            }
        }
        assertTrue(lang.contains('"' + ModifierKinds.label(ModifierKinds.NONE) + '"'),
                "and the blank choice, which is 'no kind picked' rather than a kind");
        assertTrue(unnamed.isEmpty(), "movement modifier kind(s) with no label: " + unnamed);
    }

    /** The picker offers the blank first and then every registered kind, once each. */
    @Test
    void thePickerOffersNothingFollowedByEveryKind() {
        MovementModifiers.bootstrap();
        List<String> choices = ModifierKinds.choices();

        assertEquals(ModifierKinds.NONE, choices.get(0),
                "the blank is first, so a freshly placed node is not silently a slow");
        assertEquals(MovementModifiers.ids().size() + 1, choices.size());
        assertEquals(MovementModifiers.ids(), choices.subList(1, choices.size()));
    }

    /** A kind nothing registered has no pins and cannot be built, rather than throwing. */
    @Test
    void anUnknownKindIsInertRatherThanFatal() {
        assertTrue(ModifierKinds.parameters("nosuchmod:whatever").isEmpty());
        assertTrue(ModifierKinds.create("nosuchmod:whatever") == null);
        assertEquals("speedScale", ModifierKinds.paramLabel("nosuchmod:whatever", "speedScale"),
                "and a label for one falls back to the pin's own name");
    }
}
