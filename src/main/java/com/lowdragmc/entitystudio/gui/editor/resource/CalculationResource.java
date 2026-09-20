package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationNodes;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphResource;
import net.minecraft.nbt.CompoundTag;

/**
 * <b>A damage formula</b> — Unreal's {@code UGameplayEffectExecutionCalculation} Blueprint, as an
 * asset an author writes instead of a Java class (doc 33 §4.3).
 *
 * <p>A {@link GraphResource}, like {@code es_script}: double-clicking one opens LDLib2's standard
 * graph editor. A calculation is <b>one graph and nothing else</b> — no tags, no cost, no second
 * pane — so unlike {@code es_ability} it has no document of its own to edit beside the graph, and
 * the stock path is not merely adequate but correct.
 */
public class CalculationResource extends GraphResource<EsCalculationGraph> {

    public static final CalculationResource INSTANCE = new CalculationResource();

    protected CalculationResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.BLUEPRINT;
    }

    @Override
    public String getName() {
        return "es_calculation";
    }

    /**
     * ⚠️ A new calculation starts holding its entry, unlike a script.
     *
     * <p>A script answers whichever events its author chooses and so has no obvious first node; a
     * calculation has exactly one way in and is useless without it — and "the formula answered
     * nothing" is a silence that costs a debugging session. The same reason a new {@code es_ability}
     * is created holding {@code Activate Ability}.
     */
    @Override
    public EsCalculationGraph createGraph() {
        EsCalculationGraph graph = new EsCalculationGraph();
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                graph.graphModel, EsCalculationNodes.OnCalculate.class);
        return graph;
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
