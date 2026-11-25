package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewRig;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.ClothResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourcePages;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceContainer;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.editor.ui.view.ResourceView;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * Cloths are made and opened here (doc 72 §5): the panel menu's New Cloth… asks for a mesh and its part
 * ({@link NewClothDialog}) and opens what it made, a double-click opens one in its own tab ({@link ClothEditorView}),
 * Save writes the tab's copy back. The physics asset container's shape: one open editor per cloth, a read-only one opening
 * to be looked at and copied, a rename carrying the tab and the preview record along.
 */
public class ClothContainer extends ResourceProviderContainer<ClothAsset> {

    private static final Map<UUID, Tuple<IResourcePath, ClothEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public ClothContainer(IResourceProvider<ClothAsset> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.CLOTH_BG)));
        // canOpen, not canEdit: a registered cloth is looked at even though it cannot be saved
        setCanOpen(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
        setOnMenu((container, menu) -> {
            if (!isHeadless() && resourceProvider.supportAdd()) {
                menu.leaf("es.cloth.new", () -> NewClothDialog.show(this, this, "", this::created));
            }
        });
    }

    /**
     * Puts {@code asset} in this panel's folder under a name not taken, as one undo step; where it went, or null when
     * the folder did not take it (a name a file cannot have): nothing is to point at a cloth that was never written.
     */
    @Nullable
    public IResourcePath create(ClothAsset asset, String name) {
        String base = name == null || name.isBlank() ? "cloth" : name;
        IResourcePath key = resourceProvider.createSubPath(base);
        for (int count = 1; resourceProvider.hasResource(key); count++) {
            key = resourceProvider.createSubPath(base + "_" + count);
        }
        addNewResource(asset, base);
        return resourceProvider.hasResource(key) ? key : null;
    }

    private void created(IResourcePath path) {
        openForEdit(path);
    }

    /** Opens the cloth in an editor tab, or brings the one already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        ClothAsset asset = resourceProvider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            if (editor != null) {
                EntityStudio.LOGGER.warn("cloth editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }
        ClothDocument document = new ClothDocument(asset.copy());
        PreviewSubject chosen = EditorMeta.previewSubject(path);
        // none chosen: the model the mesh came out of, else a prefab that draws it, else the mesh alone on a skeleton
        // that has its bones
        PreviewSubject subject = chosen.equals(PreviewSubject.NONE) ? ClothParts.subjectFor(asset.mesh) : chosen;
        if (subject.isEmpty()) {
            subject = ClothParts.prefabFor(asset.mesh);
        }
        document.setPreviewSubject(subject);
        String skeleton = EditorMeta.previewSkeleton(path);
        if (skeleton.isEmpty() && subject.isEmpty()) {
            Mesh mesh = ClothParts.mesh(asset.mesh);
            skeleton = mesh == null ? "" : ClothParts.skeletonFor(mesh);
        }
        document.setPreviewSkeleton(skeleton);
        String animation = EditorMeta.previewAnimation(path);
        // none chosen, on a prefab that plays one clip: that clip, so the cloth is seen on the body as it moves
        if (animation.isEmpty()
                && chosen.isEmpty()
                && PreviewRig.poseSourceOf(subject) instanceof AnimationComponent clip) {
            animation = clip.clipName();
        }
        document.setPreviewAnimation(animation);
        ClothEditorState state = new ClothEditorState(document, resourceProvider.canEdit(path));

        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        ClothEditorView view = new ClothEditorView(
                state, saved -> save(pathOf(uuid, pathCache), saved), () -> copyFrom(pathOf(uuid, pathCache)));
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

    private boolean save(IResourcePath path, ClothDocument document) {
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

    /** A removed cloth takes its sidecar record with it. */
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

    private static void bringToFront(ClothEditorView view) {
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
            ClothEditorView open = entry.getValue().getB();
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
    public static ClothEditorView openOn(IResourcePath path) {
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(path)) {
                return opened.getB();
            }
        }
        return null;
    }

    /**
     * The library's own folder for cloths, as the Resources panel shows it in {@code editor}: where a cloth made from
     * somewhere other than the cloth panel goes (a renderer's Cloth row), and what opens it — the panel's own page, so
     * the new cloth shows there at once and the tab it opens in is the one a double-click there gives: its Create Copy
     * asks from that page. One made up for the occasion is in no window, and what it shows is shown nowhere. Null with
     * no writable folder.
     */
    @Nullable
    public static ClothContainer library(Editor editor) {
        IResourceProvider<ClothAsset> provider = ResourceFolders.library(ClothResource.INSTANCE);
        if (provider == null) {
            return null;
        }
        for (var page : ResourcePages.showing(editor, ClothResource.INSTANCE, provider)) {
            if (page instanceof ClothContainer cloths && page.getModularUI() != null) {
                return cloths;
            }
        }
        // no Resources panel open: the copy is asked for on the editor's own root instead (copyFrom)
        ClothContainer container = new ClothContainer(provider);
        container.setEditor(editor);
        return container;
    }

    /**
     * Create Copy from a tab: LDLib2 asks where to and under what name in a dialog it puts on the page itself, so the
     * question is asked from the Resources panel's page of this cloth's folder, brought to the front — a page behind
     * another resource type's, or one made up for the occasion and in no window, would ask where nobody sees.
     */
    private void copyFrom(IResourcePath path) {
        Editor editor = getEditor();
        if (editor == null) {
            return;
        }
        ClothContainer live = getModularUI() != null ? this : null;
        for (var page : ResourcePages.showing(editor, ClothResource.INSTANCE, resourceProvider)) {
            if (live == null && page instanceof ClothContainer cloths && page.getModularUI() != null) {
                live = cloths;
            }
        }
        if (live == null) {
            Dialog.showNotification("ldlib.gui.editor.menu.copy", "es.cloth.make_copy.no_panel", null)
                    .show(editor);
            return;
        }
        reveal(editor, resourceProvider);
        live.copyResource(path);
    }

    /** The Resources panel in front, on the cloth type, at {@code provider}'s page. */
    @SuppressWarnings("unchecked")
    private static void reveal(Editor editor, IResourceProvider<ClothAsset> provider) {
        ResourceView view = editor.resourceView;
        if (view == null) {
            return;
        }
        for (var entry : view.tabView.getTabContents().entrySet()) {
            if (entry.getValue() instanceof ResourceContainer<?> container
                    && container.resourceInstance.resource == ClothResource.INSTANCE) {
                var host = view.getViewContainer();
                if (host != null) {
                    if (host.isCollapse()) {
                        host.expand();
                    }
                    host.selectView(view);
                }
                view.tabView.selectTab(entry.getKey());
                ((ResourceContainer<ClothAsset>) container).selectProvider(provider);
                return;
            }
        }
    }
}
