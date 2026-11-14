package com.lowdragmc.entitystudio.runtime.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.ChannelRule;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.CollisionSettings;
import com.lowdragmc.entitystudio.core.collision.ResponseTable;
import com.lowdragmc.entitystudio.runtime.asset.CollisionSettingsCodec;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A collision settings table (doc 41 §3.6): its file form, what applying it declares, and the walk that reads every
 * one in the library.
 *
 * <p>The registries are process-wide and nothing resets them, so every id here is this test's own.
 */
class CollisionSettingsTablesTest {

    @BeforeAll
    static void shipped() {
        CollisionProfiles.bootstrap();
    }

    private static CollisionSettings.ProfileDef ward(String id, ChannelResponse toMagic) {
        return new CollisionSettings.ProfileDef(
                id,
                CollisionEnabled.QUERY_ONLY,
                CollisionChannels.HURT_ID,
                List.of(
                        new ChannelRule(ResponseTable.ALL_CHANNELS, ChannelResponse.IGNORE),
                        new ChannelRule("estest:magic", toMagic)),
                "a ward");
    }

    @Test
    void theCodecRoundTripsAndOmitsWhatIsEmpty() {
        CollisionSettings settings = new CollisionSettings(
                List.of(new CollisionSettings.ChannelDef(
                        "estest:magic", CollisionChannels.Kind.TRACE, ChannelResponse.IGNORE)),
                List.of(ward("estest:ward", ChannelResponse.BLOCK)),
                List.of(new CollisionSettings.Redirect("estest:old_magic", "estest:magic")),
                List.of());
        CompoundTag tag = CollisionSettingsCodec.write(settings);
        assertFalse(tag.contains("profileRedirects"), "an empty list costs nothing");
        assertEquals(settings, CollisionSettingsCodec.read(tag));

        CompoundTag empty = CollisionSettingsCodec.write(CollisionSettings.EMPTY);
        assertTrue(empty.isEmpty());
        assertTrue(CollisionSettingsCodec.read(empty).isEmpty());
    }

    /** Every collision setting comes back as written — Query Only is also what an unreadable one reads as. */
    @Test
    void everyCollisionEnabledRoundTrips() {
        for (CollisionEnabled enabled : CollisionEnabled.values()) {
            CollisionSettings settings = new CollisionSettings(
                    List.of(),
                    List.of(new CollisionSettings.ProfileDef(
                            "estest:solid",
                            enabled,
                            CollisionChannels.HURT_ID,
                            List.of(new ChannelRule(ResponseTable.ALL_CHANNELS, ChannelResponse.BLOCK)),
                            "")),
                    List.of(),
                    List.of());
            assertEquals(
                    enabled,
                    CollisionSettingsCodec.read(CollisionSettingsCodec.write(settings))
                            .profiles()
                            .get(0)
                            .enabled(),
                    enabled.name());
        }
    }

    @Test
    void anUnknownKindOrResponseReadsAsTheDefaultRatherThanFailingTheTable() {
        CompoundTag tag = CollisionSettingsCodec.write(new CollisionSettings(
                List.of(new CollisionSettings.ChannelDef(
                        "estest:odd", CollisionChannels.Kind.OBJECT, ChannelResponse.BLOCK)),
                List.of(),
                List.of(),
                List.of()));
        CompoundTag row = tag.getList("channels", 10).getCompound(0);
        row.putString("kind", "SIDEWAYS");
        row.putString("default", "MAYBE");
        CollisionSettings.ChannelDef read =
                CollisionSettingsCodec.read(tag).channels().get(0);
        assertEquals(CollisionChannels.Kind.OBJECT, read.kind());
        assertEquals(ChannelResponse.OVERLAP, read.defaultResponse());
    }

    @Test
    void aRowWithNoIdAndARedirectToItselfAreLeftOut() {
        CollisionSettings settings = new CollisionSettings(
                List.of(new CollisionSettings.ChannelDef("", CollisionChannels.Kind.OBJECT, ChannelResponse.OVERLAP)),
                List.of(ward("", ChannelResponse.BLOCK), ward(CollisionProfiles.CUSTOM, ChannelResponse.BLOCK)),
                List.of(new CollisionSettings.Redirect("a:b", "a:b"), new CollisionSettings.Redirect("", "a:b")),
                List.of());
        assertTrue(settings.isEmpty(), "and Custom is not a profile a table can define: " + settings);
    }

