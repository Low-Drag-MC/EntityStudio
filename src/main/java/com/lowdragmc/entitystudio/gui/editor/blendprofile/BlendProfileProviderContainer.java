package com.lowdragmc.entitystudio.gui.editor.blendprofile;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfile;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileMode;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetFiles;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendProfileResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.runtime.asset.BlendProfileCodec;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Resource panel behaviour for blend profiles — the {@code es_blendprofile} counterpart of
 * {@code ClipProviderContainer}: {@code +} creates an empty mask, double-click opens the editor,
 * that editor's Save writes the file back, and <b>Make Copy</b> forks one.
 *
 * <p>The clip container's shape rather than the blend space one, because this asset wants the same
 * two things a clip does. A profile can be reached from more than one panel, so the open-view map
 * has to be shared; and "start from that one" is the normal way a second mask gets made — an
 * upper-body mask and an upper-body-without-the-head mask differ by one entry.
 */
public class BlendProfileProviderContainer extends ResourceProviderContainer<BlendProfile> {

    /**
     * Open editors, keyed by the file they edit.
     *
     * <p><b>Static</b>, like the clip container's and for the same reason: one asset is reachable
     * from several panels, each of which builds its own container instance. A per-instance map would
     * let one file be opened twice, and two documents over one file means whichever is saved last
     * silently discards the other's edits.
     *
     * <p>Editor UI state, in {@code gui/editor}, which no server ever loads.
     */
    private static final Map<UUID, Tuple<IResourcePath, BlendProfileEditorView>> OPEN_VIEWS =
            Maps.newHashMap();

