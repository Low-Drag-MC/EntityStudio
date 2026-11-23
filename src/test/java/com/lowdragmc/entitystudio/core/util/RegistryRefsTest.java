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
        assertEquals("es:damage", RegistryRefs.bareId(RegistryRefs.pickerRef("es:damage")));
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
        String ref = RegistryRefs.pickerRef("estest:refs/memo");
        assertSame(RegistryRefs.bareId(ref), RegistryRefs.bareId(new String(ref)));
    }

    @Test
    void aPanelReferenceNamesSomething() {
        assertTrue(RegistryRefs.isPickerRef(RegistryRefs.pickerRef("es:damage")));
        assertFalse(RegistryRefs.isPickerRef("built-in(registered:)"));
        assertFalse(RegistryRefs.isPickerRef("built-in(other:x)"));
        assertFalse(RegistryRefs.isPickerRef("es:damage"));
        assertFalse(RegistryRefs.isPickerRef(null));
    }

    /** A graph adds a context picked from the panel; Java removes it by its id. */
    @Test
    void aMappingContextIsOneRequestInEitherSpelling() {
        MappingContexts.add(RegistryRefs.pickerRef("estest:ctx"));
        assertTrue(MappingContexts.isAdded("estest:ctx"));
        MappingContexts.remove("estest:ctx");
        assertFalse(MappingContexts.isAdded(RegistryRefs.pickerRef("estest:ctx")));
    }
}
