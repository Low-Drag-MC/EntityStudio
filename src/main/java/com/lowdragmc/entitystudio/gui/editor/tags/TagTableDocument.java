package com.lowdragmc.entitystudio.gui.editor.tags;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The editable form of a {@link GameplayTagTable}</b> — what the tag table asset's tab edits:
 * rows of {@code tag + comment}, and rows of {@code from → to} redirects. Unreal's Project
 * Settings › Gameplay Tags page, as a library asset so that a pack can carry one.
 *
 * <p>Mutable, unlike the table it becomes: the rows are edited in place by the Inspector and the
 * table is built on save ({@link #toTable}). Order is kept as authored; the registry sorts.
 */
public final class TagTableDocument implements IConfigurable {

    /** One declared tag. */
    public static final class Row {
        public GameplayTag tag = GameplayTag.NONE;
        public String comment = "";

        Row copy() {
            Row row = new Row();
            row.tag = tag;
            row.comment = comment;
            return row;
        }
    }

    /** One redirect. */
    public static final class RedirectRow {
        public GameplayTag from = GameplayTag.NONE;
        public GameplayTag to = GameplayTag.NONE;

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
            row.tag = GameplayTag.of(entry.name());
            row.comment = entry.comment();
            document.rows.add(row);
        }
        for (GameplayTagTable.Redirect redirect : table.redirects()) {
            RedirectRow row = new RedirectRow();
            row.from = GameplayTag.of(redirect.from());
            row.to = GameplayTag.of(redirect.to());
            document.redirects.add(row);
        }
        return document;
    }

    /** The table these rows describe; a row with no tag is left out. */
    public GameplayTagTable toTable() {
        List<GameplayTagTable.Entry> entries = new ArrayList<>(rows.size());
        for (Row row : rows) {
            if (!row.tag.isNone()) {
                entries.add(new GameplayTagTable.Entry(row.tag.name(), row.comment));
            }
        }
        List<GameplayTagTable.Redirect> moved = new ArrayList<>(redirects.size());
        for (RedirectRow row : redirects) {
            if (!row.from.isNone() && !row.to.isNone()) {
                moved.add(new GameplayTagTable.Redirect(row.from.name(), row.to.name()));
            }
        }
        return new GameplayTagTable(entries, moved);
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
        father.addConfigurators(moved);
    }

    private Configurator entryRow(Supplier<Row> get, Consumer<Row> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(new GameplayTagConfigurator("es.tags.table.tag",
                () -> get.get().tag.name(),
                name -> {
                    GameplayTag tag = GameplayTag.tryOf(name);
                    if (tag != null) {
                        get.get().tag = tag;
                        set.accept(get.get());
                    }
                }, true));
        row.addConfigurators(new StringConfigurator("es.tags.table.comment",
                () -> get.get().comment,
                text -> {
                    get.get().comment = text == null ? "" : text;
                    set.accept(get.get());
                }, "", true));
        return row;
    }

    private Configurator redirectRow(Supplier<RedirectRow> get, Consumer<RedirectRow> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.addConfigurators(new GameplayTagConfigurator("es.tags.table.from",
                () -> get.get().from.name(),
                name -> setTag(name, tag -> get.get().from = tag, () -> set.accept(get.get())), true));
        row.addConfigurators(new GameplayTagConfigurator("es.tags.table.to",
                () -> get.get().to.name(),
                name -> setTag(name, tag -> get.get().to = tag, () -> set.accept(get.get())), true));
        return row;
    }

    private static void setTag(@Nullable String name, Consumer<GameplayTag> into, Runnable then) {
        GameplayTag tag = GameplayTag.tryOf(name);
        if (tag != null) {
            into.accept(tag);
            then.run();
        }
    }
}
