package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;

/**
 * The name a resource made from a panel's menu gets, worked out before it is made: so a montage, clip or blend space
 * can carry its file's name as its own, which is what logs and warnings call it by.
 */
public final class NewResourceNames {

    private NewResourceNames() {}

    /**
     * What {@code ResourceProviderContainer.addNewResource(value, null)} will call it: {@code new_res}, or the first
     * {@code new_res_N} free. The same steps, so the two agree.
     */
    public static String next(IResourceProvider<?> provider) {
        String base = "new_res";
        IResourcePath key = provider.createSubPath(base);
        int count = 1;
        while (provider.hasResource(key)) {
            key = provider.createSubPath(base + "_" + count);
            count++;
        }
        return provider.getResourceName(key);
    }
}
