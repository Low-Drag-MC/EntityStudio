package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.elements.VirtualItemHeightMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.VirtualScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The import settings of one source model as inspector rows, and what the import writes, one row per asset the file
 * holds. The settings answer per-model questions ({@code rotateY180}: which way the model was authored), and rotating
 * the prefab afterwards is no substitute: anything that builds a tree from the source again (a drop into the
 * Hierarchy, {@code CharacterExample}) throws the rotation away.
 *
 * <p>Changing one re-imports: the derived cache is what the setting produced, so a setting the cache does not match is
 * a lie that survives until the file changes. Each edit costs a parse of the whole model, which is why these are rows
 * rather than live sliders.
 *
 * <p>The import dialog builds the same rows, where a change only changes what the dialog will do.
 */
public final class ImportSettingsEditor {

    private ImportSettingsEditor() {}

    /**
     * Rows for {@code settings}, handing a whole new record to {@code onChange} after each edit: a record, so the
     * caller sees "the settings changed" as one event with one re-import.
     *
     * @param contents what the file holds, per kind, a row each; empty when it is not known
     * @param meshGroups per mesh, the {@link MeshGroup#path} of the node it sits under, when it is under one
     */
    public static IConfigurable of(
            Supplier<ImportSettings> settings,
            Consumer<ImportSettings> onChange,
            Map<ImportedKind, List<String>> contents,
            Map<String, String> meshGroups) {
        return IConfigurable.create(group -> {
            addSettingRows(group, settings, onChange, EnumSet.allOf(ImportedKind.class));
            addContentRows(
                    group,
                    () -> settings.get().selection(),
                    selection -> onChange.accept(settings.get().withSelection(selection)),
                    contents,
                    meshGroups,
                    (kind, name) -> Component.literal(name));
        });
    }

    /**
     * The kinds a size or a facing reaches: everything with positions baked into it (the rig's bind pose, the
     * vertices, the clips' tracks, the bodies' shapes). A material has none.
     */
    private static final Set<ImportedKind> SHAPED =
            EnumSet.of(ImportedKind.SKELETON, ImportedKind.MESH, ImportedKind.ANIMATION, ImportedKind.PHYSICS);

    /** Whether any setting changes what an import of {@code kinds} writes. */
    public static boolean hasSettingsFor(Set<ImportedKind> kinds) {
        return !Collections.disjoint(SHAPED, kinds);
    }

    /**
     * The conversion settings that reach {@code kinds}: size and facing for anything with positions in
     * it, Create Physics Asset for physics, loop and root motion for clips alone.
     */
    public static void addSettingRows(
            ConfiguratorGroup group,
            Supplier<ImportSettings> settings,
            Consumer<ImportSettings> onChange,
            Set<ImportedKind> kinds) {
        if (!Collections.disjoint(SHAPED, kinds)) {
            // above Scale Factor, because it is the one normally used: glTF carries no unit convention, so "how tall
            // should this be" is answerable and "multiply every vertex by 0.024" is not. Zero hands control back.
            group.addConfigurator(number(
                    "es.import.fit_height",
                    "es.import.fit_height.tips",
                    0f,
                    64f,
                    () -> settings.get().fitHeight(),
                    value -> onChange.accept(settings.get().withFitHeight(value))));
            group.addConfigurator(number(
                    "es.import.scale",
                    "es.import.scale.tips",
                    0.0001f,
                    100f,
                    () -> settings.get().scale(),
                    value -> onChange.accept(settings.get().withScale(value))));
            group.addConfigurator(bool(
                    "es.import.rotate_y180",
                    "es.import.rotate_y180.tips",
                    () -> settings.get().rotateY180(),
                    value -> onChange.accept(settings.get().withRotateY180(value))));
        }
        if (kinds.contains(ImportedKind.MESH)) {
            var combine = new SelectorConfigurator<>(
                    "es.import.combine_meshes",
                    () -> settings.get().combineMeshes(),
                    value -> onChange.accept(settings.get().withMeshesCombined(value)),
                    CombineMeshes.NONE,
                    true,
                    List.of(CombineMeshes.values()),
                    EnumAccessor::getEnumDisplayKey);
            combine.setTips("es.import.combine_meshes.tips");
            combine.setId(rowId("es.import.combine_meshes"));
            group.addConfigurator(combine);
            group.addConfigurator(bool(
                    "es.import.generate_lods",
                    "es.import.generate_lods.tips",
                    () -> settings.get().generateLods(),
                    value -> onChange.accept(settings.get().withLodsGenerated(value))));
        }
        if (kinds.contains(ImportedKind.PHYSICS)) {
            group.addConfigurator(bool(
                    "es.import.create_physics_asset",
                    "es.import.create_physics_asset.tips",
                    () -> settings.get().createPhysicsAsset(),
                    value -> onChange.accept(settings.get().withPhysicsAssetCreated(value))));
        }
        if (!kinds.contains(ImportedKind.ANIMATION)) {
            return;
        }
        group.addConfigurator(bool(
                "es.import.default_loop",
                "es.import.default_loop.tips",
                () -> settings.get().defaultLoop(),
                value -> onChange.accept(settings.get().withDefaultLoop(value))));
        group.addConfigurator(bool(
                "es.import.extract_root_motion",
                "es.import.extract_root_motion.tips",
                () -> settings.get().extractRootMotion(),
                value -> onChange.accept(settings.get().withRootMotion(value))));
        group.addConfigurator(bool(
                "es.import.extract_vertical_root_motion",
                "es.import.extract_vertical_root_motion.tips",
                () -> settings.get().extractVerticalRootMotion(),
                value -> onChange.accept(settings.get().withVerticalRootMotion(value))));
        group.addConfigurator(bool(
                "es.import.extract_root_motion_turn",
                "es.import.extract_root_motion_turn.tips",
                () -> settings.get().extractRootMotionTurn(),
                value -> onChange.accept(settings.get().withRootMotionTurn(value))));
        group.addConfigurator(bool(
                "es.import.bake_helper_joints",
                "es.import.bake_helper_joints.tips",
                () -> settings.get().bakeHelperJoints(),
                value -> onChange.accept(settings.get().withHelperJointsBaked(value))));
    }

