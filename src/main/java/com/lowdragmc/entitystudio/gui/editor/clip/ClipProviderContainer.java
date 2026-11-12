package com.lowdragmc.entitystudio.gui.editor.clip;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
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
import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * Resource panel behaviour for animation clips — the {@code es_animation} counterpart of
 * {@code BlendSpaceProviderContainer} and {@code AbpResourceProviderContainer}: double-click opens
 * the editor, and the editor's Save writes the file back.
 *
 * <p>Two things are different here, and both come from the same fact: <b>clips are the only
 * resource type whose assets are import products</b>. They live in {@code cache/<uuid>/animation/},
 * which {@code SourceCache} regenerates from the source model and therefore owns.
 *
 * <ol>
 *   <li>{@code canEdit} is forced true. The cache provider refuses it, correctly, because nothing
 *       there can be written — but <i>opening</i> a clip to look at it is not writing to it. The
 *       view asks separately whether it may save.</li>
 *   <li>There is a <b>Create Editable Copy</b> action, because "edit this one" has no answer for an
 *       import product. It is Unity's answer for a clip inside an imported FBX, and it is the whole
 *       reason the cache tier can stay read-only without the clips in it being unusable.</li>
 * </ol>
 */
public class ClipProviderContainer extends ResourceProviderContainer<Clip> {

