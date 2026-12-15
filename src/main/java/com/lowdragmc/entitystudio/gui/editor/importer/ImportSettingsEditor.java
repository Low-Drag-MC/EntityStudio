package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.VirtualItemHeightMode;
import com.lowdragmc.lowdraglib2.gui.ui.elements.VirtualScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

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
     */
    public static IConfigurable of(
            Supplier<ImportSettings> settings,
            Consumer<ImportSettings> onChange,
            Map<ImportedKind, List<String>> contents) {
        return IConfigurable.create(group -> {
            addSettingRows(group, settings, onChange, EnumSet.allOf(ImportedKind.class));
            addContentRows(
                    group,
                    () -> settings.get().selection(),
                    selection -> onChange.accept(settings.get().withSelection(selection)),
                    contents,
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
            group.addConfigurator(bool(
                    "es.import.combine_static_meshes",
                    "es.import.combine_static_meshes.tips",
                    () -> settings.get().combineStaticMeshes(),
                    value -> onChange.accept(settings.get().withStaticMeshesCombined(value))));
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
     * @param label what an asset's row reads: its name, or more (the dialog adds where it will land)
     */
    public static void addContentRows(
            ConfiguratorGroup group,
            Supplier<ImportSelection> selection,
            Consumer<ImportSelection> onChange,
            Map<ImportedKind, List<String>> contents,
            BiFunction<ImportedKind, String, Component> label) {
        for (ImportedKind kind : ImportedKind.values()) {
            List<String> names = contents.getOrDefault(kind, List.of());
            if (names.isEmpty()) {
                continue;
            }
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
                made.setLabel(label.apply(kind, name));
                made.setId(itemId(kind, name));
                return made;
            };
            if (names.size() <= LISTED_ROWS) {
                for (String name : names) {
                    kindGroup.addConfigurator(row.apply(name));
                }
            } else {
                kindGroup.addConfigurator(scrolledRows(names, row));
            }
            group.addConfigurator(kindGroup);
        }
    }

    /** The most asset rows a kind lists in the panel itself; more scroll in a list of their own. */
    private static final int LISTED_ROWS = 16;

    /** How tall an asset row is drawn, for the list's first guess at where each row lies before it has measured it. */
    private static final float ROW_HEIGHT = 15f;

    /**
     * A kind with more assets than {@link #LISTED_ROWS}: their rows in a list that tall, each built as it scrolls into
     * view. A scene exported a part at a time holds eleven thousand meshes, and a row each built, laid out and asked
     * for its value every tick held the editor for a second on every selection of the source.
     */
    private static Configurator scrolledRows(List<String> names, Function<String, BooleanConfigurator> row) {
        float height = LISTED_ROWS * ROW_HEIGHT;
        var list = new VirtualScrollerView<String>();
        list.virtualScrollerViewStyle(
                style -> style.itemHeightMode(VirtualItemHeightMode.VARIABLE).estimatedItemHeight(ROW_HEIGHT));
        list.layout(layout -> layout.height(height));
        list.setItemUIProvider(row::apply);
        list.setItems(names);
        list.refreshVisibleItems(0, height);
        var holder = new Configurator();
        holder.lineContainer.setDisplay(false);
        holder.addChild(list);
        return holder;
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
        EntityStudio.LOGGER.info("[es] re-importing {} with {}", updated.fileName(), updated.settings());
        SourceCache.ensureParsed(updated);
    }
}
