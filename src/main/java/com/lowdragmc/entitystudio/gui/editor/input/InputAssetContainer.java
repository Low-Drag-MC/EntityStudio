package com.lowdragmc.entitystudio.gui.editor.input;

import com.google.common.collect.Maps;
import com.lowdragmc.entitystudio.EntityStudio;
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
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import net.minecraft.util.Tuple;

/**
 * <b>Double-click an input asset and it opens in its own editor tab.</b>
 *
 * <p>{@code ClipProviderContainer}'s shape, for the same reasons: edits live in the tab until Save,
 * closing without saving discards them, and a read-only asset opens to be read. See
 * {@link InputAssetEditorView} for why this is a document editor rather than rows in the shared
 * Inspector.
 *
 * <h2>⚠️ Three shapes before this one, and each failed differently</h2>
 *
 * <ol>
 *   <li><b>A hand-written view</b> of ~470 lines across four classes, because the definitions lived
 *       in {@code core} and could not carry {@code @Configurable}. Deleted when they moved.</li>
 *   <li><b>A tab holding the editor's Inspector</b> — a window whose whole content was one call the
 *       editor already makes for every other kind of selection.</li>
 *   <li><b>Selection into the shared Inspector</b>, which <b>never ran once</b>: LDLib2's
 *       {@code ResourceContainer.selectProvider} calls {@code setOnResourceSelect} on every
 *       container it builds, immediately after building it, so a container that sets that hook in
 *       its constructor has it overwritten before a single cell exists. And even had it run, writing
 *       through the shared panel means saving on every keystroke — no cancel, no dirty flag, and a
 *       built-in that can only be shown by disabling its own rows.</li>
 * </ol>
 *
 * <p>{@code setOnEdit} is the hook that is the container's own — double-click, the context menu's
 * Edit entry, and {@code editResource} — and nothing overwrites it.
 *
 * @param <T> the asset type, which is also the editable object
 */
public class InputAssetContainer<T extends IConfigurable> extends ResourceProviderContainer<T> {

    /**
     * Open editors, keyed by the asset they edit.
     *
     * <p><b>Static</b>, for the reason {@code ClipProviderContainer} gives: one asset is reachable
     * from more than one panel — the {@code built-in} tab, the project's tab, the asset browser —
     * and each builds its own container. A per-instance map would let one asset be opened twice, and
     * two documents over one asset means whichever is saved last silently discards the other.
     */
    private static final Map<UUID, Tuple<IResourcePath, InputAssetEditorView<?>>> OPEN_VIEWS = Maps.newHashMap();

    private final IGuiTexture icon;
    private final UnaryOperator<T> copy;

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

        // ⚠️ canOpen, NOT canEdit. A built-in refuses to be edited and that is right; refusing to
        // be looked at would leave the actions every project uses as icons with no way to find out
        // what they are. LDLib2 splits the two predicates for exactly this, and labels its own menu
        // entry "view" rather than "edit" off canEdit — forcing canEdit true would have the menu
        // offer to edit something that cannot be.
        setCanOpen(path -> true);
        setOnEdit((container, path) -> openForEdit(path));
    }

    /** What each asset's cell says instead of its file's name — a built-in's in the player's language. */
    public InputAssetContainer<T> setNames(Function<IResourcePath, String> names) {
        nameSupplier = names;
        return this;
    }

    /** Opens the asset in an editor tab, or brings the one already open to the front. */
    public void openForEdit(IResourcePath path) {
        if (bringOpenToFront(path)) {
            return;
        }
        T asset = resourceProvider.getResource(path);
        Editor editor = getEditor();
        if (asset == null || editor == null) {
            // headless (the uitest fixtures build the library with no panel), or a path this
            // container does not own
            if (editor != null) {
                EntityStudio.LOGGER.warn("input editor: nothing to open at {}", path.getPathWithType());
            }
            return;
        }

        // ⚠️ The copy is the point. The library's object is what the running game reads — a built-in
        // by identity — so the tab must not be handed it, or "close without saving" would already
        // have happened.
        T working = copy.apply(asset);
        boolean writable = resourceProvider.canEdit(path);

        UUID uuid = UUID.randomUUID();
        // the path can change under the tab (a rename); the open entry is the live answer, this the last one known
        AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
        InputAssetEditorView<T> view = new InputAssetEditorView<>(
                working,
                writable,
                icon,
                saved -> save(pathOf(uuid, pathCache), saved),
                () -> copyResource(pathOf(uuid, pathCache)));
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

    /**
     * Writes the edited copy back under the path it was opened at.
     *
     * <p>⚠️ <b>A copy of the copy</b>, so the tab keeps editing its own object. Handing the working
     * instance to the provider would make every later keystroke a live edit of the library — which
     * is the behaviour this whole class exists to stop.
     *
     * @return true when it reached the library; the view keeps its dirty flag when it did not
     */
    private boolean save(IResourcePath path, T edited) {
        if (!resourceProvider.hasResource(path) || !resourceProvider.canEdit(path)) {
            return false; // renamed, removed, or read-only after all
        }
        if (!resourceProvider.addResource(path, copy.apply(edited))) {
            return false;
        }
        // ⚠️ The COPY is what the resource serializes, so a document that needs to know what it last
        // wrote cannot learn it there — it would be told on an object nobody is editing. It is told
        // here, on the instance the tab keeps, and only once the write actually landed.
        if (edited instanceof Written written) {
            written.markSaved();
        }
        reloadSpecificResource(path);
        return true;
    }

    /**
     * A document that has to remember what it last wrote.
     *
     * <p>Only one so far: a tag table turns a renamed row into a redirect, which means comparing the
     * name now against the name then ({@code TagTableDocument.toTable}).
     */
    public interface Written {
        void markSaved();
    }

    /**
     * ⚠️ A rename — and its undo and redo — carries the open tab with it: its title and where its Save writes. It did
     * neither: the tab went on saying the old name, and its Save found nothing there and quietly kept the edits unsaved.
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
     * <p>A view whose container is gone is <b>dropped</b> rather than raised: the REMOVED listener
     * keeps the map in step when a tab is closed, but not when a whole editor window goes away
     * without one, and a stale entry would make every later attempt to open that asset raise
     * nothing at all.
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
