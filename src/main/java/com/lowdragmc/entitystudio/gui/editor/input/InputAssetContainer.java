package com.lowdragmc.entitystudio.gui.editor.input;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.resource.NewResourceNames;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import net.minecraft.util.Tuple;
import org.jetbrains.annotations.Nullable;

/**
 * Double-click an input asset and it opens in its own editor tab.
 *
 * <p>{@code ClipProviderContainer}'s shape, for the same reasons: edits live in the tab until Save, closing without
 * saving discards them, and a read-only asset opens to be read. See {@link InputAssetEditorView} for why this is a
 * document editor rather than rows in the shared Inspector.
 *
 * <p>Opened through {@code setOnEdit}, the container's own hook (double-click, the context menu's Edit entry,
 * {@code editResource}), which nothing overwrites. Selection into the shared Inspector never ran:
 * LDLib2's {@code ResourceContainer.selectProvider} calls {@code setOnResourceSelect} on every container right after
 * building it, so a hook set in the constructor is overwritten before a single cell exists. A tab holding the editor's
 * Inspector was rejected too: its whole content was one call the editor already makes for every other selection.
 *
 * @param <T> the asset type, which is also the editable object
 */
public class InputAssetContainer<T extends IConfigurable> extends ResourceProviderContainer<T> {

    /**
     * Open editors, keyed by the asset they edit.
     *
     * <p>Static, as {@code ClipProviderContainer}'s: one asset is reachable from more than one panel — the
     * {@code built-in} tab, the project's tab, the asset browser — and each builds its own container. A per-instance
     * map would let one asset be opened twice, and with two documents over one asset whichever is saved last silently
     * discards the other.
     */
    private static final Map<UUID, Tuple<IResourcePath, InputAssetEditorView<?>>> OPEN_VIEWS = Maps.newHashMap();

    private final IGuiTexture icon;
    private final UnaryOperator<T> copy;

    /** See {@link #setNames}; null titles a tab by the asset's own name. */
    @Nullable
    private Function<IResourcePath, String> tabTitles;

    /** See {@link #setAfterSave}. */
    @Nullable
    private BiConsumer<IResourcePath, T> afterSave;

