package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphDeformer;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the two renderer components share: a mesh reference and an explicit per-slot material
 * assignment. Only "where does the geometry sit, and is it deformed" differs between them, and that
 * is exactly what their drawers supply.
 *
 * <p><b>There is no draw here.</b> A renderer is a fact about an object that both sides know — that
 * it carries geometry, which joint it hangs off, how big it is, which is precisely what a hit query
 * will need — and drawing it is a client-only <i>consequence</i>. So the drawing lives in a separate
 * object ({@code client/prefab/MeshDrawer}), registered against this type, and this class mentions
 * no client type at all. That is what lets a dedicated server load it instead of dropping it, and it
 * is why the split is structural rather than an {@code @OnlyIn} on a method.
 *
 * <p>Materials are the only source of truth for rendering (Unity {@code sharedMaterials}
 * semantics): an unassigned slot renders visibly unassigned rather than silently falling back to
 * whatever the mesh file happened to carry.
 */
public abstract class MeshRendererBase extends ESComponent {

    @Configurable(name = "entitystudio.renderer.mesh")
    @ESAssetRef(ESAssetKinds.MESH_ID)
    private AssetRef mesh = AssetRef.EMPTY;

    /**
     * One reference per material slot, in slot order.
     *
     * <p>Persisted but not configured: the rows are generated from the mesh's slot count rather than
     * from this array, so the inspector builds them itself (see {@link #buildConfigurator}). A
     * generic array editor would offer add/remove buttons for slots that only the mesh can decide.
     */
    @Persisted
    private String[] materials = new String[0];

    /**
     * Morph target weights by name — doc 31 §3.3. Empty for every renderer that has no shapes or
     * drives none of them, which is what keeps the whole feature free for them.
     *
     * <p>By <b>name</b> rather than by the mesh's index order: the weights are set by scripts and by
     * curves, both of which know a name, and a mesh re-exported with its shapes in another order
     * must not silently move an expression onto a different face.
     */
    private final java.util.Map<String, Float> morphWeights = new java.util.LinkedHashMap<>();
    /**
     * The weights an <b>animation curve</b> is driving — doc 31 §3.4, Unreal's
     * {@code ApplyAnimationCurvesToComponent} ({@code AnimInstance.cpp:1755}).
     *
     * <p>⚠️⚠️ <b>Separate, and deliberately not replicated.</b> Every copy of the character runs the
     * same animation, so every copy derives the same numbers — sending them would be per-tick
     * traffic for something the receiver already knows, and two sources of truth for one face. What
     * replicates is {@link #morphWeights}, the ones gameplay <i>decided</i>.
     *
     * <p>A <b>scripted weight of the same name overrides it</b>, as Unreal's {@code SetMorphTarget} overrides the
     * animation's morph curves ({@code SkeletalMeshComponent.h:1774-1776}; its overrides are appended after the
     * animation's, {@code SkeletalMeshComponent.cpp:2016-2023}): a script that sets a face means it, and taking it
     * back — a weight of 0 set to be removed, or Clear Morph Weights — hands the shape back to the curve.
     */
    private final transient java.util.Map<String, Float> curveMorphWeights = new java.util.LinkedHashMap<>();
    /** Bumped on every weight change — what a renderer compares to know its buffer is stale. */
    private transient int morphVersion;

    @Nullable
    private Mesh resolvedMesh;
    private MaterialData[] resolvedMaterials = new MaterialData[0];
    @Nullable
    private String resolvedFor;
    /** False while an assigned material slot has not resolved yet — keeps the retry alive. */
    private boolean materialsResolved;
    private final AssetRetry retry = new AssetRetry();

    /**
     * The mesh this renderer draws, as an asset <b>reference</b>: a serialized {@code IResourcePath}
     * ({@code file(...)}), or a bare display name in a tree written before that was the case.
     */
    public String meshName() {
        return mesh.ref();
    }

    /** One reference per material slot, in slot order. Unassigned slots are empty strings. */
    public String[] materials() {
        return materials.clone();
    }

    // ------------------------------------------------------------------ morph targets (doc 31)

