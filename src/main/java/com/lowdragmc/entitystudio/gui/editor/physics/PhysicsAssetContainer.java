package com.lowdragmc.entitystudio.gui.editor.physics;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportPhysics;
import com.lowdragmc.entitystudio.gui.editor.importer.ModelImportDialog;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * Physics assets are made and opened here: {@code +} makes an empty one, a double-click opens it in its own tab
 * ({@link PhysicsAssetEditorView}), Save writes the tab's copy back. The skeleton container's shape: one open editor per
 * asset (static, so no panel opens it twice), a read-only one opening to be looked at and copied, a rename carrying the
 * tab and the sidecar's preview record with it.
 */
public class PhysicsAssetContainer extends ResourceProviderContainer<PhysicsAsset> {

    private static final Map<UUID, Tuple<IResourcePath, PhysicsAssetEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public PhysicsAssetContainer(IResourceProvider<PhysicsAsset> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(PhysicsAsset::new);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.PHYSICS_ASSET_BG)));
        // canOpen, not canEdit: a built-in is looked at even though it cannot be saved
        setCanOpen(path -> true);
        // and copied out of the read-only cache: SkeletonProviderContainer's reason — the cache's own "no" is about an
        // in-place copy, and hid the tab's Create Copy, which asks for a writable library
        setCanCopy(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
    }

    /** Opens the asset in an editor tab, or brings the one already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        PhysicsAsset asset = resourceProvider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            if (editor != null) {
                EntityStudio.LOGGER.warn("physics asset editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }
        PhysicsAssetDocument document = new PhysicsAssetDocument(asset.copy());
        PreviewSubject chosen = EditorMeta.previewSubject(path);
        // one made on import is shown on the model it was made for until something else is chosen;
        // otherwise fall back to a registered built-in preview or a skeleton matching its bodies' bones
        PreviewSubject subject = PreviewSubjects.resolves(chosen) ? chosen : ImportPhysics.madeFor(path);
        if (subject.isEmpty()) {
            Set<String> bones = new HashSet<>();
            for (PhysicsBody body : asset.bodies) {
                if (body.bone != null && !body.bone.isEmpty()) {
                    bones.add(body.bone);
                }
            }
            subject = PreviewSubjects.inferForBones(path, bones);
        }
        document.setPreviewSubject(subject);
        document.setPreviewAnimation(EditorMeta.previewAnimation(path));
        PhysicsAssetEditorState state = new PhysicsAssetEditorState(document, resourceProvider.canEdit(path));

        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        PhysicsAssetEditorView view = new PhysicsAssetEditorView(
                state, saved -> save(pathOf(uuid, pathCache), saved), () -> copyResource(pathOf(uuid, pathCache)));
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> OPEN_VIEWS.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = OPEN_VIEWS.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        bringToFront(view);
    }

    private boolean save(IResourcePath path, PhysicsAssetDocument document) {
        if (!resourceProvider.hasResource(path) || !resourceProvider.canEdit(path)) {
            return false;
        }
        if (!resourceProvider.addResource(path, document.toAsset())) {
            return false;
        }
        reloadSpecificResource(path);
        return true;
    }

    /** A rename — and its undo and redo — moves the sidecar record and carries the open tab along. */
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

    /** A model file dropped here opens the import dialog, whichever provider tab is showing. */
    @Override
    protected void onFilesDropped(UIEvent event) {
        if (!ModelImportDialog.acceptDrop(this, event)) {
            super.onFilesDropped(event);
        }
    }

    /** A removed asset takes its sidecar record with it. */
    @Override
    public void removeResource(IResourcePath path, boolean confirmed) {
        super.removeResource(path, confirmed);
        if (path != null && !resourceProvider.hasResource(path)) {
            EditorMeta.forget(path);
        }
    }

    private static IResourcePath pathOf(UUID uuid, AtomicReference<IResourcePath> pathCache) {
        var opened = OPEN_VIEWS.get(uuid);
        return opened == null ? pathCache.get() : opened.getA();
    }

    private static void bringToFront(PhysicsAssetEditorView view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
    }

    private static boolean bringOpenToFront(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            PhysicsAssetEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }

    /** The editor open on {@code path}, or null — what a test drives. */
    @Nullable
    public static PhysicsAssetEditorView openOn(IResourcePath path) {
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(path)) {
                return opened.getB();
            }
        }
        return null;
    }
}
