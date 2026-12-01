package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.junit.jupiter.api.Test;

/** {@link AbilityCodec}'s settings: what an ability's Details pane saves. */
class AbilityCodecTest {

    /**
     * An ability's own cooldown seconds and tags (es-builtin-res sheet) survive a save, and with no cooldown effect
     * named they put it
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

    /** A cost's numbers typed before its effect is picked survive a save, as a new row of any effect list's do. */
    @Test
    void aCostsNumbersSurviveBeforeItsEffectIsPicked() {
        GameplayTag amount = GameplayTag.of("data.estest_codec_cost");
        AbilitySettings written = AbilitySettings.NONE.withCost(EffectEntry.EMPTY.with(amount, 5f));

        AbilitySettings read = AbilityCodec.readSettings(AbilityCodec.writeSettings(written));

        assertFalse(read.hasCost(), "still no effect");
        assertEquals(1, read.cost().parameters().size(), "but the number is kept");
        assertEquals(5f, read.cost().parameters().getFirst().value(), 1e-6f);
    }
}
