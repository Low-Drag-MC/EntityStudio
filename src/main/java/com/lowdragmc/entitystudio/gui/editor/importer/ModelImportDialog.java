package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipFiles;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceImportContext;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The import dialog: what a model file holds, a tick for each asset, and whether it comes in as a source model or as
 * separate assets; the face on {@link ModelImport}.
 *
 * <p>Opened wherever a model file can arrive: the Source Model panel's menu and a file dropped on it, a file dropped on
 * the skeleton, mesh, material, animation or physics asset panel or picked from its menu, and the asset browser's
 * "import as" entries. From the Source Model
 * panel it offers the whole choice; from one type's panel it is that type and nothing else ({@link Request#only}):
 * separate assets of that kind, written where the panel is looking, with only the settings that reach it.
 *
 * <p>The file is converted when the dialog opens, and what it lists is that conversion: the names are the ones the
 * assets will be written under.
 */
public final class ModelImportDialog {

    /** The two ways a file comes in; see {@link ModelImport}. */
    public enum Mode {
        SOURCE,
        ASSETS
    }

    /**
     * How a dialog starts and where what it makes goes.
     *
     * @param folder    where separate assets are written unless the author picks another folder
     * @param preselect what starts ticked; null for what the library's source of this file already
     *                  writes, or everything
     * @param addSource adds a new source model to the library; null for the first writable provider
     * @param onDone    run once when the dialog is finished with and did not call {@code addSource}
     * @param only      the one kind a resource type's panel imports. Set, the dialog is separate assets
     *                  of that kind and nothing else: no choice of mode, no other kind's assets, no
     *                  setting that does not reach that kind. Null for the whole choice
     */
    public record Request(
            Mode mode,
            File folder,
            @Nullable ImportSelection preselect,
            @Nullable BiConsumer<String, SourceModel> addSource,
            @Nullable Runnable onDone,
            @Nullable ImportedKind only) {}

    private final File file;
    private final Request request;
    /**
     * Where a source import keeps its file and cache: the namespace of the folder its entry is added to, which is the
     * request's folder when it adds one, and the library's otherwise ({@link AssetFolders#importNamespaceOf}).
     */
    private final String namespace;

    private ModelImport.Scan scan;
    private Map<ImportedKind, List<String>> contents;
    /** The library's source of this same file, which a source import can write over. */
    @Nullable
    private final Map.Entry<IResourcePath, SourceModel> existing;

    private final Dialog dialog = new Dialog();
    private final Inspector inspector = new Inspector();
    private Mode mode;
    private File folder;
    private ModelImport.OnConflict onConflict = ModelImport.OnConflict.KEEP_BOTH;
    /** Whether the folder is made a provider of each type written into it; off unless the author asks. */
    private boolean listFolder;

    private ImportSettings settings;
    /** Set by a change that alters which rows exist; they are rebuilt on the next tick. */
    private boolean rebuild;
    /** Import was pressed: the dialog closing no longer means it was cancelled. */
    private boolean confirmed;
    /** The request has been answered; {@link #end} runs once. */
    private boolean ended;

    private ModelImportDialog(File file, Request request) {
        this.file = file;
        this.request = request;
        this.mode = request.only() != null ? Mode.ASSETS : request.mode();
        this.folder = request.folder();
        this.namespace = request.addSource() != null
                ? AssetFolders.importNamespaceOf(request.folder())
                : AssetFolders.IMPORT_NAMESPACE;
        this.existing = ModelImport.existingSource(file, namespace);
        ImportSettings start = existing != null ? existing.getValue().settings() : ImportSettings.DEFAULT;
        if (request.only() == ImportedKind.PHYSICS) {
            // a model dropped on the physics asset panel asks for one
            start = start.withPhysicsAssetCreated(true);
        }
        this.settings = request.preselect() != null ? start.withSelection(request.preselect()) : start;
        rescan();
    }

    private void rescan() {
        scan = ModelImport.scan(file, settings);
        Map<ImportedKind, List<String>> all = scan.contents();
        contents = request.only() == null ? all : Map.of(request.only(), all.getOrDefault(request.only(), List.of()));
    }

    /** Create Physics Asset is the one setting that changes which assets there are: the file is converted again. */
    private void changeSettings(ImportSettings value) {
        boolean physics = value.createPhysicsAsset() != settings.createPhysicsAsset();
        settings = value;
        if (physics) {
            rescan();
            rebuild = true;
        }
    }

