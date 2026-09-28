package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.script.ScriptGraphView;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import net.minecraft.nbt.CompoundTag;

import java.util.function.Supplier;

/**
 * A prefab script — a KilaGraph blueprint a component runs.
 *
 * <p>One graph type, several possible hosts: the first is {@code PlayerInputComponent}, which enters
 * it once per simulation tick to author a movement request. See {@code EsScriptGraph} for why that
 * is one type rather than one per host.
 *
 * <p><b>A {@link GraphResource}, so the editor comes with it.</b> Double-clicking one opens LDLib2's
 * standard graph editor — breadcrumb, subgraph dives, node library, save-back — with no bespoke
 * container. The Animation Blueprint has one of its own because an ABP is a <i>document</i> with
 * several graphs and a variable table beside them; a script is one graph, so the stock path is not
 * merely adequate, it is the right shape.
 */
public class ScriptResource extends GraphResource<EsScriptGraph> {

    public static final ScriptResource INSTANCE = new ScriptResource();

    protected ScriptResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.BLUEPRINT;
    }

    @Override
    public String getName() {
        return "es_script";
    }

    /**
     * A new script starts <b>empty</b>.
     *
     * <p>There is no fixed entry to inject: a script is entered from an event, and which events it
     * answers is the author's first decision rather than a node the framework put there. An empty
     * graph runs nothing, which is exactly what a script nobody has authored yet should do.
     */
    @Override
    public EsScriptGraph createGraph() {
        return new EsScriptGraph();
    }

    /** The canvas with every script member in its menu — see {@code ScriptGraphView}. */
    @Override
    public Supplier<? extends GraphView> getGraphViewFactory() {
        return ScriptGraphView::new;
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(IResourceProvider<CompoundTag> provider) {
        return super.createResourceProviderContainer(provider)
                .setUiSupplier(path -> new UIElement().layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                }).style(style -> style.backgroundTexture(ESIcons.BLUEPRINT_BG)));
    }
}
