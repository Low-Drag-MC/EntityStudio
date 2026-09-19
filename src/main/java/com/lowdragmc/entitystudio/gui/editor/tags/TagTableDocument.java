package com.lowdragmc.entitystudio.gui.editor.tags;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The editable form of a {@link GameplayTagTable}</b> — what the tag table asset's tab edits:
 * rows of {@code tag + comment}, and rows of {@code from → to} redirects. Unreal's Project
 * Settings › Gameplay Tags page, as a library asset so that a pack can carry one.
 *
 * <h2>⚠️⚠️ This table <b>declares</b> tags; it is not a set of them</h2>
 *
 * <p>One row = one tag existing, plus a developer comment — exactly Unreal's
 * {@code FGameplayTagTableRow { FName Tag; FString DevComment; }} in
 * {@code UGameplayTagsList::GameplayTagList}. <b>There is no "group" to define</b>: the hierarchy is
 * read out of the dots in the name, so declaring {@code state.stunned} declares {@code state} with
 * it. A <i>set</i> of tags is a {@code GameplayTagContainer}, which is what fields hold — a
 * different thing, edited somewhere else.
 *
 * <p>⚠️⚠️⚠️ <b>The name field is a text box, not a picker</b>, and that is the whole point of it. It
 * was a {@link GameplayTagConfigurator} for a while, which is the widget for <i>referring</i> to a
 * tag that exists — offering an author a list of existing tags to choose from, in the one place in
 * the project whose job is to bring a new one into existence. Unreal's
 * {@code SAddNewGameplayTagWidget} is an {@code SEditableTextBox} hinted {@code X.Y.Z} next to a
 * comment box, and its picker ({@code SGameplayTagPicker}) never appears here.
 *
 * <p>Mutable, unlike the table it becomes: the rows are edited in place by the Inspector and the
 * table is built on save ({@link #toTable}). Order is kept as authored; the registry sorts.
 */
public final class TagTableDocument implements IConfigurable, InputAssetContainer.Written {

    /** Every declaration row's name field carries it — what a scenario finds them by. */
    public static final String NAME_FIELD_ID = "es_tag_name_field";

    /** One declared tag. */
    public static final class Row {
        /**
         * The name, as authored. Raw text — Unreal's row holds an {@code FName} for the same
         * reason: this field is where a name is <b>written</b>, so it cannot be typed as something
         * that must already exist.
         */
        public String name = "";
        public String comment = "";
        /**
         * What {@link #name} was the last time this table was written — {@code ""} for a row that
         * has never been saved. This is the whole of the rename detection; see {@link #toTable}.
         */
        String savedName = "";

        Row copy() {
            Row row = new Row();
            row.name = name;
            row.comment = comment;
            // ⚠️ Carried, or the rename is lost: the editor edits a COPY of the library's document
            // (InputAssetContainer), so a copy that forgot this would look like a table of brand-new
            // rows and no rename would ever be noticed.
            row.savedName = savedName;
            return row;
        }
    }

    /** One redirect. */
    public static final class RedirectRow {
        /** The old name. Raw text, because by definition nothing declares it any more. */
        public String from = "";
        /** The tag it should load as — this one exists, so this one is a picker. */
        public String to = "";

        RedirectRow copy() {
            RedirectRow row = new RedirectRow();
            row.from = from;
            row.to = to;
            return row;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final List<RedirectRow> redirects = new ArrayList<>();

    public TagTableDocument() {
    }

    public static TagTableDocument of(GameplayTagTable table) {
        TagTableDocument document = new TagTableDocument();
        for (GameplayTagTable.Entry entry : table.entries()) {
            Row row = new Row();
            row.name = entry.name();
            row.savedName = entry.name();
            row.comment = entry.comment();
            document.rows.add(row);
        }
        for (GameplayTagTable.Redirect redirect : table.redirects()) {
            RedirectRow row = new RedirectRow();
            row.from = redirect.from();
            row.to = redirect.to();
            document.redirects.add(row);
        }
        return document;
    }

    /**
     * The table these rows describe; a row whose name is blank or malformed is left out.
     *
     * <h2>⭐ Renaming a row writes its own redirect</h2>
     *
     * <p>A row that comes back with a different name than it was saved under <b>is</b> a rename, and
     * a rename without a redirect is every asset that referenced the old name quietly breaking. So
     * one is emitted, which is what Unreal does — except Unreal makes you go through a dialog for it
     * ({@code SRenameGameplayTagDialog} → {@code FGameplayTagsEditorModule::RenameTagInINI}, which
     * ends in {@code GameplayTagRedirects.AddUnique(Redirect)} and a "Renamed tag X to Y" toast).
     * The redirect lands in the Redirects group where it can be seen and deleted.
     *
     * <p>⚠️ A redirect whose old name is <b>also declared here</b> is dropped: a name cannot both
     * resolve elsewhere and exist, and the redirect would win and hide the declaration. Unreal
     * deletes the same redirect at the same moment ({@code GameplayTagsEditorModule.cpp:428},
     * on adding a tag).
     */
    public GameplayTagTable toTable() {
        List<GameplayTagTable.Entry> entries = new ArrayList<>(rows.size());
        for (Row row : rows) {
            String name = spell(row.name);
            if (name != null) {
                entries.add(new GameplayTagTable.Entry(name, row.comment));
            }
        }
        List<GameplayTagTable.Redirect> moved = new ArrayList<>(redirects.size() + rows.size());
        for (RedirectRow row : redirects) {
            addRedirect(moved, row.from, row.to);
        }
        for (Row row : rows) {
            addRedirect(moved, row.savedName, row.name);
        }
        Set<String> declared = declaredNames();
        moved.removeIf(redirect -> declared.contains(redirect.from()));
        return new GameplayTagTable(entries, moved);
    }

    /** Both ends spelled and real, the two ends different, and only once. */
    private static void addRedirect(List<GameplayTagTable.Redirect> into, String from, String to) {
        String oldName = spell(from);
        String newName = spell(to);
        if (oldName == null || newName == null || oldName.equals(newName)) {
            return;
        }
        GameplayTagTable.Redirect redirect = new GameplayTagTable.Redirect(oldName, newName);
        if (!into.contains(redirect)) {
            into.add(redirect);
        }
    }

    /**
     * The canonical spelling of an authored name, or null when it is blank or malformed.
     *
     * <p>⚠️⚠️⚠️ <b>Never {@code GameplayTag.of} here.</b> That resolves redirects — so the moment a
     * table's own {@code a → b} went live, reading the table back folded the {@code a} to {@code b},
     * the redirect read as {@code b → b}, and {@link GameplayTagTable} dropped it as a no-op. The
     * redirect deleted itself on the second save; the symptom was "renaming works once".
     */
    @Nullable
    private static String spell(@Nullable String authored) {
        if (authored == null || !GameplayTag.isWellFormed(authored)) {
            return null;
        }
        String name = GameplayTag.canonical(authored);
        return name.isEmpty() ? null : name;
    }

    /**
     * Called once the table has been written: from here on, <b>these</b> are the saved names, so the
     * next rename is measured against them and the one just recorded is not emitted twice.
     */
    /**
     * ⚠️⚠️ <b>The rename becomes a row, not just an output.</b> Deriving it inside {@link #toTable}
     * alone would write the redirect into the file and leave the Redirects group empty — so an
     * author could not see what their rename had done, and could not delete it. Materialising it
     * here is what makes the group the honest list of every redirect this table carries.
     */
    @Override
    public void markSaved() {
        for (Row row : rows) {
            addRedirectRow(row.savedName, row.name);
            row.savedName = row.name;
        }
        Set<String> declared = declaredNames();
        redirects.removeIf(row -> declared.contains(spell(row.from)));
    }

    /**
     * Records {@code old → new}, and brings the redirects that pointed at {@code old} along.
     *
     * <p>⚠️ <b>Deliberately unlike Unreal here.</b> {@code RenameTagInINI} deletes the redirects
     * <i>from</i> both names and adds the new one, and leaves any redirect whose <b>target</b> was
     * the old name pointing at a tag that no longer exists — rename {@code a→b} then {@code b→c} and
     * {@code a} resolves to nothing. Our lookup is a single hop too ({@code GameplayTags.of}), so the
     * same two renames would lose {@code a}; re-pointing costs one loop and there is nothing to be
     * said for the dangling version.
     */
    private void addRedirectRow(String from, String to) {
        String oldName = spell(from);
        String newName = spell(to);
        if (oldName == null || newName == null || oldName.equals(newName)) {
            return;
        }
        RedirectRow found = null;
        for (RedirectRow existing : redirects) {
            if (oldName.equals(spell(existing.to))) {
                existing.to = newName;
            }
            if (oldName.equals(spell(existing.from))) {
                found = existing;
            }
        }
        if (found != null) {
            found.to = newName;
            return;
        }
        RedirectRow row = new RedirectRow();
        row.from = oldName;
        row.to = newName;
        redirects.add(row);
    }

    private Set<String> declaredNames() {
        Set<String> declared = new HashSet<>();
        for (Row row : rows) {
            String name = spell(row.name);
            if (name != null) {
                declared.add(name);
            }
        }
        return declared;
    }

    public TagTableDocument copy() {
        TagTableDocument document = new TagTableDocument();
        for (Row row : rows) {
            document.rows.add(row.copy());
        }
        for (RedirectRow row : redirects) {
            document.redirects.add(row.copy());
        }
        return document;
    }

    public List<Row> rows() {
        return rows;
    }

    public List<RedirectRow> redirects() {
        return redirects;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ArrayConfiguratorGroup<Row> entries = new ArrayConfiguratorGroup<>("es.tags.table.entries", false,
                () -> rows, this::entryRow, true);
        entries.setAddDefault(Row::new);
        entries.setCanAdd(true);
        entries.setCanRemove(true);
        entries.setCanReorder(true);
        entries.setOnUpdate(list -> {
            rows.clear();
            rows.addAll(list);
        });
        entries.setTips("es.tags.table.entries.tip");
        entries.addButton.setId("es_tag_table_add");
        entries.removeButton.setId("es_tag_table_remove");
        father.addConfigurators(entries);

        ArrayConfiguratorGroup<RedirectRow> moved = new ArrayConfiguratorGroup<>("es.tags.table.redirects", true,
                () -> redirects, this::redirectRow, true);
        moved.setAddDefault(RedirectRow::new);
        moved.setCanAdd(true);
        moved.setCanRemove(true);
        moved.setOnUpdate(list -> {
            redirects.clear();
            redirects.addAll(list);
        });
        moved.setTips("es.tags.table.redirects.tip");
        moved.addButton.setId("es_tag_redirect_add");
        moved.removeButton.setId("es_tag_redirect_remove");
        father.addConfigurators(moved);
    }

    private Configurator entryRow(Supplier<Row> get, Consumer<Row> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(nameField("es.tags.table.tag", "es.tags.table.tag.tip", NAME_FIELD_ID,
                () -> get.get().name,
                text -> {
                    get.get().name = text;
                    set.accept(get.get());
                }));
        row.addConfigurators(new StringConfigurator("es.tags.table.comment",
                () -> get.get().comment,
                text -> {
                    get.get().comment = text == null ? "" : text;
                    set.accept(get.get());
                }, "", true).setTips("es.tags.table.comment.tip"));
        return row;
    }

    private Configurator redirectRow(Supplier<RedirectRow> get, Consumer<RedirectRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(nameField("es.tags.table.from", "es.tags.table.from.tip", "es_tag_redirect_from",
                () -> get.get().from,
                text -> {
                    get.get().from = text;
                    set.accept(get.get());
                }));
        // ⚠️ The only picker on this page, and it is the only field here that names a tag which has
        // to already exist. That is the rule the rest of this document is an argument for.
        row.addConfigurators(new GameplayTagConfigurator("es.tags.table.to",
                () -> get.get().to,
                name -> {
                    String spelled = spell(name);
                    get.get().to = spelled == null ? "" : spelled;
                    set.accept(get.get());
                }, true).setTips("es.tags.table.to.tip"));
        return row;
    }

    /**
     * A field a tag name is <b>written into</b>.
     *
     * <p>⚠️ The validator is the error message. Before this, a malformed name was handed to
     * {@code GameplayTag.tryOf}, came back null, and the setter did nothing — so {@code forceUpdate}
     * put the old name straight back and typing looked like it had no effect at all. The text field
     * refuses the commit instead, which is at least a thing that happens.
     */
    private static StringConfigurator nameField(String name, String tip, String id, Supplier<String> get,
                                                Consumer<String> set) {
        StringConfigurator field = new StringConfigurator(name, get,
                text -> set.accept(text == null ? "" : text), "", true);
        field.setTextValidator(TagTableDocument::isTypeable);
        field.setTips(tip);
        // shared by every row of the group — a scenario walks the tree for them all
        field.setId(id);
        return field;
    }

    /** Well-formed, or on the way to being — a name is judged as it is typed, one character at a time. */
    private static boolean isTypeable(@Nullable String text) {
        return GameplayTag.isWellFormed(text);
    }
}
