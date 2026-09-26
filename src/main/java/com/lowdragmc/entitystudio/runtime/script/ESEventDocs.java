package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.LocalizationUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>What an author reads about a declared event</b> — the list every event node picks from, and the
 * description it opens: who raises the event, where the script finds it, on which machines, what each pin and
 * filter means, and whatever long text its declaration wrote ({@link ESEvent.Builder#description}).
 *
 * <p>All of it is generated from the declaration, so an event another mod registers reads the same way as
 * ours without anything here knowing it.
 */
public final class ESEventDocs {

    private static final float DIALOG_WIDTH = 240;
    private static final float DIALOG_MAX_HEIGHT = 260;

    private ESEventDocs() {
    }

    // ---- the picker ----

    /**
     * The event list: searchable by name, category or id, and at the end of its row the row's own help icon,
     * which opens the picked event's description.
     */
    public static Configurator picker(Supplier<String> current, Consumer<String> set) {
        SearchComponentConfigurator<String> search = new SearchComponentConfigurator<>("es.node.option.event",
                current, set, "", true, ESEventDocs::search, ESEventDocs::resultText, ESEventDocs::candidate);
        search.setTips("es.node.option.event.help");
        search.tip.setId("es_event_help");
        search.tip.addEventListener(UIEvents.MOUSE_DOWN, event -> {
            ESEvent<?, ?> picked = ESEvents.byId(current.get());
            if (event.button == 0 && picked != null) {
                show(picked, search.tip);
            }
        });
        return search;
    }

    /** Every event whose name, category or id has the word in it — None first while nothing is typed. */
    private static void search(String word, Consumer<String> results) {
        String needle = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            results.accept("");
        }
        List<ESEvent<?, ?>> events = new ArrayList<>(ESEvents.all());
        events.sort(Comparator.comparing((ESEvent<?, ?> e) -> text(e.category()))
                .thenComparing(e -> text(e.label())));
        for (ESEvent<?, ?> event : events) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            if (needle.isEmpty()
                    || text(event.label()).toLowerCase(Locale.ROOT).contains(needle)
                    || text(event.category()).toLowerCase(Locale.ROOT).contains(needle)
                    || event.id().toLowerCase(Locale.ROOT).contains(needle)) {
                results.accept(event.id());
            }
        }
    }

    private static String resultText(String id) {
        ESEvent<?, ?> event = ESEvents.byId(id);
        return event == null ? (id.isEmpty() ? text("es.node.option.event.none") : id) : text(event.label());
    }

    /**
     * One row of the list, and the picked one on the node: the name, kept inside the box and rolled on hover as
     * every list's is; its category and one-line summary in the tooltip.
     */
    private static UIElement candidate(String id) {
        ESEvent<?, ?> event = ESEvents.byId(id);
        Label row = new Label();
        row.textStyle(style -> style.textWrap(TextWrap.HOVER_ROLL)
                .textAlignHorizontal(Horizontal.LEFT)
                .textAlignVertical(Vertical.CENTER));
        row.setOverflowVisible(false);
        if (event == null) {
            row.setText(Component.translatable(id.isEmpty() ? "es.node.option.event.none" : id));
            return row;
        }
        row.setText(Component.translatable(event.label()));
        List<Component> tooltip = new ArrayList<>(2);
        tooltip.add(Component.translatable(event.category()).withStyle(ChatFormatting.GRAY));
        String summary = event.docs() + ".tooltip";
        if (!event.docs().isEmpty() && LocalizationUtils.exist(summary)) {
            tooltip.add(Component.translatable(summary));
        }
        row.style(style -> style.tooltips(tooltip.toArray(Component[]::new)));
        return row;
    }

    private static String text(String key) {
        return Component.translatable(key).getString();
    }

    // ---- the description ----

    /** The event's description in a window of its own, over the editor. */
    public static Dialog show(ESEvent<?, ?> event, UIElement from) {
        Dialog dialog = new Dialog();
        dialog.setTitle(event.label());
        dialog.setClickOutsideClose(true);
        dialog.overlay.layout(layout -> {
            layout.width(DIALOG_WIDTH);
            layout.maxWidthPercent(90);
        });
        ScrollerView body = new ScrollerView();
        body.scrollerStyle(style -> style.mode(ScrollerMode.VERTICAL).adaptiveHeight(true));
        body.layout(layout -> {
            layout.widthPercent(100);
            layout.maxHeight(DIALOG_MAX_HEIGHT);
        });
        NodeDescriptionUI ui = NodeDescriptionUI.create();
        write(event, ui);
        body.addScrollViewChild(ui.build());
        body.setId("es_event_description");
        dialog.addContent(body);
        dialog.addButton(new Button().setOnClick(e -> dialog.close()).setText("ldlib.gui.tips.confirm"));
        dialog.show(from.getModularUI());
        return dialog;
    }

    /**
     * Writes the event's description: what it is, what raises it and where a script finds that, on which
     * machines, the declaration's own text, then every pin and every filter.
     */
    public static void write(ESEvent<?, ?> event, NodeDescriptionUI ui) {
        String docs = event.docs();
        if (!docs.isEmpty()) {
            ui.paragraphKey(docs + ".tooltip");
        }

        ui.section("es.event.doc.raised_by");
        ui.entry(providerOf(event), null, event.locator().describe());
        if (event.locator().takesObjectName()) {
            ui.subEntry(Component.translatable("es.node.option.event_object"),
                    Component.translatable("es.event.doc.object"));
        }
        ui.section("es.event.doc.side");
        ui.paragraph(Component.translatable(event.side().translationKey()));

        if (!docs.isEmpty()) {
            ui.paragraphSeries(docs + ".desc");
        }
        Consumer<NodeDescriptionUI> description = event.description();
        if (description != null) {
            description.accept(ui);
        }

        if (!event.params().isEmpty()) {
            ui.section("es.event.doc.pins");
            for (ESEvent.Param<?> param : event.params()) {
                ui.entry(Component.translatable(param.label()), param.type(), docOf(docs + ".out." + param.name()));
            }
        }
        if (!event.filters().isEmpty()) {
            ui.section("es.event.doc.filters");
            for (ESEvent.Filter<?> filter : event.filters()) {
                ui.entry(Component.translatable(filter.label()), filter.type(), docOf(docs + ".filter." + filter.name()));
            }
            ui.note(Component.translatable("es.event.doc.filters.blank"));
        }
        if (event.replay() != null) {
            ui.note(Component.translatable("es.event.doc.replay"));
        }
        ESEvent<?, ?> begins = event.closes();
        if (begins != null) {
            ui.note(Component.translatable("es.event.doc.closes", Component.translatable(begins.label())));
        }

        ui.section("es.event.doc.use");
        ui.paragraph(Component.translatable("es.event.doc.use.entry"));
        ui.paragraph(Component.translatable("es.event.doc.use.bind"));
        ui.paragraph(Component.translatable("es.event.doc.use.java", event.id()));
    }

    /** What raises it, in words — the declaration's own, else its source type. */
    private static Component providerOf(ESEvent<?, ?> event) {
        String key = event.providedBy();
        return key != null ? Component.translatable(key) : Component.literal(event.sourceType().getSimpleName());
    }

    private static Component docOf(@Nullable String key) {
        return key != null && LocalizationUtils.exist(key) ? Component.translatable(key) : Component.empty();
    }
}
