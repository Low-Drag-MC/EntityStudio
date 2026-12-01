package com.lowdragmc.entitystudio.core.ability;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import org.junit.jupiter.api.Test;

/** {@link VanillaRule#register}: a rule registered from outside is in the set every body is given. */
class VanillaRuleTest {

    private static boolean inTheSet(String attribute) {
        AttributeSetDef set = AttributeSets.get(AttributeSets.VANILLA);
        assertNotNull(set, "the es:vanilla set is registered");
        return set.defs().stream().anyMatch(def -> def.id().equals(attribute));
    }

    @Test
    void aRuleRegisteredLaterJoinsTheVanillaSet() {
        assertTrue(inTheSet(VanillaRule.FALL_DAMAGE.attribute()), "the built-ins are in it");
        VanillaRule mine =
                VanillaRule.register(VanillaRule.fraction("estest:vanilla.test_rule", "estest:vanilla_test"));
        assertTrue(inTheSet(mine.attribute()), "and so is one registered after it was built");
        assertTrue(inTheSet(VanillaRule.FALL_DAMAGE.attribute()), "with the built-ins still there");
    }
}