    /**
     * Open clip editors, keyed by the file they edit.
     *
     * <p><b>Static</b>, unlike the blend space and blueprint containers' maps. A clip is reachable
     * from more than one panel — the {@code cache} provider tab, the {@code global} tab, the asset
     * browser — and each of those builds its own container instance. A per-instance map would let
     * the same file be opened twice, and two documents over one file means whichever is saved last
     * silently discards the other's edits.
     *
     * <p>Editor UI state, in {@code gui/editor}, which no server ever loads.
     */
    private static final Map<UUID, Tuple<IResourcePath, ClipEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public ClipProviderContainer(IResourceProvider<Clip> provider) {
        super(provider);
        // dragging a tile carries its path, so a reference target records the path and not a copy
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> ClipDocument.empty("Animation").toAsset());
        setCanEdit(path -> true); // see the class comment: opening is not editing
        setOnEdit((container, path) -> openForEdit(path));
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.ANIMATION_CLIP_BG)));
        setOnMenu(this::appendMenu);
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
        IResourcePath path = getSelected();
        if (path == null) {
            return;
        }
        menu.leaf(Icons.COPY, "es.clip.menu.make_copy", () -> createEditableCopy(path));
    }

    /**
     * Whether a clip stored here can be saved over.
     *
     * <p>Asked of the <b>path</b> and not of the provider on purpose. The same file is reachable
     * through the resource panel (where the cache provider says no) and through the asset browser
     * (where {@code ResourceBehaviorCache} fabricates a writable file provider over whatever folder
     * the file is in, and would say yes). One file, two answers, and the wrong one writes into a
     * folder the next re-import deletes.
     */
    public static boolean isWritable(@Nullable IResourcePath path) {
        return path instanceof FilePath filePath && !ClipFiles.isInsideCache(filePath.file);
    }

    // ------------------------------------------------------------------ opening

    /** Opens a clip in an editor tab, or brings the one that is already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        Clip clip = resourceProvider.getResource(path);
        if (clip == null) {
            // The path may well belong to another provider — a copy just written into the writable
            // folder while this container is the cache tab's, say. The library resolves any path
            // (including files no provider owns); this container only knows its own, and stopping
            // here would be an open that silently does nothing.
            clip = ClipResource.INSTANCE.getResourceInstance().getResource(path);
        }
        Editor editor = getEditor();
        if (clip == null || editor == null) {
            EntityStudio.LOGGER.warn("clip editor: nothing to open at {}", path.getPathWithType());
            return;
        }
        open(editor, path, clip);
    }

    private void open(Editor editor, IResourcePath path, Clip clip) {
        // The file first, for its editor segment; the parsed clip is the fallback for a path that is
        // not a file at all (a pack tier entry, a built-in). See ClipFiles.read.
        ClipDocument fromDisk = path instanceof FilePath filePath ? ClipFiles.read(filePath.file) : null;
        ClipDocument document = fromDisk != null ? fromDisk : ClipDocument.fromAsset(clip);
        ClipEditorState state = new ClipEditorState(document, isWritable(path));
        // ⚠️ IfUnset, and quietly: a clip that already recorded a preview subject keeps it, and one
        // that did not is not marked unsaved for a guess it never asked for. A file from before the
        // subject existed named a bare mesh: the source that mesh came out of is what its author
        // was looking at. Otherwise the inference chain.
        PreviewSubject subject = PreviewSubjects.forLegacyMesh(document.legacyPreviewMeshRef());
        if (subject.isEmpty()) {
            subject = PreviewSubjects.infer(path, clip, null, "");
        }
        state.setPreviewIfUnset(subject, EditorMeta.previewSkeleton(path));
        if (!isWritable(path)) {
            // an import product cannot carry the choice in its own file — the next import rewrites
            // it. The library sidecar does, so reopening finds what was picked instead of re-guessing.
            state.addListener(EditorMeta.follow(path, state::previewSubject, state::previewSkeletonRef));
        }

        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        ClipEditorView view = new ClipEditorView(
                state,
                saved -> {
                    var opened = OPEN_VIEWS.get(uuid);
                    IResourcePath realPath = opened == null ? pathCache.get() : opened.getA();
                    return save(realPath, saved);
                },
                () -> createEditableCopy(pathCache.get()));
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
     * <p>A view whose container is gone is <b>dropped</b> rather than raised. The map is kept in
     * step by a {@code REMOVED} listener, and that is enough for closing a tab — but not for an
     * editor window that went away without one. Without this, the entry would outlive the view and
     * every later attempt to open that file would silently raise nothing.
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
    private boolean save(IResourcePath path, ClipDocument document) {
        if (!(path instanceof FilePath filePath)) {
            return false;
        }
        // The DOCUMENT, not its baked asset: the file has to carry the additive layer and the
        // pre-bake tracks beside the baked ones, or re-opening it would compose the correction a
        // second time — see ClipDocument.toFileTag.
        if (!ClipFiles.write(filePath.file, document)) {
            return false;
        }
        reloadSpecificResource(path);
        return true;
    }

    // ------------------------------------------------------------------ create editable copy

    /**
     * Asks where to put a copy, writes it, and opens it.
     *
     * <p>The dialog is rooted at the whole library rather than at one folder because the author
     * decides where their own assets live — but it starts in the writable provider's folder, since
     * that is the only place the {@code es_animation} panel lists, and it <b>hides everything under
     * {@code cache/}</b>: see {@link ClipFiles#isInsideCache}.
     */
    public void createEditableCopy(IResourcePath path) {
        Clip clip = resourceProvider.getResource(path);
        Editor editor = getEditor();
        if (clip == null || editor == null) {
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
                        target -> completeCopy(editor, clip, target))
                .show(editor);
    }

    private void completeCopy(Editor editor, Clip clip, File target) {
        File file = ClipFiles.withExtension(target);
        if (ClipFiles.isInsideCache(file)) {
            // the tree already hid these; this is the belt to that pair of braces, because the cost
            // of getting it wrong is an edited clip that vanishes at the next re-import. The same
            // refusal is inside copyTo, so no caller can route around it.
            Dialog.showNotification("es.clip.copy.failed", "es.clip.copy.in_cache", null)
                    .show(editor);
            return;
        }
        if (file.exists()) {
            Dialog.showCheckBox("es.clip.copy.title", "es.clip.copy.overwrite", confirmed -> {
                        if (confirmed) {
                            writeAndOpen(editor, clip, file);
                        }
                    })
                    .show(editor);
            return;
        }
        writeAndOpen(editor, clip, file);
    }

    /**
     * The copy itself, without the dialog: the extension rule, the cache refusal and the write.
     *
     * <p>Public because the dialog's confirm handler is two lines and a test that drove the dialog
     * would be testing a tree widget. This is where the decision that matters lives, so this is
     * what a test drives — and it is the same method a click ends up in.
     *
     * @return where the copy landed, or null when it was refused or could not be written.
     */
    @Nullable
    public static IResourcePath copyTo(Clip clip, File target) {
        File file = ClipFiles.withExtension(target);
        if (ClipFiles.isInsideCache(file) || !ClipFiles.write(file, clip)) {
            return null;
        }
        return new FilePath(file);
    }

    private void writeAndOpen(Editor editor, Clip clip, File file) {
        IResourcePath copyPath = copyTo(clip, file);
        if (copyPath == null) {
            Dialog.showNotification("es.clip.copy.failed", "es.clip.copy.write_error", null)
                    .show(editor);
            return;
        }
        // the copy is a different asset at a different path, so it opens as its own document —
        // the read-only view of the original stays exactly as it was
        if (!bringOpenToFront(copyPath)) {
            open(editor, copyPath, clip);
        }
    }

    // ------------------------------------------------------------------ rename

    /**
     * A rename — and its undo and redo — moves the sidecar record and carries the open tab along. Told before the old
     * path is removed, which would otherwise forget the record before it had moved.
     */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        EditorMeta.rename(from, to);
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
            }
        }
    }

    /** A removed clip takes its sidecar record with it — the record is about the asset, not the path. */
    @Override
    public void removeResource(IResourcePath path, boolean confirmed) {
        super.removeResource(path, confirmed);
        if (path != null && !resourceProvider.hasResource(path)) {
            EditorMeta.forget(path);
        }
    }
}
