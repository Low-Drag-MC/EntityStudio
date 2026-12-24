package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A response table's three-step lookup and its masks (doc 41 §3.2).
 *
 * <p>Relative assertions only about bits: the channel registry is process-wide and other tests add
 * to it, which renumbers everything (see {@code CollisionChannelsTest}).
 */
class ResponseTableTest {

    @BeforeAll
    static void channels() {
        CollisionChannels.bootstrap();
    }

    /** Own row, then the fallback, then the channel's own default — in that order. */
    @Test
    void aResponseIsTheRowThenTheFallbackThenTheChannelDefault() {
        ResponseTable plain = ResponseTable.of(Map.of(CollisionChannels.HURT_ID, ChannelResponse.BLOCK));
        assertEquals(ChannelResponse.BLOCK, plain.get(CollisionChannels.HURT_ID));
        assertEquals(
                CollisionChannels.defaultResponse(CollisionChannels.WORLD_ID),
                plain.get(CollisionChannels.WORLD_ID),
                "no row, no fallback: the channel's default");

        ResponseTable everything =
                ResponseTable.all(ChannelResponse.OVERLAP).with(CollisionChannels.HURT_ID, ChannelResponse.IGNORE);
        assertEquals(ChannelResponse.IGNORE, everything.get(CollisionChannels.HURT_ID), "a row beats the fallback");
        assertEquals(
                ChannelResponse.OVERLAP,
                everything.get(CollisionChannels.WORLD_ID),
                "the fallback beats the channel's default");

        CollisionChannels.register("estest:table_late", CollisionChannels.Kind.OBJECT, ChannelResponse.IGNORE);
        assertEquals(
                ChannelResponse.OVERLAP,
                everything.get("estest:table_late"),
                "the fallback covers a channel registered after the table was made");
    }

    /**
     * The masks follow the registry: a channel registered later renumbers the bits, and a
     * mask cached before that would filter on the wrong ones.
     */
    @Test
    void theMasksFollowARenumbering() {
        ResponseTable table = ResponseTable.of(Map.of(CollisionChannels.TRIGGER_ID, ChannelResponse.BLOCK));
        long before = table.blockMask();
        assertEquals(
                CollisionChannels.bit(CollisionChannels.TRIGGER_ID),
                before & CollisionChannels.bit(CollisionChannels.TRIGGER_ID));

        // must sort before "es:trigger", or nothing below it moves: "a..." < "es:..."
        CollisionChannels.register("a_estest:renumbers_the_table");

        assertNotEquals(before, table.blockMask(), "an earlier id moved the trigger's bit");
        assertEquals(
                CollisionChannels.bit(CollisionChannels.TRIGGER_ID),
                table.blockMask() & CollisionChannels.bit(CollisionChannels.TRIGGER_ID),
                "and the cached mask moved with it");
    }

    /** Block is in both masks, overlap only in the any-mask, ignore in neither. */
    @Test
    void theMasksSeparateBlockFromOverlap() {
        ResponseTable table = ResponseTable.all(ChannelResponse.IGNORE)
                .with(CollisionChannels.HURT_ID, ChannelResponse.OVERLAP)
                .with(CollisionChannels.ATTACK_ID, ChannelResponse.BLOCK);
        long hurt = CollisionChannels.bit(CollisionChannels.HURT_ID);
        long attack = CollisionChannels.bit(CollisionChannels.ATTACK_ID);
        assertEquals(hurt | attack, table.anyMask());
        assertEquals(attack, table.blockMask());
    }

    /** Written out and read back — rows and fallback both — it is the same table. */
    @Test
    void rulesRoundTrip() {
        ResponseTable table =
                ResponseTable.all(ChannelResponse.BLOCK).with(CollisionChannels.HURT_ID, ChannelResponse.OVERLAP);
        List<ChannelRule> rules = table.rules();
        ResponseTable back = ResponseTable.fromRules(
                rules.stream().map(ChannelRule::write).map(ChannelRule::parse).toList());
        assertEquals(table, back);
        assertEquals(ChannelResponse.BLOCK, back.fallback());
        assertNull(ResponseTable.of(Map.of()).fallback());
    }

