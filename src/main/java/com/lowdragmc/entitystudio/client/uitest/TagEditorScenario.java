package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagContainerConfigurator;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemLibraryPanel;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>The tag vocabulary is edited in a tab and picked in a row.</b>
 *
 * <p>A tag table asset opens in its own editor (the same document shape the input assets use), a
 * tag added to it and saved is registered — pickable — the moment the library re-reads the file,
 * and the picker offers what is registered plus whatever well-formed name the author types, so a
 * tag can be used before it is declared. Then a montage's Tags row: rows of pickers, one added
 * through the row's own button and set through the picker, landing in the document as a tag.
 *
 * <p>The picker's answer to a word is asked of {@code GameplayTagConfigurator.search}; the montage row's picker is
 * driven with the mouse and the keyboard — opened by a click, searched, a row double-clicked, None chosen.
 */
@LDLRegisterClient(
        name = "es_tag_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class TagEditorScenario implements UIScenario {

    private static final String TABLE_NAME = "ScenarioTags";
    private static final String TABLE_RENAMED = "ScenarioTagsRenamed";
    private static final String MONTAGE_NAME = "ScenarioTagged";
    private static final String TABLE_PATH = "es.tags.table_path";
    /** Declared by the table the scenario writes. */
    private static final GameplayTag DECLARED = GameplayTag.of("scenario.window");
    /** A name no table declares, typed into the picker's name field. */
    private static final GameplayTag BY_HAND = GameplayTag.of("scenario.typed_by_hand");
    /** Added through the tab and saved. */
    private static final GameplayTag ADDED = GameplayTag.of("scenario.added");
    /** Never declared anywhere: the picker still offers it once typed. */
    private static final GameplayTag TYPED = GameplayTag.of("scenario.typed.later");

    private static final String CODE_TAG = "scenario.from_code";
    private static final String CODE_SOURCE = "estest_mod";

    /** What {@link #ADDED} is renamed to, so the rename has to leave a redirect behind. */
    private static final GameplayTag RENAMED = GameplayTag.of("scenario.renamed");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "tags")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(400).step("write a tag table into the project", ctx -> {
            GameplayTags.resetForTests();
            EsGameplayTags.bootstrap();
            IResourceProvider<TagTableDocument> tables = EsUiTest.fileProvider(TagTableResource.INSTANCE);
            ctx.require("the project has a writable tag table library", tables != null);
            IResourcePath path = tables.createSubPath(TABLE_NAME);
            tables.addResource(
                    path,
                    TagTableDocument.of(new GameplayTagTable(
                            List.of(new GameplayTagTable.Entry(DECLARED.name(), "the scenario's window")), List.of())));
            ctx.put(TABLE_PATH, path);
        });
        // a mod declaring a tag in code: the registered folder lists it, under the mod, read-only
        s.step("a tag declared in code", ctx -> GameplayTags.define(CODE_TAG, "from code", CODE_SOURCE));
        s.check("the registered folder holds the tags code declares, as a read-only table", ctx -> {
            for (var providers : TagTableResource.INSTANCE
                    .getResourceInstance()
                    .getBuiltinProviders()
                    .values()) {
                for (var provider : providers) {
                    if (provider instanceof BuiltinResourceProvider<TagTableDocument> folder
                            && RegistryRefs.FOLDER.equals(folder.getName())) {
                        folder.checkAndUpdateResourceProvider();
                        IResourcePath mod = folder.createSubPath(CODE_SOURCE);
                        TagTableDocument table = folder.getResource(mod);
                        ctx.log("registered table: "
                                + (table == null ? null : table.rows().size() + " rows"));
                        return table != null
                                && !folder.canEdit(mod)
                                && table.rows().stream().anyMatch(row -> row.name.equals(CODE_TAG));
                    }
                }
            }
            return false;
        });

        // ---- 1. the table opens in a tab and its tags are registered ----
        s.group("a tag table opens in its own editor and declares its tags", g -> {
            g.step(
                            "open it through the container's edit flow",
                            ctx -> EsUiTest.openByRef(
                                    ctx,
                                    TagTableResource.INSTANCE,
                                    ctx.<IResourcePath>get(TABLE_PATH).getPathWithType()))
                    .settleMs(500)
                    .check("an editor tab opened for it", ctx -> view(ctx) != null)
                    .check("editing a copy, not the library's object", ctx -> {
                        Object stored = EsUiTest.fileProvider(TagTableResource.INSTANCE)
                                .getResource(ctx.<IResourcePath>get(TABLE_PATH));
                        return view(ctx).working() != stored;
                    })
                    .check(
                            "with the declared row in it",
                            ctx -> working(ctx).rows().size() == 1
                                    && working(ctx).rows().getFirst().name.equals(DECLARED.name()))
                    // ⚠️⚠️ The field a tag is DECLARED in is a text box, not a picker. It was a
                    // picker for a while — the widget for referring to a tag that exists, in the one
                    // place whose job is to create one. Unreal's SAddNewGameplayTagWidget is an
                    // SEditableTextBox hinted X.Y.Z; its picker never appears on this page.
                    .check("and the name is typed, not picked", ctx -> {
                        int pickers = pickers(view(ctx)).size();
                        ctx.log("pickers on the declaration rows: " + pickers);
                        return pickers == 0;
                    })
                    // ⚠️ Reading the file into the library is what declares its tags — the same
                    // path the runtime takes at startup, so an author opening the project sees the
                    // vocabulary without restarting anything.
                    .check("and the library's read of it registered the tag", ctx -> DECLARED.isRegistered())
                    .check("whose comment the picker can show", ctx -> "the scenario's window"
                            .equals(DECLARED.comment()))
                    .check("and its tab is named after it", ctx -> {
                        String tab = EsUiTest.tabText(ctx, view(ctx));
                        ctx.log("tab: '" + tab + "'");
                        return tab.equals(TABLE_NAME);
                    })
                    .screenshot("99_tag_table_editor");
        });

        // ---- 1b. ⚠️ renamed while it is open, the tab goes with it — its title and where its Save writes ----
        // It did neither: the tab kept the old name, and Save (group 3) found nothing there and stayed dirty
        s.group("renaming the open table carries its tab along", g -> {
            g.step(
                            "show the library's own tables in the resource panel",
                            ctx -> ctx.require(
                                    "the tag table panel opened on the file provider",
                                    EsUiTest.openResourceType(
                                            ctx,
                                            TagTableResource.INSTANCE,
                                            EsUiTest.fileProvider(TagTableResource.INSTANCE))))
                    .settleMs(500)
                    .step("rename it through the panel", ctx -> {
                        var panel = EsUiTest.providerContainer(
                                ctx, TagTableResource.INSTANCE, EsUiTest.fileProvider(TagTableResource.INSTANCE));
                        ctx.require("the tag table panel is on screen", panel != null);
                        IResourcePath renamed = panel.renameResourceTo(ctx.get(TABLE_PATH), TABLE_RENAMED);
                        ctx.require("the rename went through", renamed != null);
                        ctx.put(TABLE_PATH, renamed);
                    })
                    .settleMs(300)
                    .check("the tab says the new name", ctx -> {
                        String tab = EsUiTest.tabText(ctx, view(ctx));
                        ctx.log("tab: '" + tab + "'");
                        return tab.equals(TABLE_RENAMED);
                    })
                    // ⚠️ the undo and the redo move the file too, and went round the hook the rename tells the tab by
                    .step(
                            "undo the rename",
                            ctx -> EsUiTest.editor(ctx).historyView.undo())
                    .settleMs(300)
                    .check("the tab goes back to the old name", ctx -> {
                        String tab = EsUiTest.tabText(ctx, view(ctx));
                        ctx.log("tab: '" + tab + "'");
                        return tab.equals(TABLE_NAME);
                    })
                    .step("and redo it", ctx -> EsUiTest.editor(ctx).historyView.redo())
                    .settleMs(300)
                    .check("the tab follows it again", ctx -> {
                        String tab = EsUiTest.tabText(ctx, view(ctx));
                        ctx.log("tab: '" + tab + "'");
                        return tab.equals(TABLE_RENAMED);
                    });
        });

        // ---- 2. the picker offers registered tags, their parents, and what is typed ----
        s.group("the picker answers a search with registered tags and the typed name", g -> {
            g.check("'scenario' finds the declared tag and its root", ctx -> {
                        List<String> hits = pickerSearch(ctx, "scenario");
                        ctx.log("searching 'scenario' found " + hits);
                        return hits.contains(DECLARED.name()) && hits.contains("scenario");
                    })
                    .check("the framework's own roots are there too", ctx -> pickerSearch(ctx, "state")
                            .contains("state"))
                    .check("a well-formed name nobody declared is offered as itself", ctx -> {
                        List<String> hits = pickerSearch(ctx, TYPED.name());
                        ctx.log("searching '" + TYPED + "' found " + hits);
                        return hits.contains(TYPED.name()) && !TYPED.isRegistered();
                    })
                    .check("and a malformed one is not", ctx -> pickerSearch(ctx, "bad..name")
                            .isEmpty());
        });

        // ---- 3. add a row, pick a tag, save: registered ----
        s.group("a tag added through the tab is registered on save", g -> {
            EsUiTest.clickPoint(g, "press the table's +", EsUiTest.at("#es_tag_table_add"));
            g.settleMs(400)
                    .check("a second row appeared", ctx -> working(ctx).rows().size() == 2)
                    .step("type the new tag into the new row", ctx -> {
                        List<StringConfigurator> fields = nameFields(view(ctx));
                        ctx.require("two name fields, one per row", fields.size() >= 2);
                        fields.get(fields.size() - 1).textField.setText(ADDED.name(), true);
                    })
                    .settleMs(300)
                    .check(
                            "the row holds it",
                            ctx -> working(ctx).rows().get(1).name.equals(ADDED.name()))
                    .check("and the tab is dirty", ctx -> view(ctx).isDirty())
                    .check(
                            "while the library still has one entry",
                            ctx -> EsUiTest.fileProvider(TagTableResource.INSTANCE)
                                            .getResource(ctx.<IResourcePath>get(TABLE_PATH))
                                            .rows()
                                            .size()
                                    == 1)
                    .check("and the tag is not registered yet", ctx -> !ADDED.isRegistered());
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(600)
                    .check("the tab is clean", ctx -> !view(ctx).isDirty())
                    .check(
                            "the library has both entries",
                            ctx -> EsUiTest.fileProvider(TagTableResource.INSTANCE)
                                            .getResource(ctx.<IResourcePath>get(TABLE_PATH))
                                            .rows()
                                            .size()
                                    == 2)
                    .check("and the saved tag is registered now", ctx -> ADDED.isRegistered())
                    .check(
                            "with no redirect invented along the way",
                            ctx -> working(ctx).toTable().redirects().isEmpty());
        });

        // ---- 3b. ⭐ renaming a row writes the redirect, the way Unreal's Rename dialog does ----
        // A rename without a redirect is every asset that named the old tag quietly breaking. Unreal
        // makes you go through SRenameGameplayTagDialog for it; RenameTagInINI ends in
        // GameplayTagRedirects.AddUnique(Redirect). Here the row IS the tag, so the edit is the rename.
        s.group("renaming a declared tag leaves a redirect behind", g -> {
            g.step("rename the second row", ctx -> {
                List<StringConfigurator> fields = nameFields(view(ctx));
                ctx.require("both rows still have their name field", fields.size() >= 2);
                fields.get(fields.size() - 1).textField.setText(RENAMED.name(), true);
            });
            g.settleMs(300)
                    .check(
                            "the row holds the new name",
                            ctx -> working(ctx).rows().get(1).name.equals(RENAMED.name()))
                    .check("and the table it would write carries the redirect", ctx -> {
                        var moved = working(ctx).toTable().redirects();
                        ctx.log("redirects: " + moved);
                        return moved.size() == 1
                                && moved.getFirst().from().equals(ADDED.name())
                                && moved.getFirst().to().equals(RENAMED.name());
                    });
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(600)
                    // ⚠️ The redirect has to be LIVE, not just stored: the point of it is that a
                    // field still naming the old tag resolves to the new one.
                    .check("the old name now resolves to the new tag", ctx -> {
                        GameplayTag resolved = GameplayTag.of(ADDED.name());
                        ctx.log(ADDED.name() + " resolves to " + resolved);
                        return resolved == RENAMED;
                    })
                    // ⚠️ And exactly once. Saving again must not re-emit it against the name it has
                    // now — that is what markSaved() is for, and without it every save would pile on.
                    .check("and saving again adds nothing", ctx -> {
                        var moved = working(ctx).toTable().redirects();
                        ctx.log("redirects after the save: " + moved);
                        return moved.size() == 1;
                    })
                    .step("close the tab", ctx -> view(ctx).removeSelf());
        });

        // ---- 4. a montage's Tags row is rows of pickers ----
        s.group("a montage's Tags row adds a tag through a picker", g -> {
            g.step(
                            "create and open a montage",
                            ctx -> EsUiTest.addAndOpen(
                                    ctx, MontageResource.INSTANCE, MONTAGE_NAME, MontageResource.empty(MONTAGE_NAME)))
                    .settleMs(800)
                    .check("the montage editor opened", ctx -> EsUiTest.montageView(ctx) != null)
                    .check("with a Tags row that is a container of pickers", ctx -> containerRow(ctx) != null)
                    .check("and no tags yet", ctx -> document(ctx).tags().isEmpty());
            EsUiTest.clickPoint(g, "press the Tags row's +", EsUiTest.at("#es_tag_container_add"));
            g.settleMs(400).check("the row grew a picker", ctx -> !pickers(containerRow(ctx))
                    .isEmpty());
            EsUiTest.clickPoint(g, "open the new row's picker", TagEditorScenario::lastPickerField);
            g.settleMs(400)
                    .awaitElement("#es_tag_picker_search")
                    .check("the picker lists None and the declared tags as a tree by their paths", ctx -> {
                        ctx.log("none " + ctx.count("#es_tag_pick_none") + ", scenario "
                                + ctx.count("#es_tag_pick_scenario") + ", its window, folded "
                                + ctx.count("#es_tag_pick_scenario_window"));
                        return ctx.count("#es_tag_pick_none") == 1
                                && ctx.count("#es_tag_pick_scenario") == 1
                                && ctx.count("#es_tag_pick_scenario_window") == 0;
                    })
                    .typeInto("#es_tag_picker_search", "window")
                    .settleMs(400)
                    .check("searching keeps the path down to what it found, unfolded", ctx -> {
                        ctx.log("found window " + ctx.count("#es_tag_found_scenario_window") + ", under scenario "
                                + ctx.count("#es_tag_found_scenario") + ", typed as itself "
                                + ctx.count("#es_tag_found_window"));
                        return ctx.count("#es_tag_found_scenario_window") == 1
                                && ctx.count("#es_tag_found_scenario") == 1;
                    })
                    .screenshot("98_tag_picker_search");
            EsUiTest.doubleClick(g, "choose it", EsUiTest.at("#es_tag_found_scenario_window"));
            g.settleMs(400)
                    .check("the picker closed", ctx -> openPicker(ctx) == null)
                    .check("the document carries the tag", ctx -> {
                        ctx.log("montage tags: " + document(ctx).tags());
                        return document(ctx).tags().hasTagExact(DECLARED);
                    })
                    .check("hierarchically", ctx -> document(ctx).tags().hasTag(GameplayTag.of("scenario")))
                    .screenshot("99_montage_tags_row");
            EsUiTest.clickPoint(g, "open the picker again", TagEditorScenario::lastPickerField);
            g.settleMs(400)
                    .awaitElement("#es_tag_picker_search")
                    .check("it opens on the tag, its comment beside the list", ctx -> {
                        ItemLibraryPanel<?> picker = openPicker(ctx);
                        String said = picker == null ? "" : EsUiTest.textOf(picker.descriptionPanel);
                        ctx.log("description: '" + said + "', shown "
                                + (picker != null && picker.descriptionPanel.isDisplayed()));
                        return picker != null
                                && picker.descriptionPanel.isDisplayed()
                                && said.contains(DECLARED.name())
                                && said.contains("the scenario's window");
                    })
                    .screenshot("97_tag_picker_on_the_tag");
            EsUiTest.doubleClick(g, "choose None", EsUiTest.at("#es_tag_pick_none"));
            g.settleMs(400).check("None empties it: the row goes", ctx -> {
                int rows = pickers(containerRow(ctx)).size();
                ctx.log("montage tags: " + document(ctx).tags() + ", rows: " + rows);
                return document(ctx).tags().isEmpty() && rows == 0;
            });

            // the name field below the list: it follows the selected row, and takes a name nothing declared
            EsUiTest.clickPoint(g, "press the Tags row's + again", EsUiTest.at("#es_tag_container_add"));
            g.settleMs(400);
            EsUiTest.clickPoint(g, "open the new row's picker", TagEditorScenario::lastPickerField);
            g.settleMs(400)
                    .awaitElement("#es_tag_picker_name")
                    .click("#es_tag_pick_scenario")
                    .settleMs(300)
                    .check("selecting a row puts its name in the name field", ctx -> {
                        ctx.log("name field: '" + typedName(ctx) + "'");
                        return "scenario".equals(typedName(ctx));
                    })
                    .typeInto("#es_tag_picker_name", "scenario.Typed")
                    .settleMs(200)
                    .check("upper case is not taken", ctx -> {
                        ctx.log("name field: '" + typedName(ctx) + "'");
                        return "scenario.yped".equals(typedName(ctx));
                    })
                    .typeInto("#es_tag_picker_name", "scenario..twice")
                    .click("#es_tag_picker_use")
                    .settleMs(300)
                    .check("a name with an empty part is not one: Use chooses nothing", ctx -> openPicker(ctx) != null)
                    .check("and it shows as wrong", TagEditorScenario::nameShownWrong)
                    .click("#es_tag_pick_none")
                    .settleMs(300)
                    .check("a row chosen after it replaces it, no longer shown wrong", ctx -> {
                        ctx.log("name field: '" + typedName(ctx) + "', wrong " + nameShownWrong(ctx));
                        return typedName(ctx).isEmpty() && !nameShownWrong(ctx);
                    })
                    .typeInto("#es_tag_picker_name", BY_HAND.name())
                    .settleMs(200)
                    .check("typed over, no row is selected and the description is the typed name's", ctx -> {
                        ItemLibraryPanel<?> picker = openPicker(ctx);
                        String said = picker == null ? "" : EsUiTest.textOf(picker.descriptionPanel);
                        ctx.log("description: '" + said + "'");
                        return picker != null && said.contains(BY_HAND.name());
                    })
                    .screenshot("96_tag_picker_name_field")
                    .key(GLFW.GLFW_KEY_ENTER)
                    .settleMs(400)
                    .check("Enter in it chooses it: the picker closed", ctx -> openPicker(ctx) == null)
                    .check("⭐ and the montage carries the tag no table declares", ctx -> {
                        ctx.log("montage tags: " + document(ctx).tags());
                        return document(ctx).tags().hasTagExact(BY_HAND);
                    });
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's table and montage back out", ctx -> {
            var tables = EsUiTest.fileProvider(TagTableResource.INSTANCE);
            if (tables != null && ctx.get(TABLE_PATH) != null) {
                tables.removeResource(ctx.get(TABLE_PATH));
            }
            var montages = EsUiTest.fileProvider(MontageResource.INSTANCE);
            if (montages != null) {
                List<IResourcePath> doomed = new ArrayList<>();
                for (var entry : montages) {
                    if (MONTAGE_NAME.equals(montages.getResourceName(entry.getKey()))) {
                        doomed.add(entry.getKey());
                    }
                }
                doomed.forEach(montages::removeResource);
            }
        });
    }

    // ---- reading ----

    @Nullable
    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> tab && tab.working() instanceof TagTableDocument) {
                return tab;
            }
        }
        return null;
    }

    private static TagTableDocument working(TestContext ctx) {
        return (TagTableDocument) view(ctx).working();
    }

    private static MontageDocument document(TestContext ctx) {
        return EsUiTest.montageView(ctx).state().document;
    }

    @Nullable
    private static GameplayTagContainerConfigurator containerRow(TestContext ctx) {
        var view = EsUiTest.montageView(ctx);
        if (view == null) {
            return null;
        }
        List<GameplayTagContainerConfigurator> found = new ArrayList<>();
        collect(view, GameplayTagContainerConfigurator.class, found);
        return found.isEmpty() ? null : found.get(0);
    }

    /**
     * What the picker's search answers for a word — the two answers its popup builds its rows from
     * ({@code GameplayTagConfigurator.search}); the montage group below drives the popup itself.
     */
    private static List<String> pickerSearch(TestContext ctx, String word) {
        return GameplayTagConfigurator.search(word);
    }

    /** The centre of the last picker's field in the montage's Tags row — the newest row's. */
    private static float[] lastPickerField(TestContext ctx) {
        List<GameplayTagConfigurator> pickers = pickers(containerRow(ctx));
        ctx.require("the Tags row has a picker", !pickers.isEmpty());
        List<UIElement> fields = EsUiTest.descendantsWithIdPrefix(pickers.getLast(), "es_tag_field");
        ctx.require("which has a field", fields.size() == 1);
        UIElement field = fields.getFirst();
        return new float[] {
            field.getPositionX() + field.getSizeWidth() / 2f, field.getPositionY() + field.getSizeHeight() / 2f
        };
    }

    /** What the open picker's name field holds, as typed — including what it would not take as a name. */
    private static String typedName(TestContext ctx) {
        TextField field = nameField(ctx);
        return field == null ? "" : field.getRawText();
    }

    /** Whether the name field draws what it holds as not a name (its error colour). */
    private static boolean nameShownWrong(TestContext ctx) {
        TextField field = nameField(ctx);
        return field != null && field.isError();
    }

    @Nullable
    private static TextField nameField(TestContext ctx) {
        ItemLibraryPanel<?> picker = openPicker(ctx);
        List<UIElement> fields =
                picker == null ? List.of() : EsUiTest.descendantsWithIdPrefix(picker, "es_tag_picker_name");
        return !fields.isEmpty() && fields.getFirst() instanceof TextField field ? field : null;
    }

    /** The open tag picker, or null. */
    @Nullable
    private static ItemLibraryPanel<?> openPicker(TestContext ctx) {
        for (var ref : ctx.query().type(ItemLibraryPanel.class).list()) {
            if (ref.element() instanceof ItemLibraryPanel<?> panel
                    && "es_tag_picker_search".equals(panel.searchField.getId())) {
                return panel;
            }
        }
        return null;
    }

    /** The declaration rows' name fields, in row order. */
    private static List<StringConfigurator> nameFields(@Nullable UIElement root) {
        List<StringConfigurator> found = new ArrayList<>();
        if (root != null) {
            for (UIElement element : EsUiTest.descendantsWithIdPrefix(root, TagTableDocument.NAME_FIELD_ID)) {
                if (element instanceof StringConfigurator field) {
                    found.add(field);
                }
            }
        }
        return found;
    }

    private static List<GameplayTagConfigurator> pickers(@Nullable UIElement root) {
        List<GameplayTagConfigurator> found = new ArrayList<>();
        if (root != null) {
            collect(root, GameplayTagConfigurator.class, found);
        }
        return found;
    }

    @SuppressWarnings("unchecked")
    private static <T> void collect(UIElement element, Class<?> type, List<T> into) {
        for (UIElement child : element.getChildren()) {
            if (type.isInstance(child)) {
                into.add((T) child);
            }
            collect(child, type, into);
        }
    }
}
