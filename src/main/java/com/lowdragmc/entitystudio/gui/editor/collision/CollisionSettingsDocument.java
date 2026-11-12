package com.lowdragmc.entitystudio.gui.editor.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.ChannelRule;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.CollisionSettings;
import com.lowdragmc.entitystudio.core.collision.ResponseTable;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionSettingsTables;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ToggleSelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The editable form of a {@link CollisionSettings}</b> — what the collision settings asset's tab
 * edits: channels, profiles and the redirects of both. Unreal's Project Settings ▸ Collision page
 * (Object Channels, Trace Channels, Preset), as a library asset so that a mod or a pack can carry one.
 *
 * <p>A profile row is drawn as the collider draws its own collision: a type, a switch, and the
 * response grid over every channel — the registered ones and the ones this table adds — so a profile
 * is written exactly the way a volume that uses it will be read.
 *
 * <p>Mutable, unlike the settings it becomes: the rows are edited in place and the settings are built
 * on save ({@link #toSettings}).
 */
public final class CollisionSettingsDocument implements IConfigurable, InputAssetContainer.Written {

    /** Every id field carries one of these — what a scenario finds them by. */
    public static final String CHANNEL_ID_FIELD = "es_collision_settings_channel_id";

    public static final String PROFILE_ID_FIELD = "es_collision_settings_profile_id";
    public static final String PROFILE_TYPE_FIELD = "es_collision_settings_profile_type";
    /** A profile row's grid, as the collider's: {@code es_collision_settings_response_<channel>_<response>}. */
    public static final String RESPONSE_ID = "es_collision_settings_response_";

    /** One channel. */
    public static final class ChannelRow {
        public String id = "";
        public CollisionChannels.Kind kind = CollisionChannels.Kind.OBJECT;
        public ChannelResponse defaultResponse = ChannelResponse.OVERLAP;

        ChannelRow copy() {
            ChannelRow row = new ChannelRow();
            row.id = id;
            row.kind = kind;
            row.defaultResponse = defaultResponse;
            return row;
        }
    }

    /** One profile, its table as one answer per channel it states. */
    public static final class ProfileRow {
        public String id = "";
        public CollisionEnabled enabled = CollisionEnabled.QUERY_ONLY;
        public String objectType = CollisionChannels.HURT_ID;
        /** The rows this profile states; a channel it does not state answers that channel's default. */
        public final Map<String, ChannelResponse> responses = new LinkedHashMap<>();

        @Nullable
        public ChannelResponse fallback;

        public String description = "";

        ProfileRow copy() {
            ProfileRow row = new ProfileRow();
            row.id = id;
            row.enabled = enabled;
            row.objectType = objectType;
            row.responses.putAll(responses);
            row.fallback = fallback;
            row.description = description;
            return row;
        }
    }

    /** One redirect. */
    public static final class RedirectRow {
        public String from = "";
        public String to = "";

        RedirectRow copy() {
            RedirectRow row = new RedirectRow();
            row.from = from;
            row.to = to;
            return row;
        }
    }

    private final List<ChannelRow> channels = new ArrayList<>();
    private final List<ProfileRow> profiles = new ArrayList<>();
    private final List<RedirectRow> channelRedirects = new ArrayList<>();
    private final List<RedirectRow> profileRedirects = new ArrayList<>();

    public CollisionSettingsDocument() {}

    public static CollisionSettingsDocument of(CollisionSettings settings) {
        CollisionSettingsDocument document = new CollisionSettingsDocument();
        for (CollisionSettings.ChannelDef channel : settings.channels()) {
            ChannelRow row = new ChannelRow();
            row.id = channel.id();
            row.kind = channel.kind();
            row.defaultResponse = channel.defaultResponse();
            document.channels.add(row);
        }
        for (CollisionSettings.ProfileDef profile : settings.profiles()) {
            ProfileRow row = new ProfileRow();
            row.id = profile.id();
            row.enabled = profile.enabled();
            row.objectType = profile.objectType();
            for (ChannelRule rule : profile.rules()) {
                if (ResponseTable.ALL_CHANNELS.equals(rule.channel)) {
                    row.fallback = rule.response;
                } else {
                    row.responses.put(rule.channel, rule.response);
                }
            }
            row.description = profile.description();
            document.profiles.add(row);
        }
        for (CollisionSettings.Redirect redirect : settings.channelRedirects()) {
            document.channelRedirects.add(redirectRow(redirect));
        }
        for (CollisionSettings.Redirect redirect : settings.profileRedirects()) {
            document.profileRedirects.add(redirectRow(redirect));
        }
        return document;
    }

    private static RedirectRow redirectRow(CollisionSettings.Redirect redirect) {
        RedirectRow row = new RedirectRow();
        row.from = redirect.from();
        row.to = redirect.to();
        return row;
    }

    /** The settings these rows describe; a row with no id is left out. */
    public CollisionSettings toSettings() {
        List<CollisionSettings.ChannelDef> channelDefs = new ArrayList<>(channels.size());
        for (ChannelRow row : channels) {
            channelDefs.add(new CollisionSettings.ChannelDef(row.id, row.kind, row.defaultResponse));
        }
        List<CollisionSettings.ProfileDef> profileDefs = new ArrayList<>(profiles.size());
        for (ProfileRow row : profiles) {
            List<ChannelRule> rules = new ArrayList<>(row.responses.size() + 1);
            if (row.fallback != null) {
                rules.add(new ChannelRule(ResponseTable.ALL_CHANNELS, row.fallback));
            }
            row.responses.forEach((channel, response) -> rules.add(new ChannelRule(channel, response)));
            profileDefs.add(
                    new CollisionSettings.ProfileDef(row.id, row.enabled, row.objectType, rules, row.description));
        }
        return new CollisionSettings(
                channelDefs, profileDefs, redirects(channelRedirects), redirects(profileRedirects));
    }

    private static List<CollisionSettings.Redirect> redirects(List<RedirectRow> rows) {
        List<CollisionSettings.Redirect> out = new ArrayList<>(rows.size());
        for (RedirectRow row : rows) {
            out.add(new CollisionSettings.Redirect(row.from, row.to));
        }
        return out;
    }

    /**
     * The write has landed: the library is read again, whole, the way a start reads it — so a row
     * deleted from this table, which the write itself could only add around, is gone now rather than
     * at the next start. Unreal reloads every profile when its settings page changes.
     */
    @Override
    public void markSaved() {
        CollisionSettingsTables.reload();
    }

    public CollisionSettingsDocument copy() {
        CollisionSettingsDocument document = new CollisionSettingsDocument();
        channels.forEach(row -> document.channels.add(row.copy()));
        profiles.forEach(row -> document.profiles.add(row.copy()));
        channelRedirects.forEach(row -> document.channelRedirects.add(row.copy()));
        profileRedirects.forEach(row -> document.profileRedirects.add(row.copy()));
        return document;
    }

    public List<ChannelRow> channels() {
        return channels;
    }

    public List<ProfileRow> profiles() {
        return profiles;
    }

    public List<RedirectRow> channelRedirects() {
        return channelRedirects;
    }

    public List<RedirectRow> profileRedirects() {
        return profileRedirects;
    }

    // ---- the tab ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ArrayConfiguratorGroup<ChannelRow> channelRows = new ArrayConfiguratorGroup<>(
                "es.collision_settings.channels", false, () -> channels, this::channelRow, true);
        channelRows.setAddDefault(ChannelRow::new);
        channelRows.setCanAdd(true);
        channelRows.setCanRemove(true);
        channelRows.setCanReorder(true);
        channelRows.setOnUpdate(list -> {
            channels.clear();
            channels.addAll(list);
        });
        channelRows.setTips("es.collision_settings.channels.tips");
        channelRows.addButton.setId("es_collision_settings_channel_add");
        channelRows.removeButton.setId("es_collision_settings_channel_remove");
        father.addConfigurators(channelRows);

        ArrayConfiguratorGroup<ProfileRow> profileRows = new ArrayConfiguratorGroup<>(
                "es.collision_settings.profiles", false, () -> profiles, this::profileRow, true);
        profileRows.setAddDefault(ProfileRow::new);
        profileRows.setCanAdd(true);
        profileRows.setCanRemove(true);
        profileRows.setCanReorder(true);
        profileRows.setOnUpdate(list -> {
            profiles.clear();
            profiles.addAll(list);
        });
        profileRows.setTips("es.collision_settings.profiles.tips");
        profileRows.addButton.setId("es_collision_settings_profile_add");
        profileRows.removeButton.setId("es_collision_settings_profile_remove");
        father.addConfigurators(profileRows);

        father.addConfigurators(redirectRows(
                "es.collision_settings.channel_redirects", channelRedirects, "es_collision_settings_channel_redirect"));
        father.addConfigurators(redirectRows(
                "es.collision_settings.profile_redirects", profileRedirects, "es_collision_settings_profile_redirect"));
    }

    private Configurator channelRow(Supplier<ChannelRow> get, Consumer<ChannelRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(idField(
                "es.collision_settings.channel_id",
                "es.collision_settings.channel_id.tips",
                CHANNEL_ID_FIELD,
                () -> get.get().id,
                text -> {
                    get.get().id = text;
                    set.accept(get.get());
                }));
        SelectorConfigurator<CollisionChannels.Kind> kind = new SelectorConfigurator<>(
                "es.collision_settings.kind",
                () -> get.get().kind,
                value -> {
                    get.get().kind = value == null ? CollisionChannels.Kind.OBJECT : value;
                    set.accept(get.get());
                },
                CollisionChannels.Kind.OBJECT,
                true,
                List.of(CollisionChannels.Kind.values()),
                value -> "es.collision_settings.kind." + value.name().toLowerCase(Locale.ROOT));
        kind.setTips("es.collision_settings.kind.tips");
        row.addConfigurators(kind);
        row.addConfigurators(
                responseRow("es.collision_settings.default_response", () -> get.get().defaultResponse, value -> {
                            get.get().defaultResponse = value;
                            set.accept(get.get());
                        })
                        .setTips("es.collision_settings.default_response.tips"));
        return row;
    }

    private Configurator profileRow(Supplier<ProfileRow> get, Consumer<ProfileRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(idField(
                "es.collision_settings.profile_id",
                "es.collision_settings.profile_id.tips",
                PROFILE_ID_FIELD,
                () -> get.get().id,
                text -> {
                    get.get().id = text;
                    set.accept(get.get());
                }));
        SelectorConfigurator<CollisionEnabled> enabled = new SelectorConfigurator<>(
                "es.collider.collision_enabled",
                () -> get.get().enabled,
                value -> {
                    get.get().enabled = value == null ? CollisionEnabled.QUERY_ONLY : value;
                    set.accept(get.get());
                },
                CollisionEnabled.QUERY_ONLY,
                true,
                List.of(CollisionEnabled.values()),
                ColliderComponent::collisionEnabledLabel);
        enabled.setTips("es.collision_settings.enabled.tips");
        row.addConfigurators(enabled);
        SelectorConfigurator<String> type = new SelectorConfigurator<>(
                "es.collider.object_type",
                () -> get.get().objectType,
                value -> {
                    get.get().objectType = value == null ? "" : value;
                    set.accept(get.get());
                },
                get.get().objectType,
                true,
                objectTypes(get.get().objectType),
                ColliderComponent::channelLabel);
        type.setTips("es.collider.object_type.tips");
        type.setId(PROFILE_TYPE_FIELD);
        // live, as the grid below is: an object channel added to this table a moment ago is a type a
        // profile here may be
        row.addConfigurators(ColliderComponent.liveChoices(type, () -> objectTypes(get.get().objectType)));
        row.addConfigurators(new StringConfigurator(
                        "es.collision_settings.description",
                        () -> get.get().description,
                        text -> {
                            get.get().description = text == null ? "" : text;
                            set.accept(get.get());
                        },
                        "",
                        true)
                .setTips("es.collision_settings.description.tips"));
        row.addConfigurators(ColliderComponent.responseGrid(
                this::allChannels,
                channel -> responseOf(get.get(), channel),
                (channel, value) -> {
                    get.get().responses.put(channel, value);
                    set.accept(get.get());
                },
                RESPONSE_ID));
        return row;
    }

    private static ArrayConfiguratorGroup<RedirectRow> redirectRows(String name, List<RedirectRow> rows, String id) {
        ArrayConfiguratorGroup<RedirectRow> group = new ArrayConfiguratorGroup<>(
                name,
                true,
                () -> rows,
                (get, set) -> {
                    ConfiguratorGroup row = new ConfiguratorGroup("", false);
                    row.addConfigurators(idField(
                            "es.collision_settings.from",
                            "es.collision_settings.from.tips",
                            id + "_from",
                            () -> get.get().from,
                            text -> {
                                get.get().from = text;
                                set.accept(get.get());
                            }));
                    row.addConfigurators(idField(
                            "es.collision_settings.to",
                            "es.collision_settings.to.tips",
                            id + "_to",
                            () -> get.get().to,
                            text -> {
                                get.get().to = text;
                                set.accept(get.get());
                            }));
                    return row;
                },
                true);
        group.setAddDefault(RedirectRow::new);
        group.setCanAdd(true);
        group.setCanRemove(true);
        group.setOnUpdate(list -> {
            rows.clear();
            rows.addAll(list);
        });
        group.setTips(name + ".tips");
        group.addButton.setId(id + "_add");
        group.removeButton.setId(id + "_remove");
        return group;
    }

    /** A channel's default response: the three toggles, labelled as any other row here. */
    private static ToggleSelectorConfigurator<ChannelResponse> responseRow(
            String name, Supplier<ChannelResponse> get, Consumer<ChannelResponse> set) {
        return new ToggleSelectorConfigurator<>(
                name,
                get,
                set,
                ChannelResponse.OVERLAP,
                true,
                List.of(ChannelResponse.values()),
                value -> "es.collision.response." + value.name().toLowerCase(Locale.ROOT),
                value -> new TextTexture("es.collision.response." + value.name().toLowerCase(Locale.ROOT) + ".short"));
    }

    /**
     * What {@code row} answers {@code channel} with, as a volume on it will once this table is declared:
     * its own row for the channel, else its fallback, else the channel's default.
     */
    private ChannelResponse responseOf(ProfileRow row, String channel) {
        ChannelResponse own = row.responses.get(channel);
        if (own != null) {
            return own;
        }
        return row.fallback != null ? row.fallback : defaultOf(channel);
    }

    /**
     * A channel's default, as it will be once this table is declared: this table's word for a channel
     * it declares — a table's declaration moves a table's channel ({@link CollisionChannels#register}) —
     * unless Java claimed it, whose word stands; otherwise what is registered.
     *
     * <p>⚠️ Not simply the registered default: a channel typed into this table a moment ago is
     * registered by nothing yet, and its cells would read Ignore until the save and flip then.
     */
    private ChannelResponse defaultOf(String channel) {
        CollisionChannels.Channel registered = CollisionChannels.channel(channel);
        if (registered == null || !CollisionChannels.JAVA.equals(registered.source())) {
            for (ChannelRow row : channels) {
                if (row.id.equals(channel)) {
                    return row.defaultResponse;
                }
            }
        }
        return CollisionChannels.defaultResponse(channel);
    }

    /**
     * The object channels a profile here may be: the registered ones, the ones this table adds, and the
     * one it is — a type nothing declares any more is kept and shown rather than rewritten.
     */
    private List<String> objectTypes(String current) {
        List<String> out = new ArrayList<>(CollisionChannels.ids(CollisionChannels.Kind.OBJECT));
        for (ChannelRow row : channels) {
            if (row.kind == CollisionChannels.Kind.OBJECT && !row.id.isBlank() && !out.contains(row.id)) {
                out.add(row.id);
            }
        }
        if (!out.contains(current)) {
            out.add(current);
        }
        return out;
    }

    /** Every channel a profile here answers: the registered ones as a collider lists them, then this table's. */
    private List<String> allChannels() {
        List<String> out = ColliderComponent.registeredChannels();
        for (ChannelRow row : channels) {
            if (!row.id.isBlank() && !out.contains(row.id)) {
                out.add(row.id);
            }
        }
        return out;
    }

    /**
     * A field an id is <b>written into</b> — {@code namespace:path}, validated as it is typed, the way
     * the tag table's name field is.
     */
    private static StringConfigurator idField(
            String name, String tip, String id, Supplier<String> get, Consumer<String> set) {
        StringConfigurator field =
                new StringConfigurator(name, get, text -> set.accept(text == null ? "" : text.trim()), "", true);
        field.setTextValidator(CollisionSettingsDocument::isTypeable);
        field.setTips(tip);
        field.setId(id);
        return field;
    }

    /** Lower case letters, digits and {@code _ - . / :} — a resource location on its way to being typed. */
    private static boolean isTypeable(@Nullable String text) {
        if (text == null) {
            return true;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean ok = c >= 'a' && c <= 'z'
                    || c >= '0' && c <= '9'
                    || c == '_'
                    || c == '-'
                    || c == '.'
                    || c == '/'
                    || c == ':';
            if (!ok) {
                return false;
            }
        }
        return text.indexOf(':') == text.lastIndexOf(':');
    }
}