    /**
     * @param icon     the editor tab's
     * @param cellIcon each asset's cell in the Resources panel
     * @param newAsset what the Add Resource menu entry creates
     * @param copy     a detached duplicate — what the tab edits, and what a save puts back
     */
    public InputAssetContainer(
            IResourceProvider<T> provider,
            IGuiTexture icon,
            IGuiTexture cellIcon,
            Supplier<T> newAsset,
            UnaryOperator<T> copy) {
        super(provider);
        this.icon = icon;
        this.copy = copy;

        setAddDefault(newAsset::get);
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(cellIcon)));

        // canOpen, not canEdit. A built-in rightly refuses to be edited; refusing to be looked at would leave the
        // actions every project uses as icons with no way to find out what they are. LDLib2 splits the two predicates
        // for this and labels its menu entry "view" rather than "edit" off canEdit, so forcing canEdit true would have
        // the menu offer to edit something that cannot be.
        setCanOpen(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
    }

    /**
     * What each asset's cell says instead of its file's name — a built-in's in the player's language — and the tab it
     * opens in is titled.
     */
    public InputAssetContainer<T> setNames(Function<IResourcePath, String> names) {
        nameSupplier = names;
        tabTitles = names;
        return this;
    }

    /** Told each time a save has reached the library — what a kind checks against the rest of the library. */
    public InputAssetContainer<T> setAfterSave(BiConsumer<IResourcePath, T> afterSave) {
        this.afterSave = afterSave;
        return this;
    }

    /** Opens the asset in an editor tab, or brings the one already open to the front. */
    public void openForEdit(IResourcePath path) {
        open(resourceProvider, path);
    }

    /**
     * {@link #openForEdit} for an asset in {@code provider}, which a copy just made from a tab usually is: the original
     * is a built-in, and the copy lands in a library this panel does not show.
     */
    private void open(IResourceProvider<T> provider, IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        T asset = provider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            // headless (the uitest fixtures build the library with no panel), or a path this
            // container does not own
            if (editor != null) {
                EntityStudio.LOGGER.warn("input editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }

        // the copy is the point: the library's object is what the running game reads (a built-in by identity), so the
        // tab must not be handed it, or "close without saving" would already have happened
        T working = copy.apply(asset);
        boolean writable = provider.canEdit(path);

        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        InputAssetEditorView<T> view = new InputAssetEditorView<>(
                working,
                writable,
                icon,
                saved -> save(provider, pathOf(uuid, pathCache), saved),
                () -> copyAndOpen(provider, pathOf(uuid, pathCache)));
        view.setAssetPath(path);
        if (tabTitles != null) {
            view.setTitles(tabTitles);
        }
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

    /**
     * Writes the edited copy back under the path it was opened at.
     *
     * <p>A copy of the copy, so the tab keeps editing its own object: handing the working instance to the provider
     * would make every later keystroke a live edit of the library, which this class exists to stop.
     *
     * @return true when it reached the library; the view keeps its dirty flag when it did not
     */
    private boolean save(IResourceProvider<T> provider, IResourcePath path, T edited) {
        if (!provider.hasResource(path) || !provider.canEdit(path)) {
            return false; // renamed, removed, or read-only after all
        }
        if (!provider.addResource(path, copy.apply(edited))) {
            return false;
        }
        // the copy is what the resource serializes, so a document that needs to know it was written cannot learn it
        // there — it would be told on an object nobody is editing. It is told here, on the instance the tab keeps, and
        // only once the write landed.
        if (edited instanceof Written written) {
            written.markSaved();
        }
        if (provider == resourceProvider) {
            reloadSpecificResource(path);
        }
        if (afterSave != null) {
            afterSave.accept(path, edited);
        }
        return true;
    }

    /**
     * Create Editable Copy: the panel's own "copy to" prompt, then the copy opened in its tab, as the button says.
     * The saved asset is what is copied, as the panel's Copy does.
     */
    private void copyAndOpen(IResourceProvider<T> provider, IResourcePath path) {
        T asset = provider.getResource(path);
        var targets = resourceProvider.getResourceInstance().listWritableProviders();
        if (asset == null || targets.isEmpty() || !canCopy.test(path)) {
            copyResource(path); // which says why there is nowhere to copy to
            return;
        }
        T copied = copy.apply(asset);
        var defaultTarget = targets.contains(provider) ? provider : targets.getFirst();
        showCopyDialog(targets, defaultTarget, copyNameOf(path), (target, name) -> {
            String free = NewResourceNames.free(target, name);
            copyResourceTo(copied, target, free);
            IResourcePath at = target.createSubPath(free);
            if (target.hasResource(at)) {
                open(target, at);
            }
        });
    }

    /**
     * A document told once its save has reached the library: a tag table remembers what it last wrote, to turn a
     * renamed row into a redirect by comparing the name now against the name then ({@code TagTableDocument.toTable});
     * the collision and team settings documents re-read the library's runtime tables, so a deleted row goes now.
     */
    public interface Written {
        void markSaved();
    }

    /**
     * A rename — and its undo and redo — carries the open tab with it: its title and where its Save writes. Without
     * this the tab kept the old name, and its Save found nothing there and quietly kept the edits unsaved.
     */
    @Override
    protected void onResourceMoved(IResourcePath from, IResourcePath to) {
        for (var opened : OPEN_VIEWS.values()) {
            if (opened.getA().equals(from)) {
                opened.setA(to);
                opened.getB().setAssetPath(to);
            }
        }
    }

    /** Where the tab {@code uuid} edits now. */
    private static IResourcePath pathOf(UUID uuid, AtomicReference<IResourcePath> pathCache) {
        var opened = OPEN_VIEWS.get(uuid);
        return opened == null ? pathCache.get() : opened.getA();
    }

    private static void bringToFront(InputAssetEditorView<?> view) {
        var host = view.getViewContainer();
        if (host != null) {
            host.selectView(view);
        }
    }

    /**
     * Brings an already-open editor for this path forward.
     *
     * <p>A view whose container is gone is dropped rather than raised: the REMOVED listener keeps the map in step when
     * a tab is closed, but not when a whole editor window goes away without one, and a stale entry would make every
     * later attempt to open that asset raise nothing at all.
     *
     * @return true when something was raised
     */
    private static boolean bringOpenToFront(IResourcePath path) {
        var entries = OPEN_VIEWS.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!entry.getValue().getA().equals(path)) {
                continue;
            }
            InputAssetEditorView<?> open = entry.getValue().getB();
            if (open.getViewContainer() == null) {
                entries.remove();
                return false;
            }
            bringToFront(open);
            return true;
        }
        return false;
    }
}