    public BlendProfileProviderContainer(IResourceProvider<BlendProfile> provider) {
        super(provider);
        // dragging a tile carries its path, so a reference target records the path and not a copy
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> BlendProfile.empty("Blend Mask", BlendProfileMode.BLEND_MASK));
        setOnEdit((container, path) -> openForEdit(path));
        setUiSupplier(path -> new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        }).style(style -> style.backgroundTexture(ESIcons.BLEND_PROFILE_BG)));
        setOnMenu(this::appendMenu);
    }

    private void appendMenu(ResourceProviderContainer<BlendProfile> container, TreeBuilder.Menu menu) {
        IResourcePath path = getSelected();
        if (path == null) {
            return;
        }
        menu.leaf(Icons.COPY, "es.blendprofile.menu.make_copy", () -> createEditableCopy(path));
    }

    /**
     * Whether a profile stored here can be saved over.
     *
     * <p>Asked of the <b>path</b> rather than of the provider, the same way the clip container does:
     * one file is reachable through the resource panel and through the asset browser, and those two
     * would otherwise give different answers about the same file. Anything that is not a real file —
     * a pack tier entry, a built-in — cannot be written, and the editor opens it read-only rather
     * than pretending and failing at Save.
     */
    public static boolean isWritable(@Nullable IResourcePath path) {
        return path instanceof FilePath;
    }

    // ------------------------------------------------------------------ opening

    /** Opens a profile in an editor tab, or brings the one that is already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        BlendProfile profile = resourceProvider.getResource(path);
        if (profile == null) {
            // the path may well belong to another provider — a copy just written into the writable
            // folder while this container is another tab's. The library resolves any path; this
            // container only knows its own, and stopping here would be an open that does nothing.
            profile = BlendProfileResource.INSTANCE.getResourceInstance().getResource(path);
        }
        Editor editor = getEditor();
        if (profile == null || editor == null) {
            EntityStudio.LOGGER.warn("blend profile editor: nothing to open at {}",
                    path.getPathWithType());
            return;
        }
        open(editor, path, profile);
    }

    private void open(Editor editor, IResourcePath path, BlendProfile profile) {
        BlendProfileEditorState state = new BlendProfileEditorState(
                BlendProfileDocument.fromAsset(profile), isWritable(path));

        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        BlendProfileEditorView view = new BlendProfileEditorView(state,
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
        view.setIcon(BlendProfileResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        bringToFront(view);
    }

    private static void bringToFront(BlendProfileEditorView view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
    }

    /**
     * Brings an already-open editor for this path forward.
     *
     * <p>A view whose container is gone is <b>dropped</b> rather than raised: the map is kept in step
     * by a {@code REMOVED} listener, which covers closing a tab but not an editor window that went
     * away without one. Without this the entry would outlive the view and every later attempt to
     * open that file would silently raise nothing.
     */
    private static boolean bringOpenToFront(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            BlendProfileEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }

    /** @return true when the profile reached disk; the view keeps its dirty flag when it did not. */
    private boolean save(IResourcePath path, BlendProfileDocument document) {
        if (!(path instanceof FilePath filePath)) {
            return false;
        }
        if (!writeTo(filePath.file, document.toAsset())) {
            return false;
        }
        reloadSpecificResource(path);
        return true;
    }

    private static boolean writeTo(File file, BlendProfile profile) {
        return AssetFiles.write(BlendProfileResource.INSTANCE, file, BlendProfileCodec.write(profile));
    }

    // ------------------------------------------------------------------ create editable copy

    /**
     * Asks where to put a copy, writes it, and opens it.
     *
     * <p>Rooted at the whole library rather than at one folder because the author decides where
     * their own assets live — but it starts in the writable provider's folder, since that is the
     * one place the {@code es_blendprofile} panel lists.
     */
    public void createEditableCopy(IResourcePath path) {
        BlendProfile profile = resourceProvider.getResource(path);
        if (profile == null) {
            profile = BlendProfileResource.INSTANCE.getResourceInstance().getResource(path);
        }
        Editor editor = getEditor();
        if (profile == null || editor == null) {
            return;
        }
        String suggested = path instanceof FilePath filePath
                ? AssetFiles.plainName(BlendProfileResource.INSTANCE, filePath.file) : profile.name();
        File defaultFile = new File(AssetFiles.defaultSaveDir(BlendProfileResource.INSTANCE),
                suggested + " Copy" + BlendProfileResource.INSTANCE.getFileExtension());
        BlendProfile source = profile;
        Dialog.showFileDialog("es.blendprofile.copy.title", AssetFiles.libraryRoot(), false, defaultFile,
                node -> true, target -> completeCopy(editor, source, target)).show(editor);
    }

    private void completeCopy(Editor editor, BlendProfile profile, File target) {
        File file = AssetFiles.withExtension(BlendProfileResource.INSTANCE, target);
        if (file.exists()) {
            Dialog.showCheckBox("es.blendprofile.copy.title", "es.blendprofile.copy.overwrite",
                    confirmed -> {
                        if (confirmed) {
                            writeAndOpen(editor, profile, file);
                        }
                    }).show(editor);
            return;
        }
        writeAndOpen(editor, profile, file);
    }

    /**
     * The copy itself, without the dialog.
     *
     * <p>Public because the dialog's confirm handler is two lines and a test that drove the dialog
     * would be testing a tree widget. This is where the decision that matters lives, and it is the
     * same method a click ends up in.
     *
     * @return where the copy landed, or null when it could not be written.
     */
    @Nullable
    public static IResourcePath copyTo(BlendProfile profile, File target) {
        File file = AssetFiles.withExtension(BlendProfileResource.INSTANCE, target);
        // ⚠️ The copy is renamed to the file it lands in. A profile's display name is what the
        // details pane and the tab show, and a copy still calling itself "Upper Body" is two assets
        // an author cannot tell apart in any list.
        BlendProfile renamed = new BlendProfile(
                AssetFiles.plainName(BlendProfileResource.INSTANCE, file),
                profile.mode(), profile.entries(), profile.previewSource());
        return writeTo(file, renamed) ? new FilePath(file) : null;
    }

    private void writeAndOpen(Editor editor, BlendProfile profile, File file) {
        IResourcePath copyPath = copyTo(profile, file);
        if (copyPath == null) {
            Dialog.showNotification("es.blendprofile.copy.failed",
                    "es.blendprofile.copy.write_error", null).show(editor);
            return;
        }
        BlendProfile copy = BlendProfileResource.INSTANCE.getResourceInstance().getResource(copyPath);
        // the copy is a different asset at a different path, so it opens as its own document — the
        // view of the original stays exactly as it was
        if (!bringOpenToFront(copyPath)) {
            open(editor, copyPath, copy == null ? profile : copy);
        }
    }

    // ------------------------------------------------------------------ rename

    @Override
    protected void onRename(IResourcePath oldPath, IResourcePath newPath) {
        super.onRename(oldPath, newPath);
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(oldPath)) {
                opened.setA(newPath);
                opened.getB().setAssetPath(newPath);
            }
        }
    }
}
