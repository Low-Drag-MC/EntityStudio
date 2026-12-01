package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.browser.FileOps;

/**
 * The name a resource made from a panel gets, worked out before it is made: so a montage, clip or blend space can
 * carry its file's name as its own, which is what logs and warnings call it by, and so a tab can open the copy it just
 * asked for.
 */
public final class NewResourceNames {

    private NewResourceNames() {}

    /**
     * What {@code ResourceProviderContainer.addNewResource(value, null)} will call it: {@code new_res}, or the first
     * {@code new_res_N} free. The same steps, so the two agree.
     */
    public static String next(IResourceProvider<?> provider) {
        return provider.getResourceName(provider.createSubPath(free(provider, "new_res")));
    }

    /**
     * {@code name} with the characters a file name refuses replaced, then suffixed {@code _1}, {@code _2}... until
     * {@code provider} has nothing under it: the steps {@code ResourceProviderContainer.copyResourceTo} takes, so a name
     * from here is written under exactly that name.
     */
    public static String free(IResourceProvider<?> provider, String name) {
        String base = FileOps.INVALID_NAME.matcher(name).replaceAll("_");
        String candidate = base;
        int count = 1;
        while (provider.hasResource(provider.createSubPath(candidate))) {
            candidate = base + "_" + count;
            count++;
        }
        return candidate;
    }
}
