package com.lowdragmc.entitystudio.runtime.script;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link MontageFilter}: which of the four shapes an authored value is.
 *
 * <p>⚠️ A reference is recognised by the serialisation contract ({@code typeName(path)}) and not by
 * the literal {@code "file("} it used to look for. The provider types are an open registry, so
 * matching one name by hand read every other kind of reference as a montage <i>name</i> and never
 * matched it — with nothing said, which for a filter means "this entry simply never fires".
 *
 * <p>That the copied pattern is LDLib2's own is asserted in {@code MontageScriptGameTest}: the
 * class holding the original initialises against the game's registries and cannot be loaded here.
 */
class MontageFilterTest {

    @Test
    void everyProviderIsReadAsAReferenceAndAPlainNameIsNot() {
        assertEquals(MontageFilter.Kind.MONTAGE, MontageFilter.kindOf("file(./montages/attack.nbt)"));
        assertEquals(MontageFilter.Kind.MONTAGE, MontageFilter.kindOf("builtin(attack)"));
        assertEquals(MontageFilter.Kind.MONTAGE, MontageFilter.kindOf("pack(entitystudio:attack)"));
        assertEquals(MontageFilter.Kind.NAME, MontageFilter.kindOf("Attack"));
        assertEquals(MontageFilter.Kind.NAME, MontageFilter.kindOf("attack (2)"),
                "a name with a bracket in the middle is still a name");
        assertEquals(MontageFilter.Kind.TAG, MontageFilter.kindOf("#attack"));
        assertEquals(MontageFilter.Kind.ANY, MontageFilter.kindOf(""));
        assertEquals(MontageFilter.Kind.ANY, MontageFilter.kindOf(null));
    }
}
