package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.ChannelRule;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.CollisionSettings;
import com.lowdragmc.entitystudio.core.collision.ResponseTable;
import com.lowdragmc.entitystudio.gui.editor.collision.CollisionSettingsDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.CollisionSettingsResource;
import com.lowdragmc.entitystudio.gui.editor.resource.RegistryBuiltinProvider;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A project's own channels and profiles, written in a tab and picked on a collider</b> (doc 41
 * §3.6): a collision settings table opens in its own editor, a channel and a profile added there and
 * saved are declared the moment the save lands, a profile deleted and saved is gone at once, and a
 * collider's Inspector that was already open follows — preset, object type and a grid row — without
 * the object being picked again. Then the built-in table: what Java declared, listed beside the
 * tables and opened read-only.
 *
 * <p>Every step presses the real control and then reads the <b>registries</b>, because a tab that
 * saves a file nothing declares, or a dropdown that shows a profile the volume cannot be put on, is
 * the failure worth catching. The declaring rules themselves are {@code CollisionSettingsTablesTest}'s;
 * this is whether the editor reaches them.
 *
 * <p>⚠️ What it declares stays declared for the rest of the run — a table's channels cannot be taken
 * back ({@link CollisionSettings#applyTo}) — so every id is {@code uitest:}, and nothing another
 * scenario reads is changed: a trace channel whose default is Ignore, an object channel nothing is,
 * and profiles nothing is on.
 */
@LDLRegisterClient(name = "es_collision_settings_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class CollisionSettingsEditorScenario implements UIScenario {

    private static final String TABLE_NAME = "ScenarioCollision";
    private static final String TABLE_PATH = "es.collision_settings.table_path";
    private static final String PRESET_ROW = "es.collision_settings.preset_row";
    private static final String SUBJECT = "Subject";

    /** Declared by the table the scenario writes: a trace channel nothing answers unless it says so. */
    private static final String MAGIC = "uitest:magic";
    /** ...and a profile that blocks it. */
    private static final String WARD = "uitest:ward";
    /** Typed into the tab: an object channel... */
    private static final String FROST = "uitest:frost";
    /** ...and a profile, one cell of whose grid is pressed. */
    private static final String ADDED = "uitest:ward_added";
    /** Registered from Java after the library listed the Java table. */
    private static final String LATE = "uitest:late";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "collision").guiScale(2).scenarioTimeoutMs(150_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(400).step("write a collision settings table into the project", ctx -> {
            ctx.require("no earlier run left its profile declared", CollisionProfiles.get(ADDED) == null);
            IResourceProvider<CollisionSettingsDocument> tables = EsUiTest.fileProvider(CollisionSettingsResource.INSTANCE);
            ctx.require("the project has a writable collision settings library", tables != null);
            IResourcePath path = tables.createSubPath(TABLE_NAME);
            tables.addResource(path, CollisionSettingsDocument.of(new CollisionSettings(
                    List.of(new CollisionSettings.ChannelDef(MAGIC, CollisionChannels.Kind.TRACE, ChannelResponse.IGNORE)),
                    List.of(new CollisionSettings.ProfileDef(WARD, CollisionEnabled.QUERY_ONLY, CollisionChannels.HURT_ID,
                            List.of(new ChannelRule(ResponseTable.ALL_CHANNELS, ChannelResponse.IGNORE),
                                    new ChannelRule(MAGIC, ChannelResponse.BLOCK)),
                            "the scenario's ward")),
                    List.of(), List.of())));
            ctx.put(TABLE_PATH, path);
        });

        // ---- 0. a collider, its Inspector open before anything is added ----
        s.group("a collider is on show before the table is edited", g -> {
            g.step("an object with a collider, selected", ctx -> {
                        ESObject root = EsUiTest.editor(ctx).prefabRoot();
                        ctx.require("the project has a root", root != null);
                        ESObject subject = new ESObject(SUBJECT);
                        subject.addComponent(new ColliderComponent());
                        root.addChild(subject);
                        EsUiTest.editor(ctx).onObjectSelected(subject);
                    })
                    .settleMs(500)
                    .awaitElement("#es_component_label_" + ColliderComponent.TYPE)
                    // ⚠️ Unfolded: a folded group's rows are not displayed, and what is not displayed
                    // does not tick — the choices would be fresh the moment it is opened, and this
                    // scenario would be reading a list nothing had a chance to refresh.
                    .click("#es_component_label_" + ColliderComponent.TYPE)
                    .settleMs(300);
            g.timeoutMs(5_000).waitUntil("the preset row is on show", ctx -> shown(presetRow(ctx)))
                    .step("remember the row", ctx -> ctx.put(PRESET_ROW, presetRow(ctx)))
                    .check("it offers the table's profile, which the fixture's write declared", ctx -> {
                        List<String> offered = candidates(presetRow(ctx));
                        ctx.log("offered " + offered);
                        return offered.contains(WARD) && !offered.contains(ADDED);
                    })
                    .check("and its grid has the table's channel", ctx ->
                            ctx.count("#es_collider_response_" + ColliderComponent.channelPath(MAGIC)) == 1)
                    .check("but not the one about to be typed", ctx ->
                            ctx.count("#es_collider_response_" + ColliderComponent.channelPath(FROST)) == 0);
        });

        // ---- 1. the table opens in a tab ----
        s.group("a settings table opens in its own tab and declares what it holds", g -> {
            g.step("open it through the container's edit flow", ctx ->
                            EsUiTest.openByRef(ctx, CollisionSettingsResource.INSTANCE,
                                    ctx.<IResourcePath>get(TABLE_PATH).getPathWithType()))
                    .settleMs(500)
                    .check("an editor tab opened for it", ctx -> view(ctx) != null)
                    .check("editing a copy, not the library's object", ctx -> view(ctx).working() != stored(ctx))
                    .check("with the table's rows", ctx -> working(ctx).channels().size() == 1
                            && working(ctx).profiles().size() == 1
                            && working(ctx).profiles().getFirst().id.equals(WARD))
                    .check("and writing it declared the channel", ctx -> {
                        CollisionChannels.Channel magic = CollisionChannels.channel(MAGIC);
                        return magic != null && magic.kind() == CollisionChannels.Kind.TRACE;
                    })
                    .check("and the profile, which blocks it and ignores the rest", ctx -> {
                        CollisionProfile ward = CollisionProfiles.get(WARD);
                        return ward != null && ward.responses().get(MAGIC) == ChannelResponse.BLOCK
                                && ward.responses().get(CollisionChannels.ATTACK_ID) == ChannelResponse.IGNORE;
                    })
                    .check("the profile's row draws that: Block pressed on the table's own channel", ctx ->
                            pressed(ctx, cell(MAGIC, ChannelResponse.BLOCK)))
                    .screenshot("99_collision_settings_editor");
        });

        // ---- 2. a channel typed into the tab is a row of every profile before it is saved ----
        s.group("a channel added in the tab joins every profile's grid at once", g -> {
            EsUiTest.clickPoint(g, "press the channels' +", EsUiTest.at("#es_collision_settings_channel_add"));
            g.settleMs(400)
                    .check("a second channel row appeared", ctx -> working(ctx).channels().size() == 2)
                    .step("type its id", ctx -> {
                        List<StringConfigurator> fields = idFields(view(ctx), CollisionSettingsDocument.CHANNEL_ID_FIELD);
                        ctx.require("two channel id fields, one per row", fields.size() == 2);
                        fields.getLast().textField.setText(FROST, true);
                    })
                    .settleMs(300)
                    .check("the row holds it, an object channel", ctx -> FROST.equals(working(ctx).channels().get(1).id)
                            && working(ctx).channels().get(1).kind == CollisionChannels.Kind.OBJECT)
                    .check("the profile's grid grew its row", ctx -> ctx.count(cell(FROST, ChannelResponse.OVERLAP)) == 1)
                    .check("and the profile may be one", ctx -> {
                        List<String> types = candidates(profileType(ctx, 0));
                        ctx.log("types offered " + types);
                        return types.contains(FROST);
                    })
                    .check("while nothing is declared until it is saved", ctx -> CollisionChannels.channel(FROST) == null);
        });

        // ---- 3. a profile added, one cell pressed, saved ----
        s.group("a profile added through the tab is declared on save", g -> {
            EsUiTest.clickPoint(g, "press the profiles' +", EsUiTest.at("#es_collision_settings_profile_add"));
            g.settleMs(400)
                    .check("a second profile row appeared", ctx -> working(ctx).profiles().size() == 2)
                    .step("type its id", ctx -> {
                        List<StringConfigurator> fields = idFields(view(ctx), CollisionSettingsDocument.PROFILE_ID_FIELD);
                        ctx.require("two profile id fields, one per row", fields.size() == 2);
                        fields.getLast().textField.setText(ADDED, true);
                    })
                    .settleMs(300)
                    .check("the row holds it", ctx -> ADDED.equals(working(ctx).profiles().get(1).id))
                    .check("and its grid has the typed channel too", ctx -> ctx.count(cell(FROST, ChannelResponse.OVERLAP)) == 2)
                    .check("reading magic's default, Ignore, until pressed", ctx ->
                            working(ctx).profiles().get(1).responses.isEmpty() && lastPressed(ctx, cell(MAGIC, ChannelResponse.IGNORE)))
                    // ⚠️ The typed channel's default is the one its row says, before anything declares
                    // it: read from the registry it would be Ignore now and Overlap after the save.
                    .check("and frost's default as its row says, Overlap, though nothing declared it yet", ctx ->
                            lastPressed(ctx, cell(FROST, ChannelResponse.OVERLAP)))
                    .step("bring the new row's magic cell on screen", ctx -> {
                        UIElement toggle = last(ctx, cell(MAGIC, ChannelResponse.OVERLAP));
                        ctx.require("the new row has a magic row", toggle != null);
                        ctx.require("and it is in a scroller", scrollToShow(toggle));
                    })
                    .settleMs(200);
            pressLast(g, "press Overlap on the new row's magic row", cell(MAGIC, ChannelResponse.OVERLAP));
            g.settleMs(300)
                    .check("the new profile overlaps magic", ctx ->
                            working(ctx).profiles().get(1).responses.get(MAGIC) == ChannelResponse.OVERLAP)
                    .check("the ward still blocks it", ctx ->
                            working(ctx).profiles().get(0).responses.get(MAGIC) == ChannelResponse.BLOCK)
                    .settleMs(300)
                    .check("and the grid shows it a few frames on, not snapped back", ctx ->
                            lastPressed(ctx, cell(MAGIC, ChannelResponse.OVERLAP))
                                    && working(ctx).profiles().get(1).responses.get(MAGIC) == ChannelResponse.OVERLAP)
                    .check("the tab is dirty", ctx -> view(ctx).isDirty())
                    .check("and nothing is declared yet", ctx -> CollisionProfiles.get(ADDED) == null)
                    .screenshot("98_collision_settings_added");
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(600)
                    .check("the tab is clean", ctx -> !view(ctx).isDirty())
                    .check("the library holds both channels and both profiles", ctx ->
                            stored(ctx).channels().size() == 2 && stored(ctx).profiles().size() == 2)
                    .check("the channel is declared, an object channel", ctx -> {
                        CollisionChannels.Channel frost = CollisionChannels.channel(FROST);
                        return frost != null && frost.kind() == CollisionChannels.Kind.OBJECT;
                    })
                    .check("and the profile, with the pressed cell and a hurt box's type", ctx -> {
                        CollisionProfile added = CollisionProfiles.get(ADDED);
                        ctx.log("declared " + (added == null ? "nothing" : added.id() + " " + added.responses()));
                        return added != null && added.responses().get(MAGIC) == ChannelResponse.OVERLAP
                                && CollisionChannels.HURT_ID.equals(added.objectType());
                    })
                    .check("as the project's, not Java's", ctx -> !CollisionProfiles.isJavaDefined(ADDED))
                    .check("with frost's cell as it was drawn", ctx ->
                            CollisionProfiles.get(ADDED).responses().get(FROST) == ChannelResponse.OVERLAP);
        });

        // ---- 3b. a profile deleted and saved is gone now, not at the next start ----
        s.group("a profile removed from the tab is gone once saved", g -> {
            g.step("bring the ward's row on screen", ctx -> {
                        List<StringConfigurator> fields = idFields(view(ctx), CollisionSettingsDocument.PROFILE_ID_FIELD);
                        ctx.require("two profile id fields", fields.size() == 2);
                        ctx.require("in a scroller", scrollToShow(fields.getFirst()));
                    })
                    .settleMs(200);
            // a row is selected by a press anywhere on it; its name is the one place that is not a control
            pressAt(g, "select the ward's row", ctx -> idFields(view(ctx), CollisionSettingsDocument.PROFILE_ID_FIELD)
                    .getFirst().label);
            g.settleMs(200)
                    .check("the row is selected: the list offers its -", ctx ->
                            shown(ctx.el("#es_collision_settings_profile_remove").element()))
                    // ⚠️ The - sits under the LAST row, a whole profile below the one just selected, so
                    // it is past the bottom of the tab; a press aimed at it there reaches nothing
                    .step("bring the - on screen", ctx -> ctx.require("it is in a scroller",
                            scrollToShow(ctx.el("#es_collision_settings_profile_remove").element())))
                    .settleMs(200);
            EsUiTest.clickPoint(g, "press the profiles' -", EsUiTest.at("#es_collision_settings_profile_remove"));
            g.settleMs(300)
                    .check("one profile row is left, the added one", ctx -> working(ctx).profiles().size() == 1
                            && ADDED.equals(working(ctx).profiles().getFirst().id))
                    .check("while the ward is still declared", ctx -> CollisionProfiles.get(WARD) != null);
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(600)
                    .check("the library's table has one profile", ctx -> stored(ctx).profiles().size() == 1)
                    // ⚠️⚠️ What the write alone cannot do: it only ever adds (it cannot tell this table's
                    // rows from another's), so the ward would stay offered until a restart without the
                    // read of the whole library a Save ends with.
                    .check("and the ward is no longer declared", ctx -> CollisionProfiles.get(WARD) == null)
                    .check("while the added profile is, read back from the file", ctx -> {
                        CollisionProfile added = CollisionProfiles.get(ADDED);
                        return added != null && added.responses().get(MAGIC) == ChannelResponse.OVERLAP;
                    })
                    .check("and so are both channels, which a read cannot take back", ctx ->
                            CollisionChannels.channel(MAGIC) != null && CollisionChannels.channel(FROST) != null)
                    .step("close the tab", ctx -> view(ctx).removeSelf());
        });

        // ---- 4. the Inspector that was open all along ----
        s.group("the collider's open Inspector offers what was saved", g -> {
            g.timeoutMs(5_000).waitUntil("the preset dropdown offers the saved profile", ctx ->
                            candidates(presetRow(ctx)).contains(ADDED))
                    // ⚠️ The same row, not a rebuilt one: a pane built again would offer it too, and
                    // would say nothing about a pane the author already has open.
                    .check("on the same row the Inspector showed before the save", ctx ->
                            presetRow(ctx) == ctx.get(PRESET_ROW))
                    .check("and no longer the deleted one", ctx -> !candidates(presetRow(ctx)).contains(WARD))
                    .check("labelled with its id, not a lang key nobody wrote", ctx -> {
                        List<String> labels = labels(presetRow(ctx));
                        ctx.log("the dropdown says " + labels);
                        return labels.contains(ADDED) && !labels.contains("es.collision.preset.ward_added");
                    })
                    .check("the object type dropdown offers the saved channel", ctx ->
                            candidates(objectTypeRow(ctx)).contains(FROST))
                    .check("and the grid has its row", ctx ->
                            ctx.count("#es_collider_response_" + ColliderComponent.channelPath(FROST)) == 1)
                    .check("answering the channel's default, as a volume that never mentions it does", ctx ->
                            collider(ctx).responseTo(FROST) == ChannelResponse.OVERLAP
                                    && pressed(ctx, "#es_collider_response_" + ColliderComponent.channelPath(FROST) + "_overlap"))
                    .screenshot("97_collider_offers_the_table");
        });

        // ---- 5. what Java declared is a table too ----
        s.group("what Java declared is listed as a built-in table and opens read-only", g -> {
            g.step("show the built-in tables", ctx -> ctx.require("the panel has a tab for the tables",
                            EsUiTest.openResourceType(ctx, CollisionSettingsResource.INSTANCE, registered())))
                    .settleMs(500)
                    .waitUntil("the Java table is in the grid", ctx ->
                            EsAssetGrid.hasCell(ctx, CollisionSettingsResource.INSTANCE, CollisionSettingsResource.JAVA_TABLE))
                    // ⚠️ A mod registers whenever it likes — from a command, a late event — long after
                    // the panel listed the table, and the table's one id never changes: a provider that
                    // re-listed only on a new id would go on showing what Java had said before.
                    .step("a mod registers a profile from Java, late", ctx -> CollisionProfiles.register(
                            new CollisionProfile(LATE, CollisionEnabled.QUERY_ONLY, CollisionChannels.HURT_ID,
                                    ResponseTable.all(ChannelResponse.IGNORE), "")))
                    .settleMs(300);
            EsAssetGrid.doubleClickCell(g, "double-click it", CollisionSettingsResource.INSTANCE,
                    CollisionSettingsResource.JAVA_TABLE);
            g.settleMs(500)
                    .check("it opened, read-only", ctx -> view(ctx) != null && !view(ctx).isWritable())
                    .check("holding the shipped presets and channels, and the late one", ctx -> {
                        List<String> profiles = working(ctx).profiles().stream().map(row -> row.id).toList();
                        List<String> channels = working(ctx).channels().stream().map(row -> row.id).toList();
                        ctx.log("profiles " + profiles + ", channels " + channels);
                        return profiles.contains(CollisionProfiles.HURT_BOX) && profiles.contains(CollisionProfiles.TRIGGER)
                                && profiles.contains(LATE) && channels.contains(CollisionChannels.ATTACK_ID);
                    })
                    .check("and not the project's", ctx -> working(ctx).profiles().stream()
                            .noneMatch(row -> row.id.equals(WARD) || row.id.equals(ADDED)))
                    .check("with Create Editable Copy offered", ctx -> ctx.count("#es_input_make_copy") == 1)
                    .screenshot("96_collision_settings_java")
                    .step("close the tab", ctx -> view(ctx).removeSelf());
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's table back out", ctx -> {
            var tables = EsUiTest.fileProvider(CollisionSettingsResource.INSTANCE);
            if (tables != null && ctx.get(TABLE_PATH) != null) {
                tables.removeResource(ctx.get(TABLE_PATH));
            }
        });
    }

    // ---- reading ----

    @Nullable
    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> tab && tab.working() instanceof CollisionSettingsDocument) {
                return tab;
            }
        }
        return null;
    }

    private static CollisionSettingsDocument working(TestContext ctx) {
        return (CollisionSettingsDocument) view(ctx).working();
    }

    private static CollisionSettingsDocument stored(TestContext ctx) {
        return EsUiTest.fileProvider(CollisionSettingsResource.INSTANCE).getResource(ctx.<IResourcePath>get(TABLE_PATH));
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static IResourceProvider<CollisionSettingsDocument> registered() {
        for (var providers : CollisionSettingsResource.INSTANCE.getResourceInstance().getBuiltinProviders().values()) {
            for (var candidate : providers) {
                if (candidate instanceof RegistryBuiltinProvider<?>) {
                    return (IResourceProvider<CollisionSettingsDocument>) candidate;
                }
            }
        }
        return null;
    }

    @Nullable
    private static ColliderComponent collider(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        ESObject subject = root == null ? null : root.findByName(SUBJECT);
        if (subject == null) {
            return null;
        }
        for (ESComponent component : subject.components()) {
            if (component instanceof ColliderComponent volume) {
                return volume;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<String> presetRow(TestContext ctx) {
        return (SelectorConfigurator<String>) ctx.el("#es_collider_preset").element();
    }

    /** The collider's object type row: the selector in the collision fold offering object channels. */
    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<String> objectTypeRow(TestContext ctx) {
        UIElement fold = presetRow(ctx).getParent();
        for (SelectorConfigurator<?> row : EsAssetGrid.allOfType(fold, SelectorConfigurator.class)) {
            if (row != presetRow(ctx) && row.selector.getCandidates().contains(CollisionChannels.HURT_ID)) {
                return (SelectorConfigurator<String>) row;
            }
        }
        throw new IllegalStateException("the collision fold has no object type row");
    }

    @SuppressWarnings("unchecked")
    private static SelectorConfigurator<String> profileType(TestContext ctx, int index) {
        return (SelectorConfigurator<String>) ctx.all("#" + CollisionSettingsDocument.PROFILE_TYPE_FIELD).get(index).element();
    }

    private static List<String> candidates(SelectorConfigurator<?> row) {
        List<String> out = new ArrayList<>();
        for (Object candidate : row.selector.getCandidates()) {
            out.add(String.valueOf(candidate));
        }
        return out;
    }

    /** What the dropdown's items read — built with the candidates, open or not. */
    private static List<String> labels(SelectorConfigurator<?> row) {
        List<String> out = new ArrayList<>();
        for (TextElement label : EsAssetGrid.allOfType(row.selector.dialog, TextElement.class)) {
            out.add(label.getText().getString());
        }
        return out;
    }

    /** A profile row's cell, as the settings tab addresses it. */
    private static String cell(String channel, ChannelResponse response) {
        return "#" + CollisionSettingsDocument.RESPONSE_ID + ColliderComponent.channelPath(channel) + "_"
                + response.name().toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean pressed(TestContext ctx, String selector) {
        return ctx.all(selector).size() >= 1 && ctx.all(selector).getFirst().element() instanceof Toggle on && on.isOn();
    }

    private static boolean lastPressed(TestContext ctx, String selector) {
        return last(ctx, selector) instanceof Toggle on && on.isOn();
    }

    @Nullable
    private static UIElement last(TestContext ctx, String selector) {
        var all = ctx.all(selector);
        return all.isEmpty() ? null : all.getLast().element();
    }

    /** The id fields of one kind of row, in row order. */
    private static List<StringConfigurator> idFields(@Nullable UIElement root, String id) {
        List<StringConfigurator> found = new ArrayList<>();
        if (root != null) {
            for (UIElement element : EsUiTest.descendantsWithIdPrefix(root, id)) {
                if (element instanceof StringConfigurator field && id.equals(field.getId())) {
                    found.add(field);
                }
            }
        }
        return found;
    }

    /** Displayed, and so is every ancestor — what a tick reaches. */
    private static boolean shown(@Nullable UIElement element) {
        for (UIElement up = element; up != null; up = up.getParent()) {
            if (!up.isDisplayed()) {
                return false;
            }
        }
        return element != null;
    }

    /**
     * Scrolls the nearest scroller so {@code target} is in the middle of it — a row deep inside a tall
     * item, which {@code scrollToChild} (the item's top) would leave below the bottom edge.
     */
    private static boolean scrollToShow(UIElement target) {
        for (UIElement up = target.getParent(); up != null; up = up.getParent()) {
            if (up instanceof ScrollerView scroller) {
                float range = scroller.getContainerHeight() - scroller.viewPort.getContentHeight();
                if (range <= 0) {
                    return true;
                }
                float offset = target.getPositionY() - scroller.viewContainer.getPositionY();
                float wanted = offset - scroller.viewPort.getContentHeight() / 2f;
                scroller.verticalScroller.setNormalizedValue(Math.max(0f, Math.min(1f, wanted / range)));
                return true;
            }
        }
        return false;
    }

    /** A press and release on {@code target}'s centre, on frames of their own. */
    private static void pressAt(ScenarioBuilder s, String label, java.util.function.Function<TestContext, UIElement> target) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            UIElement element = target.apply(ctx);
            at[0] = element.getPositionX() + element.getSizeWidth() / 2f;
            at[1] = element.getPositionY() + element.getSizeHeight() / 2f;
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT));
        s.step(label + " :release", ctx -> ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT));
    }

    /** The last element a selector finds, pressed and released on frames of their own, as a toggle wants. */
    private static void pressLast(ScenarioBuilder s, String label, String selector) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            UIElement target = last(ctx, selector);
            ctx.require("there is a " + selector, target != null);
            at[0] = target.getPositionX() + target.getSizeWidth() / 2f;
            at[1] = target.getPositionY() + target.getSizeHeight() / 2f;
            ctx.log(selector + " at " + at[0] + ", " + at[1]);
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT));
        s.step(label + " :release", ctx -> ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT));
    }
}