    /**
     * Channels before the profiles that name them: a ward's table is built after the channel it blocks is
     * registered, so the row resolves — and the channel is claimed under the table's name.
     */
    @Test
    void applyingDeclaresChannelsThenProfiles() {
        new CollisionSettings(
                        List.of(new CollisionSettings.ChannelDef(
                                "estest:magic", CollisionChannels.Kind.TRACE, ChannelResponse.IGNORE)),
                        List.of(ward("estest:ward_applied", ChannelResponse.BLOCK)),
                        List.of(),
                        List.of())
                .applyTo("estest/table.es_collision_settings.nbt");
        CollisionChannels.Channel magic = CollisionChannels.channel("estest:magic");
        assertNotNull(magic);
        assertEquals(CollisionChannels.Kind.TRACE, magic.kind());
        CollisionProfile ward = CollisionProfiles.get("estest:ward_applied");
        assertNotNull(ward);
        assertEquals(ChannelResponse.BLOCK, ward.responses().get("estest:magic"));
        assertEquals(ChannelResponse.IGNORE, ward.responses().get(CollisionChannels.ATTACK_ID), "the fallback row");
        assertFalse(CollisionProfiles.isJavaDefined("estest:ward_applied"));
    }

    /** Applied again after an edit, a table takes back what it no longer has, and overrides what it does. */
    @Test
    void applyingAgainReplacesWhatTheSameTableDeclaredBefore() {
        String source = "estest/again.es_collision_settings.nbt";
        new CollisionSettings(
                        List.of(), List.of(ward("estest:ward_first", ChannelResponse.BLOCK)), List.of(), List.of())
                .applyTo(source);
        assertNotNull(CollisionProfiles.get("estest:ward_first"));
        new CollisionSettings(
                        List.of(), List.of(ward("estest:ward_second", ChannelResponse.OVERLAP)), List.of(), List.of())
                .applyTo(source);
        assertNull(CollisionProfiles.get("estest:ward_first"), "the row the table dropped is gone");
        assertNotNull(CollisionProfiles.get("estest:ward_second"));

        // ...whereas adding never takes anything back — the editor's way, where tables share a source
        new CollisionSettings(
                        List.of(), List.of(ward("estest:ward_added", ChannelResponse.BLOCK)), List.of(), List.of())
                .addTo(source);
        assertNotNull(CollisionProfiles.get("estest:ward_second"), "adding left the earlier row alone");
        assertNotNull(CollisionProfiles.get("estest:ward_added"));
    }

    /**
     * A redirect is the table's too: read again without it, the old name stops meaning the new one —
     * for a profile and for a channel — while a redirect Java said is left alone.
     */
    @Test
    void aRedirectDroppedFromATableStopsRedirecting() {
        String source = "estest/redirects.es_collision_settings.nbt";
        CollisionChannels.redirect("estest:java_said_old", CollisionChannels.ATTACK_ID);
        new CollisionSettings(
                        List.of(new CollisionSettings.ChannelDef(
                                "estest:frost_new", CollisionChannels.Kind.OBJECT, ChannelResponse.OVERLAP)),
                        List.of(ward("estest:ward_new", ChannelResponse.BLOCK)),
                        List.of(new CollisionSettings.Redirect("estest:frost_old", "estest:frost_new")),
                        List.of(new CollisionSettings.Redirect("estest:ward_old", "estest:ward_new")))
                .applyTo(source);
        assertEquals("estest:ward_new", CollisionProfiles.canonical("estest:ward_old"));
        assertEquals("estest:frost_new", CollisionChannels.canonical("estest:frost_old"));
        assertNotNull(CollisionProfiles.get("estest:ward_old"), "the old name finds the new profile");

        new CollisionSettings(
                        List.of(new CollisionSettings.ChannelDef(
                                "estest:frost_new", CollisionChannels.Kind.OBJECT, ChannelResponse.OVERLAP)),
                        List.of(ward("estest:ward_new", ChannelResponse.BLOCK)),
                        List.of(),
                        List.of())
                .applyTo(source);
        assertEquals("estest:ward_old", CollisionProfiles.canonical("estest:ward_old"));
        assertEquals("estest:frost_old", CollisionChannels.canonical("estest:frost_old"));
        assertNotNull(CollisionProfiles.get("estest:ward_new"), "the row that stayed is still there");
        assertEquals(
                CollisionChannels.ATTACK_ID,
                CollisionChannels.canonical("estest:java_said_old"),
                "Java's redirect is not the table's to take");
    }

