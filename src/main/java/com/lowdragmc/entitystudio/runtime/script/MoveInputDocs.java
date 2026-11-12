package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.runtime.movement.MoverClasses;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.LocalizationUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What an author reads about the movement inputs</b> — the list {@code Set Movement Input} picks a block from,
 * narrowed to the inputs one kind of mover reads; the checklist of that block's fields; and the description each
 * opens: what the field means, what its pins carry, how two writes of it combine, and which movers read it.
 *
 * <p>All of it is generated from the declarations — {@link MoveIntentBlockType#fields()} and the movers'
 * {@code inputBlocks()} — so a block another mod registers with its fields declared reads exactly as ours does,
 * with nothing here knowing it. The same arrangement {@link ESEventDocs} has with declared events.
 */
public final class MoveInputDocs {

    /** The mover filter's "every mover". */
    public static final String ALL_MOVERS = "";

    private static final float DIALOG_WIDTH = 260;
    private static final float DIALOG_MAX_HEIGHT = 280;

    private MoveInputDocs() {}

    // ---- the block picker ----

    /**
     * <b>Which input block</b>: a mover filter — every kind of mover, or one — over the list of blocks it reads,
     * searchable by name, id, a field's name or the mover's; at the end of the row, the help icon that opens the
     * picked block's description.
     *
     * <p>The filter is only a way of looking: what the node keeps is the block, which is what it writes, so a node
     * picked through "Character Movement" still does the same thing on a body whose mover is something else that
     * reads the block.
     */
    public static Configurator blockPicker(Supplier<String> current, Consumer<String> set) {
        ConfiguratorGroup group = new ConfiguratorGroup("", false);
        group.hideTitle();
        String[] mover = {ALL_MOVERS};
        List<String> movers = new ArrayList<>();
        movers.add(ALL_MOVERS);
        // asked here, on the render thread, before the search asks on a thread of its own — see MoverClasses
        for (MoverClasses.MoverClass kind : MoverClasses.all()) {
            movers.add(kind.typeId());
        }
        SelectorConfigurator<String> filter = new SelectorConfigurator<>(
                "es.move_input.picker.mover",
                () -> mover[0],
                picked -> mover[0] = picked == null ? ALL_MOVERS : picked,
                ALL_MOVERS,
                false,
                movers,
                MoveInputDocs::moverText);
        filter.setId("es_move_input_mover");
        SearchComponentConfigurator<String> search = new SearchComponentConfigurator<>(
                "es.move_input.picker.input",
                current,
                set,
                "",
                true,
                (word, results) -> search(word, mover[0], results),
                MoveInputDocs::blockText,
                MoveInputDocs::blockCandidate);
        search.setId("es_move_input_block");
        search.setTips("es.move_input.picker.help");
        search.tip.setId("es_move_input_help");
        search.tip.addEventListener(UIEvents.MOUSE_DOWN, event -> {
            MoveIntentBlockType<?> picked = MoveIntentBlocks.byId(current.get());
            if (event.button == 0 && picked != null) {
                show(picked, search.tip);
            }
        });
        group.addConfigurators(filter, search);
        return group;
    }

    /** Every block that declared fields, read by the filtered mover, whose name, id or fields match the word. */
    private static void search(String word, String moverFilter, Consumer<String> results) {
        String needle = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
        MoverClasses.MoverClass only = moverFilter.isEmpty() ? null : MoverClasses.byType(moverFilter);
        for (MoveIntentBlockType<?> type : MoveIntentBlocks.authorable()) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            if (only != null && !only.reads().contains(type)) {
                continue;
            }
            if (needle.isEmpty() || matches(type, needle)) {
                results.accept(type.id());
            }
        }
    }

    private static boolean matches(MoveIntentBlockType<?> type, String needle) {
        if (type.id().toLowerCase(Locale.ROOT).contains(needle)
                || text(type.labelKey()).toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        for (MoveInputField field : type.fields()) {
            if (text(field.labelKey()).toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        for (String reader : readersOf(type)) {
            if (text(reader).toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String moverText(String typeId) {
        if (typeId == null || typeId.isEmpty()) {
            return text("es.move_input.picker.all");
        }
        MoverClasses.MoverClass kind = MoverClasses.byType(typeId);
        return kind == null ? typeId : text(kind.labelKey());
    }

    private static String blockText(String id) {
        MoveIntentBlockType<?> type = MoveIntentBlocks.byId(id);
        return type == null ? (id.isEmpty() ? text("es.move_input.picker.none") : id) : text(type.labelKey());
    }

    /** One row of the list: the block's name; which movers read it and what it is for, in the tooltip. */
    private static UIElement blockCandidate(String id) {
        MoveIntentBlockType<?> type = MoveIntentBlocks.byId(id);
        List<Component> tooltip = new ArrayList<>(2);
        if (type != null) {
            tooltip.add(readByLine(type).withStyle(ChatFormatting.GRAY));
            if (LocalizationUtils.exist(type.descriptionKey())) {
                tooltip.add(Component.translatable(type.descriptionKey()));
            }
        }
        return DeclarationDocs.row(Component.literal(blockText(id)), tooltip);
    }

    // ---- the field checklist ----

    /**
     * <b>Which of the block's fields to set</b> — Unreal's {@code Set Members in} checklist. One row per field, each
     * with its description as the tip; ticked is written, unticked is left alone.
     *
     * <p>Rebuilds itself when the block changes under it: the Inspector keeps an option's rows while the set of
     * options stays the same, and the block is a value, not a different option.
     *
     * @param fields what is ticked, as {@link MoveInputField#qualifiedIds} writes it
     */
    public static Configurator fieldChecklist(
            Supplier<String> block, Supplier<String> fields, Consumer<String> setFields) {
        return new FieldChecklist(block, fields, setFields);
    }

    private static final class FieldChecklist extends ConfiguratorGroup {
        private final Supplier<String> block;
        private final Supplier<String> fields;
        private final Consumer<String> setFields;

        @Nullable
        private String builtFor;

        FieldChecklist(Supplier<String> block, Supplier<String> fields, Consumer<String> setFields) {
            super("es.move_input.picker.fields", false);
            this.block = block;
            this.fields = fields;
            this.setFields = setFields;
            setId("es_move_input_fields");
            rebuild();
        }

        private void rebuild() {
            removeAllConfigurators();
            builtFor = block.get();
            MoveIntentBlockType<?> type = MoveIntentBlocks.byId(builtFor);
            if (type == null) {
                return;
            }
            for (MoveInputField field : type.fields()) {
                BooleanConfigurator row = new BooleanConfigurator(
                        field.labelKey(),
                        () -> type.fieldsNamed(fields.get()).contains(field),
                        on -> setFields.accept(toggle(type, fields.get(), field, Boolean.TRUE.equals(on))),
                        false,
                        true);
                row.setId("es_move_input_field_" + field.id());
                row.setTips(fieldTips(field));
                addConfigurator(row);
            }
        }

        @Override
        public void screenTick() {
            super.screenTick();
            if (!Objects.equals(builtFor, block.get())) {
                rebuild();
            }
        }
    }

    /**
     * <b>Which fields to hold back</b> — an Input Lock Window's checklist: every {@linkplain MoveInputField#lockable()
     * lockable} field of every block a graph is offered, a fold per block when there is more than one, so another
     * mod's button is listed beside Jump.
     *
     * @param fields what is ticked, as {@link MoveInputField#qualifiedIds} writes it
     */
    public static Configurator lockableFieldChecklist(Supplier<String> fields, Consumer<String> setFields) {
        List<MoveIntentBlockType<?>> blocks = MoveIntentBlocks.authorable().stream()
                .filter(type -> type.fields().stream().anyMatch(MoveInputField::lockable))
                .toList();
        ConfiguratorGroup list = new ConfiguratorGroup("es.notify.input_lock.fields", false);
        list.setTips("es.notify.input_lock.fields.tips");
        list.setId("es_input_lock_fields");
        for (MoveIntentBlockType<?> type : blocks) {
            ConfiguratorGroup into = list;
            if (blocks.size() > 1) {
                into = new ConfiguratorGroup(type.labelKey(), false);
                list.addConfigurator(into);
            }
            for (MoveInputField field : type.fields()) {
                if (!field.lockable()) {
                    continue;
                }
                BooleanConfigurator row = new BooleanConfigurator(
                        field.labelKey(),
                        () -> lockedIn(fields.get()).contains(field),
                        on -> setFields.accept(toggleLocked(fields.get(), field, Boolean.TRUE.equals(on))),
                        false,
                        true);
                row.setId("es_input_lock_field_" + type.id().replace(':', '_') + "_" + field.id());
                row.setTips(fieldTips(field));
                into.addConfigurator(row);
            }
        }
        return list;
    }

    /** The fields {@code fields} names, whatever block each is in. */
    private static List<MoveInputField> lockedIn(String fields) {
        List<MoveInputField> found = new ArrayList<>();
        for (String id : fields.split(",")) {
            MoveInputField field = id.isBlank() ? null : MoveIntentBlocks.field(id.trim());
            if (field != null && !found.contains(field)) {
                found.add(field);
            }
        }
        return found;
    }

    /** The ticked fields with {@code field} ticked or not — block by block, each in its block's order. */
    private static String toggleLocked(String fields, MoveInputField field, boolean on) {
        List<MoveInputField> picked = lockedIn(fields);
        picked.remove(field);
        if (on) {
            picked.add(field);
        }
        picked.sort((a, b) -> a.block() == b.block()
                ? Integer.compare(a.index(), b.index())
                : a.block().id().compareTo(b.block().id()));
        return MoveInputField.qualifiedIds(picked);
    }

    /** The ticked fields with {@code field} ticked or not, in the block's order whatever order they were ticked in. */
    private static String toggle(MoveIntentBlockType<?> type, String fields, MoveInputField field, boolean on) {
        List<MoveInputField> picked = new ArrayList<>(type.fieldsNamed(fields));
        picked.remove(field);
        if (on) {
            picked.add(field);
        }
        picked.sort((a, b) -> Integer.compare(a.index(), b.index()));
        return MoveInputField.qualifiedIds(picked);
    }

    // ---- the description ----

    /** The block's description in a window of its own, over the editor. */
    public static Dialog show(MoveIntentBlockType<?> type, UIElement from) {
        return DeclarationDocs.show(
                type.labelKey(),
                "es_move_input_description",
                DIALOG_WIDTH,
                DIALOG_MAX_HEIGHT,
                ui -> write(type, type.fields(), ui),
                from);
    }

    /**
     * Writes a block's description: what it is for, which movers read it, then each of {@code fields} — its name,
     * what it carries, how it combines, what it means — and how to write it from Java.
     */
    public static void write(MoveIntentBlockType<?> type, List<MoveInputField> fields, NodeDescriptionUI ui) {
        if (LocalizationUtils.exist(type.descriptionKey())) {
            ui.paragraphKey(type.descriptionKey());
        }
        ui.section("es.move_input.doc.read_by");
        List<String> readers = readersOf(type);
        if (readers.isEmpty()) {
            ui.paragraph(Component.translatable("es.move_input.doc.nobody"));
        } else {
            for (String reader : readers) {
                ui.paragraph(Component.translatable(reader));
            }
        }
        if (!fields.isEmpty()) {
            ui.section("es.move_input.doc.fields");
            for (MoveInputField field : fields) {
                ui.entry(Component.translatable(field.labelKey()), null, fieldLine(field));
            }
        }
        ui.section("es.move_input.doc.use");
        ui.paragraph(Component.translatable("es.move_input.doc.use.node"));
        ui.paragraph(Component.translatable("es.move_input.doc.use.java", type.id()));
    }

    /** One field in a line: its meaning, then how it combines. */
    private static Component fieldLine(MoveInputField field) {
        Component meaning = LocalizationUtils.exist(field.descriptionKey())
                ? Component.translatable(field.descriptionKey())
                : Component.empty();
        return Component.empty()
                .append(meaning)
                .append(" ")
                .append(Component.translatable(mergeKey(field.merge())).withStyle(ChatFormatting.GRAY));
    }

    private static Component[] fieldTips(MoveInputField field) {
        List<Component> tips = new ArrayList<>(2);
        if (LocalizationUtils.exist(field.descriptionKey())) {
            tips.add(Component.translatable(field.descriptionKey()));
        }
        tips.add(Component.translatable(mergeKey(field.merge())).withStyle(ChatFormatting.GRAY));
        return tips.toArray(Component[]::new);
    }

    /** {@code es.move_input.doc.merge.button} and its two siblings — each checked by {@code MoveInputFieldTest}. */
    public static String mergeKey(MoveInputField.Merge merge) {
        return "es.move_input.doc.merge." + merge.name().toLowerCase(Locale.ROOT);
    }

    /** "Read by: Character Movement" — or that nothing registered here reads it. */
    private static MutableComponent readByLine(MoveIntentBlockType<?> type) {
        List<String> readers = readersOf(type);
        return readers.isEmpty()
                ? Component.translatable("es.move_input.doc.nobody")
                : Component.translatable(
                        "es.move_input.doc.read_by_line",
                        String.join(
                                ", ", readers.stream().map(MoveInputDocs::text).toList()));
    }

    /** The label keys of the kinds of mover that read {@code type}. */
    private static List<String> readersOf(MoveIntentBlockType<?> type) {
        List<String> readers = new ArrayList<>();
        for (MoverClasses.MoverClass kind : MoverClasses.all()) {
            if (kind.reads().contains(type)) {
                readers.add(kind.labelKey());
            }
        }
        return readers;
    }

    private static String text(String key) {
        return Component.translatable(key).getString();
    }
}
