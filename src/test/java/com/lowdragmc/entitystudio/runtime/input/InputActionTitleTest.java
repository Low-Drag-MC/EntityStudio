package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.testsupport.EsEnglish;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * What an Input Action entry's title calls its action. The title carries it because the option row under it is as
 * narrow as the node, and cut a short name like {@code my_dash} to {@code my_d…}.
 */
class InputActionTitleTest {

    @BeforeAll
    static void english() {
        EsEnglish.speak();
    }

    @AfterAll
    static void languageBack() {
        EsEnglish.restore();
    }

    @Test
    void aRegisteredActionIsNamedAndAFileByItsName() {
        assertEquals("Jump", EsInputNodes.actionName(BuiltinInputs.JUMP).getString());
        assertEquals(
                "Jump",
                EsInputNodes.actionName(RegistryRefs.pickerRef(BuiltinInputs.JUMP))
                        .getString(),
                "picked from the registered folder, the same");
        assertEquals(
                "my_dash",
                EsInputNodes.actionName("file(./ldlib2/assets/es/input/my_dash.es_input_action.nbt)")
                        .getString());
    }
}
