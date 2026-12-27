package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.importer.CombineMeshes;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportReport;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSelection;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettingsEditor;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedClips;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImport;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceClipRows;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceClipSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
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
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Source model container: where a model file becomes a source. The menu picks a glb/gltf/obj, a file dropped here
 * does the same, and both open the import dialog ({@link ModelImportDialog}), which copies it into the managed
 * {@code sources/} folder and parses what it picks into {@code cache/<uuid>/} ({@link SourceCache}). Every derived
 * resource shows up read-only in its own type's panel. The same dialog can also write a file's contents as separate
 * assets instead.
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
        // absent is es: every source written before a namespace was kept is one
        if (!AssetFolders.IMPORT_NAMESPACE.equals(source.namespace())) {
            tag.putString("namespace", source.namespace());
        }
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
        settings.putString("combineMeshes", source.settings().combineMeshes().key());
        // absent is off: a source is saved as it was before the option
        if (source.settings().generateLods()) {
            settings.putBoolean("generateLods", true);
        }
        tag.put("settings", settings);
        // absent is nothing set: a source nobody set a clip of is saved as it was before clips could be
        if (!source.clips().isEmpty()) {
            tag.put("clips", source.clips().toTag());
        }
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
                            // a missing flag means "not written yet", and the default for this one is on:
                            // reading it as false would quietly disable extraction
                            !settings.contains("extractRootMotion") || settings.getBoolean("extractRootMotion"),
                            // a source saved before the import could fit has no key and was fitted to 1.9, the
                            // default then: read as today's default (0) it would re-import at another size
                            settings.contains("fitHeight") ? settings.getFloat("fitHeight") : ESObject.AUTHORED_HEIGHT,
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
                            settings.getBoolean("createPhysicsAsset"),
                            // absent: saved before the option, when no import combined meshes
                            CombineMeshes.ofKey(settings.getString("combineMeshes")),
                            settings.getBoolean("generateLods")),
                    compound.contains("namespace") ? compound.getString("namespace") : AssetFolders.IMPORT_NAMESPACE,
                    compound.contains("clips", Tag.TAG_COMPOUND)
                            ? SourceClipSettings.fromTag(compound.getCompound("clips"))
                            : SourceClipSettings.NONE);
        }
        return SourceModel.create("missing.glb");
    }

    /**
     * Shows the selected source's import settings in the editor's inspector, and re-imports when one changes (why
     * they need a UI at all: {@link ImportSettingsEditor}); below them, the clips its record keeps a setting for
     * ({@link SourceClipRows}).
     *
     * <p>Writing the resource back is what makes it stick, and {@code ensureParsed} then sees a settings hash the
     * cache does not match and re-imports. Both are needed: the record alone is a setting the derived data disagrees
     * with.
     *
     * <p>Nothing selected clears only what this panel showed. Pressing one of a source's sub-tiles deselects the
     * panel's cell (one selection across the panel), and clearing the Inspector outright there emptied it of the
     * object whose rows the sub-tile was about to be dragged onto.
     *
     * @param shown what this panel last put in the Inspector, or null
     * @param relist asks for these rows again after a change of which assets the file makes: they list the cache as it
     *               was, and with meshes combined that is eleven thousand rows of parts that are gone
     * @return what it shows now, or null
     */
    @Nullable
    private static IConfigurable inspectImportSettings(
            ResourceProviderContainer<SourceModel> container,
            IResourceProvider<SourceModel> provider,
            @Nullable IResourcePath path,
            @Nullable IConfigurable shown,
            Runnable relist) {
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
        // Held in a one-element array rather than read back through the provider: an edit replaces the record, and
        // the rows have to see the one they just produced, not the one still on disk if a write is refused.
        SourceModel[] current = {selected};
        Map<ImportedKind, List<String>> contents = SourceCache.contentsOf(selected);
        IConfigurable rows = ImportSettingsEditor.of(
                () -> current[0].settings(),
                changed -> {
                    boolean otherAssets = changed.makesOtherAssetsThan(current[0].settings());
                    // what was set on its clips since these rows were built (in a clip's editor) is kept, not
                    // written back over with what the rows started from
                    SourceModel onDisk = provider.getResource(path);
                    SourceClipSettings clips = onDisk != null && onDisk.uuid().equals(current[0].uuid())
                            ? onDisk.clips()
                            : current[0].clips();
                    current[0] = current[0].withSettings(changed).withClips(clips);
                    provider.addResource(path, current[0]);
                    ImportSettingsEditor.apply(current[0]);
                    if (otherAssets) {
                        relist.run();
                    }
                },
                contents,
                SourceCache.meshGroupsOf(selected));
        // a model without clips, that nobody set any on, has nothing to list
        boolean clipRows =
                !contents.getOrDefault(ImportedKind.ANIMATION, List.of()).isEmpty()
                        || !selected.clips().isEmpty();
        IConfigurable settings = !clipRows
                ? rows
                : IConfigurable.create(group -> {
                    rows.buildConfigurator(group);
                    SourceClipRows.add(
                            group,
                            () -> {
                                SourceModel onDisk = provider.getResource(path);
                                return onDisk != null && onDisk.uuid().equals(current[0].uuid())
                                        ? onDisk.clips()
                                        : current[0].clips();
                            },
                            clip -> ImportedClips.fileOf(current[0], clip).isFile(),
                            clip -> {
                                SourceModel onDisk = provider.getResource(path);
                                if (onDisk != null
                                        && onDisk.uuid().equals(current[0].uuid())
                                        && ImportedClips.forget(
                                                new ImportedClips.Owner(provider, path, onDisk, clip))) {
                                    ClipEditorView open = ClipProviderContainer.openView(
                                            new FilePath(ImportedClips.fileOf(onDisk, clip)));
                                    if (open != null) {
                                        open.takeWrittenImportFlags(false, false);
                                    }
                                }
                            });
                });
        editor.inspectorView.clear();
        // a mod's source, or one whose cache a mod ships: settings changed there would never be imported
        editor.inspectorView.inspect(settings).setActive(provider.canEdit(path) && !SourceCache.isReadOnly(selected));
        return settings;
    }

    /** One parsed cache file, ready to be shown as a drawer tile and decoded into a drag payload. */
    private record SubResourceEntry(ImportedKind kind, File file, String name) {}

    /**
     * An open drawer: what it put into the panel's grid (its tiles, or one {@link LargeDrawer}), and what it shows.
     */
    private record Drawer(List<UIElement> items, List<SubResourceEntry> entries) {}

    /** The id of a source's drawer when it is a {@link LargeDrawer}, as its arrow's is made from the same name. */
    private static String drawerId(IResourcePath source) {
        return "es_drawer_" + source.getResourceName().replaceAll("[^A-Za-z0-9_]", "_");
    }

    /** Scans {@code cache/<uuid>/} for parsed sub-resources, in fixed kind order, names sorted. */
    private static List<SubResourceEntry> listSubResources(SourceModel source) {
        List<SubResourceEntry> entries = new ArrayList<>();
        File dir = SourceCache.cacheDir(source);
        for (ImportedKind kind : ImportedKind.values()) {
            for (File file : SourceCache.cached(dir, kind.folder, ".nbt")) {
                entries.add(new SubResourceEntry(kind, file, stripSuffix(file.getName(), kind.extension())));
            }
        }
        return entries;
    }

    /**
     * Unity-style expandable tile: a source with parsed sub-resources carries a ▶ arrow on its thumbnail, and
     * expanding inserts its sub-tiles into the panel's own grid after the cell, not inside it (see
     * {@code createExpandToggle}).
     *
     * <p>No background behind them: one that follows the wrapping has to be painted per row after layout, and the
     * approximations that do not (one wash per tile, or one box around the group) both look worse than nothing.
     *
     * <p>Sub-tiles drag the decoded asset value (what asset-reference drops accept), and share one selection with the
     * panel's own cells ({@link SubSelection}).
     */
    @Override
    public ResourceProviderContainer<SourceModel> createResourceProviderContainer(
            IResourceProvider<SourceModel> provider) {
        var container = new ResourceProviderContainer<>(provider) {
            /** One highlight across every drawer in this panel ({@link SubSelection}). */
            private final SubSelection subSelection = new SubSelection();
            /** The import settings this panel put in the Inspector, see {@link #inspectImportSettings}. */
            @Nullable
            private IConfigurable shownSettings;
            /**
             * The source whose rows are to be built again, on the next tick: not inside the change of one of the rows
             * being thrown away.
             */
            @Nullable
            private IResourcePath relisting;
            /** Each kind's own container over the cache, see {@link #openSubResource}. */
            private final Map<ImportedKind, ResourceProviderContainer<?>> openers = new HashMap<>();

            {
                // picking a sub-tile drops the panel's own selected cell, so the two halves of the
                // library behave like one selection rather than two that can both be lit at once
                subSelection.clearPanelSelection = () -> selectResource(null, false);
                addEventListener(UIEvents.TICK, e -> {
                    IResourcePath path = relisting;
                    relisting = null;
                    var editor = getEditor();
                    if (path != null
                            && editor != null
                            && shownSettings != null
                            && editor.inspectorView.inspector.getInspectedConfigurable() == shownSettings) {
                        shownSettings =
                                inspectImportSettings(this, provider, path, shownSettings, () -> relisting = path);
                    }
                });
            }

            /** Picking a real resource cell drops whatever sub-tile was lit, in any drawer. */
            @Override
            public void selectResource(@Nullable IResourcePath resourcePath, boolean notify) {
                // also on a null path: that is the base class's "clicked empty space" deselect, and leaving the
                // sub-tile lit there breaks the one-selection rule. The re-entrancy flag makes that safe:
                // SubSelection.select itself calls back in here with null to drop the cell selection.
                if (!subSelection.selecting) {
                    subSelection.clearTile();
                }
                super.selectResource(resourcePath, notify);
                shownSettings = inspectImportSettings(
                        this, provider, resourcePath, shownSettings, () -> relisting = resourcePath);
            }

            /**
             * A sub-resource opened the way double-clicking it on its own type's cache tab opens it (a clip in the
             * clip editor, read-only, a mesh in the mesh viewer, and so on), by that type's own container over the
             * cache, kept hidden in this panel the way the asset browser keeps one per folder. A type whose tab opens
             * nothing opens nothing here either.
             */
            private void openSubResource(SubResourceEntry entry) {
                var opener = openers.computeIfAbsent(entry.kind(), kind -> openerFor(kind.resource()));
                if (opener != null) {
                    var path = new FilePath(entry.file());
                    // a source imported a moment ago: its kind's cache lists it at its next scan, which only a panel
                    // showing that kind asks for
                    if (!opener.resourceProvider.hasResource(path)) {
                        opener.resourceProvider.checkAndUpdateResourceProvider();
                    }
                    opener.editResource(path);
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

            /** Rebuilding the grid throws every cell away, and the open drawers with them. */
            @Override
            public void reloadResourceContainer() {
                openDrawers.clear();
                toggles.clear();
                subSelection.clearTile();
                super.reloadResourceContainer();
            }

            /**
             * A double-click opens a source out into its assets, as its arrow does: a source is not edited itself,
             * and every other kind of tile opens on a double-click. No {@code onEdit}, so the menu offers no Edit.
             */
            @Override
            public void editResource(IResourcePath key) {
                Runnable toggle = key == null ? null : toggles.get(key);
                if (toggle != null) {
                    toggle.run();
                }
            }

            /** The open drawers, by the source they belong to. */
            private final Map<IResourcePath, Drawer> openDrawers = new HashMap<>();

            /** Each cell's expand arrow, by its source, for {@link #editResource}. */
            private final Map<IResourcePath, Runnable> toggles = new HashMap<>();

            /**
             * The expand arrow: the sub-tiles go into the panel's own wrap grid right after the parent cell
             * ({@link #expandDrawer}). Inside the cell, the cell (one grid item) grew past the right edge of a panel
             * that has no horizontal scrollbar, and growing taller shoved every following row around.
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
                        // ▶ to open it out to the right, ◀ to fold it back: the way the drawer travels
                        .style(style -> style.backgroundTexture(Icons.RIGHT_ARROW_NO_BAR_S));
                // Without this a quick open/close bubbles a DOUBLE_CLICK to the host cell, whose handler toggles the
                // drawer a second time. stopPropagation on MOUSE_DOWN does not cover it: DOUBLE_CLICK is a separate,
                // later event.
                toggle.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);
                Runnable flip = () -> {
                    if (openDrawers.containsKey(key)) {
                        collapseDrawer(key);
                        toggle.style(style -> style.backgroundTexture(Icons.RIGHT_ARROW_NO_BAR_S));
                    } else {
                        // re-scanned rather than reusing the list this cell was built from: a re-import rewrites
                        // cache/<uuid>/ without rebuilding the panel
                        expandDrawer(key, cell, listSubResources(source));
                        toggle.style(style -> style.backgroundTexture(Icons.LEFT_ARROW_NO_BAR_S));
                    }
                };
                toggles.put(key, flip);
                toggle.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                    if (e.button != 0) return;
                    e.stopPropagation(); // not a click on the host cell
                    flip.run();
                });
                return toggle;
            }

            /**
             * Inserts one sub-tile per sub-resource straight after the parent cell, each an ordinary grid item.
             * Individually rather than wrapped in one element: a single element is one grid item, moved to a fresh
             * row whole whenever the rest of the current row could not hold it, instead of filling that row and
             * continuing below. A drawer of more than {@link LargeDrawer#INLINE} is one such element, a row wide,
             * building only the tiles in view.
             */
            private void expandDrawer(IResourcePath key, UIElement cell, List<SubResourceEntry> subResources) {
                var instance = provider.getResourceInstance();
                boolean isList = instance.getDisplayMode() == Resource.DisplayMode.LIST;
                int uiWidth = instance.getUiWidth();
                int index = scrollerView.viewContainer.getChildren().indexOf(cell);
                if (index < 0) return;
                Function<SubResourceEntry, UIElement> tile =
                        entry -> createSubResourceTile(entry, isList, uiWidth, subSelection, this::openSubResource);
                List<UIElement> items;
                if (subResources.size() > LargeDrawer.INLINE) {
                    var drawer = new LargeDrawer<>(subResources, scrollerView, isList, uiWidth, tile);
                    drawer.setId(drawerId(key));
                    items = List.of(drawer);
                } else {
                    items = subResources.stream().map(tile).toList();
                }
                for (int i = 0; i < items.size(); i++) {
                    scrollerView.addScrollViewChildAt(items.get(i), index + 1 + i);
                }
                openDrawers.put(key, new Drawer(items, subResources));
            }

            private void collapseDrawer(IResourcePath key) {
                Drawer drawer = openDrawers.remove(key);
                if (drawer == null) return;
                if (subSelection.holdsAnyOf(drawer.entries())) {
                    subSelection.clearTile();
                }
                for (UIElement item : drawer.items()) {
                    scrollerView.removeScrollViewChild(item);
                }
            }

            /**
             * Cascade removal: dropping the panel entry alone leaves {@code cache/<uuid>/} and the managed
             * {@code sources/} file behind, and the cache providers keep exposing dead sub-resources. In LDLib2
             * (2.2.32) {@code true} only opens the confirm dialog, whose callback removes without re-entering this
             * method, so this opens the dialog itself and its callback re-enters with {@code false}: every actual
             * removal goes through the cascade below exactly once.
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
        // nothing decoded: the face is the same for every source, and the panel builds every tile at once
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
        container.setOnMenu((c, menu) -> {
            // a read-only tab (built-in, registered) takes no new source; the import would land somewhere else
            if (ModelImportDialog.canImportInto(c)) {
                menu.leaf("es.import_gltf", () -> showImportDialog(c));
            }
            // validate & re-parse when stale (e.g. the glb was re-exported)
            SourceModel picked = c.getSelected() == null ? null : provider.getResource(c.getSelected());
            if (picked != null) {
                menu.leaf("es.import.check_again", () -> checkAgain(c, picked));
            }
        });
        // drag a source tile into the Hierarchy = instantiate its object tree
        container.setOnDragProvider(provider::getResource);
        return container;
    }

    private static void checkAgain(ResourceProviderContainer<SourceModel> container, SourceModel source) {
        List<ImportIssue> issues = SourceCache.ensureParsed(source);
        boolean failed = issues.stream().anyMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR);
        ImportReport.show(
                container.getModularUI(),
                Component.literal(source.fileName()),
                List.of(Component.translatable(failed ? "es.import.report.failed" : "es.import.report.checked")),
                issues);
    }

    /**
     * The one selection shared by a panel's source models and every expanded sub-resource. A source model and its
     * parsed children are all standalone resources (the children just cannot be added or removed), so picking any of
     * them unpicks whatever was picked before, wherever it lived. A highlight per drawer let several drawers each show
     * a selected tile, none of them clearing the panel's own selected cell.
     */
    private static final class SubSelection {
        /** What is picked, by entry: a large drawer builds a tile again each time it scrolls back into view. */
        @Nullable
        private SubResourceEntry entry;
        /** The tile last lit for it; one scrolled away is not told, and let go of at the next one lit. */
        @Nullable
        private UIElement tile;
        /** Clears the container's own resource selection; set once the container exists. */
        @Nullable
        private Runnable clearPanelSelection;

        boolean holdsAnyOf(Collection<SubResourceEntry> entries) {
            return entry != null && entries.contains(entry);
        }

        /** True while {@link #select} is dropping the panel's own selection. */
        boolean selecting;

        void select(SubResourceEntry entry, UIElement newTile) {
            clearTile();
            this.entry = entry;
            light(newTile);
            if (clearPanelSelection != null) {
                selecting = true;
                try {
                    clearPanelSelection.run();
                } finally {
                    selecting = false;
                }
            }
        }

        /** A tile just built for {@code entry}: lit if that is what is picked. */
        void built(SubResourceEntry entry, UIElement newTile) {
            if (entry.equals(this.entry)) {
                light(newTile);
            }
        }

        private void light(UIElement newTile) {
            if (tile != null) {
                tile.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
            }
            tile = newTile;
            newTile.style(style -> style.overlayTexture(ColorPattern.T_GREEN.rectTexture()));
        }

        /** Called when the panel selects a real resource cell: the drawers must let go. */
        void clearTile() {
            if (tile != null) {
                tile.style(style -> style.overlayTexture(IGuiTexture.EMPTY));
                tile = null;
            }
            entry = null;
        }
    }

    /**
     * A sub-resource tile: grid mode mirrors a normal cell (icon box + name below), list mode is a compact icon+name
     * chip. Click selects it (green wash, one across the panel), dragging out carries the decoded asset value,
     * double-click opens it read-only; all kept away from the host cell's own select/drag/reimport.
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

        // no background of its own (see createResourceProviderContainer)
        // addressable by name, so a UI scenario can click a specific sub-resource rather than guessing at a child
        // index that shifts whenever a source parses one more clip
        tile.setId("es_sub_" + entry.name().replaceAll("[^A-Za-z0-9_]", "_"));
        boolean[] pressed = {false};
        tile.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0) return;
            e.stopPropagation(); // the host cell's select/drag/rename machinery must not fire
            pressed[0] = true;
            selection.select(entry, tile);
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
        selection.built(entry, tile);
        return tile;
    }

    /** Cache file -> decoded asset value (Skeleton/Mesh/MaterialData/Clip), null on failure. */
    @Nullable
    private static Object loadSubAsset(SubResourceEntry entry) {
        try {
            CompoundTag wrapper = AssetFile.readNbt(entry.file());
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
        ModelImportDialog.pickModelFile(
                container,
                file -> ModelImportDialog.open(
                        container,
                        file,
                        new ModelImportDialog.Request(
                                ModelImportDialog.Mode.SOURCE,
                                // the folder the source is added to: whose namespace keeps its file and cache
                                ModelImportDialog.folderOf(container.resourceProvider),
                                null,
                                (name, source) -> {
                                    // the panel the Import was picked from, as a drop on it would be
                                    addTo(container.resourceProvider, source, name);
                                    container.reloadResourceContainer();
                                },
                                null,
                                null)));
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
     * Adds a source to the library's own folder under {@code name}, or under the first free {@code name_N}. The
     * library by name ({@link ResourceFolders#library}), not the first file provider: that is whichever folder was
     * registered first, so one person's folder for their models would have taken every import made from anywhere else.
     */
    public static void addToLibrary(SourceModel source, String name) {
        addTo(ResourceFolders.library(INSTANCE), source, name);
    }

    /**
     * The same into {@code provider} (the panel an import was started from), or the library when it cannot take it.
     */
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