    /** The kinds this dialog imports: the one a type's panel asked for, or all of them. */
    private Set<ImportedKind> kinds() {
        return request.only() == null ? EnumSet.allOf(ImportedKind.class) : EnumSet.of(request.only());
    }

    /** Converts {@code file} and shows the dialog over {@code owner}'s UI. */
    public static ModelImportDialog open(UIElement owner, File file, Request request) {
        var opened = new ModelImportDialog(file, request);
        opened.show(owner.getModularUI());
        return opened;
    }

    /**
     * For a resource type an import produces: a model file dropped on its panel, or imported as it from the asset
     * browser, imports that kind as separate assets, written where the panel is looking, and the dialog offers nothing
     * else.
     */
    public static <T> void importInto(ResourceImportContext<T> context, ImportedKind kind) {
        open(
                context.getOwner(),
                context.getFile(),
                new Request(
                        Mode.ASSETS,
                        folderOf(context.getProvider()),
                        ImportSelection.only(List.of(kind)),
                        null,
                        context::cancel,
                        kind));
    }

    /**
     * The panel menu's Import Model...: the import a model file dropped on {@code container} starts, with the file
     * picked first. Only on a tab that takes new files, the one what it writes goes into; a read-only tab (built-in,
     * registered, the import cache) has none.
     */
    public static void importMenu(ResourceProviderContainer<?> container, TreeBuilder.Menu menu, ImportedKind kind) {
        if (!canImportInto(container)) {
            return;
        }
        menu.leaf(
                "es.import_gltf",
                () -> pickModelFile(
                        container,
                        file -> open(
                                container,
                                file,
                                new Request(
                                        Mode.ASSETS,
                                        folderOf(container.resourceProvider),
                                        ImportSelection.only(List.of(kind)),
                                        null,
                                        null,
                                        kind))));
    }

    /** Whether the menu offers an import on this panel: a panel on screen, showing a tab that takes new files. */
    public static boolean canImportInto(ResourceProviderContainer<?> container) {
        return !container.isHeadless() && container.resourceProvider.supportAdd();
    }

    /** The file picker every Import Model... opens: model files only, from the assets folder. */
    public static void pickModelFile(UIElement owner, Consumer<File> picked) {
        Dialog.showFileDialog(
                        "es.import_gltf",
                        LDLib2.getAssetsDir(),
                        true,
                        Dialog.suffixFilter(ModelImporter.extensions()),
                        file -> {
                            if (file != null && file.isFile()) {
                                picked.accept(file);
                            }
                        })
                .show(owner.getModularUI());
    }

    /**
     * A model file dropped on the Source Model panel: a source, added to the provider the panel is showing when that
     * one can take it, else to the library's own writable one.
     */
    public static void importSource(ResourceImportContext<SourceModel> context) {
        boolean writable = context.getProvider().supportAdd();
        open(
                context.getOwner(),
                context.getFile(),
                new Request(
                        Mode.SOURCE,
                        folderOf(context.getProvider()),
                        null,
                        writable ? context::complete : null,
                        context::cancel,
                        null));
    }

    /**
     * Model files dropped on the panel of a type an import writes, whichever provider tab is showing. LDLib2 turns a
     * drop on a read-only provider away before the resource type is asked, and a panel opens on its read-only built-in
     * tab, so a model dropped on the animation panel was refused unless the author first switched to a writable tab.
     * The dialog decides where the assets go (the tab's own folder when it has one), so there is nothing to refuse.
     *
     * @return whether the drop held model files and has been taken
     */
    public static boolean acceptDrop(ResourceProviderContainer<?> container, UIEvent event) {
        if (container.isHeadless() || event.droppedFiles == null) {
            return false;
        }
        List<File> models =
                event.droppedFiles.stream().filter(ModelImport::canImport).toList();
        if (models.isEmpty()) {
            return false;
        }
        event.stopPropagation();
        ResourceProviderContainer.flashDropTarget(container);
        container.importFiles(models, container);
        return true;
    }

    /** The folder a provider writes its files into, or the library's default one for one that takes none. */
    public static File folderOf(@Nullable IResourceProvider<?> provider) {
        return provider instanceof FileResourceProvider<?> files ? files.resourceLocation : defaultFolder();
    }

    /**
     * Where separate assets go when nothing says otherwise: the library's own folder. By name, not the first file
     * provider, which is whichever folder was registered first, an example's own included ({@code ResourceFolders}).
     */
    public static File defaultFolder() {
        var library = ResourceFolders.library(ClipResource.INSTANCE);
        return library != null ? library.resourceLocation : LDLib2.getAssetsDir();
    }

    // ------------------------------------------------------------------ the dialog