    /**
     * Sets how far this renderer is deformed towards a named morph target — Unreal's
     * {@code SetMorphTarget}.
     *
     * <p>⚠️ The name is not checked against the mesh. The mesh may not have resolved yet (the
     * component is written before its asset arrives), and a name that belongs to a mesh this
     * renderer is about to be pointed at is an ordinary thing for a script to set.
     *
     * <p>From a script it reaches every renderer of the target — a character whose head and body are two
     * meshes takes one call. It overrides an animation curve of the same name, as Unreal's does.
     *
     * @param morph             the morph target's name — Unreal's {@code MorphTargetName}; empty sets nothing
     * @param weight            how far, 0 to 1
     * @param removeZeroWeight  a weight of 0 takes the override away, handing the shape back to any curve that drives
     *                          it — Unreal's {@code bRemoveZeroWeight}; off, it holds the shape at 0 over the curve
     * @implNote Unreal's: {@code SkeletalMeshComponent.cpp:4011-4035}. A weight of zero is <b>removed</b> rather than
     * stored, unless asked to be kept: the map is what the renderer walks to decide whether to take the morph path at
     * all, and a table of zeroes would keep an entity on the per-entity buffer path for ever after one expression had
     * faded out.
     */
    @ScriptCallable(name = "setMorphWeight", each = true, category = "es_morph")
    public void setMorphWeight(String morph, float weight, @ScriptPin(defaultValue = "true") boolean removeZeroWeight) {
        if (morph == null || morph.isEmpty()) {
            return;
        }
        boolean remove = removeZeroWeight && Math.abs(weight) <= MorphDeformer.WEIGHT_EPS;
        Float previous = remove ? morphWeights.remove(morph) : morphWeights.put(morph, weight);
        boolean changed = remove ? previous != null : previous == null || previous != weight;
        if (changed) {
            morphVersion++;
            markStateDirty();
        }
    }

    /** {@link #setMorphWeight(String, float, boolean)} with a weight of 0 taking the override away, as Unreal's default. */
    public void setMorphWeight(String morph, float weight) {
        setMorphWeight(morph, weight, true);
    }

    /**
     * Sets a weight an animation curve is driving — not replicated, not saved, and drawn only where no scripted
     * weight of the same name overrides it (see {@link #curveMorphWeights}).
     */
    public void setCurveMorphWeight(String name, float weight) {
        if (name == null || name.isEmpty()) {
            return;
        }
        Float previous = Math.abs(weight) <= MorphDeformer.WEIGHT_EPS
                ? curveMorphWeights.remove(name)
                : curveMorphWeights.put(name, weight);
        boolean changed = Math.abs(weight) <= MorphDeformer.WEIGHT_EPS
                ? previous != null
                : previous == null || previous != weight;
        if (changed) {
            morphVersion++;
        }
    }

    /** Forgets every curve-driven weight — what "nothing is animating this face any more" means. */
    public void clearCurveMorphWeights() {
        if (curveMorphWeights.isEmpty()) {
            return;
        }
        curveMorphWeights.clear();
        morphVersion++;
    }

    /** Whether an animation curve is driving this name right now. */
    public boolean isCurveDriven(String name) {
        return curveMorphWeights.containsKey(name);
    }

    /**
     * The weight drawn for that name: what {@link #setMorphWeight} left, overriding any curve; else the curve's while
     * one is driving it; else 0.
     */
    public float morphWeight(String name) {
        Float weight = morphWeights.get(name);
        if (weight != null) {
            return weight;
        }
        Float curve = curveMorphWeights.get(name);
        return curve == null ? 0f : curve;
    }

    /** Whether a weight is in force for that name, scripted or curve-driven. */
    public boolean hasMorphWeight(String name) {
        return curveMorphWeights.containsKey(name) || morphWeights.containsKey(name);
    }

