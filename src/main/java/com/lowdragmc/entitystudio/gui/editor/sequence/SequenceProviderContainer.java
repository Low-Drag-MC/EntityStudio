package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLink;
import com.lowdragmc.entitystudio.gui.editor.cliplink.ClipLinks;
import com.lowdragmc.entitystudio.gui.editor.cliplink.LinkFiles;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * The library panel's behaviour for sequences: "new" makes one with a camera, double-click opens it in the sequence
 * editor, and a save writes the document back. Follows the montage's container row for row.
 */
public class SequenceProviderContainer extends ResourceProviderContainer<Sequence> {

    /** Open editor tabs, each with the file it edits. Static for the reason {@code ClipProviderContainer}'s is. */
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

    /** Or brings the tab already open on it to the front. */
    public void openForEdit(IResourcePath path) {
        SequenceEditorView already = openView(path);
        if (already != null) {
            bringToFront(already);
            return;
        }
        Editor editor = getEditor();
        if (editor != null) {
            open(editor, path, resourceProvider.getResource(path), this::reloadSpecificResource);
        }
    }

    /**
     * Opens a sequence in a tab of {@code editor}, or brings the tab already open on it to the front: for what opens
     * one from somewhere other than the library panel (a clip's linked sequence).
     *
     * @return the tab; null when there is nothing at {@code path}
     */
    @Nullable
    public static SequenceEditorView open(Editor editor, IResourcePath path) {
        return open(editor, path, null, saved -> {});
    }

    @Nullable
    private static SequenceEditorView open(
            Editor editor, IResourcePath path, @Nullable Sequence listed, Consumer<IResourcePath> saved) {
        SequenceEditorView already = openView(path);
        if (already != null) {
            bringToFront(already);
            return already;
        }
        // the file first, for its editor segment; what the library parsed for a path that is not a file
        SequenceFiles.Read read = path instanceof FilePath file ? SequenceFiles.read(file.file) : null;
        Sequence sequence = read != null ? read.sequence() : listed;
        if (sequence == null) {
            sequence = SequenceResource.INSTANCE.getResourceInstance().getResource(path);
        }
        if (sequence == null) {
            EntityStudio.LOGGER.warn("sequence editor: nothing to open at {}", path.getPathWithType());
            return null;
        }
        SequenceDocument document = SequenceDocument.of(sequence);
        document.setClipLink(read == null ? null : ClipLink.OnSequence.read(read.editor()));
        SequenceEditorState state = new SequenceEditorState(document, isWritable(path));
        UUID uuid = UUID.randomUUID();
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        SequenceEditorView[] made = new SequenceEditorView[1];
        SequenceEditorView view = new SequenceEditorView(state, toSave -> {
            var opened = OPEN_VIEWS.get(uuid);
            IResourcePath realPath = opened == null ? pathCache.get() : opened.getA();
            if (!save(realPath, toSave)) {
                return false;
            }
            saved.accept(realPath);
            ClipLinks.sequenceSaved(made[0], realPath);
            return true;
        });
        made[0] = view;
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
        return view;
    }

    private static void bringToFront(SequenceEditorView view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
    }

    /**
     * The tab open on {@code path}, if any. One whose container is gone is dropped instead: the {@code REMOVED} listener
     * misses a tab whose editor window went away without closing it.
     */
    @Nullable
    public static SequenceEditorView openView(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            SequenceEditorView open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return null;
            }
            return open;
        }
        return null;
    }

    private static boolean save(IResourcePath path, SequenceDocument document) {
        return path instanceof FilePath filePath
                && SequenceFiles.write(filePath.file, document.toSequence(), document.editorSegment());
    }

    /**
     * A rename (and its undo / redo) carries the open tab along, its title and where its Save writes, and the file whole:
     * the library writes the sequence anew at its new path without the editor's segment. A linked clip is told.
     */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        if (from instanceof FilePath before && to instanceof FilePath after) {
            LinkFiles.copyWhole(before.file, after.file);
        }
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
            }
        }
        ClipLinks.sequenceMoved(from, to);
    }

    /**
     * Asked here rather than by the toolkit, and then removed without asking again: the toolkit's question is answered
     * after this returns, and a linked clip has to be told once the sequence is really gone.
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
        ClipLink.OnSequence link = path instanceof FilePath file ? ClipLinks.onSequence(file) : null;
        super.removeResource(path, false);
        if (!resourceProvider.hasResource(path)) {
            ClipLinks.sequenceRemoved(path, link);
        }
    }
}
