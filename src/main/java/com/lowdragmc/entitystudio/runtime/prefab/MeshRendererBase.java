package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.material.TextureSource;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphDeformer;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector4f;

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
public abstract class MeshRendererBase extends ESComponent implements BoundedRenderer {

    @Configurable(name = "entitystudio.renderer.mesh")
    @ESAssetRef(ESAssetKinds.MESH_ID)
    private AssetRef mesh = AssetRef.EMPTY;

    @Configurable(name = "es.bounds", tips = "es.bounds.tips", subConfigurable = true)
    private final BoundsSettings bounds = new BoundsSettings();

    @Override
    public BoundsSettings boundsSettings() {
        return bounds;
    }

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
     * Materials drawn <b>over</b> every section, after its own — Unreal's {@code OverlayMaterial}
     * ({@code MeshComponent.h:41}): the same geometry again, casting no shadow (design doc 48 §5.5).
     * ⚠️ A list where Unreal has one: an enchantment glint and a hit flash can both be on (doc 48 §4
     * ruling ②). Rows built by {@link #buildConfigurator}, below the slots.
     */
    @Persisted
    private List<String> overlayMaterials = new ArrayList<>();

    /**
     * Overlays for one slot, which replace {@link #overlayMaterials} for that slot's sections when
     * there are any — Unreal's {@code MaterialSlotsOverlayMaterial} ({@code MeshComponent.h:65-72}).
     * Tracks the mesh's slot count as {@link #materials} does.
     */
    @Persisted
    private List<SlotOverlays> slotOverlays = new ArrayList<>();

    /**
     * How far from the camera overlays are still drawn; 0 for always — Unreal's
     * {@code OverlayMaterialMaxDrawDistance} ({@code MeshComponent.h:47}).
     */
    @Persisted
    private float overlayMaxDrawDistance;

    /**
     * One slot's overlays — material references, in drawing order. Immutable, and persisted through its
     * own accessor ({@code ESAccessors}): LDLib2 composes a {@code List<X>} out of X's accessor, which a
     * plain class only has where the mod scan ran.
     */
    public record SlotOverlays(List<String> materials) {

        public static final Codec<SlotOverlays> CODEC =
                Codec.STRING.listOf().xmap(SlotOverlays::new, SlotOverlays::materials);

        public SlotOverlays {
            materials = materials == null ? List.of() : List.copyOf(materials);
        }
    }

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

    private Material[] resolvedMaterials = new Material[0];
    private List<Material> resolvedOverlays = List.of();
    private List<List<Material>> resolvedSlotOverlays = List.of();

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
        MeshRendererBase found = object == null
                ? null
                : object.getComponentInChildren(
                        MeshRendererBase.class, renderer -> renderer.hasScriptedMorphWeight(morph));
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
    protected void defineState(com.lowdragmc.entitystudio.core.state.ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(MeshRendererBase.class)
                .custom(
                        "morphs",
                        com.lowdragmc.entitystudio.core.state.ESStateField.NET
                                | com.lowdragmc.entitystudio.core.state.ESStateField.SAVE,
                        MeshRendererBase::writeMorphs,
                        MeshRendererBase::readMorphs);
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
     * The material assigned to one submesh slot, as the asset says it — any kind of material
     * (doc 48 §5.2) — or null when the slot is unassigned or unresolved. What it draws, and what this
     * renderer's parameter values do to that, is the drawer's question: see {@link #withParameterValues}.
     *
     * <p>Public because the drawer is a separate object in another package — which is the point:
     * the component holds what a material assignment <i>is</i>, and drawing reads it.
     */
    @Nullable
    public Material materialForSlot(int slot) {
        resolve();
        return slot >= 0 && slot < resolvedMaterials.length ? resolvedMaterials[slot] : null;
    }

    /**
     * What is drawn over a slot's sections after its own material: the slot's own overlays when it has
     * any, else this renderer's — Unreal's resolution order ({@code MeshComponent.cpp:342-356}).
     * Never null; unresolved references are left out.
     */
    public List<Material> overlaysForSlot(int slot) {
        resolve();
        List<Material> own =
                slot >= 0 && slot < resolvedSlotOverlays.size() ? resolvedSlotOverlays.get(slot) : List.of();
        return own.isEmpty() ? resolvedOverlays : own;
    }

    // ------------------------------------------------------------------ material parameters

    /** One value set on the materials: a scalar, Unreal's four-channel vector, or a texture. */
    private record MaterialParameterValue(
            String name, boolean scalar, float[] values, @Nullable TextureBinding texture) {

        /** Which of the three it is — a name holds one value of each, as a dynamic material instance keeps three lists. */
        int kind() {
            return texture != null ? 2 : scalar ? 0 : 1;
        }
    }

    /**
     * What this renderer sets on its materials, by parameter name and kind — Unreal's dynamic material instance
     * values, which belong to the component and to no material asset: not saved, not sent, gone with the
     * component. ⚠️ By kind as well as name, as Unreal's {@code ScalarParameterValues} / {@code VectorParameterValues}
     * / {@code TextureParameterValues} are three lists: a scalar set under a name must not erase a texture set
     * under the same name — two materials may well use the name for different things.
     */
    private final transient Map<String, MaterialParameterValue> materialParameters = new LinkedHashMap<>();

    private transient int materialParameterVersion;
    /** Each pass material with this renderer's values on it, by the material's identity, for the current version. */
    private final transient Map<MaterialData, MaterialData> dynamicMaterials = new IdentityHashMap<>();

    private transient int dynamicVersion = -1;

    /**
     * A pass's material with what {@link #setScalarParameterValueOnMaterials} and its siblings set on
     * top — made again only when the values changed. A pass that is the slot's own material, an
     * overlay's, or one an {@code es:equipped_armor} material made for this draw all get the same
     * values, as Unreal's {@code SetScalarParameterValueOnMaterials} reaches every material the component
     * draws with, its overlays included.
     */
    public MaterialData withParameterValues(MaterialData pass) {
        if (materialParameters.isEmpty()) {
            return pass;
        }
        if (dynamicVersion != materialParameterVersion) {
            dynamicMaterials.clear();
            dynamicVersion = materialParameterVersion;
        }
        MaterialData known = dynamicMaterials.get(pass);
        if (known != null) {
            return known;
        }
        MaterialData dynamic = pass;
        for (MaterialParameterValue set : materialParameters.values()) {
            var declared = pass.shader().param(set.name());
            var value = declared == null ? null : valueFor(declared.type(), set);
            if (value != null) {
                dynamic = dynamic.withParam(set.name(), value);
            }
        }
        // a provider makes few distinct materials (one per armor layer it meets), but bound it anyway
        if (dynamicMaterials.size() > 256) {
            dynamicMaterials.clear();
        }
        dynamicMaterials.put(pass, dynamic);
        return dynamic;
    }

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
        setMaterialParameter(new MaterialParameterValue(parameterName, true, new float[] {parameterValue}, null));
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
        setMaterialParameter(new MaterialParameterValue(
                parameterName, false, new float[] {parameterValue.x, parameterValue.y, parameterValue.z, 1f}, null));
    }

    /**
     * Unreal's {@code SetColorParameterValueOnMaterials}: every vector parameter of that name — a tint, say.
     *
     * @param parameterName  the parameter's name in the shader
     * @param parameterValue the colour, red green blue alpha in x y z w; past 1 brighter than white
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setColorParameterValueOnMaterials(
            String parameterName, @ScriptPin(kind = "color") Vector4f parameterValue) {
        setMaterialParameter(new MaterialParameterValue(
                parameterName,
                false,
                new float[] {parameterValue.x, parameterValue.y, parameterValue.z, parameterValue.w},
                null));
    }

    /**
     * Every texture parameter of that name, on every material this renderer draws with — this renderer's
     * alone. ⚠️ Unreal's mesh component has no texture variant: a texture is set on a dynamic material
     * instance ({@code UMaterialInstanceDynamic::SetTextureParameterValue}). We have no instance object to
     * hand out, so this is that call reaching every material, as its scalar and vector siblings do (doc 48 §7).
     *
     * @param parameterName the parameter's name in the shader
     * @param texture       what it samples — a texture file by name, or any {@link TextureSource}
     */
    public void setTextureParameterValueOnMaterials(String parameterName, TextureBinding texture) {
        setMaterialParameter(new MaterialParameterValue(
                parameterName, false, new float[0], texture == null ? TextureBinding.NONE : texture));
    }

    /**
     * Every texture parameter of that name, on every material this renderer draws with — the texture
     * named the way an author can type it: {@code namespace:path.png} for a texture a resource pack
     * supplies, or the name of a texture an import wrote. The script face of
     * {@link #setTextureParameterValueOnMaterials(String, TextureBinding)}.
     *
     * @param parameterName the parameter's name in the shader
     * @param texture       {@code minecraft:textures/block/stone.png}, or an imported texture's name
     */
    @ScriptCallable(name = "setTextureParameterValueOnMaterials", each = true, category = "es_material")
    public void setTextureParameterValueOnMaterials(String parameterName, String texture) {
        setTextureParameterValueOnMaterials(parameterName, textureFromText(texture));
    }

    /** A resource-pack texture for {@code namespace:path.png}, otherwise an imported texture by name. */
    static TextureBinding textureFromText(@Nullable String texture) {
        if (texture == null || texture.isBlank()) {
            return TextureBinding.NONE;
        }
        String text = texture.trim();
        ResourceLocation location = text.endsWith(".png") && text.indexOf(':') > 0 && !text.contains("(")
                ? ResourceLocation.tryParse(text)
                : null;
        return location != null ? TextureBinding.of(new GameTextureSource(location)) : TextureBinding.named(text);
    }

    private void setMaterialParameter(MaterialParameterValue value) {
        if (value.name() == null || value.name().isEmpty()) {
            return;
        }
        materialParameters.put(value.kind() + ":" + value.name(), value);
        materialParameterVersion++;
    }

    /** The value as the shader's parameter holds it; null where the kinds do not meet. */
    @Nullable
    private static MaterialValue valueFor(MaterialParamType type, MaterialParameterValue value) {
        if (value.texture() != null) {
            return type == MaterialParamType.TEXTURE ? MaterialValue.texture(value.texture()) : null;
        }
        float[] v = value.values();
        return switch (type) {
            case FLOAT -> value.scalar() ? MaterialValue.scalar(v[0]) : null;
            case VEC3 -> value.scalar() ? null : MaterialValue.vec3(v[0], v[1], v[2]);
            case VEC4 -> value.scalar() ? null : MaterialValue.vec4(v[0], v[1], v[2], v[3]);
            case COLOR -> value.scalar() ? null : MaterialValue.color(v[0], v[1], v[2], v[3]);
            default -> null;
        };
    }

    // ------------------------------------------------------------------ overlays (doc 48 §5.5)

    /**
     * The first overlay — Unreal's {@code GetOverlayMaterial} ({@code MeshComponent.h:52}), for a list.
     *
     * @param getMaterialSlot read the slot's own overlays rather than this renderer's
     * @param slotIndex       which slot, when {@code getMaterialSlot}
     * @return the material's reference, or empty for none
     */
    @ScriptCallable(pure = true, category = "es_material")
    public String getOverlayMaterial(boolean getMaterialSlot, int slotIndex) {
        for (String ref : overlayRefs(getMaterialSlot, slotIndex)) {
            if (!ref.isEmpty()) {
                return ref;
            }
        }
        return "";
    }

    /**
     * The overlays — this renderer's, or one slot's.
     *
     * @param getMaterialSlot read the slot's own overlays rather than this renderer's
     * @param slotIndex       which slot, when {@code getMaterialSlot}
     */
    @ScriptCallable(pure = true, category = "es_material")
    public List<String> getOverlayMaterials(boolean getMaterialSlot, int slotIndex) {
        return List.copyOf(overlayRefs(getMaterialSlot, slotIndex));
    }

    /**
     * Sets the overlay to that one material, or clears the overlays for an empty one — Unreal's
     * {@code SetOverlayMaterial} ({@code MeshComponent.h:56}). Like Unreal's at runtime, a change on this
     * renderer only: not sent to the other side.
     *
     * @param newOverlayMaterial the material, or empty for none
     * @param setMaterialSlot    set one slot's overlays rather than this renderer's
     * @param slotIndex          which slot, when {@code setMaterialSlot}
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setOverlayMaterial(
            @ScriptPin(kind = "asset:" + ESAssetKinds.MATERIAL_ID) String newOverlayMaterial,
            boolean setMaterialSlot,
            int slotIndex) {
        setOverlayMaterials(
                newOverlayMaterial == null || newOverlayMaterial.isEmpty() ? List.of() : List.of(newOverlayMaterial),
                setMaterialSlot,
                slotIndex);
    }

    /**
     * Sets the whole list of overlays, drawn in order over the sections' own materials. An empty entry is
     * kept and draws nothing — it is the row an author has added and not filled in yet.
     *
     * <p>A slot this renderer's mesh does not have is ignored, as Unreal grows its per-slot list only up to
     * the mesh's material count ({@code MeshComponent.cpp:359-397}).
     *
     * @param newOverlayMaterials the materials, in the order they are drawn
     * @param setMaterialSlot     set one slot's overlays rather than this renderer's
     * @param slotIndex           which slot, when {@code setMaterialSlot}
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setOverlayMaterials(List<String> newOverlayMaterials, boolean setMaterialSlot, int slotIndex) {
        List<String> next = new ArrayList<>();
        for (String ref : newOverlayMaterials == null ? List.<String>of() : newOverlayMaterials) {
            next.add(ref == null ? "" : ref);
        }
        if (!setMaterialSlot) {
            overlayMaterials = next;
        } else if (slotIndex >= 0 && slotIndex < materials.length) {
            while (slotOverlays.size() <= slotIndex) {
                slotOverlays.add(new SlotOverlays(List.of()));
            }
            slotOverlays.set(slotIndex, new SlotOverlays(next));
        } else {
            return;
        }
        invalidate();
    }

    /** How far from the camera overlays are still drawn; 0 for always — Unreal's {@code GetOverlayMaterialMaxDrawDistance}. */
    @ScriptCallable(pure = true, category = "es_material")
    public float getOverlayMaterialMaxDrawDistance() {
        return overlayMaxDrawDistance;
    }

    /**
     * Sets how far from the camera overlays are still drawn — Unreal's
     * {@code SetOverlayMaterialMaxDrawDistance} ({@code MeshComponent.h:64}).
     *
     * @param maxDrawDistance blocks from the camera, 0 for always
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setOverlayMaterialMaxDrawDistance(float maxDrawDistance) {
        overlayMaxDrawDistance = Math.max(0f, maxDrawDistance);
    }

    private List<String> overlayRefs(boolean slot, int slotIndex) {
        if (!slot) {
            return overlayMaterials;
        }
        return slotIndex >= 0 && slotIndex < slotOverlays.size()
                ? slotOverlays.get(slotIndex).materials()
                : List.of();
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
            return; // unresolved: retry, but not on every call
        }
        resolvedFor = mesh.ref();
        resolvedMesh = assets().get(ESAssetKinds.MESH, mesh.ref());
        if (resolvedMesh == null) {
            retry.failed();
            resolvedMaterials = new Material[0];
            resolvedOverlays = List.of();
            resolvedSlotOverlays = List.of();
            return;
        }
        // the materials array tracks the mesh's slot count (padding with unassigned, keeping edits)
        if (materials.length != resolvedMesh.materialSlotCount()) {
            String[] resized = new String[resolvedMesh.materialSlotCount()];
            Arrays.fill(resized, "");
            System.arraycopy(materials, 0, resized, 0, Math.min(materials.length, resized.length));
            materials = resized;
            // and the per-slot overlays with them: a slot the new mesh does not have keeps nothing
            while (slotOverlays.size() > materials.length) {
                slotOverlays.removeLast();
            }
        }
        resolvedMaterials = new Material[materials.length];
        materialsResolved = true;
        for (int slot = 0; slot < materials.length; slot++) {
            if (materials[slot] != null && !materials[slot].isEmpty()) {
                resolvedMaterials[slot] = assets().get(ESAssetKinds.MATERIAL, materials[slot]);
                if (resolvedMaterials[slot] == null) {
                    materialsResolved = false;
                }
            }
        }
        resolvedOverlays = resolveAll(overlayMaterials);
        List<List<Material>> perSlot = new ArrayList<>();
        for (int slot = 0; slot < materials.length; slot++) {
            perSlot.add(
                    slot < slotOverlays.size()
                            ? resolveAll(slotOverlays.get(slot).materials())
                            : List.of());
        }
        resolvedSlotOverlays = perSlot;
        if (materialsResolved) {
            retry.resolved();
        } else {
            retry.failed();
        }
    }

    /** Each reference resolved, in order; one that does not resolve yet keeps the retry alive. */
    private List<Material> resolveAll(List<String> refs) {
        if (refs.isEmpty()) {
            return List.of();
        }
        List<Material> out = new ArrayList<>(refs.size());
        for (String ref : refs) {
            if (ref == null || ref.isEmpty()) {
                continue;
            }
            Material material = assets().get(ESAssetKinds.MATERIAL, ref);
            if (material == null) {
                materialsResolved = false;
            } else {
                out.add(material);
            }
        }
        return List.copyOf(out);
    }

    // ---- inspector / serialization ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // the mesh row comes from @Configurable. This call is why: the base class never made it,
        // so every annotated field on this hierarchy went unrendered.
        super.buildConfigurator(father);
        // sizes the materials array to the current mesh's slots: a write, done where the component lives
        father.write(this::resolve);
        for (int slot = 0; slot < materials.length; slot++) {
            int s = slot;
            father.addConfigurators(InspectorFields.assetRef(
                    "Material " + s, ESAssetKinds.MATERIAL, () -> s < materials.length ? materials[s] : "", name -> {
                        if (s < materials.length) {
                            materials[s] = name == null ? "" : name;
                            invalidate();
                        }
                    }));
            father.addConfigurator(overlayRows(
                    "entitystudio.renderer.slot_overlays",
                    "entitystudio.renderer.slot_overlays.tips",
                    () -> s < slotOverlays.size() ? slotOverlays.get(s).materials() : List.of(),
                    list -> setOverlayMaterials(list, true, s)));
        }
        father.addConfigurator(overlayRows(
                "entitystudio.renderer.overlay_materials",
                "entitystudio.renderer.overlay_materials.tips",
                () -> overlayMaterials,
                list -> setOverlayMaterials(list, false, 0)));
        NumberConfigurator distance = new NumberConfigurator(
                "entitystudio.renderer.overlay_max_draw_distance",
                () -> overlayMaxDrawDistance,
                value -> setOverlayMaterialMaxDrawDistance(value.floatValue()),
                0f,
                true);
        distance.setRange(0f, 1024f);
        father.addConfigurator(distance.setTips("entitystudio.renderer.overlay_max_draw_distance.tips"));
        addMorphRows(father);
    }

    /** A list of material references with add / remove / reorder — the order is the order they are drawn in. */
    private static Configurator overlayRows(
            String name, String tips, Supplier<List<String>> getter, Consumer<List<String>> setter) {
        ArrayConfiguratorGroup<String> rows = new ArrayConfiguratorGroup<>(
                name,
                true,
                () -> new ArrayList<>(getter.get()),
                (get, set) -> InspectorFields.assetRef("", ESAssetKinds.MATERIAL, get, set),
                true);
        rows.setAddDefault(() -> "");
        rows.setOnUpdate(setter::accept);
        rows.setTips(tips);
        return rows;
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
                    name, () -> morphWeight(name), value -> setMorphWeight(name, value.floatValue()), 0f, false);
            row.setRange(0f, 1f);
            if (isCurveDriven(name)) {
                row.setTips(
                        net.minecraft.network.chat.Component.translatable("entitystudio.renderer.morph.curve_driven"));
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
