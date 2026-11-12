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
 * <b>Double-click a skeleton and it opens.</b> {@code ClipProviderContainer}'s shape, for exactly
 * the same reason: a rig is an <i>import product</i>, so most of them live in {@code cache/} where
 * nothing may be written — and that is a reason to open them read-only, not a reason to leave them
 * inert.
 *
 * <p>Before this, {@code es_skeleton} was the one asset type with no behaviour at all: its container
 * supplied a background image and nothing else, so double-clicking a rig did nothing, there was no
 * way to see its bones, and the per-bone tables Unreal keeps on a Skeleton had nowhere to live.
 *
 * <p>An author who wants to add tables uses <b>Copy</b> — LDLib2's own menu entry, which asks which
 * writable provider to put it in and under what name ({@code ResourceProviderContainer.copyResource}).
 * The copy is editable, and a prefab points its {@code skeletonRef} at it. This is Unity's answer for
 * an FBX's contents and the one the clip editor already uses.
 */
public class SkeletonProviderContainer extends ResourceProviderContainer<Skeleton> {

    /**
     * Open editors, keyed by the rig they edit.
     *
     * <p><b>Static</b>, for the reason the clip container gives: one asset is reachable from more
     * than one panel — the {@code cache} tab, the project's tab, the asset browser — and each builds
     * its own container. A per-instance map would let one rig be opened twice, and two documents over
     * one asset means whichever is saved last silently discards the other.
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
        // ⚠️ canOpen, NOT canEdit. The cache provider refuses to be edited and that is right;
        // refusing to be looked at would leave every imported rig an icon with no way to find out
        // what is in it. LDLib2 splits the two predicates for exactly this.
        setCanOpen(path -> true);
        // ⚠️ And copying is widened the same way, because the same conflation bit here.
        //
        // CacheResourceProvider answers canCopy=false, and its comment says why: copyResource used
        // to mean "duplicate this, HERE", which for a cache folder is a write that silently fails
        // after the undo entry has already been pushed. That is no longer what copyResource does —
        // it now asks which WRITABLE provider to copy into (LDLib2's own comment: "a resource in a
        // read-only builtin library, where beside the original is nowhere you are allowed to
        // write"). The old meaning survives as duplicateResource.
        //
        // So the provider's "no" is now answering a question nobody asks any more, and it was
        // costing the one gesture this whole editor is built around: the Copy entry did not appear
        // in the menu, and Create Copy in the toolbar returned before doing anything.
        setCanCopy(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
        // No setAddDefault: a skeleton with no joints cannot be constructed and would not mean
        // anything if it could. Rigs arrive by import and are forked with Copy.
    }

    /** A model file dropped here opens the import dialog, whichever provider tab is showing. */
    @Override
    protected void onFilesDropped(UIEvent event) {
        if (!ModelImportDialog.acceptDrop(this, event)) {
            super.onFilesDropped(event);
        }
    }

    // ⚠️ There is deliberately no duplicateResource override here, and there was one for an hour.
    //
    // In the LDLib2 this project declares, duplicateResource is the copy FACTORY: serialize the
    // asset, read it back, hand the detached object to copyResource. It writes nothing. Refusing it
    // for a read-only provider — which is what it looks like it should mean — makes copyResource
    // return at its `copied == null` check, so the Copy entry and the toolbar button both do
    // nothing at all. Exactly the symptom this class was being fixed for.
    //
    // The name means "duplicate this in place" in a LATER LDLib2 than the one on the classpath. The
    // local source checkout is ahead of the published artifact, and reading it as if it were the
    // dependency is how that override got written.

    /** Opens a rig in an editor tab, or brings the one that is already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        Skeleton skeleton = providerFor(path).getResource(path);
        if (skeleton == null) {
            // read-only providers (builtin, the import cache) are not in the writable list, and the
            // library resolves any path — so an open still works for them, it just cannot be saved.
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
     * The provider that actually holds this path — <b>not</b> always this container's own.
     *
     * <p>⚠️ Opening deliberately falls back to the library, because the path may belong to another
     * provider: a copy just written into the writable folder while this container is the cache
     * tab's. Everything that followed then asked THIS container's provider anyway, so such a rig
     * opened read-only (the cache provider answers {@code canEdit == false}) with every editing
     * control hidden — and had it not, {@code save} would have tested {@code hasResource} on the
     * same wrong provider, returned false, and popped "Save Failed" over a perfectly writable
     * document. One question, asked once, answered the same way everywhere.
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
        // The subject is not in the asset: the sidecar's record, a pre-sidecar file's own, or —
        // an imported rig never named one — derived from where it lives, and for a copy, from
        // whose bones it has. Quietly: not an edit.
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
     * Brings an already-open editor for this path forward.
     *
     * <p>A view whose container is gone is <b>dropped</b> rather than raised: the {@code REMOVED}
     * listener keeps the map in step when a tab is closed, but not when a whole editor window goes
     * away without one, and a stale entry would make every later attempt to open that rig raise
     * nothing at all.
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

    /** A removed rig takes its sidecar record with it — the record is about the asset, not the path. */
    @Override
    public void removeResource(IResourcePath path, boolean confirmed) {
        super.removeResource(path, confirmed);
        if (path != null && !resourceProvider.hasResource(path)) {
            EditorMeta.forget(path);
        }
    }
}
