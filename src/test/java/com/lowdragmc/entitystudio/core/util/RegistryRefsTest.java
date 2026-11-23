package com.lowdragmc.entitystudio.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.input.MappingContexts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RegistryRefsTest {

    @AfterEach
    void clear() {
        MappingContexts.clear();
    }

    @Test
    void thePanelsSpellingUnwrapsToTheId() {
        assertEquals("es:damage", RegistryRefs.bareId(RegistryRefs.panelRef("es:damage")));
        assertEquals("es_move", RegistryRefs.bareId("built-in(registered:es_move)"));
        // another provider's built-in keeps its provider's name
        assertEquals("other:x", RegistryRefs.bareId("built-in(other:x)"));
    }

    @Test
    void anythingElseIsReturnedAsItIs() {
        String file = "file(./ldlib2/assets/es/a.es_blueprint)";
        assertSame(file, RegistryRefs.bareId(file));
        String id = "es:damage";
        assertSame(id, RegistryRefs.bareId(id));
        assertNull(RegistryRefs.bareId(null));
    }

    /** Asked every frame with the same reference: the id is made once, not on every ask. */
    @Test
    void theSameReferenceUnwrapsToTheSameString() {
        String ref = RegistryRefs.panelRef("estest:refs/memo");
        assertSame(RegistryRefs.bareId(ref), RegistryRefs.bareId(new String(ref)));
    }

    @Test
    void aPanelReferenceNamesSomething() {
        assertTrue(RegistryRefs.isPanelRef(RegistryRefs.panelRef("es:damage")));
        assertFalse(RegistryRefs.isPanelRef("built-in(registered:)"));
        assertFalse(RegistryRefs.isPanelRef("built-in(other:x)"));
        assertFalse(RegistryRefs.isPanelRef("es:damage"));
        assertFalse(RegistryRefs.isPanelRef(null));
    }

    /** A graph adds a context picked from the panel; Java removes it by its id. */
    @Test
    void aMappingContextIsOneRequestInEitherSpelling() {
        MappingContexts.add(RegistryRefs.panelRef("estest:ctx"));
        assertTrue(MappingContexts.isAdded("estest:ctx"));
        MappingContexts.remove("estest:ctx");
        assertFalse(MappingContexts.isAdded(RegistryRefs.panelRef("estest:ctx")));
    }
}
