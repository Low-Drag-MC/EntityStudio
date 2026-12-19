package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The clips of a source its record keeps a setting for ({@link SourceClipSettings}), as rows of the source's Inspector:
 * a row per clip, saying which of the two are on and whether the import still writes a clip of that name, with a button
 * that forgets it. A name the import no longer writes (the clip was renamed or taken out of the file) is kept for good
 * otherwise, and is laid over any clip of that name that comes back; these rows are the one place it shows.
 */
public final class SourceClipRows {

    /** The group's id, so a scenario can find it. */
    public static final String GROUP_ID = "es_import_kept_clips";

    private SourceClipRows() {}

    /**
     * Adds the group to {@code parent}.
     *
     * @param kept     what the record keeps now: asked every tick, and the rows built again when it is another (a clip
     *                 editor's Save, or a row's own button)
     * @param imported whether the import wrote a clip of that name
     * @param forget   forgets what is kept for the clip of that name
     */
    public static void add(
            ConfiguratorGroup parent,
            Supplier<SourceClipSettings> kept,
            Predicate<String> imported,
            Consumer<String> forget) {
        var group = new ConfiguratorGroup("", false);
        group.setId(GROUP_ID);
        group.setTips("es.import.kept_clips.tips");
        SourceClipSettings[] shown = {kept.get()};
        fill(group, shown[0], imported, forget);
        group.addEventListener(UIEvents.TICK, e -> {
            SourceClipSettings now = kept.get();
            if (now != shown[0]) {
                boolean changed = !now.equals(shown[0]);
                shown[0] = now;
                if (changed) {
                    fill(group, now, imported, forget);
                }
            }
        });
        parent.addConfigurator(group);
    }

    /** The id of the row of the clip called {@code clip}, and of its button. */
    public static String rowId(String clip) {
        return "es_import_kept_clip_" + clip.replaceAll("[^A-Za-z0-9_]", "_");
    }

    public static String removeId(String clip) {
        return "es_import_kept_clip_remove_" + clip.replaceAll("[^A-Za-z0-9_]", "_");
    }

    private static void fill(
            ConfiguratorGroup group, SourceClipSettings kept, Predicate<String> imported, Consumer<String> forget) {
        group.removeAllConfigurators();
        group.setLabel(Component.translatable("es.import.kept_clips")
                .append(" (" + kept.byClip().size() + ")"));
        if (kept.isEmpty()) {
            var none = new Configurator();
            none.setLabel(Component.translatable("es.import.kept_clips.none").withStyle(ChatFormatting.GRAY));
            group.addConfigurator(none);
            return;
        }
        kept.byClip().forEach((clip, flags) -> {
            boolean there = imported.test(clip);
            MutableComponent label = Component.literal(clip);
            if (!there) {
                label.append(Component.literal("  "))
                        .append(Component.translatable("es.import.kept_clips.missing")
                                .withStyle(ChatFormatting.GOLD));
            }
            List<Component> on = new ArrayList<>(2);
            if (flags.enableRootMotion()) {
                on.add(Component.translatable("es.clip.root_motion"));
            }
            if (flags.forceRootLock()) {
                on.add(Component.translatable("es.clip.force_root_lock"));
            }
            MutableComponent which = Component.literal("  ");
            for (int i = 0; i < on.size(); i++) {
                which.append(i == 0 ? Component.empty() : Component.literal(" · "))
                        .append(on.get(i));
            }
            label.append(which.withStyle(ChatFormatting.GRAY));
            var row = new Configurator();
            row.setLabel(label);
            row.setId(rowId(clip));
            ConfiguratorLayouts.shrinkLabel(row);
            // the name takes the row, the button only its words
            row.inlineContainer.layout(l -> {
                l.flex(Float.NaN);
                l.flexShrink(0);
            });
            var remove = new Button();
            remove.setText(Component.translatable("es.import.kept_clips.remove"));
            remove.setId(removeId(clip));
            remove.style(style -> style.tooltips(Component.translatable("es.import.kept_clips.remove.tips")));
            remove.setOnClick(e -> forget.accept(clip));
            row.addInlineChild(remove);
            // on the name, not the row's help icon: that would push this row's button out of line with the others'
            if (!there) {
                row.label.style(style -> style.tooltips(Component.translatable("es.import.kept_clips.missing.tips")));
            }
            group.addConfigurator(row);
        });
    }
}
