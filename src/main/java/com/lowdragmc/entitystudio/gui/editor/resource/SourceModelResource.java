package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportReport;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSelection;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettingsEditor;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImporter;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceImportContext;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Source model container — where a model file becomes a <b>source</b>: the menu picks a glb/gltf/obj,
 * a file dropped here does the same, and both open the import dialog ({@link ModelImportDialog}),
 * which copies it into the managed {@code sources/} folder and parses what it picks into
 * {@code cache/<uuid>/} ({@link SourceCache}). Every derived resource shows up read-only in its own
 * type's panel. The same dialog can also write a file's contents as separate assets instead.
 */
public class SourceModelResource extends Resource<SourceModel> {
    public static final SourceModelResource INSTANCE = new SourceModelResource();

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.SOURCE_MODEL;
    }

    @Override
    public String getName() {
        return "es_source";
    }

    @Override
    public void buildBuiltin(ResourceInstance<SourceModel> resourceInstance) {
        super.buildBuiltin(resourceInstance);
        // expose the parsed caches to the other resource panels on startup
        SourceCache.init();
    }

    @Override
    public Tag serializeResource(SourceModel source, HolderLookup.Provider provider) {
        CompoundTag tag = new CompoundTag();
        tag.putString("file", source.fileName());
        tag.putString("uuid", source.uuid());
        CompoundTag settings = new CompoundTag();
        settings.putFloat("scale", source.settings().scale());
        settings.putBoolean("rotateY180", source.settings().rotateY180());
        settings.putBoolean("defaultLoop", source.settings().defaultLoop());
        settings.putBoolean("extractRootMotion", source.settings().extractRootMotion());
        settings.putFloat("fitHeight", source.settings().fitHeight());
        settings.putBoolean("extractVerticalRootMotion", source.settings().extractVerticalRootMotion());
        settings.putBoolean("extractRootMotionTurn", source.settings().extractRootMotionTurn());
        settings.put("selection", source.settings().selection().toTag());
        settings.putBoolean("bakeHelperJoints", source.settings().bakeHelperJoints());
        settings.putBoolean("createPhysicsAsset", source.settings().createPhysicsAsset());
        tag.put("settings", settings);
        return tag;
    }

    @Override
    public SourceModel deserializeResource(Tag tag, HolderLookup.Provider provider) {
        if (tag instanceof CompoundTag compound) {
            CompoundTag settings = compound.getCompound("settings");
            return new SourceModel(
                    compound.getString("file"),
                    compound.getString("uuid"),
                    new ImportSettings(
                            settings.getFloat("scale"),
                            settings.getBoolean("rotateY180"),
                            settings.getBoolean("defaultLoop"),
                            // a missing flag means "not written yet", and the default for this one
                            // is on — reading it as false would quietly disable extraction
                            !settings.contains("extractRootMotion") || settings.getBoolean("extractRootMotion"),
                            // ⚠️ Same shape, and it matters more here: every source saved before the
                            // import learned to fit has no key, and reading that as 0 would leave
                            // the whole library at its raw glTF units the next time it re-imports
                            settings.contains("fitHeight")
                                    ? settings.getFloat("fitHeight")
                                    : ImportSettings.DEFAULT.fitHeight(),
                            // absent is the default, on: a source saved before the option is
                            // re-imported with its height lifted, as a new one would be
                            !settings.contains("extractVerticalRootMotion")
                                    ? ImportSettings.DEFAULT.extractVerticalRootMotion()
                                    : settings.getBoolean("extractVerticalRootMotion"),
                            // the same: absent is the default, on
                            !settings.contains("extractRootMotionTurn")
                                    ? ImportSettings.DEFAULT.extractRootMotionTurn()
                                    : settings.getBoolean("extractRootMotionTurn"),
                            ImportSelection.fromTag(settings.getCompound("selection")),
                            // absent reads as false, which is the default: nothing baked
                            settings.getBoolean("bakeHelperJoints"),
                            settings.getBoolean("createPhysicsAsset")));
        }
        return SourceModel.create("missing.glb");
    }

    /**
     * Shows the selected source's <b>import settings</b> in the editor's inspector, and re-imports
     * when one changes.
     *
     * <p>The settings were persisted, hashed into the cache's freshness check and read by the
     * importer, and had no UI at all — so {@code rotateY180}, which exists precisely to answer a
     * per-model question ("does this thing face the way Minecraft thinks forward is"), could only be
     * answered one way. A model authored the other way round came in backwards with nothing to do
     * but rotate the prefab afterwards, and that is lost the moment anything rebuilds the prefab
     * from the source.
     *
     * <p>Writing the resource back is what makes it stick, and {@code ensureParsed} then sees a
     * settings hash the cache does not match and re-imports. Both are needed: the record alone is a
     * setting the derived data disagrees with.
     *
     * <p>⚠️ <b>Nothing selected clears only what this panel showed.</b> Pressing one of a source's
     * sub-tiles deselects the panel's cell (one selection across the panel), and clearing the
     * Inspector outright there emptied it of the object whose rows the sub-tile was about to be
     * dragged onto.
     *
     * @param shown what this panel last put in the Inspector, or null
     * @return what it shows now, or null
     */
    @Nullable
    private static IConfigurable inspectImportSettings(
            ResourceProviderContainer<SourceModel> container,
            IResourceProvider<SourceModel> provider,
            @Nullable IResourcePath path,
            @Nullable IConfigurable shown) {
        var editor = container.getEditor();
        if (editor == null) {
            return null; // headless (uitest fixtures build the library without a panel)
        }
        SourceModel selected = path == null ? null : provider.getResource(path);
        if (selected == null) {
            if (shown != null && editor.inspectorView.inspector.getInspectedConfigurable() == shown) {
                editor.inspectorView.clear();
            }
            return null;
        }
        // Held in a one-element array rather than read back through the provider each time: an edit
        // replaces the record, and the rows have to see the one they just produced rather than the
        // one still on disk if a write is refused.
        SourceModel[] current = {selected};
        IConfigurable settings = ImportSettingsEditor.of(
                () -> current[0].settings(),
                changed -> {
                    current[0] = new SourceModel(current[0].fileName(), current[0].uuid(), changed);
                    provider.addResource(path, current[0]);
                    ImportSettingsEditor.apply(current[0]);
                },
                SourceCache.contentsOf(selected));
        editor.inspectorView.clear();
        editor.inspectorView.inspect(settings);
        return settings;
    }

    /** One parsed cache file, ready to be shown as a drawer tile and decoded into a drag payload. */
    private record SubResourceEntry(ImportedKind kind, File file, String name) {}

    /** Scans {@code cache/<uuid>/} for parsed sub-resources, in fixed kind order, names sorted. */
    private static List<SubResourceEntry> listSubResources(SourceModel source) {
        List<SubResourceEntry> entries = new ArrayList<>();
        File dir = SourceCache.cacheDir(source.uuid());
        for (ImportedKind kind : ImportedKind.values()) {
            File[] files = new File(dir, kind.folder).listFiles((d, name) -> name.endsWith(".nbt"));
            if (files == null) continue;
            Arrays.sort(files, Comparator.comparing(File::getName));
            for (File file : files) {
                entries.add(new SubResourceEntry(kind, file, stripSuffix(file.getName(), kind.extension())));
            }
        }
        return entries;
    }

    /**
     * Unity-style expandable tile: a source with parsed sub-resources carries a ▶ arrow on its
     * thumbnail, and expanding inserts a drawer into the panel's own grid <b>as a sibling of the
     * cell</b> — not inside it. That is what makes it behave: the cell keeps its normal size, the
     * tiles fill out the row the cell is on and wrap with the grid, and the cells after them flow
     * on as usual. Nested inside the cell instead, the cell itself grew past the right edge of a panel
     * that has no horizontal scrollbar, and shoved every following row around when it grew taller.
     *
     * <p>No background behind them: one that follows the wrapping has to be painted per row after
     * layout, and the approximations that do not (one wash per tile, or one box around the group)
     * both look worse than nothing.
     *
     * <p>Sub-tiles are draggable with the DECODED asset value (what asset-reference drops
     * accept), and share ONE selection with the panel's own cells: a source and its parsed
     * children are all standalone resources, so only one of them at a time is the selected thing
     * (see {@link SubSelection}).
     */
    @Override
    public ResourceProviderContainer<SourceModel> createResourceProviderContainer(
            IResourceProvider<SourceModel> provider) {
        var container = new ResourceProviderContainer<>(provider) {
            /** One highlight across every drawer in this panel — see {@link SubSelection}. */
            private final SubSelection subSelection = new SubSelection();
            /** The import settings this panel put in the Inspector, see {@link #inspectImportSettings}. */
            @Nullable
            private IConfigurable shownSettings;
            /** Each kind's own container over the cache, see {@link #openSubResource}. */
            private final Map<ImportedKind, ResourceProviderContainer<?>> openers = new HashMap<>();

            {
                // picking a sub-tile drops the panel's own selected cell, so the two halves of the
                // library behave like one selection rather than two that can both be lit at once
                subSelection.clearPanelSelection = () -> selectResource(null, false);
            }

            /** Picking a real resource cell drops whatever sub-tile was lit, in any drawer. */
            @Override
            public void selectResource(@Nullable IResourcePath resourcePath, boolean notify) {
                // also on a null path — that is the base class's "clicked empty space" deselect,
                // and leaving the sub-tile lit there breaks the one-selection rule this class
                // documents. The re-entrancy flag is what makes that safe: SubSelection.select
                // itself calls back in here with null to drop the cell selection.
                if (!subSelection.selecting) {
                    subSelection.clearTile();
                }
                super.selectResource(resourcePath, notify);
                shownSettings = inspectImportSettings(this, provider, resourcePath, shownSettings);
            }

            /**
             * A sub-resource opened the way double-clicking it on its own type's cache tab opens it — a clip
             * in the clip editor, read-only, and so on — by that type's own container over the cache, kept
             * hidden in this panel the way the asset browser keeps one per folder. A type whose tab opens
             * nothing (meshes) opens nothing here either.
             */
            private void openSubResource(SubResourceEntry entry) {
                var opener = openers.computeIfAbsent(entry.kind(), kind -> openerFor(kind.resource()));
                if (opener != null) {
                    opener.editResource(new FilePath(entry.file()));
                }
            }

            @Nullable
            private <T> ResourceProviderContainer<T> openerFor(Resource<T> resource) {
                var cache = SourceCache.providerOf(resource);
                if (cache == null) return null;
                var opener = resource.createResourceProviderContainer(cache);
                opener.setHeadless(true);
                opener.setEditor(getEditor());
                opener.setDisplay(false);
                addChild(opener);
                return opener;
            }

            @Override
            protected UIElement createResourceUI(IResourcePath key) {
                var cell = super.createResourceUI(key);
                SourceModel source = provider.getResource(key);
                if (source == null || cell.getChildren().size() < 2) return cell;
                List<SubResourceEntry> subResources = listSubResources(source);
                if (subResources.isEmpty()) return cell; // nothing parsed -> plain tile, no arrow
                cell.getChildren().getFirst().addChild(createExpandToggle(key, cell, source));
                return cell;
            }

            /** A model file dropped here opens the import dialog, whichever provider tab is showing. */
            @Override
            protected void onFilesDropped(UIEvent event) {
                if (!ModelImportDialog.acceptDrop(this, event)) {
                    super.onFilesDropped(event);
                }
            }

            /**
             * Rebuilding the grid throws every cell away, and the open drawers with them.
             */
            @Override
            public void reloadResourceContainer() {
                openDrawers.clear();
                subSelection.clearTile();
                super.reloadResourceContainer();
            }

            /** The sub-tiles currently inserted into the grid, by the source they belong to. */
            private final Map<IResourcePath, List<UIElement>> openDrawers = new HashMap<>();

            /**
             * The expand arrow, and the whole of what expanding means: the sub-tiles are inserted
             * into the panel's own wrap grid <b>as siblings right after the parent cell</b>.
             *
             * <p>They used to live inside the cell, which is where the layout went wrong: a cell is
             * one item of the grid, so however the drawer wrapped internally the CELL still grew —
             * past the right edge of a panel that has no horizontal scrollbar — and growing it
             * taller shoved every following row around. As siblings they are ordinary grid items:
             * the grid wraps them itself, the run continues on the next row, and everything after
             * simply flows on. This is what Unity does with sub-assets.
             */
            private UIElement createExpandToggle(IResourcePath key, UIElement cell, SourceModel source) {
                var toggle = new UIElement()
                        .setId("es_expand_" + key.getResourceName().replaceAll("[^A-Za-z0-9_]", "_"))
                        .layout(layout -> {
                            layout.positionType(TaffyPosition.ABSOLUTE);
                            layout.alignSelf(AlignItems.END);
                            layout.width(8);
                            layout.height(8);
                        })
                        // ▶ to open it out to the right, ◀ to fold it back — the arrow points the
                        // way the drawer travels, which is the only thing it can usefully mean
                        .style(style -> style.backgroundTexture(Icons.RIGHT_ARROW_NO_BAR_S));
                // Without this a quick open/close of the drawer bubbles a DOUBLE_CLICK to the
                // host cell, whose handler re-imports the source: the cache folder is deleted and
                // re-parsed on the render thread and a report dialog opens. stopPropagation on
                // MOUSE_DOWN does not cover it — DOUBLE_CLICK is a separate, later event.
                toggle.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
                toggle.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                    if (e.button != 0) return;
                    e.stopPropagation(); // not a click on the host cell
                    if (openDrawers.containsKey(key)) {
                        collapseDrawer(key);
                        toggle.style(style -> style.backgroundTexture(Icons.RIGHT_ARROW_NO_BAR_S));
                    } else {
                        // re-scanned rather than reusing the list this cell was built from: a
                        // re-import rewrites cache/<uuid>/ without rebuilding the panel, so the
                        // captured list would show deleted files and hide newly parsed ones
                        expandDrawer(key, cell, listSubResources(source));
                        toggle.style(style -> style.backgroundTexture(Icons.LEFT_ARROW_NO_BAR_S));
                    }
                });
                return toggle;
            }

            /**
             * Inserts one sub-tile per sub-resource straight after the parent cell, each an
             * ordinary grid item.
             *
             * <p>Individually rather than wrapped in one element, because a single element is one
             * grid item: it would be moved to a fresh row whole whenever the rest of the current
             * row could not hold all of it, instead of filling that row and continuing below. As
             * plain siblings the grid places them like anything else.
             *
             * <p>Siblings of the cell rather than children, so the cell keeps its normal size and
             * cannot be pushed past the right edge of a panel that has no horizontal scrollbar.
             */
            private void expandDrawer(IResourcePath key, UIElement cell, List<SubResourceEntry> subResources) {
                var instance = provider.getResourceInstance();
                boolean isList = instance.getDisplayMode() == Resource.DisplayMode.LIST;
                int uiWidth = instance.getUiWidth();
                int index = scrollerView.viewContainer.getChildren().indexOf(cell);
                if (index < 0) return;
                List<UIElement> tiles = new ArrayList<>(subResources.size());
                for (int i = 0; i < subResources.size(); i++) {
                    var tile = createSubResourceTile(
                            subResources.get(i), isList, uiWidth, subSelection, this::openSubResource);
                    scrollerView.addScrollViewChildAt(tile, index + 1 + i);
                    tiles.add(tile);
                }
                openDrawers.put(key, tiles);
            }

            private void collapseDrawer(IResourcePath key) {
                List<UIElement> tiles = openDrawers.remove(key);
                if (tiles == null) return;
                for (UIElement tile : tiles) {
                    if (subSelection.holds(tile)) {
                        subSelection.clearTile();
                    }
                    scrollerView.removeScrollViewChild(tile);
                }
            }

            /**
             * Cascade removal: dropping the panel entry alone leaves {@code cache/<uuid>/} and
             * the managed {@code sources/} file behind (the cache providers keep exposing dead
             * sub-resources). 2.2.32 semantics of the boolean: {@code true} only OPENS the
             * confirm dialog, whose callback performs the removal internally WITHOUT
             * re-entering this method — so the dialog is re-routed through a {@code false}
             * re-entry here, making every actual removal flow through the cascade below
             * exactly once.
             */
            @Override
            public void removeResource(IResourcePath path, boolean confirmed) {
                if (confirmed) {
                    if (path == null || !canRemove.test(path) || provider.getResource(path) == null) return;
                    Dialog.showCheckBox("ldlib.gui.editor.menu.remove", "editor.remove.confirm", result -> {
                                if (result) {
                                    removeResource(path, false);
                                }
                            })
                            .show(getEditor());
                    return;
                }
                SourceModel captured = path == null ? null : provider.getResource(path);
                super.removeResource(path, false);
                if (captured != null && !provider.hasResource(path)) {
                    // entry really removed -> delete cache/<uuid>/ + the managed source file
                    // (the cache providers drop the dead entries on their next rescan)
                    SourceCache.remove(captured);
                }
            }
        };
        // tile face: source icon over the managed file name
        // ⚠️ nothing decoded: the face is the same for every source, and the panel builds every tile at once
        container.setUiSupplier(path -> {
            var tile = new UIElement().layout(layout -> {
                layout.widthPercent(100);
                layout.heightPercent(100);
                layout.flexDirection(FlexDirection.COLUMN);
                layout.justifyContent(AlignContent.CENTER);
            });
            var icon = new UIElement()
                    .layout(layout -> {
                        layout.flex(1);
                        layout.widthPercent(100);
                    })
                    .style(style -> style.backgroundTexture(ESIcons.SOURCE_MODEL_BG));
            tile.addChildren(icon);
            return tile;
        });
        container.setOnMenu((c, menu) -> menu.leaf("entitystudio.import_gltf", () -> showImportDialog(c)));
        // drag a source tile into the Hierarchy = instantiate its object tree
        container.setOnDragProvider(provider::getResource);
        // double-click a source = validate & re-parse when stale (e.g. the glb was re-exported)
        container.setOnEdit((c, path) -> {
            SourceModel source = provider.getResource(path);
            if (source != null) {
                List<ImportIssue> issues = SourceCache.ensureParsed(source);
                boolean failed = issues.stream().anyMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR);
                ImportReport.show(
                        c.getModularUI(),
                        Component.literal(source.fileName()),
                        List.of(Component.translatable(
                                failed ? "es.import.report.failed" : "es.import.report.checked")),
                        issues);
            }
        });
        return container;
    }

    /**
     * The one selection shared by a panel's source models and every expanded sub-resource.
     *
     * <p>A source model and its parsed children are all standalone resources — the children just
     * cannot be added or removed — so picking any of them should unpick whatever was picked before,
     * wherever it lived. Previously each drawer owned a private highlight, which meant several
     * drawers could each show a selected tile at the same time, and none of them cleared the
     * panel's own selected cell.
     */
    private static final class SubSelection {
        @Nullable
        private UIElement tile;
        /** Clears the container's own resource selection; set once the container exists. */
        @Nullable
        private Runnable clearPanelSelection;

        boolean holds(UIElement candidate) {
            return tile == candidate;
        }

        /** True while {@link #select} is dropping the panel's own selection. */
        boolean selecting;

        void select(UIElement newTile) {
            clearTile();
            tile = newTile;
            newTile.style(style -> style.overlayTexture(ColorPattern.T_GREEN.rectTexture()));
            if (clearPanelSelection != null) {
                selecting = true;
                try {
                    clearPanelSelection.run();
                } finally {
                    selecting = false;
                }
            }
        }

        /** Called when the panel selects a real resource cell: the drawers must let go. */
        void clearTile() {
            if (tile != null) {
                tile.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
                tile = null;
            }
        }
    }

    /**
     * A sub-resource tile: grid mode mirrors a normal cell (icon box + name below), list mode is a
     * compact icon+name chip. Click selects it (green wash, one per drawer), dragging out carries
     * the decoded asset value, double-click opens it read-only; all kept away from the host cell's
     * own select/drag/reimport.
     */
    private static UIElement createSubResourceTile(
            SubResourceEntry entry,
            boolean isList,
            int uiWidth,
            SubSelection selection,
            Consumer<SubResourceEntry> open) {
        var tile = new UIElement();
        var name = new Label();
        name.setText(entry.name(), false);
        if (isList) {
            tile.layout(layout -> {
                layout.flexDirection(FlexDirection.ROW);
                layout.alignItems(AlignItems.CENTER);
                layout.gapAll(2);
                layout.paddingHorizontal(2);
            });
            name.textStyle(style ->
                    style.textAlignHorizontal(Horizontal.LEFT).fontSize(5).adaptiveWidth(true));
            var icon = new UIElement()
                    .layout(layout -> {
                        layout.width(8);
                        layout.height(8);
                    })
                    .style(style ->
                            style.backgroundTexture(entry.kind().resource().getIcon()));
            tile.addChildren(icon, name);
        } else {
            tile.layout(layout -> {
                layout.width(uiWidth);
                layout.flexDirection(FlexDirection.COLUMN);
                layout.gapAll(2);
            });
            var iconBox = new UIElement().layout(layout -> {
                layout.width(uiWidth);
                layout.height(uiWidth);
                layout.alignItems(AlignItems.CENTER);
                layout.justifyContent(AlignContent.CENTER);
            });
            var icon = new UIElement()
                    .layout(layout -> {
                        layout.widthPercent(60);
                        layout.heightPercent(60);
                    })
                    .style(style ->
                            style.backgroundTexture(entry.kind().resource().getIcon()));
            iconBox.addChild(icon);
            name.textStyle(style -> style.textAlignHorizontal(Horizontal.CENTER)
                    .textWrap(TextWrap.HOVER_ROLL)
                    .fontSize(5));
            name.setOverflowVisible(false);
            name.layout(layout -> layout.height(14));
            tile.addChildren(iconBox, name);
        }

        // no background of its own — the drawer around the whole group carries it
        // addressable by name, so a UI scenario can click a specific sub-resource rather than
        // guessing at a child index that shifts whenever a source parses one more clip
        tile.setId("es_sub_" + entry.name().replaceAll("[^A-Za-z0-9_]", "_"));
        boolean[] pressed = {false};
        tile.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0) return;
            e.stopPropagation(); // the host cell's select/drag/rename machinery must not fire
            pressed[0] = true;
            selection.select(tile);
        });
        tile.addEventListener(UIEvents.MOUSE_UP, e -> pressed[0] = false);
        tile.addEventListener(UIEvents.DOUBLE_CLICK, e -> {
            e.stopPropagation(); // the host cell's double-click re-imports the source
            open.accept(entry);
        });
        // the container's own cell-drag pattern: dragging out of the tile while pressed
        tile.addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    if (pressed[0] && tile.isMouseDown(0)) {
                        Object value = loadSubAsset(entry);
                        if (value != null) {
                            // carry the cache path: the decoded value is a fresh copy, and reference
                            // targets can't reverse-map a copy to its library entry by identity
                            // raw: a file's name, not a lang key
                            e.currentElement.startDrag(
                                    new DraggedAsset(value, new FilePath(entry.file())), TextTexture.raw(entry.name()));
                        }
                    }
                    pressed[0] = false;
                },
                true);
        return tile;
    }

    /** Cache file -> decoded asset value (Skeleton/Mesh/MaterialData/Clip), null on failure. */
    @Nullable
    private static Object loadSubAsset(SubResourceEntry entry) {
        try {
            CompoundTag wrapper = NbtIo.read(entry.file().toPath());
            if (wrapper == null) return null;
            // FileResourceProvider's on-disk wrapper: { type: <resource name>, data: <payload> }
            return entry.kind().decode(wrapper.getCompound("data"));
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to decode cached sub-resource {}", entry.file(), e);
            return null;
        }
    }

    /** The panel's menu: pick a file, then the import dialog, adding a new source to this panel. */
    private void showImportDialog(ResourceProviderContainer<SourceModel> container) {
        Dialog.showFileDialog(
                        "entitystudio.import_gltf",
                        LDLib2.getAssetsDir(),
                        true,
                        Dialog.suffixFilter(ModelImporter.extensions()),
                        file -> {
                            if (file != null && file.isFile()) {
                                ModelImportDialog.open(
                                        container,
                                        file,
                                        new ModelImportDialog.Request(
                                                ModelImportDialog.Mode.SOURCE,
                                                ModelImportDialog.defaultFolder(),
                                                null,
                                                (name, source) -> {
                                                    // the panel the Import was picked from, as a drop on it would be
                                                    addTo(container.resourceProvider, source, name);
                                                    container.reloadResourceContainer();
                                                },
                                                null,
                                                null));
                            }
                        })
                .show(container.getModularUI());
    }

    // ---- external file drop (LDLib2 resource import API): drag a .glb onto the panel ----

    @Override
    public boolean canImportFile(File file) {
        return ModelImport.canImport(file);
    }

    /** A model file dropped here opens the import dialog; a source it makes lands in this panel. */
    @Override
    public void importFile(ResourceImportContext<SourceModel> context) {
        ModelImportDialog.importSource(context);
    }

    /**
     * Adds a source to the library's own folder under {@code name}, or under the first free {@code name_N}.
     *
     * <p>⚠️ The library by name ({@link ResourceFolders#library}), not the first file provider: that is
     * whichever folder was registered first, so one person's folder for their models would have taken
     * every import made from anywhere else.
     */
    public static void addToLibrary(SourceModel source, String name) {
        addTo(ResourceFolders.library(INSTANCE), source, name);
    }

    /** The same into {@code provider} — the panel an import was started from — or the library when it cannot take it. */
    public static void addTo(@Nullable IResourceProvider<SourceModel> provider, SourceModel source, String name) {
        IResourceProvider<SourceModel> writable =
                provider != null && provider.supportAdd() ? provider : ResourceFolders.library(INSTANCE);
        if (writable != null) {
            var path = writable.createSubPath(name);
            for (int n = 1; writable.hasResource(path); n++) {
                path = writable.createSubPath(name + "_" + n);
            }
            if (writable.addResource(path, source)) {
                return;
            }
        }
        EntityStudio.LOGGER.warn("No writable provider for source model '{}'", name);
    }

    /** {@code idle.es_animation.nbt -> idle}; unknown nbt files just lose the .nbt. */
    private static String stripSuffix(String fileName, String suffix) {
        if (fileName.endsWith(suffix)) {
            return fileName.substring(0, fileName.length() - suffix.length());
        }
        return fileName.endsWith(".nbt") ? fileName.substring(0, fileName.length() - 4) : fileName;
    }
}
