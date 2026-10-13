package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceContainer;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.editor.ui.view.ResourceView;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The Resources panel's pages that show a provider</b> — for code that writes an asset through the provider rather
 * than through a page's own Add: a file provider takes such a file down as seen, so a page's poll for files written behind
 * its back never finds it, and the page has to be told.
 */
public final class ResourcePages {

    private ResourcePages() {
    }

    /** Each open page of {@code resource} listing {@code provider}. */
    public static List<ResourceProviderContainer<?>> showing(Editor editor, Resource<?> resource,
                                                            IResourceProvider<?> provider) {
        List<ResourceProviderContainer<?>> pages = new ArrayList<>();
        for (var view : editor.rootWindow.getAllViews()) {
            if (!(view instanceof ResourceView resources)) {
                continue;
            }
            for (var content : resources.tabView.getTabContents().values()) {
                if (content instanceof ResourceContainer<?> container && container.resourceInstance.resource == resource) {
                    for (var child : container.providerContainer.getChildren()) {
                        if (child instanceof ResourceProviderContainer<?> page && page.resourceProvider == provider) {
                            pages.add(page);
                        }
                    }
                }
            }
        }
        return pages;
    }

    /** Each open page listing {@code provider} made again from it: what was written into it shows. */
    public static void refresh(Editor editor, Resource<?> resource, IResourceProvider<?> provider) {
        for (ResourceProviderContainer<?> page : showing(editor, resource, provider)) {
            page.reloadResourceContainer();
        }
    }
}