    private void show(@Nullable ModularUI ui) {
        dialog.setId("es_import_dialog");
        dialog.overlay.layout(layout -> {
            layout.width(380);
            layout.maxWidthPercent(95);
        });
        dialog.titleBar.addChild(
                ImportReport.wrapped(Component.translatable("es.import.title", file.getName()), Horizontal.CENTER));
        inspector.setId("es_import_inspector");
        inspector.layout(layout -> {
            layout.widthPercent(100);
            layout.height(300);
        });
        dialog.addContent(inspector);
        Button confirm = new Button();
        confirm.setText("es.import.confirm");
        confirm.setId("es_import_confirm");
        confirm.setOnClick(e -> confirm());
        confirm.addClass("__confirm-button__");
        Button cancel = new Button();
        cancel.setText("ldlib.gui.tips.cancel");
        cancel.setId("es_import_cancel");
        cancel.setOnClick(e -> dialog.close());
        cancel.addClass("__reject-button__");
        dialog.addButton(confirm);
        dialog.addButton(cancel);
        // Escape and Cancel both end here; an import marks itself confirmed before it closes
        dialog.setOnClose(() -> {
            if (!confirmed) {
                end(null);
            }
        });
        dialog.addEventListener(UIEvents.TICK, e -> {
            if (rebuild) {
                rebuild = false;
                inspect();
            }
        });
        dialog.show(ui);
        inspect();
    }

    /** The mode, the folder, the conflict, which rows say what: all of it is rebuilt from state. */
    private void inspect() {
        inspector.inspect(IConfigurable.create(this::buildRows));
    }

    private void buildRows(ConfiguratorGroup group) {
        if (scan.failed()) {
            group.addConfigurator(text(Component.translatable("es.import.unreadable")));
            addIssues(group);
            return;
        }
        if (request.only() == null) {
            group.addConfigurator(choice(
                    "es.import.mode",
                    "es_import_mode_",
                    List.of(Mode.values()),
                    value -> Component.translatable(
                            value == Mode.SOURCE ? "es.import.mode.source" : "es.import.mode.assets"),
                    () -> mode,
                    value -> {
                        mode = value;
                        // the two modes' Replace are different acts (the source's rewrites a library entry), so a
                        // choice made for separate assets must not carry over
                        onConflict = ModelImport.OnConflict.KEEP_BOTH;
                        rebuild = true;
                    }));
        }
        if (mode == Mode.SOURCE) {
            group.addConfigurator(text(Component.translatable("es.import.mode.source.tips")));
            if (existing != null) {
                group.addConfigurator(text(Component.translatable(
                        "es.import.source_exists", existing.getValue().fileName())));
                group.addConfigurator(conflictRow("es.import.mode.source.replace"));
            }
        } else {
            group.addConfigurator(text(Component.translatable("es.import.mode.assets.tips")));
            group.addConfigurator(destinationRow());
            // only while it would do something: a kind this file has, whose panel does not list the folder yet
            if (contents.entrySet().stream()
                    .anyMatch(kind -> !kind.getValue().isEmpty()
                            && ResourceFolders.find(kind.getKey().resource(), folder) == null)) {
                group.addConfigurator(listFolderRow());
            }
            if (anyConflict()) {
                group.addConfigurator(conflictRow("es.import.conflict.replace"));
            }
        }
        if (contents.values().stream().allMatch(List::isEmpty)) {
            group.addConfigurator(text(
                    request.only() == null
                            ? Component.translatable("es.import.empty")
                            : Component.translatable(
                                    "es.import.empty.kind",
                                    Component.translatable(request.only().titleKey()))));
        }
        ImportSettingsEditor.addContentRows(
                group,
                () -> settings.selection(),
                selection -> settings = settings.withSelection(selection),
                contents,
                this::rowLabel);
        if (ImportSettingsEditor.hasSettingsFor(kinds())) {
            ConfiguratorGroup settingsGroup = new ConfiguratorGroup("es.import.settings");
            settingsGroup.setId("es_import_settings");
            ImportSettingsEditor.addSettingRows(settingsGroup, () -> settings, this::changeSettings, kinds());
            group.addConfigurator(settingsGroup);
        }
        addIssues(group);
    }

