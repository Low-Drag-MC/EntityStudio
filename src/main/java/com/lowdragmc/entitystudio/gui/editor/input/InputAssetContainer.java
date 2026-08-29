package com.lowdragmc.entitystudio.gui.editor.input;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Tuple;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * <b>Double-click an input asset and it opens in a tab holding an inspector on the asset itself.</b>
 *
 * <p>⚠️ <b>There is no editor class for either asset, and that is the point.</b> Both are
 * {@link IConfigurable}: an action's value type, accumulation and two trigger chains are
 * {@code @Configurable} fields on {@code InputActionDef}, and a context's priority and bindings are
 * fields on {@code InputContextDef}. So the whole editor is {@code inspector.inspect(asset)} — no
 * second description of the same fields to keep in step, and a third-party trigger is editable
 * because it declared fields, not because anybody wrote a row for it.
 *
 * <p>This replaced ~470 lines across four hand-written view classes. They existed only because the
 * definitions used to live in {@code core}, which may not name LDLib2 — so they could not carry
 * {@code @Configurable} and every row had to be built by hand.
 *
 * <p>⚠️ <b>One view per path, and reopening focuses rather than duplicates.</b> Two tabs editing one
 * asset would both write the whole object back on every keystroke, so the one you were not looking
 * at would keep overwriting your edits with the state it was opened at.
 *
 * <p>Structurally the same as {@code GraphResourceProviderContainer}, which is how a script asset
 * already opens — deliberately, because two asset types that answer a double-click differently is a
 * worse outcome than a little duplication.
 *
 * @param <T> the asset type, which is also the editable object
 */
public class InputAssetContainer<T extends IConfigurable> extends ResourceProviderContainer<T> {

    private final Map<UUID, Tuple<IResourcePath, View>> openedViews = new HashMap<>();

    public InputAssetContainer(IResourceProvider<T> provider, IGuiTexture icon,
                               Supplier<T> newAsset) {
        super(provider);

        setAddDefault(newAsset::get);
        setUiSupplier(path -> new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        }).style(style -> style.backgroundTexture(icon)));

        setOnEdit((container, path) -> {
            for (Tuple<IResourcePath, View> open : openedViews.values()) {
                if (open.getA().equals(path)) {
                    return;
                }
            }
            T asset = provider.getResource(path);
            if (asset == null) {
                return;
            }

            UUID uuid = UUID.randomUUID();
            AtomicReference<IResourcePath> pathCache = new AtomicReference<>(path);
            View view = new View();
            view.setIcon(icon);
            view.setCanRemove(true);

            Inspector inspector = new Inspector();
            inspector.layout(layout -> {
                layout.widthPercent(100);
                layout.heightPercent(100);
            });
            view.addChild(inspector);
            // one listener at the root catches every edit anywhere in the tree, including inside a
            // trigger's own fields. Saved on each change rather than behind a Save button: the edit
            // is usually one number and what an author wants is to alt-tab in and feel it, which
            // ESInputRuntime picks up because the library then hands back a different object
            inspector.inspect(asset, configurator -> {
                // ⚠️ Through the path the row currently has, not the one it was opened at: a rename
                // while the tab is open would otherwise write every subsequent keystroke into a path
                // nothing reads, and the edits would vanish when the tab closed
                Tuple<IResourcePath, View> live = openedViews.get(uuid);
                IResourcePath target = live == null ? pathCache.get() : live.getA();
                provider.addResource(target, asset);
                container.reloadSpecificResource(target);
            });

            view.addEventListener(UIEvents.ADDED, e ->
                    openedViews.put(uuid, new Tuple<>(pathCache.get(), view)));
            view.addEventListener(UIEvents.REMOVED, e -> {
                Tuple<IResourcePath, View> pair = openedViews.remove(uuid);
                if (pair != null) {
                    pathCache.set(pair.getA());
                }
            });
            view.setDynamicName(() -> {
                Tuple<IResourcePath, View> live = openedViews.get(uuid);
                return Component.literal((live == null ? pathCache.get() : live.getA())
                        .getResourceName());
            });
            container.getEditor().centerWindow.getLeftTop().addView(view);
        });
    }

    @Override
    protected void onRename(IResourcePath oldPath, IResourcePath newPath) {
        super.onRename(oldPath, newPath);
        for (Tuple<IResourcePath, View> open : openedViews.values()) {
            if (open.getA().equals(oldPath)) {
                open.setA(newPath);
            }
        }
    }
}