    /**
     * A table read again after its channel's default was edited moves the default — the bit stays —
     * whereas nothing a table says moves a channel Java claimed.
     */
    @Test
    void aTableMayRedeclareATablesChannelButNotJavas() {
        String source = "estest/channels.es_collision_settings.nbt";
        new CollisionSettings(
                        List.of(new CollisionSettings.ChannelDef(
                                "estest:frost", CollisionChannels.Kind.OBJECT, ChannelResponse.OVERLAP)),
                        List.of(),
                        List.of(),
                        List.of())
                .applyTo(source);
        long bit = CollisionChannels.bit("estest:frost");
        int version = CollisionChannels.version();

        new CollisionSettings(
                        List.of(new CollisionSettings.ChannelDef(
                                "estest:frost", CollisionChannels.Kind.OBJECT, ChannelResponse.BLOCK)),
                        List.of(),
                        List.of(),
                        List.of())
                .applyTo(source);
        assertEquals(ChannelResponse.BLOCK, CollisionChannels.defaultResponse("estest:frost"));
        assertEquals(bit, CollisionChannels.bit("estest:frost"), "the same set of ids, the same bits");
        assertTrue(CollisionChannels.version() > version, "a cached mask read the old default");

        new CollisionSettings(
                        List.of(new CollisionSettings.ChannelDef(
                                CollisionChannels.ATTACK_ID, CollisionChannels.Kind.TRACE, ChannelResponse.BLOCK)),
                        List.of(),
                        List.of(),
                        List.of())
                .applyTo(source);
        CollisionChannels.Channel attack = CollisionChannels.channel(CollisionChannels.ATTACK_ID);
        assertEquals(CollisionChannels.Kind.OBJECT, attack.kind());
        assertEquals(CollisionChannels.JAVA, attack.source());
    }

    /** What Java defined is a table of the same shape — the library's built-in row. */
    @Test
    void theJavaTableHoldsTheShippedPresetsAndChannelsAndNoTables() {
        CollisionChannels.redirect("estest:java_listed_old", CollisionChannels.ATTACK_ID);
        new CollisionSettings(
                        List.of(),
                        List.of(ward("estest:ward_not_java", ChannelResponse.BLOCK)),
                        List.of(),
                        List.of(new CollisionSettings.Redirect("estest:ward_not_java_old", "estest:ward_not_java")))
                .applyTo("estest/not_java.es_collision_settings.nbt");
        CollisionSettings java = CollisionSettings.javaDefined();
        List<String> profiles =
                java.profiles().stream().map(CollisionSettings.ProfileDef::id).toList();
        List<String> channels =
                java.channels().stream().map(CollisionSettings.ChannelDef::id).toList();
        assertTrue(profiles.contains(CollisionProfiles.HURT_BOX) && profiles.contains(CollisionProfiles.TRIGGER));
        assertFalse(profiles.contains("estest:ward_not_java"), "a table's profile is not Java's");
        assertTrue(
                channels.contains(CollisionChannels.ATTACK_ID) && channels.contains(CollisionChannels.VANILLA_AIM_ID));
        assertTrue(
                java.channelRedirects().stream().anyMatch(r -> r.from().equals("estest:java_listed_old")),
                "and Java's redirects");
        assertTrue(
                java.profileRedirects().stream().noneMatch(r -> r.from().equals("estest:ward_not_java_old")),
                "but not a table's");
    }

    /**
     * A table may register a shipped profile over Java's — a project's own Shield — and the Java table
     * still lists Java's, as {@code BaseEngine.ini} still holds the engine's preset under a project's
     * override. Taking the table back puts Java's in effect again.
     */
    @Test
    void theJavaTableListsJavasProfileUnderATablesOverride() {
        String source = "estest/override.es_collision_settings.nbt";
        CollisionProfile javas = CollisionProfiles.get(CollisionProfiles.SHIELD);
        new CollisionSettings(
                        List.of(),
                        List.of(new CollisionSettings.ProfileDef(
                                CollisionProfiles.SHIELD,
                                CollisionEnabled.QUERY_ONLY,
                                CollisionChannels.HURT_ID,
                                List.of(new ChannelRule(ResponseTable.ALL_CHANNELS, ChannelResponse.BLOCK)),
                                "a project's shield")),
                        List.of(),
                        List.of())
                .applyTo(source);
        try {
            assertEquals(
                    "a project's shield",
                    CollisionProfiles.get(CollisionProfiles.SHIELD).description());
            CollisionSettings.ProfileDef listed = CollisionSettings.javaDefined().profiles().stream()
                    .filter(def -> def.id().equals(CollisionProfiles.SHIELD))
                    .findFirst()
                    .orElseThrow();
            assertEquals(javas.description(), listed.description(), "Java's, not the one in effect");
        } finally {
            CollisionProfiles.removeSource(source);
        }
        assertEquals(javas, CollisionProfiles.get(CollisionProfiles.SHIELD));
    }

