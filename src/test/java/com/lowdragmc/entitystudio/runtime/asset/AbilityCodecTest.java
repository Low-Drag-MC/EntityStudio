package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.junit.jupiter.api.Test;

/** {@link AbilityCodec}'s settings: what an ability's Details pane saves. */
class AbilityCodecTest {

    /**
     * An ability's own cooldown seconds and tags (doc 71) survive a save, and with no cooldown effect named they put it
     * on the built-in one; an ability that sets neither writes neither and has no cooldown.
     */
    @Test
    void theCooldownsSecondsAndTagsSurviveTheRoundTrip() {
        GameplayTag cooling = GameplayTag.of("cooldown.estest.codec");
        AbilitySettings written = AbilitySettings.NONE.withCooldown(GameplayTagContainer.of(cooling), 2.5f);

        AbilitySettings read = AbilityCodec.readSettings(AbilityCodec.writeSettings(written));

        assertEquals(2.5f, read.cooldownSeconds(), 1e-6f);
        assertTrue(read.cooldownTags().hasTagExact(cooling));
        assertTrue(read.hasCooldown(), "seconds and tags are a cooldown");
        assertEquals(AbilitySettings.BUILT_IN_COOLDOWN, read.cooldownEffectRef(), "on the built-in one");
        assertFalse(read.isEmpty());

        AbilitySettings plain = AbilityCodec.readSettings(AbilityCodec.writeSettings(AbilitySettings.NONE));
        assertFalse(plain.hasCooldown());
        assertEquals("", plain.cooldownEffectRef());
        assertFalse(AbilityCodec.writeSettings(AbilitySettings.NONE).contains("cooldownSeconds"));
    }
}
