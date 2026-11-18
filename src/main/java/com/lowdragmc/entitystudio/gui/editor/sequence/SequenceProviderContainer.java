package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * The library panel's behaviour for sequences: "new" makes one with a camera, double-click opens it in the sequence
 * editor, and a save writes the document back. As the montage's, which this follows row for row.
 */
public class SequenceProviderContainer extends ResourceProviderContainer<Sequence> {

    /** Open editors, keyed by the file they edit. Static for the reason {@code ClipProviderContainer}'s is. */
    private static final Map<UUID, Tuple<IResourcePath, SequenceEditorView>> OPEN_VIEWS = Maps.newHashMap();

    public SequenceProviderContainer(IResourceProvider<Sequence> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(SequenceResource::empty);
        setCanEdit(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.SEQUENCE_BG)));
    }

    public static boolean isWritable(@Nullable IResourcePath path) {
        return path instanceof FilePath;
    }

    /** Opens a sequence in an editor tab, or brings the one that is already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        Sequence sequence = resourceProvider.getResource(path);
        if (sequence == null) {
            sequence = SequenceResource.INSTANCE.getResourceInstance().getResource(path);
        }
        Editor editor = getEditor();
        if (sequence == null || editor == null) {
            EntityStudio.LOGGER.warn("sequence editor: nothing to open at {}", path.getPathWithType());
            return;
        }
        open(editor, path, sequence);
    }

    private void open(Editor editor, IResourcePath path, Sequence sequence) {
        SequenceEditorState state = new SequenceEditorState(SequenceDocument.of(sequence), isWritable(path));
        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        SequenceEditorView view = new SequenceEditorView(state, saved -> {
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
        view.setIcon(SequenceResource.INSTANCE.getIcon());
        editor.placeView(view, () -> editor.centerWindow.getLeftTop());
        bringToFront(view);
    }

    private static void bringToFront(SequenceEditorView view) {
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
            SequenceEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }

    /** @return true when the sequence reached disk; the view keeps its dirty flag when it did not. */
    private boolean save(IResourcePath path, SequenceDocument document) {
        if (!(path instanceof FilePath filePath) || !write(filePath.file, document.toSequence())) {
            return false;
        }
        reloadSpecificResource(path);
        return true;
    }

    /** A sequence as the library files one: its own tag under {@code data}, beside what kind of file it is. */
    static boolean write(File file, Sequence sequence) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                EntityStudio.LOGGER.error("Cannot create directory {} for a sequence", parent);
                return false;
            }
            CompoundTag nbt = new CompoundTag();
            nbt.put("data", SequenceCodec.write(sequence));
            nbt.putString("type", SequenceResource.INSTANCE.getName());
            NbtIo.write(nbt, file.toPath());
            // the panel's provider polls lastModified, but the instance memoises by path and would otherwise keep
            // handing out the sequence as it was before this save
            SequenceResource.INSTANCE.getResourceInstance().clearCache();
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write a sequence to {}", file, e);
            return false;
        }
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