    /** An asset's row: its name, and where it lands when that is not simply under its name. */
    private Component rowLabel(ImportedKind kind, String name) {
        File file = new File(folder, name + kind.extension());
        if (mode != Mode.ASSETS || !AssetFiles.exists(file)) {
            return Component.literal(name);
        }
        // what a mod or a resource pack ships is never replaced, only kept beside (ModelImport.free)
        if (onConflict == ModelImport.OnConflict.REPLACE && !AssetFiles.isReadOnly(file)) {
            return Component.translatable("es.import.row.replaces", name);
        }
        File renamed = ModelImport.target(folder, kind, name, ModelImport.OnConflict.KEEP_BOTH);
        String stem = renamed.getName()
                .substring(0, renamed.getName().length() - kind.extension().length());
        return Component.translatable("es.import.row.renamed", name, stem);
    }

    private boolean anyConflict() {
        for (var entry : contents.entrySet()) {
            for (String name : entry.getValue()) {
                if (AssetFiles.exists(new File(folder, name + entry.getKey().extension()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private Configurator conflictRow(String replaceKey) {
        return choice(
                "es.import.conflict",
                "es_import_conflict_",
                List.of(ModelImport.OnConflict.values()),
                value -> Component.translatable(
                        value == ModelImport.OnConflict.REPLACE ? replaceKey : "es.import.conflict.keep_both"),
                () -> onConflict,
                value -> {
                    onConflict = value;
                    rebuild = true;
                });
    }

    /** Where separate assets are written, and a button to put them somewhere else. */
    private Configurator destinationRow() {
        Configurator row = new Configurator("es.import.destination");
        row.setId("es_import_destination");
        row.inlineContainer.layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(2);
        });
        var path = ImportReport.wrapped(Component.literal(FilePath.toGameRelative(folder.getPath())), Horizontal.LEFT);
        path.layout(layout -> layout.flex(1));
        Button browse = new Button();
        browse.setText("...", false);
        browse.setId("es_import_browse");
        // Rooted at the assets folder, not above it: a reference names a file under it (AssetFile), so anything
        // written elsewhere loads in the editor and nowhere else. The import cache is refused, since the next
        // re-import deletes whatever is in there.
        browse.setOnClick(e -> Dialog.showFileDialog(
                        "es.import.destination",
                        LDLib2.getAssetsDir(),
                        true,
                        folder,
                        node -> !node.isFile(),
                        picked -> {
                            if (picked != null && picked.isDirectory() && !ClipFiles.isInsideCache(picked)) {
                                folder = picked;
                                rebuild = true;
                            }
                        })
                .show(dialog.getModularUI()));
        row.inlineContainer.addChildren(path, browse);
        return row;
    }

    /**
     * Whether the folder is added to the panels of the types written into it: asked, never assumed. What is written is
     * referenced by its path and works either way, and a tab per folder is the author's to want.
     */
    private Configurator listFolderRow() {
        var row = new BooleanConfigurator(
                "es.import.list_folder", () -> listFolder, value -> listFolder = value, false, true);
        row.setTips("es.import.list_folder.tips");
        row.setId("es_import_list_folder");
        return row;
    }

    private void addIssues(ConfiguratorGroup group) {
        List<ImportReport.Line> lines = ImportReport.fold(scan.result().issues());
        if (lines.isEmpty()) {
            return;
        }
        ConfiguratorGroup issues = new ConfiguratorGroup("es.import.issues");
        issues.setId("es_import_issues");
        issues.setCollapse(!scan.failed());
        for (ImportReport.Line line : lines) {
            issues.addConfigurator(text(Component.literal(line.text())));
        }
        group.addConfigurator(issues);
    }

    /** Radio buttons: one toggle per option, exactly one on. */
    private static <T extends Enum<T>> Configurator choice(
            String nameKey,
            String idPrefix,
            List<T> options,
            Function<T, Component> label,
            Supplier<T> get,
            Consumer<T> set) {
        Configurator row = new Configurator(nameKey);
        row.inlineContainer.layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.wrap(FlexWrap.WRAP);
            layout.gapAll(4);
        });
        Toggle.ToggleGroup group = new Toggle.ToggleGroup();
        for (T option : options) {
            Toggle toggle = new Toggle();
            toggle.setText(label.apply(option));
            // as wide as its words: the label is flex-sized, so in a row of toggles it gets no width of its own and
            // each option's name is drawn over the next one's
            toggle.toggleLabel.textStyle(style -> style.adaptiveWidth(true));
            toggle.setId(idPrefix + option.name().toLowerCase(Locale.ROOT));
            toggle.setOn(option == get.get(), false);
            toggle.setToggleGroup(group);
            toggle.setOnToggleChanged(on -> {
                if (on && option != get.get()) {
                    set.accept(option);
                }
            });
            row.inlineContainer.addChild(toggle);
        }
        return row;
    }

    /** A row of text that wraps to the dialog's width. */
    private static Configurator text(Component text) {
        Configurator row = new Configurator();
        row.inlineContainer.addChild(ImportReport.wrapped(text, Horizontal.LEFT));
        return row;
    }

    // ------------------------------------------------------------------ doing it

    private void confirm() {
        ModularUI ui = dialog.getModularUI();
        if (scan.failed()) {
            Dialog.showNotification("es.import.title.failed", "es.import.unreadable", null)
                    .show(ui);
            return;
        }
        if (settings.selection().selectsNothingOf(contents)) {
            Dialog.showNotification("es.import.title.failed", "es.import.nothing_selected", null)
                    .show(ui);
            return;
        }
        confirmed = true;
        dialog.close();
        if (mode == Mode.SOURCE) {
            importSource(ui);
        } else {
            importAssets(ui);
        }
    }

    private void importSource(@Nullable ModularUI ui) {
        var policy = existing != null ? onConflict : ModelImport.OnConflict.KEEP_BOTH;
        ModelImport.SourceImport outcome;
        try {
            outcome = ModelImport.intoSource(file, settings, policy, namespace);
        } catch (IOException e) {
            EntityStudio.LOGGER.error("Failed to import {} as a source model", file, e);
            end(null);
            ImportReport.show(
                    ui,
                    title(),
                    List.of(Component.translatable("es.import.report.failed")),
                    List.of(ImportIssue.error("source_copy_failed", String.valueOf(e.getMessage()))));
            return;
        }
        List<Component> summary = new ArrayList<>();
        if (outcome.failed()) {
            summary.add(Component.translatable("es.import.report.failed"));
            end(null);
        } else if (outcome.replaced() != null) {
            summary.add(Component.translatable("es.import.report.source_replaced", outcome.name()));
            end(null);
        } else {
            summary.add(Component.translatable("es.import.report.source_added", outcome.name()));
            var addSource = request.addSource();
            if (addSource != null) {
                end(() -> addSource.accept(outcome.name(), outcome.source()));
            } else {
                // opened somewhere that does not add sources (a drop on another type's panel): the library's own
                // writable provider takes it, and the request is still answered
                SourceModelResource.addToLibrary(outcome.source(), outcome.name());
                end(null);
            }
        }
        ImportReport.show(ui, title(), summary, outcome.issues());
    }

    private void importAssets(@Nullable ModularUI ui) {
        // the scan's conversion is reused unless a setting that changes it was edited since
        ModelImport.Scan converted = settings.withSelection(ImportSelection.ALL)
                        .equals(scan.settings().withSelection(ImportSelection.ALL))
                ? scan
                : ModelImport.scan(file, settings);
        List<ImportIssue> issues = new ArrayList<>(converted.result().issues());
        List<ModelImport.Written> written = converted.failed()
                ? List.of()
                : ModelImport.intoFolder(converted, settings.selection(), folder, onConflict, listFolder, issues);
        end(null);
        List<Component> summary = new ArrayList<>();
        if (written.isEmpty()) {
            summary.add(Component.translatable("es.import.report.failed"));
        } else {
            summary.add(Component.translatable(
                    "es.import.report.assets_written", FilePath.toGameRelative(folder.getPath())));
            Map<ImportedKind, Integer> counts = new EnumMap<>(ImportedKind.class);
            written.stream()
                    .filter(one -> one.kind() != null)
                    .forEach(one -> counts.merge(one.kind(), 1, Integer::sum));
            counts.forEach((kind, count) -> summary.add(Component.literal("  ")
                    .append(Component.translatable(kind.titleKey()))
                    .append(": " + count)));
            long textures = written.stream().filter(one -> one.kind() == null).count();
            if (textures > 0) {
                summary.add(Component.literal("  ")
                        .append(Component.translatable("es.import.kind.texture"))
                        .append(": " + textures));
            }
            long replaced =
                    written.stream().filter(ModelImport.Written::replaced).count();
            if (replaced > 0) {
                summary.add(Component.translatable("es.import.report.replaced", replaced));
            }
        }
        ImportReport.show(ui, title(), summary, issues);
    }

    private Component title() {
        return Component.literal(file.getName());
    }

    /**
     * The one way out: {@code added} when a source was made and has to be added, else the request's {@code onDone}.
     * Runs once; cancelling lands here too, through the dialog closing.
     */
    private void end(@Nullable Runnable added) {
        if (ended) {
            return;
        }
        ended = true;
        if (added != null) {
            added.run();
        } else if (request.onDone() != null) {
            request.onDone().run();
        }
    }
}
