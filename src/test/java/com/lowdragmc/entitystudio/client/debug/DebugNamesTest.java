package com.lowdragmc.entitystudio.client.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.testsupport.EsEnglish;
import org.junit.jupiter.api.Test;

/** What the debugger calls a component: its kind's name, a mod's with no language entry included. */
class DebugNamesTest {

    private static final class Turret extends ESComponent {
        @Override
        public String type() {
            return "mymod:my_turret";
        }
    }

    @Test
    void aModsComponentWithNoLanguageEntryIsNamedByItsIdInWords() {
        EsEnglish.speak();
        try {
            assertEquals("My Turret", DebugNames.component(new Turret()));
        } finally {
            EsEnglish.restore();
        }
    }
}
