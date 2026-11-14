package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;

/**
 * Double-click a skeleton and it opens. {@code ClipProviderContainer}'s shape, for the same reason: a rig is an import
 * product, so most live in {@code cache/} where nothing may be written, which is a reason to open them read-only, not
 * to leave them inert.
 *
 * <p>An author who wants to add tables uses Copy, LDLib2's own menu entry, which asks which writable provider to put
 * it in and under what name ({@code ResourceProviderContainer.copyResource}). The copy is editable, and a prefab points
 * its {@code skeletonRef} at it: Unity's answer for an FBX's contents, and the clip editor's.
 */
public class SkeletonProviderContainer extends ResourceProviderContainer<Skeleton> {

    /**
     * Open editors, keyed by the rig they edit. Static, as in the clip container: one asset is reachable from several
     * panels (the {@code cache} tab, the project's tab, the asset browser), each with its own container, and two
     * documents over one asset means whichever is saved last silently discards the other.
     */
    private static final Map<UUID, Tuple<IResourcePath, SkeletonEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public SkeletonProviderContainer(IResourceProvider<Skeleton> provider) {
        super(provider);
        // dragging a tile carries its path, so a reference target records the path and not a copy
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.SKELETON_BG)));
        // canOpen, not canEdit: the cache provider rightly refuses edits, but refusing to be looked at would leave
        // every imported rig an icon with no way to see inside. LDLib2 splits the two predicates for this.
        setCanOpen(path -> true);
        // Copying is widened too. CacheResourceProvider answers canCopy=false because an in-place copy into the cache
        // silently fails after the undo entry is pushed; but copyResource now asks which writable provider to copy
        // into (the in-place copy is duplicateResource), and the provider's "no" hid the one gesture this editor is
        // built around: no Copy menu entry, and Create Copy in the toolbar did nothing.
        setCanCopy(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
        // No setAddDefault: a skeleton with no joints cannot be constructed. Rigs arrive by import and are forked with
        // Copy.
    }

    /** A model file dropped here opens the import dialog, whichever provider tab is showing. */
    @Override
    protected void onFilesDropped(UIEvent event) {
        if (!ModelImportDialog.acceptDrop(this, event)) {
            super.onFilesDropped(event);
        }
    }

    // No duplicateResource override. One was tried when duplicateResource was LDLib2's copy factory, and refusing it
    // made Copy do nothing. In the LDLib2 on the classpath now the factory is detachedCopy and duplicateResource is
    // the in-place copy, which the canCopy above also allows. Only the asset browser's Duplicate calls it, through a
    // headless container, so routing a cache rig to Copy's dialog showed nothing at all.

    /** Opens a rig in an editor tab, or brings the one that is already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        Skeleton skeleton = providerFor(path).getResource(path);
        if (skeleton == null) {
            // read-only providers (builtin, the import cache) are not in the writable list, and the library resolves
            // any path, so an open still works for them; it just cannot be saved
            skeleton = SkeletonResource.INSTANCE.getResourceInstance().getResource(path);
        }
        Editor editor = getEditor();
        if (skeleton == null || editor == null) {
            if (editor != null) {
                EntityStudio.LOGGER.warn("skeleton editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }
        open(editor, path, skeleton);
    }

    /**
     * The provider that actually holds this path, not always this container's own: the path may be a copy just written
     * into the writable folder while this container is the cache tab's. Asking this container's provider instead
     * opened such a rig read-only, and {@code save} would have failed on a writable document. Every caller asks here.
     */
    private IResourceProvider<Skeleton> providerFor(IResourcePath path) {
        if (resourceProvider.hasResource(path)) {
            return resourceProvider;
        }
        for (var candidate : SkeletonResource.INSTANCE.getResourceInstance().listWritableProviders()) {
            if (candidate.hasResource(path)) {
                return candidate;
            }
        }
        return resourceProvider;
    }

    private void open(Editor editor, IResourcePath path, Skeleton skeleton) {
        SkeletonDocument document = new SkeletonDocument(skeleton);
        // The subject is not in the asset: the sidecar's record, a pre-sidecar file's own, or (an imported rig never
        // named one) derived from where it lives, and for a copy from whose bones it has. Quietly: not an edit.
        document.setPreviewSubjectIfUnset(PreviewSubjects.inferForSkeleton(path, skeleton));
        SkeletonEditorState state =
                new SkeletonEditorState(document, providerFor(path).canEdit(path));

        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        SkeletonEditorView view = new SkeletonEditorView(
                state,
                saved -> {
                    var opened = OPEN_VIEWS.get(uuid);
                    IResourcePath realPath = opened == null ? pathCache.get() : opened.getA();
                    return save(realPath, saved);
                },
                () -> copyResource(pathCache.get()));
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> OPEN_VIEWS.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = OPEN_VIEWS.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        view.setIcon(SkeletonResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        bringToFront(view);
    }

    private static void bringToFront(SkeletonEditorView view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
    }

    /**
     * Brings an already-open editor for this path forward. A view whose container is gone is dropped rather than
     * raised: the {@code REMOVED} listener keeps the map in step when a tab closes, but not when a whole editor window
     * goes away, and a stale entry would make every later open of that rig raise nothing.
     */
    private static boolean bringOpenToFront(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            SkeletonEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }

    /** @return true when the rig reached the library; the view keeps its dirty flag when it did not. */
    private boolean save(IResourcePath path, SkeletonDocument document) {
        var provider = providerFor(path);
        if (!provider.hasResource(path) || !provider.canEdit(path)) {
            return false; // renamed, removed, or read-only after all
        }
        if (!provider.addResource(path, document.toAsset())) {
            return false;
        }
        reloadSpecificResource(path);
        return true;
    }

    /**
     * A rename (and its undo and redo) moves the sidecar record and carries the open tab along. Told before the old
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

    /** A removed rig takes its sidecar record with it: the record is about the asset, not the path. */
    @Override
    public void removeResource(IResourcePath path, boolean confirmed) {
        super.removeResource(path, confirmed);
        if (path != null && !resourceProvider.hasResource(path)) {
            EditorMeta.forget(path);
        }
    }
}
