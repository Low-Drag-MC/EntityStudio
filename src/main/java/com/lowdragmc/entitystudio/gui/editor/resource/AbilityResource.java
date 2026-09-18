package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.IGraphReferenceResolver;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The gameplay ability asset — {@code .es_ability.nbt} files.
 *
 * <p><b>A {@link GraphResource}, so double-clicking one opens the graph.</b> That is the whole
 * shape of the change this asset went through: an ability <i>is</i> a graph, the way Unreal's is a
 * Blueprint, rather than a text field naming an event on somebody else's script. The stock editor —
 * breadcrumb, subgraph dives, node library, save-back — comes with the base class, and the library
 * it offers is {@code EsAbilityGraph}'s: the script's nodes, KilaGraph's, and the ability's own.
 *
 * <p>⚠️ <b>The stored form wraps the graph</b> ({@link AbilityCodec}) rather than being it. LDLib2
 * anticipates exactly this — "resources that wrap the model in extra data (settings, fixed-node
 * metadata...) override BOTH {@code serializeGraphResource} and {@code deserializeGraphResource} as
 * a pair" — and the extra data an ability is about to grow is its gates: tags, cost, cooldown,
 * instancing. Wrapping now costs one compound and saves a format change for every ability anybody
 * has made by then.
 *
 * <p>⚠️ As with an effect, the ability's <b>id is the file's name</b>: renaming the asset renames
 * the ability and nothing inside has to be kept in agreement.
 */
public class AbilityResource extends GraphResource<EsAbilityGraph> {

    public static final AbilityResource INSTANCE = new AbilityResource();

    protected AbilityResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.BLUEPRINT;
    }

    @Override
    public String getName() {
        return AbilityCodec.TYPE;
    }

    /**
     * A new ability starts with its {@code Activate Ability} entry already in it — Unreal's new
     * ability Blueprint comes with {@code Event ActivateAbility} for the same reason: an ability
     * with no entry is not a blank slate, it is an ability that can never run.
     *
     * <p>⚠️ Here and <b>not</b> in {@code EsAbilityGraph}'s constructor. The zero-argument
     * constructor is also what LDLib2 reaches for when it builds a <b>local subgraph</b>, and
     * injecting there is how {@code EsEventGraph} ended up with a stray undeletable Entry node
     * inside every function an author wrote.
     */
    @Override
    public EsAbilityGraph createGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        GraphAuthoring.addNode(graph.graphModel, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        return graph;
    }

    /**
     * ⚠️ The gates are <b>lifted off the entry node</b> and written beside the graph, so that the
     * runtime can read them without loading a graph at all and so that they survive an author
     * deleting the node. The node is where they are edited; this is where they live.
     */
    @Override
    public CompoundTag serializeGraphResource(EsAbilityGraph graph) {
        CompoundTag tag = new CompoundTag();
        tag.put(AbilityCodec.GRAPH, graph.graphModel.serializeNBT(Platform.getFrozenRegistry()));
        var settings = EsAbilityGraphNodes.OnActivate.settingsOf(graph);
        if (!settings.isEmpty()) {
            tag.put(AbilityCodec.SETTINGS, AbilityCodec.writeSettings(settings));
        }
        return tag;
    }

    @Override
    public EsAbilityGraph deserializeGraphResource(CompoundTag tag, @Nullable IGraphReferenceResolver resolver) {
        // ⚠️ createGraph(), not `new EsAbilityGraph()`: a stored ability whose graph segment is
        // missing or empty — a file written before the wrapper, a half-saved asset — comes back with
        // the entry node rather than as a blank canvas that silently cannot activate.
        EsAbilityGraph graph = createGraph();
        CompoundTag model = tag.getCompound(AbilityCodec.GRAPH);
        if (!model.isEmpty()) {
            graph.graphModel.setReferenceResolver(resolver);
            graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), model);
        }
        graph.graphModel.setReferenceResolver(resolver);
        // and back onto the entry node, so what the editor shows is what the asset enforces
        if (tag.contains(AbilityCodec.SETTINGS)) {
            EsAbilityGraphNodes.OnActivate.applySettings(graph,
                    AbilityCodec.readSettings(tag.getCompound(AbilityCodec.SETTINGS)));
        }
        return graph;
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return super.createResourceProviderContainer(provider)
                .setUiSupplier(path -> new UIElement().layout(layout -> {
                    layout.widthPercent(100);
                    layout.heightPercent(100);
                }).style(style -> style.backgroundTexture(ESIcons.BLUEPRINT_BG)));
    }
}