    /**
     * One group per kind the file has: a switch for the whole kind first, then a row per asset. The switch is Unity's
     * Import Animation / Material Creation Mode: off takes out everything of the kind, including whatever a re-exported
     * file adds later. The rows take single assets out; see {@link ImportSelection#withItem} for why emptying them by
     * hand turns the switch off too.
     *
     * @param meshGroups per mesh, the {@link MeshGroup#path} of the node it sits under: shown beside its name, and
     *     matched by the filter, so a group can be picked by its name. A group merged into one mesh is in the group
     *     its node was in.
     * @param label what an asset's row reads: its name, or more (the dialog adds where it will land)
     */
    public static void addContentRows(
            ConfiguratorGroup group,
            Supplier<ImportSelection> selection,
            Consumer<ImportSelection> onChange,
            Map<ImportedKind, List<String>> contents,
            Map<String, String> meshGroups,
            BiFunction<ImportedKind, String, Component> label) {
        for (ImportedKind kind : ImportedKind.values()) {
            List<String> names = contents.getOrDefault(kind, List.of());
            if (names.isEmpty()) {
                continue;
            }
            Map<String, String> groups = kind == ImportedKind.MESH ? meshGroups : Map.of();
            ConfiguratorGroup kindGroup = new ConfiguratorGroup();
            kindGroup.setId("es_import_group_" + kind.folder);
            // "Animations (3/104)", kept current as rows are ticked: counted again only when the selection is another
            // (it is a record, replaced by every change), not every tick over every asset
            Function<ImportSelection, Component> title = now -> Component.translatable(kind.titleKey())
                    .append(" ("
                            + names.stream()
                                    .filter(name -> now.includes(kind, name))
                                    .count()
                            + "/" + names.size() + ")");
            ImportSelection[] titled = {selection.get()};
            kindGroup.setLabel(title.apply(titled[0]));
            kindGroup.addEventListener(UIEvents.TICK, e -> {
                ImportSelection now = selection.get();
                if (now != titled[0]) {
                    titled[0] = now;
                    kindGroup.setLabel(title.apply(now));
                }
            });
            kindGroup.setCollapse(kind == ImportedKind.ANIMATION && names.size() > 12);
            var all = new BooleanConfigurator(
                    "es.import.all",
                    () -> selection.get().includesKind(kind),
                    on -> onChange.accept(selection.get().withKind(kind, on)),
                    true,
                    true);
            all.setTips("es.import.all.tips");
            all.setId("es_import_kind_" + kind.folder);
            kindGroup.addConfigurator(all);
            Function<String, BooleanConfigurator> row = name -> {
                var made = new BooleanConfigurator(
                        "",
                        () -> selection.get().includes(kind, name),
                        on -> onChange.accept(selection.get().withItem(kind, name, on, names)),
                        true,
                        true);
                made.setLabel(withGroup(label.apply(kind, name), groups.get(name)));
                made.setId(itemId(kind, name));
                return made;
            };
            if (names.size() <= LISTED_ROWS) {
                for (String name : names) {
                    kindGroup.addConfigurator(row.apply(name));
                }
            } else {
                kindGroup.addConfigurator(filteredRows(kind, names, groups, selection, onChange, row));
            }
            group.addConfigurator(kindGroup);
        }
    }