    @Test
    void loadReadsEveryTableUnderTheLibraryAndSkipsTheCache(@TempDir Path root) {
        File ns = root.resolve("mymod").toFile();
        assertTrue(CollisionSettingsTables.write(
                new File(ns, "collision/combat.es_collision_settings.nbt"),
                new CollisionSettings(
                        List.of(), List.of(ward("estest:ward_loaded", ChannelResponse.BLOCK)), List.of(), List.of())));
        assertTrue(CollisionSettingsTables.write(
                root.resolve("entitystudio/cache/abc/hidden.es_collision_settings.nbt")
                        .toFile(),
                new CollisionSettings(
                        List.of(), List.of(ward("estest:ward_hidden", ChannelResponse.BLOCK)), List.of(), List.of())));
        assertTrue(CollisionSettingsTables.write(
                new File(ns, "cache/own.es_collision_settings.nbt"),
                new CollisionSettings(
                        List.of(),
                        List.of(ward("estest:ward_own_cache", ChannelResponse.BLOCK)),
                        List.of(),
                        List.of())));

        assertEquals(2, CollisionSettingsTables.load(root.toFile()));
        assertNotNull(CollisionProfiles.get("estest:ward_loaded"));
        assertNotNull(CollisionProfiles.get("estest:ward_own_cache"), "a folder only called cache is the author's");
        assertNull(CollisionProfiles.get("estest:ward_hidden"), "the derived cache is not read");
        assertEquals(
                0, CollisionSettingsTables.load(root.resolve("does-not-exist").toFile()));
        assertEquals(0, CollisionSettingsTables.load((File) null));
    }

    /**
     * A read is the whole library: a table deleted since the last read has what it declared taken back, and when
     * two tables declare one profile the later path wins — on every machine, whatever order the file system lists
     * them in.
     */
    @Test
    void aReadTakesBackADeletedTableAndWalksInPathOrder(@TempDir Path root) {
        File ns = root.resolve("mymod").toFile();
        File gone = new File(ns, "b/gone.es_collision_settings.nbt");
        assertTrue(CollisionSettingsTables.write(
                gone,
                new CollisionSettings(
                        List.of(), List.of(ward("estest:ward_gone", ChannelResponse.BLOCK)), List.of(), List.of())));
        assertTrue(CollisionSettingsTables.write(
                new File(ns, "a/first.es_collision_settings.nbt"),
                new CollisionSettings(
                        List.of(), List.of(ward("estest:ward_twice", ChannelResponse.OVERLAP)), List.of(), List.of())));
        assertTrue(CollisionSettingsTables.write(
                new File(ns, "c/second.es_collision_settings.nbt"),
                new CollisionSettings(
                        List.of(), List.of(ward("estest:ward_twice", ChannelResponse.BLOCK)), List.of(), List.of())));

        assertEquals(3, CollisionSettingsTables.load(root.toFile()));
        assertNotNull(CollisionProfiles.get("estest:ward_gone"));
        assertEquals(
                ChannelResponse.BLOCK,
                CollisionProfiles.get("estest:ward_twice").responses().get("estest:magic"),
                "mymod/c/second is read after mymod/a/first");

        assertTrue(gone.delete());
        assertEquals(2, CollisionSettingsTables.load(root.toFile()));
        assertNull(CollisionProfiles.get("estest:ward_gone"), "the deleted table's profile went with it");
        assertNotNull(CollisionProfiles.get("estest:ward_twice"));
    }

    /** The editor's own declarations are squared by a reload: what it added and the table no longer has goes. */
    @Test
    void aReloadTakesBackWhatTheEditorDeclared() {
        new CollisionSettings(
                        List.of(),
                        List.of(ward("estest:ward_editor", ChannelResponse.BLOCK)),
                        List.of(new CollisionSettings.Redirect("estest:frost_editor_old", CollisionChannels.ATTACK_ID)),
                        List.of(new CollisionSettings.Redirect("estest:ward_editor_old", "estest:ward_editor")))
                .addTo(CollisionSettingsTables.EDITOR);
        assertNotNull(CollisionProfiles.get("estest:ward_editor"));
        assertEquals(CollisionChannels.ATTACK_ID, CollisionChannels.canonical("estest:frost_editor_old"));
        CollisionSettingsTables.reload(); // no game directory here: the walk reads nothing
        assertNull(CollisionProfiles.get("estest:ward_editor"));
        assertEquals("estest:ward_editor_old", CollisionProfiles.canonical("estest:ward_editor_old"));
        assertEquals("estest:frost_editor_old", CollisionChannels.canonical("estest:frost_editor_old"));
    }
}
