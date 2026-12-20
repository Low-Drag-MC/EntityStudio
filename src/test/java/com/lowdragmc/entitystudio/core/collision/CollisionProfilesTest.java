package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The preset registry and the shipped presets (doc 41 §3.3).
 *
 * <p>The shipped rows are asserted pair by pair rather than preset by preset: what matters is what
 * two presets agree on when they meet (§3.2), and that is the table doc 41 §3.3 gives.
 */
class CollisionProfilesTest {

    @BeforeAll
    static void presets() {
        CollisionProfiles.bootstrap();
    }

    private static ChannelResponse pair(String a, String b) {
        CollisionProfile left = CollisionProfiles.get(a);
        CollisionProfile right = CollisionProfiles.get(b);
        assertNotNull(left, a);
        assertNotNull(right, b);
        return ChannelResponse.min(
                left.responses().get(right.objectType()), right.responses().get(left.objectType()));
    }

    /** No profile has a name of its own to show, so a field holding none never reads as a blank row. */
    @Test
    void noProfileIsShownByName() {
        assertEquals("es.collision.preset.none", ProfileName.labelKey(""));
        assertEquals("es.collision.preset.custom", ProfileName.labelKey(CollisionProfiles.CUSTOM));
        assertEquals("mymod:ward", ProfileName.labelKey("mymod:ward"));
    }

    /** The pairs doc 41 §3.3 promises. */
    @Test
    void theShippedPresetsPairAsTheDesignSays() {
        assertEquals(
                ChannelResponse.OVERLAP,
                pair(CollisionProfiles.ATTACK_VOLUME, CollisionProfiles.HURT_BOX),
                "a blade passes through a hurt box and goes on");
        assertEquals(
                ChannelResponse.OVERLAP,
                pair(CollisionProfiles.ATTACK_VOLUME, CollisionProfiles.SHIELD),
                "a lit blade and a shield overlap, so a parry volume can see it coming");
        assertEquals(
                ChannelResponse.OVERLAP,
                pair(CollisionProfiles.TRIGGER, CollisionProfiles.BODY),
                "a trigger sees bodies");
        assertEquals(
                ChannelResponse.OVERLAP,
                pair(CollisionProfiles.TRIGGER, CollisionProfiles.VANILLA_BODY),
                "vanilla bodies too");
        assertEquals(
                ChannelResponse.IGNORE,
                pair(CollisionProfiles.TRIGGER, CollisionProfiles.HURT_BOX),
                "a trigger does not see twelve parts of one body");
        assertEquals(
                ChannelResponse.BLOCK,
                pair(CollisionProfiles.BODY, CollisionProfiles.BODY),
                "bodies block each other, so they never overlap");
        assertEquals(ChannelResponse.IGNORE, pair(CollisionProfiles.HURT_BOX, CollisionProfiles.HURT_BOX));
    }

    /** What a query asking as a channel meets — the target's side only, since a query blocks everything by default. */
    @Test
    void theShippedPresetsAnswerTheQueriesAsTheDesignSays() {
        assertEquals(
                ChannelResponse.BLOCK,
                get(CollisionProfiles.SHIELD).responses().get(CollisionChannels.ATTACK_ID),
                "a sweep stops at a shield");
        assertEquals(
                ChannelResponse.OVERLAP,
                get(CollisionProfiles.HURT_BOX).responses().get(CollisionChannels.ATTACK_ID));
        assertEquals(
                ChannelResponse.BLOCK,
                get(CollisionProfiles.HURT_BOX).responses().get(CollisionChannels.VANILLA_AIM_ID),
                "an arrow stops at the first part");
        assertEquals(
                ChannelResponse.IGNORE,
                get(CollisionProfiles.ATTACK_VOLUME).responses().get(CollisionChannels.VANILLA_AIM_ID),
                "an arrow does not hit a blade");
        assertEquals(
                ChannelResponse.BLOCK,
                get(CollisionProfiles.WORLD).responses().get(CollisionChannels.VISIBILITY_ID),
                "a wall stops a line of sight");
        assertEquals(
                ChannelResponse.BLOCK,
                get(CollisionProfiles.WORLD).responses().get(CollisionChannels.ATTACK_ID),
                "and a blade");
        assertEquals(
                ChannelResponse.IGNORE,
                get(CollisionProfiles.HURT_BOX).responses().get(CollisionChannels.VISIBILITY_ID),
                "a part does not");
    }

    /** An attack volume starts off — it is lit by the window that borrows it (doc 41 §4.3). */
    @Test
    void anAttackVolumeStartsOff() {
        assertEquals(
                CollisionEnabled.NO_COLLISION,
                get(CollisionProfiles.ATTACK_VOLUME).enabled());
        assertEquals(
                CollisionEnabled.QUERY_ONLY, get(CollisionProfiles.HURT_BOX).enabled());
    }

    /** A later registration of the same id wins; taking its source back restores the one it replaced. */
    @Test
    void aTableOverridesAJavaPresetAndGivesItBack() {
        String id = "estest:overridable";
        CollisionProfiles.register(new CollisionProfile(
                id,
                CollisionEnabled.QUERY_ONLY,
                CollisionChannels.HURT_ID,
                ResponseTable.all(ChannelResponse.OVERLAP),
                ""));
        assertTrue(CollisionProfiles.isJavaDefined(id));

        CollisionProfiles.register(
                new CollisionProfile(
                        id,
                        CollisionEnabled.QUERY_ONLY,
                        CollisionChannels.HURT_ID,
                        ResponseTable.all(ChannelResponse.BLOCK),
                        ""),
                "table:test");
        assertEquals(ChannelResponse.BLOCK, get(id).responses().fallback());
        assertFalse(CollisionProfiles.isJavaDefined(id));

        CollisionProfiles.removeSource("table:test");
        assertEquals(ChannelResponse.OVERLAP, get(id).responses().fallback(), "the Java one is back");
    }

    /** A renamed preset keeps every asset that names it by the old id. */
    @Test
    void aRedirectedPresetIsTheOneItPointsAt() {
        CollisionProfiles.redirect("estest:old_name", CollisionProfiles.HURT_BOX);
        assertEquals(get(CollisionProfiles.HURT_BOX), CollisionProfiles.get("estest:old_name"));
        assertNull(CollisionProfiles.get("estest:nothing_here"));
    }

    /** "Custom" is what an edited volume is on — and it is not a profile anybody can register. */
    @Test
    void customIsNotAProfile() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CollisionProfiles.register(new CollisionProfile(
                        CollisionProfiles.CUSTOM,
                        CollisionEnabled.QUERY_ONLY,
                        CollisionChannels.HURT_ID,
                        ResponseTable.of(Map.of()),
                        "")));
        assertNull(CollisionProfiles.get(CollisionProfiles.CUSTOM), "and nothing answers to its name");
    }

    private static CollisionProfile get(String id) {
        CollisionProfile profile = CollisionProfiles.get(id);
        assertNotNull(profile, id);
        return profile;
    }
}
