package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.animgraph.ir.AnimLayerInterface;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.runtime.animation.ExposedVariables;
import com.lowdragmc.entitystudio.runtime.asset.*;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyCodec;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import com.lowdragmc.entitystudio.runtime.script.ScriptFile;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeAssetCompiler;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPresetCodec;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.utils.PackAssets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The kinds of asset a reference can name — an open set. A registered kind gets everything that goes by its id: the
 * annotation ({@link ESAssetRef}), the Inspector row ({@link InspectorFields#assetRef}), the graph type handle and
 * blackboard variable type ({@code EsAssetTypeHandles}), and loading through {@link ESAssets#get}.
 *
 * <p>An add-on registers its own once, from common setup (so both physical sides have it), under an id carrying its
 * mod id, and keeps the returned kind. With a {@linkplain ESAssetKind.Builder#file file form} every side can load it
 * from the asset files; on the client, {@code AssetPickers.register} gives it a picker and a Resources tab and makes
 * the editor's library where it loads from; assets from anywhere else come through a source
 * ({@link ESAssets#registerSource}). A {@code <KIND>_ID} constant is only needed for {@code @ESAssetRef}, which takes a
 * compile-time constant.
 *
 * <p>An unregistered id on an annotation falls back to the mesh picker ({@code AssetRefAccessor}): an editable row
 * pointed at the wrong library.
 *
 * <p>What Java registers is named by id wherever a file would be, each kind through its own class's {@code register},
 * and listed in the editor's {@code registered} folder of the kind:
 * <ul>
 *   <li>values of the kind: {@code Meshes}, {@code Skeletons}, {@code Clips}, {@code BlendSpaces}, {@code Montages},
 *       {@code Materials}, {@code InputActions}, {@code InputContexts}, {@code ComboGraphs}, {@code PhysicsAssets},
 *       {@code PhysicalMaterials}, {@code TargetingPresets}, {@code AbilitySets}, {@code Sequences},
 *       {@code ControlRigs}, {@code StateTrees}, {@code ClothAssets}; the effect system's {@code GameplayEffects},
 *       {@code AttributeSets}
 *   <li>Java standing where a graph would: {@code AnimBlueprints} (an Animation Blueprint), {@code MoveGraphs} (a layered
 *       move), {@code UIProviders} (an interface), {@code Executions} (a calculation), {@code GameplayAbilities}
 * </ul>
 * Registering an id twice keeps the first, but in the effect system's registries, where it replaces it. Java made for
 * the rest is registered by type and has no folder: a cue's notify ({@code GameplayCueManager.register}, by tag), a
 * sense ({@code AISenses.register}), a state tree node ({@code StateTreeNodeTypes.register}), a prefab
 * ({@code Prefabs.register}); a script has no Java form yet.
 */
public final class ESAssetKinds {

    private static final Map<String, ESAssetKind<?>> KINDS = new LinkedHashMap<>();

    public static final String MESH_ID = "mesh";
    public static final String COLLISION_MESH_ID = "collision_mesh";
    public static final String MATERIAL_ID = "material";
    public static final String SHADER_GRAPH_ID = "shader_graph";
    public static final String CLIP_ID = "clip";
    public static final String SKELETON_ID = "skeleton";
    public static final String IK_RIG_ID = "ik_rig";
    public static final String IK_RETARGETER_ID = "ik_retargeter";
    public static final String BLUEPRINT_ID = "blueprint";
    public static final String ANIM_LAYER_INTERFACE_ID = "anim_layer_interface";
    public static final String BLEND_SPACE_ID = "blend_space";
    public static final String INPUT_ACTION_ID = "input_action";
    public static final String INPUT_CONTEXT_ID = "input_context";
    public static final String SCRIPT_ID = "script";
    public static final String MONTAGE_ID = "montage";
    public static final String MOVE_GRAPH_ID = "move_graph";
    public static final String UI_ID = "ui";
    public static final String EFFECT_ID = "effect";
    public static final String ABILITY_ID = "ability";
    public static final String ABILITY_SET_ID = "ability_set";
    public static final String ATTRIBUTE_SET_ID = "attribute_set";
    public static final String CALCULATION_ID = "calculation";
    public static final String TARGETING_PRESET_ID = "targeting_preset";
    public static final String SENSE_ID = "sense";
    public static final String STATE_TREE_ID = "state_tree";
    public static final String STATE_TREE_NODE_ID = "state_tree_node";
    public static final String GAMEPLAY_CUE_ID = "gameplay_cue";
    public static final String COMBO_GRAPH_ID = "combo_graph";
    public static final String PHYSICS_ASSET_ID = "physics_asset";
    public static final String PHYSICAL_MATERIAL_ID = "physical_material";
    public static final String SEQUENCE_ID = "sequence";
    public static final String CONTROL_RIG_ID = "control_rig";
    public static final String CLOTH_ID = "cloth";
    /** A prefab, by its id — {@link #PREFAB}, which no library lists. */
    public static final String PREFAB_ID = "prefab";
    /** A scene, by its id — {@link #SCENE}, which no library lists either. */
    public static final String SCENE_ID = "scene";

    /** The segments of a blueprint asset the runtime reads, besides {@link ExposedVariables#SEGMENT}. */
    public static final String BLUEPRINT_IR_SEGMENT = "ir";

    public static final String BLUEPRINT_EVENT_SEGMENT = "event";

    /**
     * The ids of the Java updates a blueprint runs before its Event Graph, in order ({@link BlueprintJavaUpdates}), a
     * list of strings; absent: none.
     */
    public static final String BLUEPRINT_JAVA_UPDATES_SEGMENT = "javaUpdates";

    public static final ESAssetKind<Mesh> MESH =
            register(ESAssetKind.builder(MESH_ID, Mesh.class).clientOnly().build());
    /**
     * A mesh's positions and triangles alone, named by the mesh's own reference: what a mesh collider is made of, on
     * both sides, read from the mesh's file. A dedicated server never loads {@link #MESH}; Unreal's likewise keeps a
     * static mesh's collision and drops its render data.
     */
    public static final ESAssetKind<CollisionMesh> COLLISION_MESH =
            register(ESAssetKind.builder(COLLISION_MESH_ID, CollisionMesh.class)
                    .file(MeshCodec.TYPE, MeshCodec::readCollision)
                    .build());
    /**
     * Any kind of material: a shader material, or a registered kind such as {@code es:equipped_armor} (doc 48 §5.2).
     */
    public static final ESAssetKind<Material> MATERIAL = register(
            ESAssetKind.builder(MATERIAL_ID, Material.class).clientOnly().build());
    /** Read by a server for a montage's root motion and notifies (doc 24 §4.6). */
    public static final ESAssetKind<Clip> CLIP = register(ESAssetKind.builder(CLIP_ID, Clip.class)
            .file("es_animation", ClipCodec::read)
            .build());
    /** Read by a server to pose a montage over the bind pose ({@link ServerPoseEvaluation}). */
    public static final ESAssetKind<Skeleton> SKELETON = register(ESAssetKind.builder(SKELETON_ID, Skeleton.class)
            .file("es_skeleton", SkeletonCodec::read)
            .build());
    /** Semantic bone chains and retarget root for cross-topology IK retargeting (Tier 2). */
    public static final ESAssetKind<IKRig> IK_RIG = register(ESAssetKind.builder(IK_RIG_ID, IKRig.class)
            .file("es_ik_rig", IKRigCodec::read)
            .build());
    /** Chain mappings, retarget pose offsets, and FK/IK settings between two {@link IKRig}s (Tier 2). */
    public static final ESAssetKind<IKRetargeter> IK_RETARGETER =
            register(ESAssetKind.builder(IK_RETARGETER_ID, IKRetargeter.class)
                    .file("es_ik_retargeter", IKRetargeterCodec::read)
                    .build());
    /**
     * The asset tag; what the runtime reads is one of the segments below. Read from a file, only
     * those segments are kept — the editor's node models are most of the file and nothing reads them.
     */
    public static final ESAssetKind<CompoundTag> BLUEPRINT =
            register(ESAssetKind.builder(BLUEPRINT_ID, CompoundTag.class)
                    .file(ExposedVariables.ASSET_TYPE, ESAssetKinds::runtimeSegments)
                    .build());
    /**
     * The layers a blueprint promises (doc 76): what blueprints implementing it declare, and the ones linked into them
     * fill. Read where a blueprint is built from its editor model (editing it, or the built-in player's made in code on
     * the client); linking never asks for it, it matches the layers themselves.
     */
    public static final ESAssetKind<AnimLayerInterface> ANIM_LAYER_INTERFACE =
            register(ESAssetKind.builder(ANIM_LAYER_INTERFACE_ID, AnimLayerInterface.class)
                    .file(AnimLayerInterfaceCodec.TYPE, AnimLayerInterfaceCodec::read)
                    .clientOnly()
                    .build());

    public static final ESAssetKind<BlendSpace> BLEND_SPACE = register(
            ESAssetKind.builder(BLEND_SPACE_ID, BlendSpace.class).clientOnly().build());
    /** Evaluated only where the keyboard is. */
    public static final ESAssetKind<InputActionDef> INPUT_ACTION =
            register(ESAssetKind.builder(INPUT_ACTION_ID, InputActionDef.class)
                    .clientOnly()
                    .build());

    public static final ESAssetKind<InputContextDef> INPUT_CONTEXT =
            register(ESAssetKind.builder(INPUT_CONTEXT_ID, InputContextDef.class)
                    .clientOnly()
                    .build());
    /** A script's graph model — the asset is the graph. */
    public static final ESAssetKind<CompoundTag> SCRIPT = register(ESAssetKind.builder(SCRIPT_ID, CompoundTag.class)
            .file(ScriptFile.TYPE, data -> data)
            .build());
    /**
     * Advanced by a server itself: its notify windows are where gameplay is decided (doc 24 §4.5). A clip played as a
     * montage ({@link DynamicMontage}) is one too, composed from the clip by whichever side is asked for it.
     */
    public static final ESAssetKind<Montage> MONTAGE = register(ESAssetKind.builder(MONTAGE_ID, Montage.class)
            .file("es_montage", MontageCodec::read)
            .composedOf(CLIP, DynamicMontage::clipOf, (ref, clip) -> {
                DynamicMontage recipe = DynamicMontage.parse(ref);
                return recipe == null ? null : recipe.build(clip.duration());
            })
            .build());
    /** The asset tag; what runs is {@link #COMPILED_MOVE_GRAPH}. */
    public static final ESAssetKind<CompoundTag> MOVE_GRAPH =
            register(ESAssetKind.builder(MOVE_GRAPH_ID, CompoundTag.class)
                    .file("move_graph", data -> data)
                    .build());
    /**
     * A user interface: LDLib2's own {@code UIResource}, not one of ours, since a {@code UITemplate} already is a
     * serialisable element tree with its stylesheets and LDLib2 ships its designer. Drawn only where there is a screen.
     */
    public static final ESAssetKind<UITemplate> UI =
            register(ESAssetKind.builder(UI_ID, UITemplate.class).clientOnly().build());
    /** A KilaGraph-backed EntityStudio shader graph ({@code .es_shader_graph}); client-only. */
    public static final ESAssetKind<CompoundTag> SHADER_GRAPH =
            register(ESAssetKind.builder(SHADER_GRAPH_ID, CompoundTag.class)
                    .file("es_shader_graph", data -> data)
                    .clientOnly()
                    .build());
    /**
     * A gameplay effect (doc 33 §4.3). Its id is the reference that names it, not a field inside it.
     * The server's before anyone's: every attribute it moves is the authority's number.
     */
    public static final ESAssetKind<EffectDef> EFFECT = register(ESAssetKind.builder(EFFECT_ID, EffectDef.class)
            .file(EffectCodec.TYPE, EffectCodec::read)
            .build());
    /** A gameplay ability (doc 33 §4.4): the server decides whether one may run. */
    public static final ESAssetKind<AbilityDef> ABILITY = register(ESAssetKind.builder(ABILITY_ID, AbilityDef.class)
            .file(AbilityCodec.TYPE, AbilityCodec::read)
            .build());
    /** Abilities granted together, each with the input it is bound to — Unreal's {@code UGameplayAbilitySet}. */
    public static final ESAssetKind<AbilitySetDef> ABILITY_SET =
            register(ESAssetKind.builder(ABILITY_SET_ID, AbilitySetDef.class)
                    .file(AbilitySetCodec.TYPE, AbilitySetCodec::read)
                    .build());
    /** A group of attributes (doc 33 §4.2) — the authored route; the other is {@code AttributeSets.register}. */
    public static final ESAssetKind<AttributeSetDef> ATTRIBUTE_SET =
            register(ESAssetKind.builder(ATTRIBUTE_SET_ID, AttributeSetDef.class)
                    .file(AttributeSetCodec.TYPE, AttributeSetCodec::read)
                    .build());
    /**
     * A damage formula's graph (doc 33 §4.3); the asset is the graph, as a script's is, and whoever runs it builds its
     * runner from this tag. Decided by the server and sent, never worked out twice.
     */
    public static final ESAssetKind<CompoundTag> CALCULATION =
            register(ESAssetKind.builder(CALCULATION_ID, CompoundTag.class)
                    .file(CalculationCodec.TYPE, data -> data)
                    .build());
    /**
     * A sense written as a graph (doc 50 §6) — Unreal's {@code UAISense_Blueprint}: the server's, as perception is; a
     * level makes one of it the first time a listener's config names it.
     */
    public static final ESAssetKind<CompoundTag> SENSE = register(ESAssetKind.builder(SENSE_ID, CompoundTag.class)
            .file(SenseCodec.TYPE, data -> data)
            .build());
    /**
     * A state tree as edited (doc 52) — Unreal's {@code UStateTree}'s editor data. The server's, as Unreal's component
     * runs there; what runs is {@link #COMPILED_STATE_TREE}.
     */
    public static final ESAssetKind<CompoundTag> STATE_TREE =
            register(ESAssetKind.builder(STATE_TREE_ID, CompoundTag.class)
                    .file(StateTreeCodec.TYPE, data -> data)
                    .build());
    /**
     * A state tree task, condition, evaluator or consideration written as a graph (doc 52 §4.1) — Unreal's Blueprint
     * StateTree nodes: wherever a tree runs, so on both sides; a compiled tree keeps the payload it was compiled with.
     */
    public static final ESAssetKind<CompoundTag> STATE_TREE_NODE =
            register(ESAssetKind.builder(STATE_TREE_NODE_ID, CompoundTag.class)
                    .file(StateTreeNodeGraphCodec.TYPE, data -> data)
                    .build());
    /**
     * A targeting preset — Unreal's {@code UTargetingPreset}. One object is shared by every search made with it, so
     * nothing may change what it answers.
     */
    public static final ESAssetKind<TargetingPreset> TARGETING_PRESET =
            register(ESAssetKind.builder(TARGETING_PRESET_ID, TargetingPreset.class)
                    .file(TargetingPresetCodec.TYPE, TargetingPresetCodec::read)
                    .build());
    /**
     * A cue notify — what a cue tag looks like (Unreal's data-only GameplayCue notifies). Found by its tag, not by a
     * reference ({@code GameplayCueManager}). Only played where something is drawn, so a server never loads one.
     */
    public static final ESAssetKind<GameplayCueNotifyDef> GAMEPLAY_CUE =
            register(ESAssetKind.builder(GAMEPLAY_CUE_ID, GameplayCueNotifyDef.class)
                    .clientOnly()
                    .file(GameplayCueNotifyCodec.TYPE, GameplayCueNotifyCodec::read)
                    .build());
    /**
     * A combo graph (doc 57 §11): a character's moves and the ways from one to the next, run by the ability that names
     * it. Wherever its ability runs, so on both sides: a player's client predicts the next move, the server decides it.
     */
    public static final ESAssetKind<ComboGraph> COMBO_GRAPH =
            register(ESAssetKind.builder(COMBO_GRAPH_ID, ComboGraph.class)
                    .file(ComboGraphCodec.TYPE, ComboGraphCodec::read)
                    .build());
    /**
     * Rigid bodies and constraints on a skeleton's bones (doc 56 §17.2). Both sides: a server may simulate a knockdown.
     */
    public static final ESAssetKind<PhysicsAsset> PHYSICS_ASSET =
            register(ESAssetKind.builder(PHYSICS_ASSET_ID, PhysicsAsset.class)
                    .file(PhysicsAssetCodec.TYPE, PhysicsAssetCodec::read)
                    .build());
    /**
     * A Control Rig (doc 70): the hierarchy, variables and logic every instance of it starts from. From a rig asset's
     * file, whose graph is compiled as it is read ({@code ControlRigCodec}), or registered in Java
     * ({@code ControlRigs}), which is asked first. Rigs are evaluated where poses are, on the client.
     */
    public static final ESAssetKind<ControlRigDefinition> CONTROL_RIG =
            register(ESAssetKind.builder(CONTROL_RIG_ID, ControlRigDefinition.class)
                    .file(ControlRigCodec.TYPE, ControlRigCodec::read)
                    .build());
    /**
     * Which part of a mesh is cloth, and how it moves (doc 72 §4.1). Only drawn where there is a screen, and it names a
     * mesh, which a server does not load.
     */
    public static final ESAssetKind<ClothAsset> CLOTH = register(ESAssetKind.builder(CLOTH_ID, ClothAsset.class)
            .clientOnly()
            .file(ClothAssetCodec.TYPE, ClothAssetCodec::read)
            .build());
    /** A body's surface and density — wherever its physics asset is. */
    public static final ESAssetKind<PhysicalMaterial> PHYSICAL_MATERIAL =
            register(ESAssetKind.builder(PHYSICAL_MATERIAL_ID, PhysicalMaterial.class)
                    .file(PhysicalMaterialCodec.TYPE, PhysicalMaterialCodec::read)
                    .build());
    /** A cutscene, a finisher, a camera move (doc 69). Both sides: a server keeps its time, a client plays its cameras. */
    public static final ESAssetKind<Sequence> SEQUENCE = register(ESAssetKind.builder(SEQUENCE_ID, Sequence.class)
            .file(SequenceCodec.TYPE, SequenceCodec::read)
            .build());

    // ---- loadable, but named by nothing an author picks ----

    /**
     * A prefab's shared template, by its id's full string ({@code ns:path}). Callers copy it; they
     * never mutate it.
     */
    public static final ESAssetKind<ESObject> PREFAB =
            ESAssetKind.builder(PREFAB_ID, ESObject.class).build();

    /**
     * A scene as it is placed, by its id's full string ({@code ns:path}): its blocks and objects, read once and shared
     * by every placement of it (doc 65 §10.20). Read only.
     */
    public static final ESAssetKind<SceneClip> SCENE =
            ESAssetKind.builder(SCENE_ID, SceneClip.class).build();

    /** A blueprint's compiled pose graph. A server does not run one (doc 16 §4.1). */
    public static final ESAssetKind<CompoundTag> BLUEPRINT_IR = ESAssetKind.builder("blueprint_ir", CompoundTag.class)
            .derivedFrom(
                    BLUEPRINT, (ref, asset) -> asset.get(BLUEPRINT_IR_SEGMENT) instanceof CompoundTag ir ? ir : null)
            .clientOnly()
            .build();
    /** A blueprint's Event Graph, the KilaGraph model its interpreter walks. Client-only like the pose graph. */
    public static final ESAssetKind<CompoundTag> BLUEPRINT_EVENT_GRAPH = ESAssetKind.builder(
                    "blueprint_event_graph", CompoundTag.class)
            .derivedFrom(
                    BLUEPRINT,
                    (ref, asset) -> asset.get(BLUEPRINT_EVENT_SEGMENT) instanceof CompoundTag event ? event : null)
            .clientOnly()
            .build();
    /**
     * What a component may override on a blueprint ({@link ExposedVariables}). A server reads it:
     * which variables replicate is decided there.
     */
    public static final ESAssetKind<ListTag> BLUEPRINT_EXPOSED = ESAssetKind.builder("blueprint_exposed", ListTag.class)
            .derivedFrom(
                    BLUEPRINT,
                    (ref, asset) -> asset.get(ExposedVariables.SEGMENT) instanceof ListTag list ? list : null)
            .build();
    /**
     * A movement graph compiled to programs, one per side shared by every body running it. A server
     * runs it: an authored layered move moves the body, and movement is the server's.
     */
    public static final ESAssetKind<CompiledMoveGraph> COMPILED_MOVE_GRAPH = ESAssetKind.builder(
                    "compiled_move_graph", CompiledMoveGraph.class)
            .derivedFrom(MOVE_GRAPH, MoveGraphAssetCompiler::compile)
            .invalidatedBy(MoveGraphContext::generation)
            .build();
    /**
     * A state tree compiled — Unreal's {@code UStateTree}'s runtime arrays: one per asset instance and side, shared by
     * every body running it ({@code StateTreeAssetCompiler}). It keeps the node graphs it was compiled with until
     * {@code /es reload} ({@link ESAssets#reloadGeneration}); a save of the tree itself still recompiles it at once.
     */
    public static final ESAssetKind<StateTree> COMPILED_STATE_TREE = ESAssetKind.builder(
                    "compiled_state_tree", StateTree.class)
            .derivedFrom(STATE_TREE, StateTreeAssetCompiler::compile)
            .invalidatedBy(ESAssets::reloadGeneration)
            .build();

    private ESAssetKinds() {}

    /**
     * Makes a kind nameable by its id. Registering the same kind again is harmless.
     *
     * @throws IllegalStateException when another kind took the id, or the kind is derived
     */
    public static synchronized <T> ESAssetKind<T> register(ESAssetKind<T> kind) {
        if (kind.isDerived()) {
            throw new IllegalStateException("'" + kind.id() + "' is derived and names nothing of its own");
        }
        ESAssetKind<?> taken = KINDS.putIfAbsent(kind.id(), kind);
        if (taken != null && taken != kind) {
            throw new IllegalStateException("the asset kind '" + kind.id() + "' is registered already");
        }
        if (kind.fileType() != null) {
            PackAssets.registerSuffix("." + kind.fileType() + ".nbt");
        }
        return kind;
    }

    /**
     * The kind registered under the id, or null — an annotation naming a kind nobody registered. {@link #PREFAB} and
     * {@link #SCENE} answer too, though no library lists them: a field or a pin may still point at one
     * ({@code @ESAssetRef}, {@code @ScriptPin(kind = "asset:scene")}).
     */
    @Nullable
    public static synchronized ESAssetKind<?> byId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        return switch (id) {
            case PREFAB_ID -> PREFAB;
            case SCENE_ID -> SCENE;
            default -> KINDS.get(id);
        };
    }

    /** Every registered kind, in registration order. */
    public static synchronized Collection<ESAssetKind<?>> all() {
        return Collections.unmodifiableList(new ArrayList<>(KINDS.values()));
    }

    private static CompoundTag runtimeSegments(CompoundTag data) {
        CompoundTag kept = new CompoundTag();
        for (String segment : new String[] {
            BLUEPRINT_IR_SEGMENT, BLUEPRINT_EVENT_SEGMENT, BLUEPRINT_JAVA_UPDATES_SEGMENT, ExposedVariables.SEGMENT
        }) {
            Tag value = data.get(segment);
            if (value != null) {
                kept.put(segment, value);
            }
        }
        return kept;
    }
}
