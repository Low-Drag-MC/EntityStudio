package com.lowdragmc.entitystudio.gui.editor.input;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import java.util.function.Supplier;

/**
 * <b>Click an input asset and it opens in the Inspector.</b> No tab, no window, no editor class.
 *
 * <p>Both input assets are {@link IConfigurable}: an action's value type, accumulation and two
 * trigger chains are {@code @Configurable} fields on {@code InputActionDef}, and a context's
 * priority and bindings are fields on {@code InputContextDef}. So editing one is
 * {@code inspectorView.inspect(asset)} and there is nothing else to write — no second description of
 * the same fields to keep in step, and a third-party trigger is editable because it declared fields.
 *
 * <p>⚠️ <b>This is the third shape this has had, and the first two were both wrong.</b> The first
 * stored the assets as raw {@code CompoundTag} and hand-wrote ~470 lines of inspector across four
 * view classes, because the definitions lived in {@code core} and could not carry
 * {@code @Configurable}. The second fixed that and <b>still opened a tab holding an Inspector</b> —
 * which is a window whose entire contents were one call the editor already makes for every other
 * kind of selection. This is that call.
 *
 * <p>Selection rather than double-click, because that is what the Inspector <i>is</i>: the panel
 * showing what is currently selected. {@code SourceModelResource} already does exactly this for
 * import settings; a graph asset opens a tab because a graph canvas genuinely needs one, and a list
 * of fields does not.
 *
 * @param <T> the asset type, which is also the editable object
 */
public class InputAssetContainer<T extends IConfigurable> extends ResourceProviderContainer<T> {

    public InputAssetContainer(IResourceProvider<T> provider, IGuiTexture icon,
                               Supplier<T> newAsset) {
        super(provider);

        setAddDefault(newAsset::get);
        setUiSupplier(path -> new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        }).style(style -> style.backgroundTexture(icon)));

        setOnResourceSelect(asset -> {
            var editor = getEditor();
            if (editor == null) {
                return;   // headless: the uitest fixtures build the library with no panel
            }
            editor.inspectorView.clear();
            // ⚠️ One listener at the root catches every edit anywhere in the tree, including inside
            // a trigger's own fields, and writes the asset straight back. Saved on each change
            // rather than behind a Save button: the edit is usually one number, and what an author
            // wants is to alt-tab into the game and feel it — which ESInputRuntime picks up on the
            // next tick because the library then hands back a different object.
            editor.inspectorView.inspect(asset, configurator -> save(asset));
        });
    }

    /**
     * Writes the edited asset back under the path it is currently at.
     *
     * <p>Looked up rather than captured: a rename while the asset is selected would otherwise write
     * every subsequent keystroke into a path nothing reads, and the edits would vanish the moment
     * something else was selected.
     */
    private void save(T asset) {
        for (var entry : resourceProvider) {
            // identity: the Inspector is editing the very object the provider handed out, so this
            // finds where it lives without depending on equals, which a mutable asset has no
            // business defining
            if (entry.getValue() == asset) {
                resourceProvider.addResource(entry.getKey(), asset);
                markResourceDirty(entry.getKey());
                return;
            }
        }
    }
}
