package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.kilagraph.editor.RenderTypeGraphResourceProviderContainer;
import com.lowdragmc.kilagraph.rendertype.gui.RenderTypeGraphEditorView;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The Resources panel's page of shader graphs: KilaGraph's, whose double-click opens a graph in its editor with the
 * live preview, and what the other asset pages here have besides — the registered folder's names and double-click
 * ({@link RegisteredFolders}), Create Editable Copy on a graph that opens read-only — and Create Material, a material
 * on the graph to set its parameters on (Unreal's Create Material Instance on a material).
 */
public class ESShaderGraphContainer extends RenderTypeGraphResourceProviderContainer {

    /** The read-only editor's Create Editable Copy, for a test. */
    public static final String MAKE_COPY_ID = "es_shader_graph_make_copy";

    private final ESShaderGraphResource resource;

    public ESShaderGraphContainer(ESShaderGraphResource resource, IResourceProvider<CompoundTag> provider) {
        super(resource, provider);
        this.resource = resource;
        setUiSupplier(path -> new UIElement()
                .layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                })
                .style(style -> style.backgroundTexture(ESIcons.SHADER_GRAPH_BG)));
        // the built-in graphs by their names (Rim Light), in the panel and the picker, not es:rim_light
        nameSupplier = RegisteredFolders.names(provider, nameSupplier);
        setOnMenu((container, menu) -> {
            IResourcePath path = selected;
            if (path != null && getSelectedResources().size() <= 1) {
                menu.leaf("es.shader_graph.create_material", () -> createMaterial(path));
            }
        });
    }

    @Override
    protected GraphEditorView createEditorView() {
        return new ShaderGraphEditorView(getGraphViewFactory(), nameSupplier, this::copyAndOpen);
    }

    /**
     * Create Material: a material on the graph, its parameters at the graph's defaults, in the library's material
     * folder, opened in its tab.
     */
    public void createMaterial(IResourcePath path) {
        Editor editor = getEditor();
        if (editor == null) {
            return;
        }
        MaterialAssetContainer materials = MaterialAssetContainer.library(editor);
        if (materials == null) {
            Dialog.showNotification("es.shader_graph.create_material", "es.shader_graph.create_material.nowhere", null)
                    .show(editor);
            return;
        }
        String name = resourceProvider.getResourceName(path);
        IResourcePath made = materials.createOn(path.getPathWithType(), name.substring(name.lastIndexOf(':') + 1));
        if (made != null) {
            materials.openForEdit(made);
        }
    }

    /**
     * Create Editable Copy: the panel's own "copy to" prompt, then the copy opened in its tab, as the button says. The
     * saved graph is what is copied, as the panel's Copy does.
     */
    private void copyAndOpen(IResourcePath path) {
        CompoundTag graph = resourceProvider.getResource(path);
        var targets = resourceProvider.getResourceInstance().listWritableProviders();
        if (graph == null || targets.isEmpty() || !canCopy.test(path)) {
            copyResource(path); // which says why there is nowhere to copy to
            return;
        }
        var defaultTarget = targets.contains(resourceProvider) ? resourceProvider : targets.getFirst();
        showCopyDialog(targets, defaultTarget, copyNameOf(path), (target, name) -> {
            String free = NewResourceNames.free(target, name);
            copyResourceTo(graph.copy(), target, free);
            IResourcePath at = target.createSubPath(free);
            if (target.hasResource(at)) {
                pageOf(target).editResource(at);
            }
        });
    }

    /** The Resources panel's page of {@code provider}, or one in no window when the panel shows none. */
    private ESShaderGraphContainer pageOf(IResourceProvider<CompoundTag> provider) {
        if (provider == resourceProvider) {
            return this;
        }
        Editor editor = getEditor();
        if (editor != null) {
            for (var page : ResourcePages.showing(editor, resource, provider)) {
                if (page instanceof ESShaderGraphContainer graphs) {
                    return graphs;
                }
            }
        }
        ESShaderGraphContainer detached = new ESShaderGraphContainer(resource, provider);
        detached.setEditor(editor);
        return detached;
    }

    /**
     * KilaGraph's graph editor, titled as the panel names the graph, with Create Editable Copy beside where Save would
     * be on a graph that is not the author's to save.
     */
    private static final class ShaderGraphEditorView extends RenderTypeGraphEditorView {
        private final Function<IResourcePath, String> names;
        private final Button copy = new Button();

        ShaderGraphEditorView(
                Supplier<? extends GraphView> views,
                Function<IResourcePath, String> names,
                Consumer<IResourcePath> onCreateCopy) {
            super(views);
            this.names = names;
            copy.setText("es.input.make_copy").setId(MAKE_COPY_ID);
            copy.setDisplay(false);
            copy.style(style -> style.tooltips(Component.translatable("es.input.make_copy.tips")));
            copy.setOnClick(e -> {
                if (getRootPath() != null) {
                    onCreateCopy.accept(getRootPath());
                }
            });
            getCurrentView()
                    .header
                    .select(".__node-graph-view_header-left__")
                    .findFirst()
                    .ifPresent(left -> left.addChild(copy));
        }

        @Override
        public GraphEditorView setReadOnly(boolean readOnly) {
            super.setReadOnly(readOnly);
            copy.setDisplay(readOnly);
            return this;
        }

        @Override
        public void setDynamicName(@Nullable Supplier<Component> name) {
            super.setDynamicName(
                    name == null
                            ? null
                            : () -> {
                                IResourcePath root = getRootPath();
                                return root == null ? name.get() : Component.literal(names.apply(root));
                            });
        }
    }
}