    /**
     * The weight Set Morph Weight left on a named morph target — Unreal's {@code GetMorphTarget}, which reads only
     * what was set, never an animation curve ({@code SkeletalMeshComponent.cpp:4042-4054}). Asked of the whole body
     * the way Set Morph Weight reaches it: the first renderer at or below that has one set for the name answers.
     *
     * @param body  a renderer, or an object whose renderers to ask
     * @param morph the morph target's name
     * @return the weight; 0 when nothing there has one set
     */
    @ScriptCallable(name = "getMorphWeight", pure = true, category = "es_morph")
    public static float morphWeightOf(@ScriptPin(defaultToSelf = true) @Nullable ESTarget body, String morph) {
        if (body == null || morph == null || morph.isEmpty()) {
            return 0f;
        }
        if (body instanceof MeshRendererBase renderer) {
            return renderer.scriptedMorphWeight(morph);
        }
        ESObject object = body.targetObject();
        MeshRendererBase found = object == null ? null
                : object.getComponentInChildren(MeshRendererBase.class, renderer -> renderer.hasScriptedMorphWeight(morph));
        return found == null ? 0f : found.scriptedMorphWeight(morph);
    }

    /** What a script set, whatever a curve is doing — what Get Morph Weight answers. */
    public float scriptedMorphWeight(String name) {
        Float weight = morphWeights.get(name);
        return weight == null ? 0f : weight;
    }

    /** Whether a script has set a weight for that name — a kept 0 included. */
    public boolean hasScriptedMorphWeight(String name) {
        return morphWeights.containsKey(name);
    }

    /** Every name with a weight in force, scripted or curve-driven. Never null, usually empty. */
    public java.util.Set<String> morphTargetsInUse() {
        if (curveMorphWeights.isEmpty()) {
            return java.util.Collections.unmodifiableSet(morphWeights.keySet());
        }
        java.util.Set<String> all = new java.util.LinkedHashSet<>(morphWeights.keySet());
        all.addAll(curveMorphWeights.keySet());
        return java.util.Collections.unmodifiableSet(all);
    }

    /**
     * Forgets every scripted weight — what "back to the neutral face" means — and with them every override: curves
     * drive what they drive again. Unreal's {@code ClearMorphTargets}.
     */
    @ScriptCallable(each = true, category = "es_morph")
    public void clearMorphWeights() {
        if (morphWeights.isEmpty()) {
            return;
        }
        morphWeights.clear();
        morphVersion++;
        markStateDirty();
    }

    /**
     * A number that changes whenever the weights do — a renderer keeps the one its vertex buffer was
     * built from and re-deforms when they differ (doc 31 §3.3). Not the weights themselves, because
     * "have these changed" is asked every frame per submesh and comparing a map would be the cost
     * the buffer exists to avoid.
     */
    public int morphVersion() {
        return morphVersion;
    }

    /**
     * This submesh's weights in <b>its own target order</b>, or null when none of them are set —
     * the form {@link MorphDeformer} takes, and the null is the signal to draw the shared mesh.
     */
    @Nullable
    public float[] morphWeightsFor(SubMesh submesh) {
        if ((morphWeights.isEmpty() && curveMorphWeights.isEmpty()) || submesh.morphTargetCount() == 0) {
            return null;
        }
        float[] weights = null;
        for (int i = 0; i < submesh.morphTargetCount(); i++) {
            float weight = morphWeight(submesh.morphTarget(i).name());
            if (Math.abs(weight) <= MorphDeformer.WEIGHT_EPS) {
                continue;
            }
            if (weights == null) {
                weights = new float[submesh.morphTargetCount()];
            }
            weights[i] = weight;
        }
        return weights;
    }

    /** A count and then name/weight pairs — the whole table, because it is a handful of floats. */
    private void writeMorphs(com.lowdragmc.entitystudio.core.state.ESStateOut out) {
        out.varInt(morphWeights.size());
        for (var entry : morphWeights.entrySet()) {
            out.utf(entry.getKey());
            out.f32(entry.getValue());
        }
    }

