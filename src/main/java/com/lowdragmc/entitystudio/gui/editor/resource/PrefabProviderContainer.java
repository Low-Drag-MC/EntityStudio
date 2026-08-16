package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import java.io.File;

/**
 * Resource-panel behaviour for prefabs (design doc 17).
 *
 * <p>Opening one loads its tree into the editor's Hierarchy and Scene — the prefab IS the document
 * those panels exist to edit, so there is no second editor to build. That is the payoff of treating
 * a prefab as "a project holding an object tree" rather than inventing a separate editor surface
 * for it.
 */
public class PrefabProviderContainer extends ResourceProviderContainer<PrefabFile> {

    public PrefabProviderContainer(IResourceProvider<PrefabFile> provider) {
        super(provider);
        this.onDragProvider = path -> new DraggedAsset(provider.getResource(path), path);
        setAddDefault(() -> new PrefabFile(new File(PrefabProvider.prefabsDir(), "Prefab" + PrefabFile.EXTENSION)));
        setUiSupplier(path -> new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        }).style(style -> style.backgroundTexture(PrefabResource.INSTANCE.getIcon())));
        setOnEdit(this::openForEdit);
    }

    protected void openForEdit(ResourceProviderContainer<PrefabFile> container, IResourcePath path) {
        PrefabFile prefab = resourceProvider.getResource(path);
        ESEditor editor = container.getEditor() instanceof ESEditor es ? es : ESEditor.current();
        if (prefab == null || editor == null) {
            return;
        }
        ESObject root = prefab.readTree();
        if (root == null) {
            // a prefab that will not parse must not blank the editor; say so and leave it alone
            EntityStudio.LOGGER.warn("[studio] prefab '{}' could not be read", prefab.file());
            return;
        }
        editor.openPrefab(prefab, root);
    }
}
