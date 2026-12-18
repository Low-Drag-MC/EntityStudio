package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpResourceProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.animation.ExposedVariables;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * The Animation Blueprint asset (doc 14 §2.2): one asset = one animation blueprint document, not one graph. Stored
 * form:
 * <pre>{ previewSource, previewPrefab?, targetSkeleton?, rootMotionMode, javaUpdates?:[id…], layerInterfaces?:[ref…],
 *   main:&lt;graph model NBT&gt;, event:&lt;graph model NBT&gt;,
 *   layers:[{name, inputs:[…], graph:&lt;graph model NBT&gt;}],
 *   exposed:[{exposed,name,type,default,replicated}],
 *   ir:&lt;IR NBT&gt;, irVersion }</pre>
 * The editor reads and writes all of it; the runtime loads {@code ir} (the pose graph), {@code event} (a KilaGraph
 * blueprint), {@code javaUpdates} (Java run before it, {@code BlueprintJavaUpdates}) and {@code exposed} (what a
 * component may override) and never touches the edit-time models (doc 07 §7).
 *
 * <p>The variable table is the Event Graph's blackboard and travels inside {@code event}. {@code exposed} is a
 * projection of that table, as {@code ir} is of the graphs: derived on every save, never edited. {@code layers} is
 * edit-time only (a layer's compiled form travels inside {@code ir}). A translation failure never loses the document:
 * the {@code ir} segment is simply absent and readers must tolerate that. Optional segments are omitted when empty, so
 * a blueprint without them keeps a byte-identical tag.
 *
 * <p>Deliberately a plain {@link Resource} over {@code CompoundTag}, not a {@code GraphResource}: an ABP is a
 * container whose subgraphs are all local, so the cross-library subgraph resolver would be dead weight. Keeping the
 * stored value a raw tag also keeps the library lazy: decoding every blueprint's node graph on each resource refresh
 * would be slow and pointless.
 */
public class AnimationBlueprintResource extends Resource<CompoundTag> {

    public static final String IR_TAG = ESAssetKinds.BLUEPRINT_IR_SEGMENT;
    public static final String IR_VERSION_TAG = "irVersion";
    /**
     * The variables, projected for whoever holds the blueprint rather than authors it ({@code ExposedVariables}): all
     * of them, each with its exposed and replicated flags, since a local variable may still replicate. Absent when a
     * blueprint declares none.
     */
    public static final String EXPOSED_TAG = ExposedVariables.SEGMENT;

    public static final AnimationBlueprintResource INSTANCE = new AnimationBlueprintResource();

    protected AnimationBlueprintResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.ABP;
    }

    @Override
    public String getName() {
        return "es_abp";
    }

    // ---- stored form is the tag itself (the editor decodes on open, re-encodes on save)

    @Override
    public Tag serializeResource(CompoundTag value, HolderLookup.Provider provider) {
        return value;
    }

    /**
     * Copies. The container's "duplicate resource" path is {@code deserializeResource(serializeResource(value))};
     * with both halves as identity the original and its copy would be one tag instance under two paths, and
     * {@code ResourceInstance.findResourcePath} (identity-first) would resolve the copy to the original's path: an
     * asset reference pointing at the wrong blueprint.
     */
    @Override
    public CompoundTag deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? tag.copy() : new CompoundTag();
    }

    // ---- document ↔ asset tag

    /** The full asset tag for a blueprint, refreshing the {@code ir} segment from the front-end. */
    public CompoundTag serializeBlueprint(AnimationBlueprint blueprint) {
        CompoundTag root = new CompoundTag();
        // The variables go out with the Event Graph's model below. This is a projection of every variable with its
        // exposed / replicated flags, never read back into the document: it lets a component offer an override row
        // before anything is running (ExposedVariables).
        ListTag exposed = ExposedVariables.write(blueprint.variables());
        if (!exposed.isEmpty()) {
            root.put(EXPOSED_TAG, exposed);
        }
        // the source reference always (blank when the subject is not one), so a blueprint previewing on a Source
        // Model keeps the byte layout it had before a prefab could be the subject
        root.putString(AnimationBlueprint.PREVIEW_SOURCE_TAG, blueprint.previewSource());
        if (blueprint.previewSubject().isPrefab()) {
            root.putString(
                    AnimationBlueprint.PREVIEW_PREFAB_TAG,
                    blueprint.previewSubject().prefabId());
        }
        if (!blueprint.targetSkeleton().isEmpty()) {
            // written only when set, so every blueprint that leaves it blank keeps a byte-identical asset tag,
            // which is what the dirty poll compares
            root.putString(AnimationBlueprint.TARGET_SKELETON_TAG, blueprint.targetSkeleton());
        }
        if (!blueprint.previewMainBlueprint().isEmpty()) {
            root.putString(AnimationBlueprint.PREVIEW_MAIN_TAG, blueprint.previewMainBlueprint());
        }
        root.putString(
                AnimationBlueprint.ROOT_MOTION_MODE_TAG,
                blueprint.rootMotionMode().name());
        if (!blueprint.javaUpdates().isEmpty()) {
            ListTag updates = new ListTag();
            blueprint.javaUpdates().forEach(id -> updates.add(StringTag.valueOf(id)));
            root.put(AnimationBlueprint.JAVA_UPDATES_TAG, updates);
        }
        if (!blueprint.layerInterfaces().isEmpty()) {
            ListTag interfaces = new ListTag();
            blueprint.layerInterfaces().forEach(ref -> interfaces.add(StringTag.valueOf(ref)));
            root.put(AnimationBlueprint.LAYER_INTERFACES_TAG, interfaces);
        }
        root.put(
                AnimationBlueprint.MAIN_TAG,
                blueprint.mainGraph().graphModel.serializeNBT(Platform.getFrozenRegistry()));
        root.put(
                AnimationBlueprint.EVENT_TAG,
                blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry()));
        if (!blueprint.layers().isEmpty()) {
            // written only when there are any, for the same byte-identical tag
            ListTag layers = new ListTag();
            for (var layer : blueprint.layers()) {
                CompoundTag layerTag = new CompoundTag();
                layerTag.putString("name", layer.name());
                ListTag inputs = new ListTag();
                for (String input : layer.inputs()) {
                    inputs.add(StringTag.valueOf(input));
                }
                layerTag.put("inputs", inputs);
                // only when set, so a blueprint saved before layer fades existed stays byte-identical
                if (!layer.blend().isNone()) {
                    layerTag.put("blend", AnimGraphIRCodec.writeLayerBlend(layer.blend()));
                }
                layerTag.put("graph", layer.graph().graphModel.serializeNBT(Platform.getFrozenRegistry()));
                layers.add(layerTag);
            }
            root.put(AnimationBlueprint.LAYERS_TAG, layers);
        }
        try {
            IRGraph ir = AnimGraphFrontend.translate(blueprint);
            root.put(IR_TAG, AnimGraphIRCodec.write(ir));
            root.putInt(IR_VERSION_TAG, IRGraph.CURRENT_VERSION);
            blueprint.noteTranslationFailure(null);
        } catch (Exception e) {
            // a translation failure must never lose the document; the ir segment is simply absent. This runs on
            // every dirty poll, so the document dedups the logging
            if (blueprint.noteTranslationFailure(String.valueOf(e))) {
                EntityStudio.LOGGER.warn("ABP front-end translation failed; saving without ir segment", e);
            }
        }
        return root;
    }

    public AnimationBlueprint deserializeBlueprint(CompoundTag tag) {
        AnimGraph main = new AnimGraph(false);
        if (tag.get(AnimationBlueprint.MAIN_TAG) instanceof CompoundTag mainTag) {
            main.graphModel.deserializeNBT(Platform.getFrozenRegistry(), mainTag);
        }
        main.restoreFixedNodesAfterDeserialize();
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        if (tag.get(AnimationBlueprint.EVENT_TAG) instanceof CompoundTag eventTag) {
            blueprint.eventGraph().graphModel.deserializeNBT(Platform.getFrozenRegistry(), eventTag);
            // deserializeNBT clears and rebuilds the model, so the fixed entry has to be put back, as AnimGraph does
            // for Output Pose
            blueprint.eventGraph().restoreFixedNodesAfterDeserialize();
        }
        // layers before the refresh below: a Linked Anim Layer node's pose pins come from its
        // layer's signature, so the table has to exist by the time the nodes define themselves
        var layersTag = tag.getList(AnimationBlueprint.LAYERS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < layersTag.size(); i++) {
            CompoundTag layerTag = layersTag.getCompound(i);
            var inputsTag = layerTag.getList("inputs", Tag.TAG_STRING);
            List<String> inputs = new ArrayList<>(inputsTag.size());
            for (int c = 0; c < inputsTag.size(); c++) {
                inputs.add(inputsTag.getString(c));
            }
            var graph = new AnimLayerGraph(false);
            if (layerTag.get("graph") instanceof CompoundTag graphTag) {
                graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), graphTag);
            }
            graph.restoreFixedNodesAfterDeserialize();
            AbpLayer layer = new AbpLayer(layerTag.getString("name"), graph, inputs, false);
            blueprint.addLayer(layer);
            if (layerTag.contains("blend", Tag.TAG_COMPOUND)) {
                blueprint.setLayerBlend(layer, AnimGraphIRCodec.readLayerBlend(layerTag.getCompound("blend")));
            }
        }
        // each graph above was rebuilt before the tables its nodes type against (the Event Graph's blackboard, the
        // layer table) were complete; now that they are, let the nodes define themselves properly
        blueprint.refreshVariableTypedNodes();
        String previewPrefab = tag.getString(AnimationBlueprint.PREVIEW_PREFAB_TAG);
        blueprint.setPreviewSubject(
                previewPrefab.isEmpty()
                        ? PreviewSubject.source(tag.getString(AnimationBlueprint.PREVIEW_SOURCE_TAG))
                        : PreviewSubject.prefab(previewPrefab));
        blueprint.setTargetSkeleton(tag.getString(AnimationBlueprint.TARGET_SKELETON_TAG));
        blueprint.setPreviewMainBlueprint(tag.getString(AnimationBlueprint.PREVIEW_MAIN_TAG));
        blueprint.setRootMotionMode(RootMotionMode.parse(tag.getString(AnimationBlueprint.ROOT_MOTION_MODE_TAG)));
        List<String> updates = new ArrayList<>();
        for (Tag id : tag.getList(AnimationBlueprint.JAVA_UPDATES_TAG, Tag.TAG_STRING)) {
            updates.add(id.getAsString());
        }
        // also declares what they write that the document lacks (a variable a newer update added); saved on next save
        blueprint.setJavaUpdates(updates);
        List<String> interfaces = new ArrayList<>();
        for (Tag ref : tag.getList(AnimationBlueprint.LAYER_INTERFACES_TAG, Tag.TAG_STRING)) {
            interfaces.add(ref.getAsString());
        }
        // the same for the layers: one an interface gained since this was saved is declared now
        blueprint.setLayerInterfaces(interfaces);
        return blueprint;
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return RegisteredFolders.decorate(new AbpResourceProviderContainer(provider));
    }
}
