package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.kilagraph.rendertype.gui.RenderTypeGraphView;
import java.util.Set;

/**
 * The editor of an {@code ESShaderGraph}: KilaGraph's, with its live preview, minus the settings that make a vanilla
 * {@code RenderType} and mean nothing to a shader a material runs on — the vertex format, primitive and output target
 * are the mesh renderer's, and outline and sort-on-upload are render-type flags. Blend, culling and depth stay: blend
 * and culling are defaults a material may override, depth is the shader's own (doc 77 D4).
 */
public class ESShaderGraphView extends RenderTypeGraphView {

    /** Static: asked while the super constructor builds the settings, before this class's fields exist. */
    private static final Set<String> HIDDEN_SETTINGS =
            Set.of("preset", "vertex_format", "primitive", "target", "outline", "sort_upload");

    @Override
    protected boolean showsSetting(String key) {
        return !HIDDEN_SETTINGS.contains(key);
    }
}
