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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The editable form of a {@link GameplayTagTable}</b> — what the tag table asset's tab edits:
 * rows of {@code tag + comment}, and rows of {@code from → to} redirects. Unreal's Project
 * Settings › Gameplay Tags page, as a library asset so that a pack can carry one.
 *
 * <p>This table declares tags; it is not a set of them. One row = one tag existing, plus a developer
 * comment — Unreal's {@code FGameplayTagTableRow { FName Tag; FString DevComment; }} in
 * {@code UGameplayTagsList::GameplayTagList}. The hierarchy is read out of the dots, so declaring
 * {@code state.stunned} declares {@code state} with it.
 *
 * <p>⚠️ The name field is a text box, not a picker ({@link GameplayTagConfigurator} is for referring
 * to a tag that exists): Unreal's {@code SAddNewGameplayTagWidget} is an {@code SEditableTextBox}
 * hinted {@code X.Y.Z}, and its picker ({@code SGameplayTagPicker}) never appears here.
 *
 * <p>Mutable, unlike the table it becomes: the rows are edited in place by the Inspector and the
 * table is built on save ({@link #toTable}). Order is kept as authored; the registry sorts.
 */
public final class TagTableDocument implements IConfigurable, InputAssetContainer.Written {

    /** Every declaration row's name field carries it — what a scenario finds them by. */
    public static final String NAME_FIELD_ID = "es_tag_name_field";

    /** One declared tag. */
    public static final class Row {
        /** The name, as authored — raw text, as Unreal's row holds an {@code FName}. */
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
            // ⚠️ carried, or the rename is lost: the editor edits a copy of the library's document
            // (InputAssetContainer)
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

    public TagTableDocument() {}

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
     * <p>Renaming a row writes its own redirect, so assets that referenced the old name keep working —
     * as Unreal's rename dialog does ({@code SRenameGameplayTagDialog} →
     * {@code FGameplayTagsEditorModule::RenameTagInINI} → {@code GameplayTagRedirects.AddUnique}).
     *
     * <p>⚠️ A redirect whose old name is also declared here is dropped, or it would hide the
     * declaration. Unreal deletes the same redirect on adding a tag
     * ({@code GameplayTagsEditorModule.cpp:428}).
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
     * <p>⚠️ Never {@code GameplayTag.of} here: it resolves redirects, so the table's own
     * {@code a → b} would read back as {@code b → b} and be dropped as a no-op.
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
     * Called once the table has been written: from here on these are the saved names, so the next
     * rename is measured against them. Each rename also becomes a redirect row, so the Redirects group
     * lists every redirect the table carries and an author can see and delete it.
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
     * <p>⚠️ Deliberately unlike Unreal: {@code RenameTagInINI} leaves a redirect whose target was the
     * old name dangling — rename {@code a→b} then {@code b→c} and {@code a} resolves to nothing. Our
     * lookup is a single hop too ({@code GameplayTags.of}), so those are re-pointed.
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
        ArrayConfiguratorGroup<Row> entries =
                new ArrayConfiguratorGroup<>("es.tags.table.entries", false, () -> rows, this::entryRow, true);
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

        ArrayConfiguratorGroup<RedirectRow> moved =
                new ArrayConfiguratorGroup<>("es.tags.table.redirects", true, () -> redirects, this::redirectRow, true);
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
        row.addConfigurators(
                nameField("es.tags.table.tag", "es.tags.table.tag.tip", NAME_FIELD_ID, () -> get.get().name, text -> {
                    get.get().name = text;
                    set.accept(get.get());
                }));
        row.addConfigurators(new StringConfigurator(
                        "es.tags.table.comment",
                        () -> get.get().comment,
                        text -> {
                            get.get().comment = text == null ? "" : text;
                            set.accept(get.get());
                        },
                        "",
                        true)
                .setTips("es.tags.table.comment.tip"));
        return row;
    }

    private Configurator redirectRow(Supplier<RedirectRow> get, Consumer<RedirectRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(nameField(
                "es.tags.table.from", "es.tags.table.from.tip", "es_tag_redirect_from", () -> get.get().from, text -> {
                    get.get().from = text;
                    set.accept(get.get());
                }));
        // the only picker on this page: the only field naming a tag that must already exist
        row.addConfigurators(new GameplayTagConfigurator(
                        "es.tags.table.to",
                        () -> get.get().to,
                        name -> {
                            String spelled = spell(name);
                            get.get().to = spelled == null ? "" : spelled;
                            set.accept(get.get());
                        },
                        true)
                .setTips("es.tags.table.to.tip"));
        return row;
    }

    /**
     * A field a tag name is written into. The validator refuses a malformed name at the text field,
     * rather than the setter silently ignoring it.
     */
    private static StringConfigurator nameField(
            String name, String tip, String id, Supplier<String> get, Consumer<String> set) {
        StringConfigurator field =
                new StringConfigurator(name, get, text -> set.accept(text == null ? "" : text), "", true);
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
