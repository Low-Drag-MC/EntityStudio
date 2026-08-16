package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.asset.MaterialCodec;
import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
import com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceImportContext;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Source model container — THE import entry point (no menu item): the panel's create menu
 * copies a glb/gltf into the managed {@code sources/} folder, creates the SourceModel with a
 * fresh UUID and parses its sub-resources into {@code cache/<uuid>/} ({@link SourceCache}).
 * Every derived resource shows up read-only in its own type's panel.
 */
public class SourceModelResource extends Resource<SourceModel> {
    public static final SourceModelResource INSTANCE = new SourceModelResource();

    @Override
    public IGuiTexture getIcon() {
        return Icons.OPEN_FILE;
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
        settings.putBoolean("importAnimations", source.settings().importAnimations());
        settings.putBoolean("defaultLoop", source.settings().defaultLoop());
        settings.putBoolean("extractRootMotion", source.settings().extractRootMotion());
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
                            settings.getBoolean("importAnimations"),
                            settings.getBoolean("defaultLoop"),
                            // a missing flag means "not written yet", and the default for this one
                            // is on — reading it as false would quietly disable extraction
                            !settings.contains("extractRootMotion")
                                    || settings.getBoolean("extractRootMotion")));
        }
        return SourceModel.create("missing.glb");
    }

    /** A parsed sub-resource kind inside a source cache: folder, panel icon, file suffix, decoder. */
    private record SubResourceKind(String folder, IGuiTexture icon, String suffix,
                                   Function<CompoundTag, Object> reader) {
    }

    private static List<SubResourceKind> subResourceKinds() {
        return List.of(
                new SubResourceKind("skeleton", Icons.MODEL, SkeletonResource.INSTANCE.getFileExtension(), SkeletonCodec::read),
                new SubResourceKind("mesh", Icons.MESH, MeshResource.INSTANCE.getFileExtension(), MeshCodec::read),
                new SubResourceKind("material", Icons.MATERIAL, MaterialResource.INSTANCE.getFileExtension(), MaterialCodec::read),
                new SubResourceKind("animation", Icons.FILE, ClipResource.INSTANCE.getFileExtension(), ClipCodec::read));
    }

    /** One parsed cache file, ready to be shown as a drawer tile and decoded into a drag payload. */
    private record SubResourceEntry(SubResourceKind kind, File file, String name) {
    }

    /** Scans {@code cache/<uuid>/} for parsed sub-resources, in fixed kind order, names sorted. */
    private static List<SubResourceEntry> listSubResources(SourceModel source) {
        List<SubResourceEntry> entries = new ArrayList<>();
        File dir = SourceCache.cacheDir(source.uuid());
        for (var kind : subResourceKinds()) {
            File[] files = new File(dir, kind.folder()).listFiles((d, name) -> name.endsWith(".nbt"));
            if (files == null) continue;
            Arrays.sort(files, Comparator.comparing(File::getName));
            for (File file : files) {
                entries.add(new SubResourceEntry(kind, file, stripSuffix(file.getName(), kind.suffix())));
            }
        }
        return entries;
    }

    /**
     * Unity-style expandable tile: a source with parsed sub-resources carries an expand arrow on
     * its thumbnail. Expanding opens a drawer of sub-resource tiles flowing to the RIGHT of the
     * main tile — in grid mode the cell itself widens (main tile + drawer side by side) and the
     * surrounding wrap grid re-flows around it, exactly like Unity's grid-mode sub-asset
     * expansion. Sub-tiles are selectable (drawer-local green wash) and draggable with the DECODED
     * asset value, which is what asset-reference drops accept.
     */
    @Override
    public ResourceProviderContainer<SourceModel> createResourceProviderContainer(IResourceProvider<SourceModel> provider) {
        var container = new ResourceProviderContainer<>(provider) {
            /**
             * Grid drawer cells re-home the name label into the main tile column, so the base
             * {@link #renameResource} (which expects the label as the cell's LAST child) is
             * re-wired through this map. Refreshed on every cell build.
             */
            private final Map<IResourcePath, Label> relocatedLabels = new HashMap<>();

            @Override
            protected UIElement createResourceUI(IResourcePath key) {
                var cell = super.createResourceUI(key);
                relocatedLabels.remove(key);
                SourceModel source = provider.getResource(key);
                if (source == null || cell.getChildren().size() < 2) return cell;
                List<SubResourceEntry> subResources = listSubResources(source);
                if (subResources.isEmpty()) return cell;   // nothing parsed -> plain tile, no arrow

                var instance = provider.getResourceInstance();
                boolean isList = instance.getDisplayMode() == Resource.DisplayMode.LIST;
                int uiWidth = instance.getUiWidth();
                var thumbnailBox = cell.getChildren().getFirst();
                if (!(cell.getChildren().getLast() instanceof Label nameLabel)) return cell;

                var drawer = createDrawer(subResources, isList, uiWidth);
                drawer.setDisplay(TaffyDisplay.NONE);
                if (isList) {
                    // list cells are rows already: the drawer slots in between thumbnail and name,
                    // the label stays LAST so the stock inline rename keeps working
                    cell.addChildAt(drawer, 1);
                } else {
                    // grid: the cell becomes a row (main tile column + drawer) hugging its
                    // content, so the wrap grid re-flows around the widened cell
                    cell.removeChild(thumbnailBox);
                    cell.removeChild(nameLabel);
                    var mainTile = new UIElement().layout(layout -> {
                        layout.width(uiWidth);
                        layout.flexDirection(FlexDirection.COLUMN);
                        layout.gapAll(2);
                    });
                    mainTile.addChildren(thumbnailBox, nameLabel);
                    cell.layout(layout -> {
                        layout.widthAuto();
                        layout.flexDirection(FlexDirection.ROW);
                        layout.alignItems(AlignItems.STRETCH);
                    });
                    cell.addChildren(mainTile, drawer);
                    relocatedLabels.put(key, nameLabel);
                }
                thumbnailBox.addChild(createExpandToggle(drawer));
                return cell;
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
                    }).show(getEditor());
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

            @Override
            public void renameResource(IResourcePath key) {
                var label = key == null ? null : relocatedLabels.get(key);
                if (label == null) {
                    super.renameResource(key);
                    return;
                }
                if (!canRename.test(key)) return;
                // the stock 2.2.32 inline rename, pointed at the re-homed label
                var textField = new TextField().setText(nameSupplier.apply(key))
                        .setCharValidator(ResourceLocation::isAllowedInResourceLocation);
                textField.addEventListener(UIEvents.BLUR, e -> {
                    var newName = textField.getText().trim();
                    var newPath = resourceProvider.createSubPath(newName);
                    if (newPath.equals(key)) {
                        label.setText(nameSupplier.apply(key));
                        label.removeChild(textField);
                        return;
                    }
                    var count = 0;
                    while (resourceProvider.hasResource(newPath)) {
                        count++;
                        newPath = resourceProvider.createSubPath(newName + " (" + count + ")");
                    }
                    onRename(key, newPath);
                });
                textField.addEventListener(UIEvents.KEY_DOWN, e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_ENTER) {
                        textField.blur();
                    } else if (e.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                        textField.setText(nameSupplier.apply(key), false);
                        textField.blur();
                    }
                });
                label.setText("");
                label.addChild(textField);
                textField.focus();
            }
        };
        // tile face: source icon over the managed file name
        container.setUiSupplier(path -> {
            SourceModel source = provider.getResource(path);
            var tile = new UIElement().layout(layout -> {
                layout.widthPercent(100);
                layout.heightPercent(100);
                layout.flexDirection(FlexDirection.COLUMN);
                layout.justifyContent(AlignContent.CENTER);
            });
            var icon = new UIElement().layout(layout -> {
                layout.flex(1);
                layout.widthPercent(100);
            }).style(style -> style.backgroundTexture(Icons.OPEN_FILE));
            tile.addChildren(icon);
            return tile;
        });
        container.setOnMenu((c, menu) ->
                menu.leaf("entitystudio.import_gltf", () -> showImportDialog(c)));
        // drag a source tile into the Hierarchy = instantiate its object tree
        container.setOnDragProvider(provider::getResource);
        // double-click a source = validate & re-parse when stale (e.g. the glb was re-exported)
        container.setOnEdit((c, path) -> {
            SourceModel source = provider.getResource(path);
            if (source != null) {
                List<ImportIssue> issues = SourceCache.ensureParsed(source);
                showReport(c.getEditor(), source.fileName(), issues,
                        issues.stream().anyMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR));
            }
        });
        return container;
    }

    /**
     * The rightward drawer: one tile per sub-resource, the exact height of a normal resource cell.
     * Hidden until the expand arrow is clicked.
     */
    private static UIElement createDrawer(List<SubResourceEntry> entries, boolean isList, int uiWidth) {
        var drawer = new UIElement().layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.gapAll(2);
            layout.paddingHorizontal(2);
        }).style(style -> style.backgroundTexture(ColorPattern.T_DARK_GRAY.rectTexture()));
        UIElement[] selectedTile = {null};   // drawer-local selection, independent of the panel's
        for (var entry : entries) {
            drawer.addChild(createSubResourceTile(entry, isList, uiWidth, selectedTile));
        }
        return drawer;
    }

    /**
     * A sub-resource tile: grid mode mirrors a normal cell (icon box + name below), list mode is a
     * compact icon+name chip. Click selects it (green wash, one per drawer), dragging out carries
     * the decoded asset value; both are kept away from the host cell's own select/drag/reimport.
     */
    private static UIElement createSubResourceTile(SubResourceEntry entry, boolean isList, int uiWidth,
                                                   UIElement[] selectedTile) {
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
            name.textStyle(style -> style.textAlignHorizontal(Horizontal.LEFT).fontSize(5).adaptiveWidth(true));
            var icon = new UIElement().layout(layout -> {
                layout.width(8);
                layout.height(8);
            }).style(style -> style.backgroundTexture(entry.kind().icon()));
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
            var icon = new UIElement().layout(layout -> {
                layout.widthPercent(60);
                layout.heightPercent(60);
            }).style(style -> style.backgroundTexture(entry.kind().icon()));
            iconBox.addChild(icon);
            name.textStyle(style -> style.textAlignHorizontal(Horizontal.CENTER)
                    .textWrap(TextWrap.HOVER_ROLL).fontSize(5));
            name.setOverflowVisible(false);
            name.layout(layout -> layout.height(14));
            tile.addChildren(iconBox, name);
        }

        boolean[] pressed = {false};
        tile.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0) return;
            e.stopPropagation();   // the host cell's select/drag/rename machinery must not fire
            pressed[0] = true;
            if (selectedTile[0] != tile) {
                if (selectedTile[0] != null) {
                    selectedTile[0].style(style -> style.overlayTexture(IGuiTexture.EMPTY));
                }
                selectedTile[0] = tile;
                tile.style(style -> style.overlayTexture(ColorPattern.T_GREEN.rectTexture()));
            }
        });
        tile.addEventListener(UIEvents.MOUSE_UP, e -> pressed[0] = false);
        tile.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);   // no reimport from here
        // the container's own cell-drag pattern: dragging out of the tile while pressed
        tile.addEventListener(UIEvents.MOUSE_LEAVE, e -> {
            if (pressed[0] && tile.isMouseDown(0)) {
                Object value = loadSubAsset(entry);
                if (value != null) {
                    // carry the cache path: the decoded value is a fresh copy, and reference
                    // targets can't reverse-map a copy to its library entry by identity
                    e.currentElement.startDrag(
                            new DraggedAsset(value, new com.lowdragmc.lowdraglib2.editor.resource.FilePath(entry.file())),
                            new TextTexture(entry.name()));
                }
            }
            pressed[0] = false;
        }, true);
        return tile;
    }

    /** The expand arrow on the thumbnail's top-right corner; only built when a drawer exists. */
    private static UIElement createExpandToggle(UIElement drawer) {
        var toggle = new UIElement().layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.alignSelf(AlignItems.END);
            layout.width(8);
            layout.height(8);
        }).style(style -> style.backgroundTexture(Icons.RIGHT_ARROW_NO_BAR_S));
        boolean[] expanded = {false};
        toggle.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0) return;
            e.stopPropagation();   // a toggle click must never select/drag the tile
            expanded[0] = !expanded[0];
            drawer.setDisplay(expanded[0] ? TaffyDisplay.FLEX : TaffyDisplay.NONE);
            toggle.style(style -> style.backgroundTexture(
                    expanded[0] ? Icons.DOWN_ARROW_NO_BAR_S : Icons.RIGHT_ARROW_NO_BAR_S));
        });
        toggle.addEventListener(UIEvents.DOUBLE_CLICK, UIEvent::stopPropagation);   // ... or reimport
        return toggle;
    }

    /** Cache file -> decoded asset value (Skeleton/Mesh/MaterialData/Clip), null on failure. */
    @Nullable
    private static Object loadSubAsset(SubResourceEntry entry) {
        try {
            CompoundTag wrapper = NbtIo.read(entry.file().toPath());
            if (wrapper == null) return null;
            // FileResourceProvider's on-disk wrapper: { type: <resource name>, data: <payload> }
            return entry.kind().reader().apply(wrapper.getCompound("data"));
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to decode cached sub-resource {}", entry.file(), e);
            return null;
        }
    }

    private void showImportDialog(ResourceProviderContainer<SourceModel> container) {
        Dialog.showFileDialog("entitystudio.import_gltf", com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(), true,
                Dialog.suffixFilter(".gltf", ".glb"),
                file -> {
                    if (file != null && file.isFile()) {
                        addSource(container, file);
                    }
                }).show(container.getEditor());
    }

    private record ImportOutcome(SourceModel source, String baseName, String managedName,
                                 List<ImportIssue> issues, boolean failed) {
    }

    /** Shared import core: managed copy into sources/ + cache parse (+ rollback on failure). */
    private ImportOutcome importSourceFile(File picked) throws Exception {
        File dir = SourceCache.sourcesDir();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new java.io.IOException("cannot create " + dir);
        }
        // managed copy: rename-safe, machine-portable, packagable (Unity Assets/ analog)
        String managedName = picked.getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        File target = new File(dir, managedName);
        int counter = 2;
        while (target.exists()) {
            managedName = picked.getName().replaceAll("\\.(gltf|glb)$", "") + "_" + counter++
                    + picked.getName().substring(picked.getName().lastIndexOf('.'));
            managedName = managedName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
            target = new File(dir, managedName);
        }
        Files.copy(picked.toPath(), target.toPath());

        SourceModel source = SourceModel.create(managedName);
        List<ImportIssue> issues = SourceCache.ensureParsed(source);
        boolean failed = issues.stream().anyMatch(issue -> issue.severity() == ImportIssue.Severity.ERROR);
        if (failed) {
            SourceCache.remove(source);   // roll back the managed copy + partial cache
        }
        return new ImportOutcome(source, managedName.replaceAll("\\.(gltf|glb)$", ""), managedName, issues, failed);
    }

    // ---- external file drop (LDLib2 resource import API): drag a .glb onto the panel ----

    @Override
    public boolean canImportFile(File file) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".glb") || name.endsWith(".gltf");
    }

    @Override
    public void importFile(ResourceImportContext<SourceModel> context) {
        try {
            ImportOutcome outcome = importSourceFile(context.getFile());
            if (outcome.failed()) {
                context.fail("entitystudio.import.failed");
            } else {
                context.complete(outcome.baseName(), outcome.source());
            }
            if (context.getEditor() != null) {
                showReport(context.getEditor(), outcome.managedName(), outcome.issues(), outcome.failed());
            }
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to import dropped source model {}", context.getFile(), e);
            context.fail("entitystudio.import.failed");
        }
    }

    private void addSource(ResourceProviderContainer<SourceModel> container, File picked) {
        try {
            ImportOutcome outcome = importSourceFile(picked);
            if (!outcome.failed()) {
                store(outcome.source(), outcome.baseName());
                container.reloadResourceContainer();
            }
            showReport(container.getEditor(), outcome.managedName(), outcome.issues(), outcome.failed());
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to add source model {}", picked, e);
        }
    }

    /** Writes into the first writable (file) provider of this resource type, name-controlled. */
    private void store(SourceModel source, String name) {
        var instance = getResourceInstance();
        for (var providersByType : List.of(instance.getCustomProviders(), instance.getBuiltinProviders())) {
            for (var providers : providersByType.values()) {
                for (var writable : providers) {
                    if (!(writable instanceof com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider<SourceModel>)) continue;
                    if (writable.addResource(writable.createSubPath(name), source)) {
                        return;
                    }
                }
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

    private static void showReport(Editor editor, String name, List<ImportIssue> issues, boolean failed) {
        var dialog = new Dialog();
        dialog.setTitle(name);
        var list = new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.gapAll(2);
        });
        list.addChild(new Label().setText(failed
                ? "Import FAILED — nothing was added"
                : "Imported. Sub-resources are visible (read-only) in each resource panel."));
        for (ImportIssue issue : issues) {
            list.addChild(new Label().setText("[%s] %s: %s".formatted(
                    issue.severity(), issue.code(), issue.message())));
        }
        dialog.addContent(list);
        dialog.addButton(new Button().setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.confirm").addClass("__confirm-button__"));
        dialog.show(editor);
    }
}