    /** Written out it is in one order, whatever its map's: a prefab saved twice is one file. */
    @Test
    void rulesAreInOneOrder() {
        ResponseTable table = ResponseTable.all(ChannelResponse.IGNORE)
                .with("estest:c", ChannelResponse.BLOCK)
                .with("estest:a", ChannelResponse.BLOCK)
                .with("estest:d", ChannelResponse.OVERLAP)
                .with("estest:b", ChannelResponse.BLOCK);
        assertEquals(
                List.of(ResponseTable.ALL_CHANNELS, "estest:a", "estest:b", "estest:c", "estest:d"),
                table.rules().stream().map(rule -> rule.channel).toList());
    }

    /** A row written under an old channel name lands on the channel it now means. */
    @Test
    void aRowUnderARedirectedNameIsTheNewChannel() {
        CollisionChannels.register("estest:row_redirect_new", CollisionChannels.Kind.OBJECT, ChannelResponse.BLOCK);
        CollisionChannels.redirect("estest:row_redirect_old", "estest:row_redirect_new");
        ResponseTable table =
                ResponseTable.fromRules(List.of(new ChannelRule("estest:row_redirect_old", ChannelResponse.IGNORE)));
        assertEquals(ChannelResponse.IGNORE, table.get("estest:row_redirect_new"));
    }

    /**
     * A redirect said after a table was built reaches its rows — a settings table saved in the editor renames a
     * channel while every volume's table is already made. The row once stayed under the old name, which nothing asks
     * for, while the registry's comment said the version bump re-resolved it.
     */
    @Test
    void aRedirectSaidAfterTheTableWasBuiltReachesItsRows() {
        CollisionChannels.register("estest:redirect_target", CollisionChannels.Kind.OBJECT, ChannelResponse.IGNORE);
        ResponseTable table =
                ResponseTable.fromRules(List.of(new ChannelRule("estest:redirect_old", ChannelResponse.BLOCK)));
        assertEquals(ChannelResponse.IGNORE, table.get("estest:redirect_target"), "not redirected yet");
        CollisionChannels.redirect("estest:redirect_old", "estest:redirect_target", "estest");
        try {
            assertEquals(
                    ChannelResponse.BLOCK,
                    table.get("estest:redirect_target"),
                    "the old row now answers for the channel it names");
            assertEquals(
                    CollisionChannels.bit("estest:redirect_target"),
                    table.blockMask() & CollisionChannels.bit("estest:redirect_target"),
                    "and the mask says so");
            ResponseTable both = table.with("estest:redirect_target", ChannelResponse.OVERLAP);
            assertEquals(
                    ChannelResponse.OVERLAP,
                    both.get("estest:redirect_target"),
                    "a row naming the channel itself wins over one redirected to it");
        } finally {
            CollisionChannels.removeRedirects("estest");
        }
    }

    /** Unreal's rule for two sides: the weaker one. */
    @Test
    void twoSidesAgreeOnTheWeaker() {
        assertEquals(ChannelResponse.IGNORE, ChannelResponse.min(ChannelResponse.BLOCK, ChannelResponse.IGNORE));
        assertEquals(ChannelResponse.OVERLAP, ChannelResponse.min(ChannelResponse.OVERLAP, ChannelResponse.BLOCK));
        assertEquals(ChannelResponse.BLOCK, ChannelResponse.min(ChannelResponse.BLOCK, ChannelResponse.BLOCK));
        assertTrue(
                ChannelResponse.IGNORE.ordinal() < ChannelResponse.OVERLAP.ordinal()
                        && ChannelResponse.OVERLAP.ordinal() < ChannelResponse.BLOCK.ordinal(),
                "the declaration order is the order of strength");
    }
}
