package com.lowdragmc.entitystudio.gui.editor.montage;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubjects;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.NewResourceNames;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * The library panel's behaviour for montages: "new" makes an empty one, double-click opens it in
 * the montage editor, and a save writes the document back. Montages are authored, never imported,
 * so every one under a file provider is writable.
 */
public class MontageProviderContainer extends ResourceProviderContainer<Montage> {

    /** Open editors, keyed by the file they edit. Static for the reason {@code ClipProviderContainer}'s is. */
    private static final Map<UUID, Tuple<IResourcePath, MontageEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public MontageProviderContainer(IResourceProvider<Montage> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> MontageResource.empty("Montage"));
        setCanEdit(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.MONTAGE_BG)));
    }

    /** A new one is named after its file, as a log or a warning names it, not "Montage" like every other. */
    @Override
    protected void addNewResource() {
        if (supportAdd.getAsBoolean()) {
            addNewResource(MontageResource.empty(NewResourceNames.next(resourceProvider)), null);
        }
    }

    /** Asked of the path, not the provider, for the reason {@code ClipProviderContainer.isWritable} gives. */
    public static boolean isWritable(@Nullable IResourcePath path) {
        return path instanceof FilePath filePath && !AssetFiles.isReadOnly(filePath.file);
    }

    /** Opens a montage in an editor tab, or brings the one that is already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        Montage montage = resourceProvider.getResource(path);
        if (montage == null) {
            montage = MontageResource.INSTANCE.getResourceInstance().getResource(path);
        }
        Editor editor = getEditor();
        if (montage == null || editor == null) {
            EntityStudio.LOGGER.warn("montage editor: nothing to open at {}", path.getPathWithType());
            return;
        }
        open(editor, path, montage);
    }

    private void open(Editor editor, IResourcePath path, Montage montage) {
        // what it plays loads behind the tab, not as the playhead first gets there
        ESPreload.client().preload(ESAssetKinds.MONTAGE, path.getPathWithType());
        MontageDocument fromDisk = path instanceof FilePath filePath ? MontageFiles.read(filePath.file) : null;
        MontageDocument document = fromDisk != null ? fromDisk : MontageDocument.fromAsset(montage);
        MontageEditorState state = new MontageEditorState(document, isWritable(path));
        // a montage with no preview rig recorded borrows the guess its first segment's clip would
        // get — quietly, without dirtying the tab. Only then: one that records its rig has nothing to
        // guess, and the guess is not free
        if (document.previewSubject().isEmpty()) {
            state.setPreviewIfUnset(inferredSubject(document), "");
        }

        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        MontageEditorView view = new MontageEditorView(state, saved -> {
            var opened = OPEN_VIEWS.get(uuid);
            IResourcePath realPath = opened == null ? pathCache.get() : opened.getA();
            return save(realPath, saved);
        });
        view.setAssetPath(path);
        view.addEventListener(UIEvents.ADDED, e -> OPEN_VIEWS.put(uuid, new Tuple<>(pathCache.get(), view)));
        view.addEventListener(UIEvents.REMOVED, e -> {
            var pair = OPEN_VIEWS.remove(uuid);
            if (pair != null) {
                pathCache.set(pair.getA());
            }
        });
        view.setCanRemove(true);
        view.setIcon(MontageResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        bringToFront(view);
    }

    /**
     * What the first clip on the first slot previews on, or nothing — the montage borrows its guess.
     *
     * <p>The clip's path is its reference ({@link AssetLookup#pathOf}), not a search of the library for the
     * clip, which reads every clip in front of it: 16.7 s on a user's library whose folder is listed last.
     */
    private static PreviewSubject inferredSubject(MontageDocument document) {
        for (MontageDocument.Slot slot : document.slots()) {
            for (MontageDocument.Segment segment : slot.segments()) {
                var clip = AssetLookup.findByRef(ClipResource.INSTANCE, segment.clipRef());
                var path = AssetLookup.pathOf(ClipResource.INSTANCE, segment.clipRef());
                if (clip != null && path != null) {
                    return PreviewSubjects.infer(path, clip, null, "");
                }
            }
        }
        return PreviewSubject.NONE;
    }

    private static void bringToFront(MontageEditorView view) {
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
            MontageEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }

    /** @return true when the montage reached disk; the view keeps its dirty flag when it did not. */
    private boolean save(IResourcePath path, MontageDocument document) {
        if (!(path instanceof FilePath filePath)) {
            return false;
        }
        if (!MontageFiles.write(filePath.file, document)) {
            return false;
        }
        reloadSpecificResource(path);
        return true;
    }

    /** A rename — and its undo and redo — carries the open tab with it: its title and where its Save writes. */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
            }
        }
    }
}
