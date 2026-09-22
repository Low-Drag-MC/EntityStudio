package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpResourceProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * The Animation Blueprint asset (design doc 14 §2.2) — one asset = one animation blueprint
 * document, not one graph. Stored form:
 * <pre>{ previewSource, rootMotionMode,
 *   main:&lt;graph model NBT&gt;, event:&lt;graph model NBT&gt;,
 *   layers:[{name, inputs:[…], graph:&lt;graph model NBT&gt;}],
 *   exposed:[{name,type,default,replicated}],
 *   ir:&lt;IR NBT&gt;, irVersion }</pre>
 * The editor reads and writes all of it; the runtime loads {@code ir} (the pose graph),
 * {@code event} (a KilaGraph blueprint) and {@code exposed} (what a component may override) and
 * never touches the edit-time models (doc 07 §7).
 *
 * <p>⚠️ <b>{@code variables} is read and never written.</b> The variable table is the Event Graph's
 * blackboard now and travels inside {@code event}; a document old enough to carry the standalone
 * list is migrated once ({@code AnimationBlueprint#loadVariables}) and saved without it.
 * {@code exposed} is a <i>projection</i> of that table, in the same relationship {@code ir} has to
 * the graphs — derived on every save, never edited.
 * {@code layers} is edit-time only — a layer's compiled form travels inside {@code ir}.
 * A translation failure never loses the document: the {@code ir} segment is simply absent and
 * readers must tolerate that. {@code layers} is omitted entirely when there are none, so a
 * blueprint without them keeps a byte-identical tag.
 *
 * <p>Deliberately a plain {@link Resource} over {@code CompoundTag}, NOT a
 * {@code GraphResource}: an ABP is a container, and its subgraphs are all LOCAL, so the
 * cross-library subgraph resolver would be dead weight. Keeping the stored value a raw tag also
 * keeps the library lazy — decoding every blueprint's node graph on each resource refresh would
 * be both slow and pointless.
 */
public class AnimationBlueprintResource extends Resource<CompoundTag> {

    public static final String IR_TAG = "ir";
    public static final String IR_VERSION_TAG = "irVersion";
    /**
     * The exposed variables, projected for whoever holds the blueprint rather than authors it —
     * see {@code ExposedVariables}. Absent when a blueprint exposes none, so an asset that offers
     * nothing to override keeps a byte-identical tag.
     */
    public static final String EXPOSED_TAG = "exposed";

    public static final AnimationBlueprintResource INSTANCE = new AnimationBlueprintResource();

    protected AnimationBlueprintResource() {
    }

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
     * Copies. The container's "duplicate resource" path is
     * {@code deserializeResource(serializeResource(value))}; with both halves as identity the
     * original and its copy would be registered under two paths as the SAME tag instance, and
     * {@code ResourceInstance.findResourcePath} (identity-first) would then resolve the copy to
     * the original's path — an asset reference pointing at the wrong blueprint.
     */
    @Override
    public CompoundTag deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? tag.copy() : new CompoundTag();
    }

    // ---- document ↔ asset tag

    /** The full asset tag for a blueprint, refreshing the {@code ir} segment from the front-end. */
    public CompoundTag serializeBlueprint(AnimationBlueprint blueprint) {
        CompoundTag root = new CompoundTag();
        // ⚠️ No VARIABLES_TAG. The variables are the Event Graph's blackboard now and go out with
        // its model below; writing the old list beside them would be the second table again, and
        // this one would be the stale copy. The read side still accepts it — see
        // AnimationBlueprint#loadVariables, which migrates it once and never writes it back.
        //
        // What DOES go out beside it is a projection of the exposed ones, in exactly the
        // relationship the ir segment has to the graphs: derived here on every save, never edited,
        // never read back into the document. It is what lets a component offer an override row
        // before anything is running — see ExposedVariables.
        ListTag exposed = com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                .write(blueprint.variables());
        if (!exposed.isEmpty()) {
            root.put(EXPOSED_TAG, exposed);
        }
        // the source reference always (blank when the subject is not one), so a blueprint previewing
        // on a Source Model keeps the byte layout it had before a prefab could be the subject
        root.putString(AnimationBlueprint.PREVIEW_SOURCE_TAG, blueprint.previewSource());
        if (blueprint.previewSubject().isPrefab()) {
            root.putString(AnimationBlueprint.PREVIEW_PREFAB_TAG, blueprint.previewSubject().prefabId());
        }
        if (!blueprint.targetSkeleton().isEmpty()) {
            // written only when set, so every blueprint that leaves it blank keeps a byte-identical
            // asset tag — which is what the dirty poll compares
            root.putString(AnimationBlueprint.TARGET_SKELETON_TAG, blueprint.targetSkeleton());
        }
        root.putString(AnimationBlueprint.ROOT_MOTION_MODE_TAG, blueprint.rootMotionMode().name());
        root.put(AnimationBlueprint.MAIN_TAG,
                blueprint.mainGraph().graphModel.serializeNBT(Platform.getFrozenRegistry()));
        root.put(AnimationBlueprint.EVENT_TAG,
                blueprint.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry()));
        if (!blueprint.layers().isEmpty()) {
            // written only when there are any, so a blueprint without layers keeps a byte-identical
            // asset tag — which is what the dirty poll compares
            net.minecraft.nbt.ListTag layers = new net.minecraft.nbt.ListTag();
            for (var layer : blueprint.layers()) {
                CompoundTag layerTag = new CompoundTag();
                layerTag.putString("name", layer.name());
                net.minecraft.nbt.ListTag inputs = new net.minecraft.nbt.ListTag();
                for (String input : layer.inputs()) {
                    inputs.add(net.minecraft.nbt.StringTag.valueOf(input));
                }
                layerTag.put("inputs", inputs);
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
            // a translation failure must never lose the document; the ir segment is simply absent.
            // this runs on every dirty poll, so the document dedups the logging for us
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
            // deserializeNBT clears and rebuilds the model, so the fixed entry has to be put back —
            // the same dance AnimGraph does for Output Pose
            blueprint.eventGraph().restoreFixedNodesAfterDeserialize();
        }
        // layers before the refresh below: a Linked Anim Layer node's pose pins come from its
        // layer's signature, so the table has to exist by the time the nodes define themselves
        var layersTag = tag.getList(AnimationBlueprint.LAYERS_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < layersTag.size(); i++) {
            CompoundTag layerTag = layersTag.getCompound(i);
            var inputsTag = layerTag.getList("inputs", Tag.TAG_STRING);
            java.util.List<String> inputs = new java.util.ArrayList<>(inputsTag.size());
            for (int c = 0; c < inputsTag.size(); c++) {
                inputs.add(inputsTag.getString(c));
            }
            var graph = new com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph(false);
            if (layerTag.get("graph") instanceof CompoundTag graphTag) {
                graph.graphModel.deserializeNBT(Platform.getFrozenRegistry(), graphTag);
            }
            graph.restoreFixedNodesAfterDeserialize();
            blueprint.addLayer(new com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer(
                    layerTag.getString("name"), graph, inputs, false));
        }
        blueprint.loadVariables(tag.getList(AnimationBlueprint.VARIABLES_TAG, Tag.TAG_COMPOUND));
        // ⚠️⚠️ The replicate tick is part of the declaration and came back with the Event Graph's
        // model above — EXCEPT for an asset written before the tick existed, which has it false on
        // every variable. False is not what those did: every numeric variable replicated then.
        //
        // The runtime copes with that on its own (ExposedVariables#replicatedNames answers null for
        // a missing projection, and the context falls back to "numbers go"). This is the OTHER half,
        // and without it there is a trap with no symptom: open such a blueprint in the editor, save
        // it, and the projection is written with every flag false — replication silently off, for a
        // character that worked yesterday, visible only to a second player.
        if (!(tag.get(EXPOSED_TAG) instanceof ListTag)) {
            for (var variable : blueprint.variables()) {
                if (AnimationBlueprint.typeOf(variable).width() > 0) {
                    blueprint.setReplicated(variable, true);
                }
            }
        }
        // the graphs above were rebuilt before this table existed, so every variable node typed its
        // pins against nothing; now that the types are known, let them define themselves properly
        blueprint.refreshVariableTypedNodes();
        String previewPrefab = tag.getString(AnimationBlueprint.PREVIEW_PREFAB_TAG);
        blueprint.setPreviewSubject(previewPrefab.isEmpty()
                ? PreviewSubject.source(tag.getString(AnimationBlueprint.PREVIEW_SOURCE_TAG))
                : PreviewSubject.prefab(previewPrefab));
        blueprint.setTargetSkeleton(tag.getString(AnimationBlueprint.TARGET_SKELETON_TAG));
        blueprint.setRootMotionMode(com.lowdragmc.entitystudio.core.animgraph.RootMotionMode
                .parse(tag.getString(AnimationBlueprint.ROOT_MOTION_MODE_TAG)));
        return blueprint;
    }

    @Override
    public ResourceProviderContainer<CompoundTag> createResourceProviderContainer(
            IResourceProvider<CompoundTag> provider) {
        return new AbpResourceProviderContainer(provider);
    }
}
