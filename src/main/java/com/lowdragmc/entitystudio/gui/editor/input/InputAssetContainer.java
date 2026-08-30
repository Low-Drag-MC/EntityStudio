package com.lowdragmc.entitystudio.gui.editor.input;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * <b>Double-click an input asset and its fields appear in the Inspector.</b> No tab, no window, no
 * editor class.
 *
 * <p>Both input assets are {@link IConfigurable}: an action's value type, accumulation and two
 * trigger chains are {@code @Configurable} fields on {@code InputActionDef}, and a context's
 * priority and bindings are fields on {@code InputContextDef}. So editing one is
 * {@code inspectorView.inspect(asset)} and there is nothing else to write — no second description of
 * the same fields to keep in step, and a third-party trigger is editable because it declared fields.
 *
 * <h2>⚠️ This is the third shape, and the first two did not work</h2>
 *
 * <p>The first stored the assets as raw {@code CompoundTag} and hand-wrote ~470 lines of inspector
 * across four view classes, because the definitions lived in {@code core} and could not carry
 * {@code @Configurable}. The second fixed that and still opened a tab whose entire contents were one
 * call the editor already makes for every other kind of selection.
 *
 * <p>The third tried to make <i>selection</i> open it — and <b>never ran once</b>. LDLib2's
 * {@code ResourceContainer.selectProvider} calls {@code setOnResourceSelect} on every container it
 * builds, immediately after building it, to forward selection to its own listener. A container that
 * sets that hook in its constructor has it overwritten before a single cell exists. The symptom was
 * exactly what was reported: clicking an input asset does nothing at all, for ever, with no error.
 *
 * <p>{@code setOnEdit} is the hook that <b>is</b> the container's own — double-click, the context
 * menu's Edit entry, and {@code editResource} — and nothing overwrites it. It is also what every
 * other resource type here already uses, which is the part worth remembering: the framework had one
 * way to open a resource and this file invented a second.
 *
 * <h2>A built-in opens read-only</h2>
 *
 * <p>{@link #onOpen} inspects a <b>detached copy</b> of a built-in and turns hit-testing off on the
 * whole group, so the shared constant cannot be typed into and the panel does not offer an edit it
 * would silently discard. Forking one is Copy, in the same menu — see
 * {@code BuiltinResourceProvider#canCopy}.
 *
 * @param <T> the asset type, which is also the editable object
 */
public class InputAssetContainer<T extends IConfigurable> extends ResourceProviderContainer<T> {

    /** Detaches an asset from the library — see {@link #onOpen}. */
    private final UnaryOperator<T> copy;

    /**
     * @param newAsset what the Add Resource menu entry creates
     * @param copy     a detached duplicate, used only to show a built-in without handing out the
     *                 shared object. Round-tripping through the asset's own codec, which is what the
     *                 container's Copy entry does too.
     */
    public InputAssetContainer(IResourceProvider<T> provider, IGuiTexture icon,
                               Supplier<T> newAsset, UnaryOperator<T> copy) {
        super(provider);
        this.copy = copy;

        setAddDefault(newAsset::get);
        setUiSupplier(path -> new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        }).style(style -> style.backgroundTexture(icon)));

        // ⚠️ Everything opens; whether it opens *editable* is asked of the provider inside onOpen.
        // A built-in refuses to be edited and that is right; refusing to be looked at would leave
        // the five actions every project uses as five icons with no way to find out what they are.
        // Same split ClipProviderContainer makes for read-only imported clips.
        setCanEdit(path -> true);
        setOnEdit((container, path) -> onOpen(path));
    }

    /**
     * Puts the asset's fields in the Inspector.
     *
     * <p>An editable asset is inspected <b>in place</b> — the very object the provider handed out —
     * and written back on every change. Saved per change rather than behind a Save button: an edit
     * here is usually one number, and what an author wants is to alt-tab into the game and feel it,
     * which {@code ESInputRuntime} picks up on the next tick because the library then hands back a
     * different object.
     */
    private void onOpen(IResourcePath path) {
        var editor = getEditor();
        if (editor == null) {
            return;   // headless: the uitest fixtures build the library with no panel
        }
        T asset = resourceProvider.getResource(path);
        if (asset == null) {
            return;
        }
        editor.inspectorView.clear();
        if (resourceProvider.canEdit(path)) {
            // one listener at the root catches every edit anywhere in the tree, including inside a
            // trigger's own fields
            editor.inspectorView.inspect(asset, configurator -> save(path, asset));
            return;
        }
        // A built-in is a shared constant the runtime holds by identity; inspecting it directly would
        // hand the author a live handle on the object every prefab in the game is reading.
        editor.inspectorView.inspect(copy.apply(asset)).setAllowHitTest(false);
    }

    /**
     * Writes the edited asset back under the path it was opened at.
     *
     * <p>⚠️ The path is the one the Inspector was opened with rather than the container's current
     * selection: an open Inspector outlives the selection — clicking another cell, or clearing the
     * selection by clicking empty space, does not close it — so reading the selection here would file
     * the next keystroke under whatever happened to be highlighted at the time.
     */
    private void save(IResourcePath path, T asset) {
        if (!resourceProvider.hasResource(path)) {
            return;   // renamed or removed while its fields were on screen
        }
        resourceProvider.addResource(path, asset);
        markResourceDirty(path);
    }
}