    private static Component withGroup(Component label, @Nullable String path) {
        return path == null
                ? label
                : label.copy().append(Component.literal("  " + path).withStyle(ChatFormatting.GRAY));
    }

    /** The most asset rows a kind lists in the panel itself; more scroll in a list of their own. */
    private static final int LISTED_ROWS = 16;

    /** How tall an asset row is drawn, for the list's first guess at where each row lies before it has measured it. */
    private static final float ROW_HEIGHT = 15f;

    /**
     * A kind with more assets than {@link #LISTED_ROWS}: a filter over them, ticks for what it shows, and their rows in
     * a list at most that tall, each built as it scrolls into view. A scene exported a part at a time holds eleven
     * thousand meshes, and a row each built, laid out and asked for its value every tick held the editor for a second
     * on every selection of the source; ticking them one at a time is no way to pick the roof.
     *
     * <p>The filter matches the group path and the name together ({@code 07 Roof / iron}), ignoring case: as plain
     * text, or as a regular expression found anywhere in it. One that does not compile is shown red and leaves the
     * list as the last one that did.
     */
    private static Configurator filteredRows(
            ImportedKind kind,
            List<String> names,
            Map<String, String> groups,
            Supplier<ImportSelection> selection,
            Consumer<ImportSelection> onChange,
            Function<String, BooleanConfigurator> row) {
        List<String> keys = new ArrayList<>(names.size());
        for (String name : names) {
            String path = groups.get(name);
            keys.add(path == null ? name : path + MeshGroup.SEPARATOR + name);
        }
        var list = new VirtualScrollerView<String>();
        list.virtualScrollerViewStyle(
                style -> style.itemHeightMode(VirtualItemHeightMode.VARIABLE).estimatedItemHeight(ROW_HEIGHT));
        list.setItemUIProvider(row::apply);

        var field = new TextField();
        field.setId("es_import_filter_" + kind.folder);
        field.textFieldStyle(style -> style.placeholder(Component.translatable("es.import.filter")));
        field.style(style -> style.tooltips(Component.translatable("es.import.filter.tips")));
        field.layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });
        var regex = new Toggle();
        regex.setText(Component.translatable("es.import.filter.regex"));
        // the label is flex-sized: without its own width, next to a field that takes the rest it gets none
        regex.toggleLabel.textStyle(style -> style.adaptiveWidth(true));
        regex.setId("es_import_filter_regex_" + kind.folder);
        regex.style(style -> style.tooltips(Component.translatable("es.import.filter.regex.tips")));
        regex.layout(l -> l.flexShrink(0));
        var matched = new Label();
        matched.setId("es_import_filter_matched_" + kind.folder);
        matched.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        matched.layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });

        List<String> shown = new ArrayList<>(names);
        int[] normalColor = {0};
        boolean[] red = {false};
        Runnable refilter = () -> {
            Predicate<String> matches = matcher(field.getValue(), Boolean.TRUE.equals(regex.getValue()));
            boolean bad = matches == null;
            if (bad != red[0]) {
                if (!red[0]) {
                    normalColor[0] = field.getTextFieldStyle().textColor();
                }
                red[0] = bad;
                field.textFieldStyle(style -> style.textColor(bad ? style.errorColor() : normalColor[0]));
            }
            if (bad) {
                return;
            }
            shown.clear();
            for (int i = 0; i < names.size(); i++) {
                if (matches.test(keys.get(i))) {
                    shown.add(names.get(i));
                }
            }
            float height = Math.max(1, Math.min(shown.size(), LISTED_ROWS)) * ROW_HEIGHT;
            list.layout(layout -> layout.height(height));
            // back to the top by the scroll bar, which the next layout puts the list back to; built at the new height,
            // as the viewport keeps its old one until then and a list grown back from a few rows would build only those
            list.verticalScroller.setNormalizedValue(0, false);
            list.setItems(shown);
            list.refreshVisibleItems(0, height);
            matched.setValue(Component.translatable("es.import.filter.matched", shown.size(), names.size()));
        };
        field.setTextResponder(text -> refilter.run());
        regex.setOnToggleChanged(on -> refilter.run());
        refilter.run();

        var search = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        search.addChildren(field, regex);
        var tools = new UIElement().layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.wrap(FlexWrap.WRAP);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        // a selection that comes out the same is not handed on: in the Inspector every change imports the model again
        Consumer<Function<ImportSelection, Predicate<String>>> pick = on -> {
            ImportSelection now = selection.get();
            ImportSelection next = now.withItems(kind, shown, on.apply(now), names);
            if (!next.equals(now)) {
                onChange.accept(next);
            }
        };
        tools.addChildren(
                selectButton(
                        "es_import_filter_select_all_" + kind.folder,
                        "es.import.filter.select_all",
                        "es.import.filter.select_all.tips",
                        () -> pick.accept(now -> name -> true)),
                selectButton(
                        "es_import_filter_select_none_" + kind.folder,
                        "es.import.filter.select_none",
                        "es.import.filter.select_none.tips",
                        () -> pick.accept(now -> name -> false)),
                selectButton(
                        "es_import_filter_invert_" + kind.folder,
                        "es.import.filter.invert",
                        "es.import.filter.invert.tips",
                        () -> pick.accept(now -> name -> !now.includes(kind, name))),
                matched);

        var holder = new Configurator();
        holder.lineContainer.setDisplay(false);
        holder.addChildren(search, tools, list);
        return holder;
    }

    /**
     * Whether a row's key matches {@code text}, ignoring case: as plain text, or as a regular expression found
     * anywhere in it. Null when the expression does not compile.
     */
    @Nullable
    static Predicate<String> matcher(String text, boolean regex) {
        if (text.isEmpty()) {
            return key -> true;
        }
        try {
            Pattern pattern = Pattern.compile(
                    regex ? text : Pattern.quote(text), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            return key -> pattern.matcher(key).find();
        } catch (PatternSyntaxException e) {
            return null;
        }
    }

    private static Button selectButton(String id, String key, String tips, Runnable action) {
        var button = new Button();
        button.setText(Component.translatable(key));
        button.setId(id);
        button.style(style -> style.tooltips(Component.translatable(tips)));
        button.setOnClick(e -> action.run());
        return button;
    }

    /** The id an asset's row carries, so a scenario can find the row of a named asset. */
    public static String itemId(ImportedKind kind, String name) {
        return "es_import_item_" + kind.folder + "_" + name.replaceAll("[^A-Za-z0-9_]", "_");
    }

    /** The tips key is a literal at every call: {@code LangCoverageTest} only sees literals. */
    private static BooleanConfigurator bool(String key, String tips, Supplier<Boolean> get, Consumer<Boolean> set) {
        var row = new BooleanConfigurator(key, get, set, get.get(), true);
        row.setTips(tips);
        row.setId(rowId(key));
        return row;
    }

    private static NumberConfigurator number(
            String key, String tips, float min, float max, Supplier<Float> get, Consumer<Float> set) {
        var row = new NumberConfigurator(key, get::get, value -> set.accept(value.floatValue()), get.get(), true);
        row.setRange(min, max);
        row.setTips(tips);
        row.setId(rowId(key));
        return row;
    }

    /** {@code es.import.default_loop} → {@code es_import_default_loop}, so a scenario can find a setting's row. */
    private static String rowId(String key) {
        return key.replace('.', '_');
    }

    /**
     * Re-imports {@code updated}, on the assumption the caller has already stored it. It does not write the source
     * back: the caller owns the provider it came from, and a helper here would have to guess which. Store first: the
     * library's record is what later cache checks ({@code SourceCache.checkAll}) compare against, so the two must
     * agree.
     */
    public static void apply(SourceModel updated) {
        // without the names left out: Select All over a filtered list of thousands would log them all on every click
        ImportSettings settings = updated.settings();
        EntityStudio.LOGGER.info(
                "[es] re-importing {} with {}, kinds off {}, {} asset(s) left out",
                updated.fileName(),
                settings.withSelection(ImportSelection.ALL),
                settings.selection().skipped(),
                settings.selection().excluded().values().stream()
                        .mapToInt(Set::size)
                        .sum());
        SourceCache.ensureParsed(updated);
    }
}
