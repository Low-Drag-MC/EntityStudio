package com.lowdragmc.entitystudio.gui.editor.clip;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinkMenu;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinks;
import com.lowdragmc.entitystudio.gui.editor.cliplink.LinkFiles;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedClips;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.NewResourceNames;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * Resource panel behaviour for animation clips — the {@code es_animation} counterpart of
 * {@code BlendSpaceProviderContainer} and {@code AbpResourceProviderContainer}: double-click opens
 * the editor, and the editor's Save writes the file back.
 *
 * <p>Two things differ, both because clips are import products: they live in {@code cache/<uuid>/animation/},
 * which {@code SourceCache} regenerates from the source model and therefore owns.
 *
 * <ol>
 *   <li>{@code canOpen} is forced true. The cache provider refuses {@code canEdit}, correctly, because nothing there
 *       can be written, but opening a clip to look at it is not writing to it: its menu says View. The view asks
 *       separately whether it may save.</li>
 *   <li>There is a Create Editable Copy action, because "edit this one" has no answer for an import product. It is
 *       Unity's answer for a clip inside an imported FBX, and what lets the cache tier stay read-only without its
 *       clips being unusable.</li>
 * </ol>
 */
public class ClipProviderContainer extends ResourceProviderContainer<Clip> {

    /**
     * Open clip editors, keyed by the file they edit.
     *
     * <p>Static: a clip is reachable from more than one panel (the {@code cache} provider tab, the {@code global}
     * tab, the asset browser), each building its own container instance. A per-instance map would let the same file
     * be opened twice, and with two documents over one file whichever is saved last silently discards the other's
     * edits.
     *
     * <p>Editor UI state, in {@code gui/editor}, which no server ever loads.
     */
    private static final Map<UUID, Tuple<IResourcePath, ClipEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public ClipProviderContainer(IResourceProvider<Clip> provider) {
        super(provider);
        // dragging a tile carries its path, so a reference target records the path and not a copy
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> ClipDocument.empty("Animation").toAsset());
        setCanOpen(path -> true); // see the class comment: opening is not editing
        setOnEdit((container, path) -> openForEdit(path));
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.ANIMATION_CLIP_BG)));
        setOnMenu(this::appendMenu);
    }

    /** A new one is named after its file, as a log or a warning names it, not "Animation" like every other. */
    @Override
    protected void addNewResource() {
        if (supportAdd.getAsBoolean()) {
            addNewResource(
                    ClipDocument.empty(NewResourceNames.next(resourceProvider)).toAsset(), null);
        }
    }

    /** A model file dropped here opens the import dialog, whichever provider tab is showing. */
    @Override
    protected void onFilesDropped(UIEvent event) {
        if (!ModelImportDialog.acceptDrop(this, event)) {
            super.onFilesDropped(event);
        }
    }

    // ------------------------------------------------------------------ menu

    private void appendMenu(ResourceProviderContainer<Clip> container, TreeBuilder.Menu menu) {
        ModelImportDialog.importMenu(container, menu, ImportedKind.ANIMATION);
        IResourcePath path = getSelected();
        if (path == null) {
            return;
        }
        menu.leaf(
                Icons.COPY,
                isWritable(path) ? "es.editor.duplicate_asset" : "es.clip.menu.make_copy",
                () -> createEditableCopy(path));
        Editor editor = getEditor();
        if (editor != null) {
            ClipLinkMenu.branch(menu, editor, path);
        }
    }

    /**
     * Whether a clip stored here can be saved over. Asked of the path, not the provider, on purpose: the same file
     * is reachable through the resource panel (where the cache provider says no) and through the asset browser
     * (where {@code ResourceBehaviorCache} fabricates a writable file provider over whatever folder the file is in,
     * and would say yes), and the wrong answer writes into a folder the next re-import deletes, or over what a mod or
     * a resource pack ships.
     */
    public static boolean isWritable(@Nullable IResourcePath path) {
        return path instanceof FilePath filePath
                && !ClipFiles.isInsideCache(filePath.file)
                && !AssetFiles.isReadOnly(filePath.file);
    }

    // ------------------------------------------------------------------ opening

    /** Opens a clip in an editor tab, or brings the one that is already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        Clip clip = resourceProvider.getResource(path);
        Editor editor = getEditor();
        if (editor != null) {
            open(editor, path, clip, this::reloadSpecificResource);
        }
    }

    /**
     * Opens a clip in a tab of {@code editor}, or brings the tab already open on it to the front: for what opens one
     * from somewhere other than the library panel (a sequence's linked clip).
     *
     * @return the tab; null when there is nothing at {@code path}
     */
    @Nullable
    public static ClipEditorView open(Editor editor, IResourcePath path) {
        if (bringOpenToFront(path)) {
            return openView(path);
        }
        return open(editor, path, null, saved -> {});
    }

    @Nullable
    private static ClipEditorView open(
            Editor editor, IResourcePath path, @Nullable Clip listed, Consumer<IResourcePath> saved) {
        Clip clip = listed;
        if (clip == null) {
            // The path may belong to another provider (a copy just written into the writable folder while this
            // container is the cache tab's, say). The library resolves any path, including files no provider owns;
            // stopping here would be an open that silently does nothing.
            clip = ClipResource.INSTANCE.getResourceInstance().getResource(path);
        }
        if (clip == null) {
            EntityStudio.LOGGER.warn("clip editor: nothing to open at {}", path.getPathWithType());
            return null;
        }
        return build(editor, path, clip, saved);
    }

    private static ClipEditorView build(Editor editor, IResourcePath path, Clip clip, Consumer<IResourcePath> saved) {
        // what it plays loads behind the tab, not as the playhead first gets there
        ESPreload.client().preload(ESAssetKinds.CLIP, path.getPathWithType());
        // The file first, for its editor segment; the parsed clip is the fallback for a path that is
        // not a file at all (a pack tier entry, a built-in). See ClipFiles.read.
        ClipDocument fromDisk = path instanceof FilePath filePath ? ClipFiles.read(filePath.file) : null;
        ClipDocument document = fromDisk != null ? fromDisk : ClipDocument.fromAsset(clip);
        ClipEditorState state = new ClipEditorState(document, isWritable(path), importFlagsWritable(path));
        // IfUnset, and quietly: a clip that recorded a preview subject keeps it, and one that did not is not marked
        // unsaved for a guess it never asked for
        state.setPreviewIfUnset(PreviewSubjects.infer(path, clip, null, ""), EditorMeta.previewSkeleton(path));
        if (!isWritable(path)) {
            // an import product cannot carry the choice in its own file (the next import rewrites it); the library
            // sidecar does, so reopening finds what was picked instead of re-guessing
            state.addListener(EditorMeta.follow(path, state::previewSubject, state::previewSkeletonRef));
        }

        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        ClipEditorView view = new ClipEditorView(
                state,
                toSave -> {
                    var opened = OPEN_VIEWS.get(uuid);
                    IResourcePath realPath = opened == null ? pathCache.get() : opened.getA();
                    if (!save(realPath, toSave)) {
                        return false;
                    }
                    saved.accept(realPath);
                    return true;
                },
                // a copy of the document at the press, so an edit made while the dialog is up is not in it
                () -> createEditableCopy(
                        editor, pathCache.get(), ClipDocument.fromFileTag(state.document.toFileTag())));
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> OPEN_VIEWS.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = OPEN_VIEWS.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        view.setIcon(ClipResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        bringToFront(view);
        return view;
    }

    /** The tab open on {@code path}, if any; one whose container is gone is dropped, as {@link #bringOpenToFront}. */
    @Nullable
    public static ClipEditorView openView(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            ClipEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return null;
            }
            return open;
        }
        return null;
    }

    private static void bringToFront(ClipEditorView view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
    }

    /**
     * Brings an already-open editor for this path forward.
     *
     * <p>A view whose container is gone is dropped rather than raised. The {@code REMOVED} listener keeps the map in
     * step when a tab is closed, but not when an editor window went away without one; the entry would then outlive
     * the view and every later attempt to open that file would silently raise nothing.
     *
     * @return true when something was raised.
     */
    private static boolean bringOpenToFront(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            ClipEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }

    /** @return true when the clip reached disk; the view keeps its dirty flag when it did not. */
    private static boolean save(IResourcePath path, ClipDocument document) {
        if (!(path instanceof FilePath filePath)) {
            return false;
        }
        if (!isWritable(path)) {
            // a clip of an import: only what the import keeps for it, nothing else of the document
            return ImportedClips.setRootMotion(filePath.file, document.enableRootMotion(), document.forceRootLock());
        }
        // The document, not its baked asset: the file has to carry the additive layer and the pre-bake tracks
        // beside the baked ones, or re-opening it would compose the correction a second time (ClipDocument.toFileTag)
        return ClipFiles.write(filePath.file, document);
    }

    /**
     * Whether {@code path} is a clip of an import whose source can be written, so its Enable Root Motion and Force Root
     * Lock can be set here and are kept through re-imports ({@link ImportedClips}).
     */
    public static boolean importFlagsWritable(@Nullable IResourcePath path) {
        if (!(path instanceof FilePath filePath) || isWritable(path)) {
            return false;
        }
        ImportedClips.Owner owner = ImportedClips.ownerOf(filePath.file);
        return owner != null && owner.canEdit();
    }

    // ------------------------------------------------------------------ create editable copy

    /**
     * Asks where to put a copy, writes it, and opens it. The dialog is rooted at the whole library, because the
     * author decides where their own assets live, but starts in the writable provider's folder, the only place the
     * {@code es_animation} panel lists, and hides everything under the import cache (see
     * {@link ClipFiles#isInsideCache}).
     */
    public void createEditableCopy(IResourcePath path) {
        Editor editor = getEditor();
        if (editor != null) {
            createEditableCopy(editor, path);
        }
    }

    /** {@link #createEditableCopy(IResourcePath)} in {@code editor}, with no panel to ask. */
    public static void createEditableCopy(Editor editor, IResourcePath path) {
        createEditableCopy(editor, path, null);
    }

    /**
     * The same, from an open clip editor: {@code current} is its document as it is now, so the copy has the edits not
     * saved yet, its corrections among them. Null copies what is saved at {@code path}.
     */
    public static void createEditableCopy(Editor editor, IResourcePath path, @Nullable ClipDocument current) {
        Clip clip = current != null
                ? current.toAsset()
                : ClipResource.INSTANCE.getResourceInstance().getResource(path);
        if (clip == null) {
            return;
        }
        String suggested = path instanceof FilePath filePath ? ClipFiles.plainName(filePath.file) : clip.name();
        File defaultFile = new File(ClipFiles.defaultSaveDir(), suggested + ClipFiles.EXTENSION);
        Dialog.showFileDialog(
                        "es.clip.copy.title",
                        ClipFiles.libraryRoot(),
                        false,
                        defaultFile,
                        node -> !ClipFiles.isInsideCache(node.getKey()),
                        target -> completeCopy(editor, clip, current, target))
                .show(editor);
    }

    private static void completeCopy(Editor editor, Clip clip, @Nullable ClipDocument current, File target) {
        File file = ClipFiles.withExtension(target);
        if (ClipFiles.isInsideCache(file)) {
            // the tree already hid these; checked again because getting it wrong costs an edited clip that vanishes
            // at the next re-import. The same refusal is inside copyTo, so no caller can route around it.
            Dialog.showNotification("es.clip.copy.failed", "es.clip.copy.in_cache", null)
                    .show(editor);
            return;
        }
        if (AssetFiles.exists(file)) {
            Dialog.showCheckBox("es.clip.copy.title", "es.clip.copy.overwrite", confirmed -> {
                        if (confirmed) {
                            writeAndOpen(editor, clip, current, file);
                        }
                    })
                    .show(editor);
            return;
        }
        writeAndOpen(editor, clip, current, file);
    }

    /**
     * The copy itself, without the dialog: the extension rule, the cache refusal and the write. A document is
     * written with its editor segment, as Save writes one.
     *
     * @return where the copy landed, or null when it was refused or could not be written.
     */
    @Nullable
    private static IResourcePath copyTo(Clip clip, @Nullable ClipDocument current, File target) {
        File file = ClipFiles.withExtension(target);
        if (ClipFiles.isInsideCache(file)
                || !(current != null ? ClipFiles.write(file, current) : ClipFiles.write(file, clip))) {
            return null;
        }
        return new FilePath(file);
    }

    private static void writeAndOpen(Editor editor, Clip clip, @Nullable ClipDocument current, File file) {
        IResourcePath copyPath = copyTo(clip, current, file);
        if (copyPath == null) {
            Dialog.showNotification("es.clip.copy.failed", "es.clip.copy.write_error", null)
                    .show(editor);
            return;
        }
        // the copy is a different asset at a different path, so it opens as its own document; the read-only view
        // of the original stays as it was
        if (!bringOpenToFront(copyPath)) {
            open(editor, copyPath, clip, saved -> {});
        }
    }

    // ------------------------------------------------------------------ rename

    /**
     * A rename — and its undo and redo — moves the sidecar record and carries the open tab along. Told before the old
     * path is removed, which would otherwise forget the record before it had moved.
     *
     * <p>The file is carried over whole: the library writes the clip anew at its new path from what the game reads of
     * it, without the editor's segment, which held the corrections, the preview model and the link to a sequence. A
     * linked sequence is told where the clip went.
     */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        if (from instanceof FilePath before && to instanceof FilePath after && isWritable(to)) {
            LinkFiles.copyWhole(before.file, after.file);
        }
        EditorMeta.rename(from, to);
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
            }
        }
        ClipLinks.clipMoved(from, to);
    }

    /**
     * A removed clip takes its sidecar record with it — the record is about the asset, not the path. Asked here, then
     * removed without asking again: the toolkit's own question is answered after this returns. A sequence linked to the
     * clip keeps its side of the link, so that an undo of the removal can mend it ({@code ClipLinks}).
     */
    @Override
    public void removeResource(IResourcePath path, boolean confirmed) {
        if (path == null || !canRemove.test(path) || resourceProvider.getResource(path) == null) {
            return;
        }
        if (confirmed) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showCheckBox("ldlib.gui.editor.menu.remove", "editor.remove.confirm", yes -> {
                            if (yes) {
                                removeResource(path, false);
                            }
                        })
                        .show(editor);
            }
            return;
        }
        super.removeResource(path, false);
        if (!resourceProvider.hasResource(path)) {
            EditorMeta.forget(path);
        }
    }
}
