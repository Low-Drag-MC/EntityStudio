package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.view.ESShaderGraphView;
import com.lowdragmc.kilagraph.editor.RenderTypeGraphResource;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;

/**
 * EntityStudio's editor resource for {@link ESShaderGraph} assets ({@code .es_shader_graph}).
 *
 * <p>Reuses KilaGraph's graph serialization, and its page ({@link ESShaderGraphContainer}: a double-click opens
 * {@link ESShaderGraphView} with live preview and editable blend/depth/cull defaults), while storing assets in ES's
 * own project library. The graphs code registers ({@code ShaderGraphs.register}) are listed in its registered folder.
 */
public class ESShaderGraphResource extends RenderTypeGraphResource {

    public static final ESShaderGraphResource INSTANCE = new ESShaderGraphResource();

    protected ESShaderGraphResource() {}

    @Override
    public void buildBuiltin(BuiltinResourceProvider<CompoundTag> provider) {
        provider.addResource("default_mesh", serializeGraph(createGraph()));
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return RegisteredFolders.decorate(new ESShaderGraphContainer(this, provider));
    }

    @Override
    public ESShaderGraph createGraph() {
        return new ESShaderGraph();
    }

    @Override
    protected RenderTypeGraph newGraphForLoad() {
        return new ESShaderGraph(false);
    }

    @Override
    public Supplier<? extends GraphView> getGraphViewFactory() {
        return ESShaderGraphView::new;
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.SHADER_GRAPH;
    }

    @Override
    public String getName() {
        return "es_shader_graph";
    }

    @Override
    public String getFileExtension() {
        return ".es_shader_graph";
    }
}
