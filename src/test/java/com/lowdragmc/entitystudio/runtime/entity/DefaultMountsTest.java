package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/** One entry of {@code es:default_mounts} as a pack writes it, and who drives an entity that wears some. */
class DefaultMountsTest {

    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "body");

    private static DataResult<DefaultMounts.Entry> read(String json) {
        return DefaultMounts.Entry.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json));
    }

    @Test
    void aPrefabIsEnough() {
        DefaultMounts.Entry entry = read("{\"prefab\": \"estest:body\"}").getOrThrow();
        assertEquals(DefaultMounts.DEFAULT_ID, entry.id());
        assertEquals(PREFAB, entry.prefab());
    }

    @Test
    void whatIsMisspeltIsAnErrorAndSaysSo() {
        assertTrue(read("{\"id\": \"look\", \"prefab\": \"estest:body\", \"flags\": \"skin\"}")
                .isSuccess());
        assertTrue(read("{\"prefab\": \"estest:body\", \"flags\": \"control+hide_self_render\"}")
                .isSuccess());
        DataResult<DefaultMounts.Entry> typo = read("{\"prefab\": \"estest:body\", \"flags\": \"skn\"}");
        assertTrue(typo.isError());
        assertTrue(typo.error().orElseThrow().message().contains("'skn'"));
        assertTrue(read("{\"id\": \"look\"}").isError(), "no prefab");
        assertTrue(read("{\"id\": \"\", \"prefab\": \"estest:body\"}").isError(), "no name");
    }

    @Test
    void aCharacterThatGivesWayGoesAsAWholeForAnother() {
        ESMount given = new ESMount("by_type", PREFAB, ESMountFlags.REPLACE | ESMountFlags.FALLBACK);
        ESMount sword = new ESMount("sword", PREFAB, ESMountFlags.ADDITIVE);
        ESMounts armed = new ESMounts(List.of(given, sword));
        assertTrue(armed.drives(given) && armed.draws(given) && armed.hidesHostRender(given), "not for a sword");
        assertTrue(armed.suppressesHostAi());
        assertFalse(armed.yields(given), "nor for a component of the sword's");

        ESMount skin = new ESMount("skin", PREFAB, ESMountFlags.SKIN);
        ESMounts both = new ESMounts(List.of(given, sword, skin));
        assertTrue(both.isReplaced(given) && both.yields(given));
        assertFalse(both.drives(given));
        assertFalse(both.draws(given));
        assertFalse(both.hidesHostRender(given));
        assertFalse(both.suppressesHostAi(), "the skin leaves the mob its own AI");
        assertTrue(both.draws(skin) && both.hidesHostRender(skin));
        assertFalse(both.drives(null));

        ESMount second = new ESMount("second", PREFAB, given.flags());
        ESMounts given2 = new ESMounts(List.of(given, second));
        assertTrue(given2.drives(given) && given2.draws(second), "nor for another that gives way");
    }

    @Test
    void whatIsHungOnTheEntityGivesWayPartByPart() {
        ESMount given = new ESMount("by_type", PREFAB, ESMountFlags.ADDITIVE | ESMountFlags.FALLBACK);
        ESMounts both = new ESMounts(List.of(given, new ESMount("character", PREFAB, ESMountFlags.REPLACE)));
        assertTrue(both.yields(given));
        assertTrue(both.draws(given), "a hat is worn with any character");
        assertTrue(new ESMounts(List.of(given)).yields(given), "whatever else is worn");
    }

    /** Whichever was put on first: a pack may give the look at a reload, long after the sword was drawn. */
    @Test
    void whatIsDrawnAsTheEntityComesBeforeWhatIsHungOnIt() {
        ESMounts mounts = new ESMounts(List.of(
                new ESMount("poise", PREFAB, ESMountFlags.FALLBACK),
                new ESMount("sword", PREFAB, ESMountFlags.ADDITIVE),
                new ESMount("hat", PREFAB, ESMountFlags.ADDITIVE),
                new ESMount("skin", PREFAB, ESMountFlags.SKIN),
                new ESMount(ESMount.BODY, PREFAB, ESMountFlags.ADDITIVE),
                new ESMount("logic", PREFAB, ESMountFlags.LOGIC)));
        List<String> order = IntStream.range(0, 6)
                .boxed()
                .sorted(Comparator.comparingInt(mounts::rank))
                .map(index -> mounts.mounts().get(index).id())
                .toList();
        assertEquals(List.of("logic", ESMount.BODY, "skin", "sword", "hat", "poise"), order);
    }
}