    private void readMorphs(com.lowdragmc.entitystudio.core.state.ESStateIn in) {
        morphWeights.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            // a 0 kept here is an override holding the shape at 0 over a curve, and comes back as one
            morphWeights.put(in.utf(), in.f32());
        }
        morphVersion++;
    }

    /**
     * The weights replicate and persist — doc 31 §3.3. A script setting an expression on the server
     * has to show on every client, and a world that forgets it reloads a character mid-blink.
     */
    @Override
    protected void defineState(com.lowdragmc.entitystudio.core.state.ESStateSchema
                                       .Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(MeshRendererBase.class)
                .custom("morphs", com.lowdragmc.entitystudio.core.state.ESStateField.NET
                                | com.lowdragmc.entitystudio.core.state.ESStateField.SAVE,
                        MeshRendererBase::writeMorphs, MeshRendererBase::readMorphs);
    }

    public void setMeshName(String meshName) {
        setMesh(AssetRef.of(meshName));
    }

    @ConfigSetter(field = "mesh")
    public void setMesh(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(this.mesh)) {
            return;
        }
        this.mesh = next;
        invalidate();
        // the material rows are one per slot of THIS mesh, so the inspector has to be rebuilt.
        // It lives here rather than in the row's callback because the row is generated from the
        // annotation now, and every write path has the same consequence.
        InspectorRefresh.request();
    }

    /**
     * @param materials nulls are normalised to {@code ""} on the way in, so no slot is ever null.
     *                  An unassigned slot has to stay in the array — slot index is positional — and
     *                  LDLib2's array accessor writes a null element as the literal string
     *                  {@code "null"}, which would come back as an asset reference by that name.
     */
    @ConfigSetter(field = "materials")
    public void setMaterials(String[] materials) {
        this.materials = new String[materials.length];
        for (int i = 0; i < materials.length; i++) {
            this.materials[i] = materials[i] == null ? "" : materials[i];
        }
        invalidate();
    }

    /**
     * The resolved mesh, or null while the reference does not resolve.
     *
     * <p>Resolves on demand rather than reporting whatever the last update left behind. The
     * inspector and {@code rebindByName} both ask for the mesh outside of a draw, and a component
     * that has not been drawn yet would otherwise answer null — no material rows, no joint names to
     * bind against.
     */
    @Nullable
    public Mesh mesh() {
        resolve();
        return resolvedMesh;
    }

    // No per-frame hook. Resolution is lazy and every consumer goes through mesh() — the drawer,
    // the inspector, rebindByName. An updateFrame that only called resolve() did nothing a caller
    // did not already do, and it put a frame-shaped method on a class the server loads.

    /**
     * The material for one submesh slot, or null when the slot is unassigned or unresolved — with what
     * {@link #setScalarParameterValueOnMaterials} and its two siblings set on top.
     *
     * <p>Public because the drawer is a separate object in another package — which is the point:
     * the component holds what a material assignment <i>is</i>, and drawing reads it.
     */
    @Nullable
    public MaterialData materialForSlot(int slot) {
        MaterialData shared = slot >= 0 && slot < resolvedMaterials.length ? resolvedMaterials[slot] : null;
        return shared == null || materialParameters.isEmpty() ? shared : dynamicMaterial(slot, shared);
    }

    // ------------------------------------------------------------------ material parameters

    /** One value set on the materials: a scalar, or Unreal's four-channel vector. */
    private record MaterialParameterValue(boolean scalar, float[] values) {
    }

    /**
     * What this renderer sets on its materials, by parameter name — Unreal's dynamic material instance values,
     * which belong to the component and to no material asset: not saved, not sent, gone with the component.
     */
    private final transient Map<String, MaterialParameterValue> materialParameters = new LinkedHashMap<>();
    private transient int materialParameterVersion;
    private transient MaterialData[] dynamicShared = new MaterialData[0];
    private transient MaterialData[] dynamicMaterials = new MaterialData[0];
    private transient int[] dynamicVersions = new int[0];

    /**
     * <b>Every scalar parameter of that name, on every material this renderer draws with</b> — Unreal's
     * {@code SetScalarParameterValueOnMaterials}: this renderer's alone, the material assets untouched. A
     * material whose shader has no float parameter of the name is left as it is.
     *
     * @param parameterName  the parameter's name in the shader
     * @param parameterValue its value
     * @implNote Unreal's: {@code MeshComponent.h:210}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setScalarParameterValueOnMaterials(String parameterName, float parameterValue) {
        setMaterialParameter(parameterName, new MaterialParameterValue(true, new float[]{parameterValue}));
    }

    /**
     * Unreal's {@code SetVectorParameterValueOnMaterials}: every vector parameter of that name, the vector as
     * a colour with full alpha — Unreal's vector parameters are four channels and it converts the same way.
     *
     * @param parameterName  the parameter's name in the shader
     * @param parameterValue its value, alpha 1
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setVectorParameterValueOnMaterials(String parameterName, Vector3f parameterValue) {
        setMaterialParameter(parameterName, new MaterialParameterValue(false,
                new float[]{parameterValue.x, parameterValue.y, parameterValue.z, 1f}));
    }

    /**
     * Unreal's {@code SetColorParameterValueOnMaterials}: every vector parameter of that name — a tint, say.
     *
     * @param parameterName  the parameter's name in the shader
     * @param parameterValue the colour, 0..1 per channel
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setColorParameterValueOnMaterials(String parameterName, Vector4f parameterValue) {
        setMaterialParameter(parameterName, new MaterialParameterValue(false,
                new float[]{parameterValue.x, parameterValue.y, parameterValue.z, parameterValue.w}));
    }

    private void setMaterialParameter(String name, MaterialParameterValue value) {
        if (name == null || name.isEmpty()) {
            return;
        }
        materialParameters.put(name, value);
        materialParameterVersion++;
    }

    /** One slot's material with this renderer's values on it, made again only when either changed. */
    private MaterialData dynamicMaterial(int slot, MaterialData shared) {
        if (dynamicMaterials.length != resolvedMaterials.length) {
            dynamicShared = new MaterialData[resolvedMaterials.length];
            dynamicMaterials = new MaterialData[resolvedMaterials.length];
            dynamicVersions = new int[resolvedMaterials.length];
        }
        if (dynamicShared[slot] == shared && dynamicVersions[slot] == materialParameterVersion
                && dynamicMaterials[slot] != null) {
            return dynamicMaterials[slot];
        }
        MaterialData dynamic = shared;
        for (var entry : materialParameters.entrySet()) {
            var declared = shared.shader().param(entry.getKey());
            var value = declared == null ? null : valueFor(declared.type(), entry.getValue());
            if (value != null) {
                dynamic = dynamic.withParam(entry.getKey(), value);
            }
        }
        dynamicShared[slot] = shared;
        dynamicMaterials[slot] = dynamic;
        dynamicVersions[slot] = materialParameterVersion;
        return dynamic;
    }

    /** The value as the shader's parameter holds it; null where a scalar meets a vector or the other way round. */
    @Nullable
    private static MaterialValue valueFor(MaterialParamType type, MaterialParameterValue value) {
        float[] v = value.values();
        return switch (type) {
            case FLOAT -> value.scalar() ? MaterialValue.scalar(v[0]) : null;
            case VEC3 -> value.scalar() ? null : MaterialValue.vec3(v[0], v[1], v[2]);
            case VEC4 -> value.scalar() ? null : MaterialValue.vec4(v[0], v[1], v[2], v[3]);
            case COLOR -> value.scalar() ? null : MaterialValue.color(v[0], v[1], v[2], v[3]);
            default -> null;
        };
    }

    /**
     * Whether this renderer's deformed vertices should be cached in a buffer — the author's answer,
     * or {@link DeformCacheUsage#AUTO} to let the renderer decide.
     *
     * <p>Always {@code AUTO} here and overridden by the skinned renderer, because rigid geometry is
     * not deformed by anything: offering the choice on a static mesh would be a row that means
     * nothing, saved into every prefab that has one.
     */
    public DeformCacheUsage deformCacheUsage() {
        return DeformCacheUsage.AUTO;
    }

    /**
     * Whether this renderer may join an instanced batch, and whether its triangles are depth-sorted.
     *
     * <p>Both are settings of {@link MeshRendererComponent} — the rigid renderer is the one with
     * translucent props that overlap themselves, and a sorted draw cannot be a shared one. Declared
     * here so the drawer asks one question of every renderer instead of testing its type.
     */
    public boolean allowsInstancing() {
        return true;
    }

    public MeshSortMode sortMode() {
        return MeshSortMode.NONE;
    }

    /** Drops the resolved mesh/material references; the next update re-resolves. */
    public void invalidate() {
        resolvedFor = null;
        materialsResolved = false;
        retry.reset();
    }

    protected void resolve() {
        boolean same = mesh.ref().equals(resolvedFor);
        // materialsResolved, not just "the mesh resolved": the library indexes providers on its own
        // schedule, so a material can still be missing on the pass that first finds the mesh — and
        // latching it to null there means an unassigned-looking slot that never repairs itself
        if (same && ((resolvedMesh != null && materialsResolved) || mesh.isEmpty())) {
            return;
        }
        if (same && retry.waiting()) {
            return;   // unresolved: retry, but not on every call
        }
        resolvedFor = mesh.ref();
        resolvedMesh = assets().get(ESAssetKinds.MESH, mesh.ref());
        if (resolvedMesh == null) {
            retry.failed();
            resolvedMaterials = new MaterialData[0];
            return;
        }
        // the materials array tracks the mesh's slot count (padding with unassigned, keeping edits)
        if (materials.length != resolvedMesh.materialSlotCount()) {
            String[] resized = new String[resolvedMesh.materialSlotCount()];
            Arrays.fill(resized, "");
            System.arraycopy(materials, 0, resized, 0, Math.min(materials.length, resized.length));
            materials = resized;
        }
        resolvedMaterials = new MaterialData[materials.length];
        materialsResolved = true;
        for (int slot = 0; slot < materials.length; slot++) {
            if (materials[slot] != null && !materials[slot].isEmpty()) {
                resolvedMaterials[slot] = assets().get(ESAssetKinds.MATERIAL, materials[slot]);
                if (resolvedMaterials[slot] == null) {
                    materialsResolved = false;
                }
            }
        }
        if (materialsResolved) {
            retry.resolved();
        } else {
            retry.failed();
        }
    }


    // ---- inspector / serialization ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // the mesh row comes from @Configurable. This call is why: the base class never made it,
        // so every annotated field on this hierarchy went unrendered.
        super.buildConfigurator(father);
        resolve();   // size the materials array to the current mesh's slots
        for (int slot = 0; slot < materials.length; slot++) {
            int s = slot;
            father.addConfigurators(InspectorFields.assetRef("Material " + s,
                    ESAssetKinds.MATERIAL,
                    () -> s < materials.length ? materials[s] : "",
                    name -> {
                        if (s < materials.length) {
                            materials[s] = name == null ? "" : name;
                            invalidate();
                        }
                    }));
        }
        addMorphRows(father);
    }

    /**
     * One row per morph target the resolved mesh carries — doc 31 §3.5.
     *
     * <p>⚠️ Built from the <b>mesh's</b> shapes rather than from the weight table, for the same
     * reason the material rows are built from its slots: the mesh decides what exists, and a row per
     * stored weight would show nothing at all on the neutral face an author wants to start posing.
     *
     * <p>⚠️ A shape an animation curve is driving is marked as such, and shows what is drawn: the curve's, until a
     * value set here overrides it (Unreal's {@code SetMorphTarget}); dragging it back to 0 hands it to the curve.
     */
    private void addMorphRows(ConfiguratorGroup father) {
        Mesh resolved = mesh();
        if (resolved == null) {
            return;
        }
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        for (int s = 0; s < resolved.submeshCount(); s++) {
            SubMesh submesh = resolved.submesh(s);
            for (int t = 0; t < submesh.morphTargetCount(); t++) {
                names.add(submesh.morphTarget(t).name());
            }
        }
        for (String name : names) {
            var row = new com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator(
                    name, () -> morphWeight(name), value -> setMorphWeight(name, value.floatValue()),
                    0f, false);
            row.setRange(0f, 1f);
            if (isCurveDriven(name)) {
                row.setTips(net.minecraft.network.chat.Component
                        .translatable("entitystudio.renderer.morph.curve_driven"));
            }
            father.addConfigurator(row);
        }
    }

    /**
     * Changing the mesh reference re-sizes {@link #materials}, so the inspector has to be rebuilt
     * with the new slot count — the rows are derived, not stored.
     */
    @Override
    public void afterDeserialize() {
        invalidate();
    }
}
