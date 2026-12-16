package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.material.TextureSource;
import com.lowdragmc.entitystudio.core.material.TextureSourceType;
import com.lowdragmc.entitystudio.core.material.TextureSourceTypes;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphDeformer;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.HDRColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * What the two renderer components share: a mesh reference and an explicit per-slot material assignment. They differ
 * only in where the geometry sits and whether it is deformed, which their drawers supply.
 *
 * <p>No draw here. A renderer is a fact both sides know (it carries geometry, which joint it hangs off, how big it is:
 * what a hit query needs); drawing it is a client-only consequence, done by a separate object
 * ({@code client/prefab/MeshDrawer}) registered against this type. So this class names no client type and a dedicated
 * server loads it instead of dropping it, which is why the split is structural rather than an {@code @OnlyIn}.
 *
 * <p>Materials are the only source of truth for rendering (Unity's {@code sharedMaterials}): an unassigned slot
 * renders visibly unassigned rather than falling back to whatever the mesh file carried.
 */
public abstract class MeshRendererBase extends ESComponent implements BoundedRenderer, PerspectiveRenderer {

    @Configurable(name = "es.renderer.mesh")
    @ESAssetRef(ESAssetKinds.MESH_ID)
    private AssetRef mesh = AssetRef.EMPTY;

    @Configurable(name = "es.bounds", tips = "es.bounds.tips", subConfigurable = true)
    private final BoundsSettings bounds = new BoundsSettings();

    @Configurable(name = "es.perspective", tips = "es.perspective.tips", subConfigurable = true)
    private final PerspectiveSettings perspective = new PerspectiveSettings();

    /**
     * Whether this mesh casts a shadow, whatever its materials are; overlay materials never do. Only a shader pack draws
     * shadows, so without one this changes nothing.
     *
     * @implNote Unreal's {@code UPrimitiveComponent::CastShadow}: the component's, not a material's (doc 77 D3).
     */
    @Configurable(name = "es.renderer.cast_shadow", tips = "es.renderer.cast_shadow.tips")
    @ScriptProperty(readOnly = true, getter = "castsShadow", category = "es_rendering")
    private boolean castShadow = true;

    /** Where this mesh takes the level's light from: see {@link LightSampling}. */
    @Configurable(name = "es.renderer.light_sampling", tips = "es.renderer.light_sampling.tips")
    private LightSampling lightSampling = LightSampling.AUTO;

    /**
     * Whether a number set on the materials every tick is drawn moving smoothly from one tick's value to the next. Off,
     * each value shows as it is set: for one that jumps, such as a fraction wrapping from 0.9 back to 0.1, which would
     * otherwise sweep back across that tick.
     *
     * @implNote Ours, as the smoothing is ({@link #withParameterValues}): Unreal draws a value where its frame-rate
     *     tick set it.
     */
    @Configurable(name = "es.renderer.smooth_parameters", tips = "es.renderer.smooth_parameters.tips")
    @ScriptProperty(readOnly = true, getter = "smoothsParameters", category = "es_material")
    private boolean smoothParameters = true;

    @Override
    public BoundsSettings boundsSettings() {
        return bounds;
    }

    public PerspectiveSettings perspectiveSettings() {
        return perspective;
    }

    @Override
    public ThirdPersonRender thirdPersonRender() {
        return perspective.thirdPerson;
    }

    @Override
    public FirstPersonRender firstPersonRender() {
        return perspective.firstPerson;
    }

    /**
     * One reference per material slot, in slot order. Persisted but not configured: the rows follow the mesh's slot
     * count, so {@link #buildConfigurator} builds them; a generic array editor would offer add / remove for slots only
     * the mesh decides.
     */
    @Persisted
    private String[] materials = new String[0];

    /**
     * Materials drawn over every section, after its own — Unreal's {@code OverlayMaterial}: the same geometry again,
     * casting no shadow (doc 48 §5.5). A list where Unreal has one: an enchantment glint and a hit flash can both be
     * on (a ruling, doc 48 §4). Rows built by {@link #buildConfigurator}, below the slots.
     */
    @Persisted
    private List<String> overlayMaterials = new ArrayList<>();

    /**
     * Overlays for one slot, which replace {@link #overlayMaterials} for that slot's sections when there are any —
     * Unreal's {@code MaterialSlotsOverlayMaterial}. Tracks the mesh's slot count as {@link #materials} does.
     */
    @Persisted
    private List<SlotOverlays> slotOverlays = new ArrayList<>();

    /**
     * How far from the camera overlays are still drawn; 0 for always — Unreal's {@code OverlayMaterialMaxDrawDistance}.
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
     * Scripted morph target weights by name (doc 31 §3.3); the curve-driven ones are {@link #curveMorphWeights}.
     * Empty for a renderer that drives no shapes, which keeps the feature free for it.
     *
     * <p>By name, not the mesh's index order: scripts and curves know a name, and a mesh re-exported with its shapes in
     * another order must not silently move an expression onto a different face.
     */
    private final Map<String, Float> morphWeights = new LinkedHashMap<>();
    /**
     * The weights an animation curve is driving (doc 31 §3.4) — Unreal's {@code ApplyAnimationCurvesToComponent}.
     *
     * <p>Separate, and deliberately not replicated: every copy of the character runs the same animation and derives the
     * same numbers, so sending them would be per-tick traffic for something the receiver knows, and two sources of
     * truth for one face. What replicates is {@link #morphWeights}, the ones gameplay decided.
     *
     * <p>A scripted weight of the same name overrides it, as Unreal's {@code SetMorphTarget} overrides the animation's
     * morph curves (its overrides are appended after the animation's): a script that sets a face means it. Taking it
     * back (a weight of 0 set to be removed, or Clear Morph Weights) hands the shape back to the curve.
     */
    private final transient Map<String, Float> curveMorphWeights = new LinkedHashMap<>();
    /** Bumped on every weight change — what a renderer compares to know its buffer is stale. */
    private transient int morphVersion;

    @Nullable
    private Mesh resolvedMesh;

    private Material[] resolvedMaterials = new Material[0];
    private List<Material> resolvedOverlays = List.of();
    private List<List<Material>> resolvedSlotOverlays = List.of();

    @Nullable
    private String resolvedFor;

    /** The reference {@link #resolvedFor} was read from. */
    @Nullable
    private AssetRef resolvedRef;

    /** False while an assigned material slot has not resolved yet — keeps the retry alive. */
    private boolean materialsResolved;

    private final AssetRetry retry = new AssetRetry();

    /**
     * What the client's drawer keeps of this renderer between frames: the passes its sections were last drawn with,
     * its mesh's buffers. Here rather than in a table keyed by renderer, which every section looked itself up in every
     * frame (doc 79 §6.12). Never saved, copied or sent; untyped, because a server loads this class.
     */
    @Nullable
    private transient Object drawCache;

    /** See {@link #drawCache}. Render thread. */
    @Nullable
    public Object drawCache() {
        return drawCache;
    }

    public void setDrawCache(@Nullable Object cache) {
        drawCache = cache;
    }

    /** The static batch drawing this renderer in its stead (doc 86), told of every change to how it is drawn. */
    @Nullable
    private transient DrawStateListener drawStateListener;

    /**
     * The sections a static batch draws in this renderer's stead in the level (doc 86), one bit per submesh, whether
     * that is all of them, and the tree whose batch it is. Moved into another tree, it draws them itself from then on,
     * whenever the batch it left is next looked at. Client, render thread.
     */
    private transient long staticBatchedSections;

    private transient boolean staticBatchedWhole;

    @Nullable
    private transient PrefabInstance staticBatchedIn;

    public void setDrawStateListener(@Nullable DrawStateListener listener) {
        drawStateListener = listener;
    }

    @Nullable
    public DrawStateListener drawStateListener() {
        return drawStateListener;
    }

    public long staticBatchedSections() {
        return staticBatchedSections != 0 && inBatchedTree() ? staticBatchedSections : 0;
    }

    public boolean isStaticBatchedWhole() {
        return staticBatchedWhole && inBatchedTree();
    }

    public void setStaticBatchedSections(long sections, boolean whole, @Nullable PrefabInstance tree) {
        staticBatchedSections = sections;
        staticBatchedWhole = whole;
        staticBatchedIn = sections == 0 ? null : tree;
    }

    /** Whether this section is drawn by a static batch in the level rather than by this renderer. */
    public boolean isSectionStaticBatched(int submesh) {
        return submesh >= 0 && submesh < Long.SIZE && (staticBatchedSections() & (1L << submesh)) != 0;
    }

    private boolean inBatchedTree() {
        ESObject owner = owner();
        return owner != null && owner.tree() == staticBatchedIn;
    }

    protected final void drawStateChanged() {
        DrawStateListener listener = drawStateListener;
        if (listener != null) {
            listener.drawStateChanged(this);
        }
    }

    @Override
    public void boundsSettingsChanged() {
        drawStateChanged();
    }

    /**
     * The mesh this renderer draws, as an asset reference: a serialized {@code IResourcePath} ({@code file(...)}), or a
     * bare display name in a tree written before that was the case.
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
     * Sets how far this renderer is deformed towards a named morph target.
     *
     * <p>The name is not checked against the mesh: a weight for a name the mesh lacks is kept, and takes effect once
     * this renderer draws a mesh that has it.
     *
     * <p>From a script it reaches every renderer of the target — a character whose head and body are two
     * meshes takes one call. It overrides an animation curve of the same name.
     *
     * @param morph             the morph target's name; empty sets nothing
     * @param weight            how far, 0 to 1
     * @param removeZeroWeight  a weight of 0 takes the override away, handing the shape back to any curve that drives
     *                          it; off, it holds the shape at 0 over the curve
     * @implNote Unreal's {@code SetMorphTarget} ({@code MorphTargetName}, {@code bRemoveZeroWeight}), which overrides
     * an animation curve too.
     *
     * <p>A weight of zero is removed rather than stored, unless asked to be kept: the renderer walks the map to
     * decide whether to take the morph path at all, and a table of zeroes would keep an entity on the per-entity buffer
     * path for ever after one expression had faded out.
     *
     * <p>The name is not checked because the mesh may not have resolved yet (the component is written before its asset
     * arrives), and a name that belongs to a mesh this renderer is about to be pointed at is an ordinary thing for a
     * script to set.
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
     * The weight Set Morph Weight left on a named morph target — only what was set, never an animation curve. Asked
     * of the whole body the way Set Morph Weight reaches it: the first renderer at or below that has one set for the
     * name answers.
     *
     * @param body  a renderer, or an object whose renderers to ask
     * @param morph the morph target's name
     * @return the weight; 0 when nothing there has one set
     * @implNote Unreal's {@code GetMorphTarget}.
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
    public Set<String> morphTargetsInUse() {
        if (curveMorphWeights.isEmpty()) {
            return Collections.unmodifiableSet(morphWeights.keySet());
        }
        Set<String> all = new LinkedHashSet<>(morphWeights.keySet());
        all.addAll(curveMorphWeights.keySet());
        return Collections.unmodifiableSet(all);
    }

    /**
     * Forgets every scripted weight — what "back to the neutral face" means — and with them every override: curves
     * drive what they drive again.
     *
     * @implNote Unreal's {@code ClearMorphTargets}.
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
     * Changes whenever the weights do: a renderer keeps the one its vertex buffer was built from and re-deforms when
     * they differ (doc 31 §3.3). A counter rather than the weights, because the question is asked every frame per
     * submesh and comparing a map would be the cost the buffer exists to avoid.
     */
    public int morphVersion() {
        return morphVersion;
    }

    /**
     * Shows or hides one part of the mesh (a submesh), as drawn by this renderer only: the cloth editor's Only Cloth and
     * Hide Cloth. Not saved; every part is shown again when the renderer is made. Parts past the 64th are always shown.
     *
     * @implNote Unreal's {@code USkinnedMeshComponent::ShowMaterialSection}.
     */
    public void showSection(int submesh, boolean show) {
        if (submesh < 0 || submesh >= Long.SIZE) {
            return;
        }
        hiddenSections = show ? hiddenSections & ~(1L << submesh) : hiddenSections | (1L << submesh);
        drawStateChanged();
    }

    public boolean isSectionShown(int submesh) {
        return submesh < 0 || submesh >= Long.SIZE || (hiddenSections & (1L << submesh)) == 0;
    }

    private transient long hiddenSections;

    /**
     * This submesh's weights in its own target order, or null when none is set: the form {@link MorphDeformer} takes,
     * and the null is the signal to draw the shared mesh.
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
    private void writeMorphs(ESStateOut out) {
        out.varInt(morphWeights.size());
        for (var entry : morphWeights.entrySet()) {
            out.utf(entry.getKey());
            out.f32(entry.getValue());
        }
    }

    private void readMorphs(ESStateIn in) {
        morphWeights.clear();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            // a 0 kept here is an override holding the shape at 0 over a curve, and comes back as one
            morphWeights.put(in.utf(), in.f32());
        }
        morphVersion++;
    }

    /**
     * The scripted weights replicate and persist (doc 31 §3.3): an expression a script sets on the server has to show
     * on every client, and a world that forgets it reloads a character mid-blink. The mesh goes too while Replicates is
     * on; its materials do not, as in Unreal.
     */
    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(MeshRendererBase.class)
                .custom(
                        "morphs",
                        ESStateField.NET | ESStateField.SAVE,
                        MeshRendererBase::writeMorphs,
                        MeshRendererBase::readMorphs)
                .utf("mesh", ESStateField.OPT_IN, c -> c.mesh.ref(), MeshRendererBase::setMeshName);
    }

    public void setMeshName(String meshName) {
        setMesh(AssetRef.of(meshName));
    }

    /** Which mesh it draws, as written — resolved or not. */
    public AssetRef meshRef() {
        return mesh;
    }

    @ConfigSetter(field = "mesh")
    public void setMesh(AssetRef value) {
        AssetRef next = value == null ? AssetRef.EMPTY : value;
        if (next.equals(this.mesh)) {
            return;
        }
        this.mesh = next;
        invalidate();
        markStateDirty();
        // the material rows are one per slot of this mesh, so the inspector is rebuilt. Here rather than in the row's
        // callback: the row is generated from the annotation, and every write path has the same consequence
        InspectorRefresh.request();
    }

    /**
     * @param materials nulls become {@code ""}, so no slot is ever null: an unassigned slot has to stay in the array
     *                  (the index is the slot), and LDLib2's array accessor writes a null element as the string
     *                  {@code "null"}, which would come back as an asset reference by that name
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
     * The resolved mesh, or null while the reference does not resolve. Resolved on demand: the inspector and
     * {@code rebindByName} ask outside a draw, and a component not yet drawn would otherwise answer null (no material
     * rows, no joint names to bind against).
     */
    @Nullable
    public Mesh mesh() {
        resolve();
        return resolvedMesh;
    }

    // No per-frame hook: resolution is lazy and every consumer goes through mesh() (the drawer, the inspector,
    // rebindByName). An updateFrame that only resolved added nothing, and put a frame-shaped method on a class the
    // server loads.

    /**
     * The material assigned to one submesh slot, as the asset says it — any kind of material (doc 48 §5.2) — or null
     * when the slot is unassigned or unresolved. What it draws, with this renderer's parameter values on it, is the
     * drawer's question ({@link #withParameterValues}). Public because the drawer is a separate object in another
     * package: the component holds the assignment, drawing reads it.
     */
    @Nullable
    public Material materialForSlot(int slot) {
        resolve();
        return slot >= 0 && slot < resolvedMaterials.length ? resolvedMaterials[slot] : null;
    }

    /**
     * What is drawn over a slot's sections after its own material: the slot's own overlays when it has any, else this
     * renderer's — Unreal's resolution order. Never null; unresolved references are left out.
     */
    public List<Material> overlaysForSlot(int slot) {
        resolve();
        List<Material> own =
                slot >= 0 && slot < resolvedSlotOverlays.size() ? resolvedSlotOverlays.get(slot) : List.of();
        return own.isEmpty() ? resolvedOverlays : own;
    }

    // ------------------------------------------------------------------ material parameters

    /**
     * One value set on the materials: a scalar, Unreal's four-channel vector, or a texture — and, for a number set tick
     * after tick, the value it is drawn moving from.
     */
    private static final class MaterialParameterValue {
        private final String name;
        private final boolean scalar;

        /** The slot whose sections draw it, or {@link #ALL_SLOTS}. */
        private final int slot;

        private float[] values;

        @Nullable
        private TextureBinding texture;

        /** The client tick it was last set in, or {@link FrameTime#NO_TICK} when that was not in a tick. */
        private long tick = FrameTime.NO_TICK;

        /** Whether it was set in the tick before {@link #tick} too, which is what lets it move. */
        private boolean continued;

        /** What the tick before {@link #tick} left it at: what the frames after {@link #tick} move from. */
        private float[] from;

        /** Whether the frames after {@link #tick} draw it between {@link #from} and {@link #values}. */
        private boolean moving;

        private MaterialParameterValue(
                String name, boolean scalar, int slot, float[] values, @Nullable TextureBinding texture) {
            this.name = name;
            this.scalar = scalar;
            this.slot = slot;
            this.values = values;
            this.from = values;
            this.texture = texture;
        }

        /** Which of the three it is — a name holds one value of each, as a dynamic material instance keeps three lists. */
        private static int kind(boolean scalar, @Nullable TextureBinding texture) {
            return texture != null ? 2 : scalar ? 0 : 1;
        }

        private static String key(int kind, int slot, String name) {
            return kind + ":" + slot + ":" + name;
        }
    }

    /** The slot a material value is set on when it is set on every material the renderer draws with. */
    public static final int ALL_SLOTS = -1;

    /**
     * What this renderer sets on its materials, by parameter name and kind — Unreal's dynamic material instance values,
     * which belong to the component and to no material asset: not saved, not sent, gone with the component. By kind as
     * well as name, as Unreal's {@code ScalarParameterValues} / {@code VectorParameterValues} /
     * {@code TextureParameterValues} are three lists: a scalar set under a name must not erase a texture set under the
     * same name, since two materials may use the name for different things. And by slot: a value set on one slot alone
     * is Unreal's instance made for that slot, drawn over what is set on them all.
     */
    private final transient Map<String, MaterialParameterValue> materialParameters = new LinkedHashMap<>();

    /** How many of {@link #materialParameters} are set on one slot alone. */
    private transient int slotParameterCount;

    /**
     * Per slot, each pass material with every value on it, by the identity of the material with the values set on all
     * slots: for one version and, while a value moves, one frame. Null while no value is set on a slot alone.
     */
    @Nullable
    private transient Map<Integer, Map<MaterialData, MaterialData>> slotMaterials;

    private transient int slotMaterialsVersion = -1;

    /** The tick and partial tick {@link #slotMaterials} was drawn between, or {@link FrameTime#NO_TICK} for none. */
    private transient long slotMaterialsTick = FrameTime.NO_TICK;

    private transient int slotMaterialsAlongBits;

    /** Bumped whenever a value changes, not when one is set to what it already was. */
    private transient int materialParameterVersion;
    /** Each pass material with this renderer's values on it, by the material's identity, for the current version. */
    private final transient Map<MaterialData, MaterialData> dynamicMaterials = new IdentityHashMap<>();

    private transient int dynamicVersion = -1;

    /** The last client tick a value started moving in; nothing moves in the frames of any other. */
    private transient long movingTick = FrameTime.NO_TICK;

    /** The same, with the moving values drawn where the frame is between ticks: for one version, tick and frame. */
    @Nullable
    private transient Map<MaterialData, MaterialData> movingMaterials;

    private transient int movingVersion = -1;
    private transient long movingTickDrawn = FrameTime.NO_TICK;
    private transient int movingAlongBits;

    /**
     * A pass's material with what {@link #setScalarParameterValueOnMaterials} and its siblings set on top, made again
     * only when the values changed. The slot's own material, an overlay's, or one an {@code es:equipped_armor} material
     * made for this draw all get the same values, as Unreal's {@code SetScalarParameterValueOnMaterials} reaches every
     * material the component draws with, its overlays included.
     *
     * <p>A number set in one client tick and the tick before it too is drawn between the two, by how far the frame is
     * into the tick ({@link FrameTime#partialTicks}), as an entity's position is drawn between its ticks: the frames
     * after a tick start at what the tick before it left and reach what it set as the next tick begins. One set alone
     * (the first, one after a pause, one set during a frame, a texture) is drawn as it is from the next frame on, and
     * so is every value while {@link #smoothParameters} is off.
     *
     * @implNote Unreal ticks on the frame, so a value set every tick there is a value set every frame and needs no
     *     interpolating; ours are set at 20 Hz and drawn at the display's rate. The values are interpolated, not the
     *     tick moved to the frame: a script that runs per tick keeps running per tick on both sides.
     */
    public MaterialData withParameterValues(MaterialData pass) {
        if (materialParameters.isEmpty()) {
            return pass;
        }
        MaterialData settled = settledParameterValues(pass);
        long tick = FrameTime.ticks();
        if (movingTick != tick || !smoothParameters) {
            return settled;
        }
        float along = FrameTime.partialTicks();
        if (!(along < 1f)) {
            return settled;
        }
        int alongBits = Float.floatToIntBits(along);
        Map<MaterialData, MaterialData> moving = movingMaterials;
        if (moving == null) {
            moving = movingMaterials = new IdentityHashMap<>();
        }
        if (movingVersion != materialParameterVersion || movingTickDrawn != tick || movingAlongBits != alongBits) {
            moving.clear();
            movingVersion = materialParameterVersion;
            movingTickDrawn = tick;
            movingAlongBits = alongBits;
        }
        MaterialData known = moving.get(pass);
        if (known != null) {
            return known;
        }
        MaterialData drawn = settled;
        for (MaterialParameterValue set : materialParameters.values()) {
            if (!set.moving || set.tick != tick || set.slot != ALL_SLOTS) {
                continue;
            }
            var declared = pass.shader().param(set.name);
            var value = declared == null ? null : valueBetween(declared.type(), set, along);
            if (value != null) {
                drawn = drawn.withParam(set.name, value);
            }
        }
        if (moving.size() > 256) {
            moving.clear();
        }
        moving.put(pass, drawn);
        return drawn;
    }

    /**
     * {@link #withParameterValues(MaterialData)} for a pass drawn on one slot's sections — the slot's own material or
     * an overlay over it — with what is set on that slot alone over what is set on them all.
     */
    public MaterialData withParameterValues(int slot, MaterialData pass) {
        MaterialData drawn = withParameterValues(pass);
        if (slotParameterCount == 0 || slot < 0) {
            return drawn;
        }
        long tick = FrameTime.ticks();
        float along = FrameTime.partialTicks();
        boolean between = smoothParameters && movingTick == tick && along < 1f;
        // what is made between two ticks is that frame's alone: kept past it, a value would stop short of where it went
        long drawnTick = between ? tick : FrameTime.NO_TICK;
        int alongBits = between ? Float.floatToIntBits(along) : 0;
        Map<Integer, Map<MaterialData, MaterialData>> bySlot = slotMaterials;
        if (bySlot == null) {
            bySlot = slotMaterials = new HashMap<>();
        }
        if (slotMaterialsVersion != materialParameterVersion
                || slotMaterialsTick != drawnTick
                || slotMaterialsAlongBits != alongBits) {
            bySlot.clear();
            slotMaterialsVersion = materialParameterVersion;
            slotMaterialsTick = drawnTick;
            slotMaterialsAlongBits = alongBits;
        }
        Map<MaterialData, MaterialData> known = bySlot.computeIfAbsent(slot, s -> new IdentityHashMap<>());
        MaterialData made = known.get(drawn);
        if (made != null) {
            return made;
        }
        made = drawn;
        for (MaterialParameterValue set : materialParameters.values()) {
            if (set.slot != slot) {
                continue;
            }
            var declared = pass.shader().param(set.name);
            var value = declared == null
                    ? null
                    : between && set.moving && set.tick == tick
                            ? valueBetween(declared.type(), set, along)
                            : valueFor(declared.type(), set);
            if (value != null) {
                made = made.withParam(set.name, value);
            }
        }
        if (known.size() > 256) {
            known.clear();
        }
        known.put(drawn, made);
        return made;
    }

    /** Bumped whenever a value {@link #withParameterValues} puts on a material changes. */
    public int materialParameterVersion() {
        return materialParameterVersion;
    }

    /** Whether any value is set on this renderer's materials, so it draws materials of its own. */
    public boolean hasMaterialParameterValues() {
        return !materialParameters.isEmpty();
    }

    /**
     * Whether {@link #withParameterValues} answers this frame what it answers for every frame until a value changes:
     * no value is moving between two ticks now.
     */
    public boolean parameterValuesSteady() {
        return materialParameters.isEmpty()
                || !smoothParameters
                || movingTick != FrameTime.ticks()
                || !(FrameTime.partialTicks() < 1f);
    }

    /** {@link #withParameterValues} with every value where it was last set. */
    private MaterialData settledParameterValues(MaterialData pass) {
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
            if (set.slot != ALL_SLOTS) {
                continue;
            }
            var declared = pass.shader().param(set.name);
            var value = declared == null ? null : valueFor(declared.type(), set);
            if (value != null) {
                dynamic = dynamic.withParam(set.name, value);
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
     * Sets every scalar parameter of that name, on every material this renderer draws with: this renderer's alone, the
     * material assets untouched. A material whose shader has no float parameter of the name is left as it is. Set
     * tick after tick, the value is drawn moving smoothly from one tick's to the next; set once, it shows at once. A
     * value that jumps back, such as a fraction wrapping from 0.9 to 0.1, sweeps back across that tick: leave the
     * wrapping to the shader, or turn the renderer's Smooth Parameters off.
     *
     * @param parameterName  the parameter's name in the shader
     * @param parameterValue its value
     * @implNote Unreal's {@code SetScalarParameterValueOnMaterials}; the smoothing is ours, see
     *     {@link #withParameterValues}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setScalarParameterValueOnMaterials(String parameterName, float parameterValue) {
        setMaterialParameter(ALL_SLOTS, parameterName, true, new float[] {parameterValue}, null);
    }

    /**
     * Sets every vector parameter of that name, on every material this renderer draws with, to the vector; one with
     * four channels, a colour say, gets an alpha of 1. Set tick after tick, the vector is drawn moving smoothly from
     * one tick's to the next; set once, it shows at once.
     *
     * @param parameterName  the parameter's name in the shader
     * @param parameterValue its value, alpha 1
     * @implNote Unreal's {@code SetVectorParameterValueOnMaterials}: Unreal's vector parameters are four channels and
     *     it converts the same way. The smoothing is ours, see {@link #withParameterValues}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setVectorParameterValueOnMaterials(String parameterName, Vector3f parameterValue) {
        setMaterialParameter(
                ALL_SLOTS,
                parameterName,
                false,
                new float[] {parameterValue.x, parameterValue.y, parameterValue.z, 1f},
                null);
    }

    /**
     * Sets every vector or colour parameter of that name, on every material this renderer draws with, to the colour —
     * a tint, say. Set tick after tick, the colour is drawn moving smoothly from one tick's to the next; set once, it
     * shows at once.
     *
     * @param parameterName  the parameter's name in the shader
     * @param parameterValue the colour, red green blue alpha in x y z w; past 1 brighter than white
     * @implNote Unreal's {@code SetColorParameterValueOnMaterials}; the smoothing is ours, see
     *     {@link #withParameterValues}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setColorParameterValueOnMaterials(
            String parameterName, @ScriptPin(kind = "color") Vector4f parameterValue) {
        setMaterialParameter(
                ALL_SLOTS,
                parameterName,
                false,
                new float[] {parameterValue.x, parameterValue.y, parameterValue.z, parameterValue.w},
                null);
    }

    /**
     * Every texture parameter of that name, on every material this renderer draws with — this renderer's alone.
     * Unreal's mesh component has no texture variant: a texture is set on a dynamic material instance
     * ({@code UMaterialInstanceDynamic::SetTextureParameterValue}). We have no instance object to hand out, so this is
     * that call reaching every material, as its scalar and vector siblings do (doc 48 §7).
     *
     * @param parameterName the parameter's name in the shader
     * @param texture       what it samples — a texture file by name, or any {@link TextureSource}
     */
    public void setTextureParameterValueOnMaterials(String parameterName, TextureBinding texture) {
        setMaterialParameter(
                ALL_SLOTS, parameterName, false, NO_VALUES, texture == null ? TextureBinding.NONE : texture);
    }

    private static final float[] NO_VALUES = new float[0];

    /**
     * Sets every texture parameter of that name, on every material this renderer draws with, to the texture
     * named the way an author can type it: {@code namespace:path.png} for a texture a resource pack
     * supplies, a texture source's id ({@code es:player_skin}, or one another mod registered) for what that source
     * draws, or the name of a texture an import wrote.
     *
     * @param parameterName the parameter's name in the shader
     * @param texture       {@code minecraft:textures/block/stone.png}, {@code es:player_skin}, or an imported texture's
     *                      name
     */
    @ScriptCallable(name = "setTextureParameterValueOnMaterials", each = true, category = "es_material")
    public void setTextureParameterValueOnMaterials(String parameterName, String texture) {
        setTextureParameterValueOnMaterials(parameterName, textureFromText(texture));
    }

    /**
     * Sets a number, vector or colour parameter of that name on the materials one slot draws with — its own and the
     * overlays drawn over its sections — over what is set on them all; or, for {@link #ALL_SLOTS}, on every material
     * as {@link #setScalarParameterValueOnMaterials} and its siblings do. Drawn moving between ticks by their rule.
     *
     * @param slot          a material slot of the mesh, or {@link #ALL_SLOTS}
     * @param parameterName the parameter's name in the shader
     * @param values        one for a scalar parameter; four for a vector or a colour, alpha last
     * @implNote A track of Unreal's Sequencer keys one slot's material through the dynamic material instance it makes
     *     for the slot ({@code FComponentMaterialInfo}); a value set here on a slot is what such an instance holds.
     */
    public void setMaterialParameterValue(int slot, String parameterName, float[] values) {
        if (values.length == 1 || values.length == 4) {
            setMaterialParameter(Math.max(slot, ALL_SLOTS), parameterName, values.length == 1, values.clone(), null);
        }
    }

    /**
     * What {@link #setMaterialParameterValue} or its siblings last set there, a copy; null while nothing is, and each
     * material draws its own value.
     *
     * @param scalar the scalar of that name, else the vector or colour
     */
    @Nullable
    public float[] getMaterialParameterValue(int slot, String parameterName, boolean scalar) {
        MaterialParameterValue set = materialParameters.get(MaterialParameterValue.key(
                MaterialParameterValue.kind(scalar, null), Math.max(slot, ALL_SLOTS), parameterName));
        return set == null ? null : set.values.clone();
    }

    /**
     * Takes back what was set there, so each material draws its own value again (or, on one slot, what is set on them
     * all): Unreal's {@code ClearParameterValues} on the instance, for one parameter.
     *
     * @param scalar the scalar of that name, else the vector or colour
     */
    public void clearMaterialParameterValue(int slot, String parameterName, boolean scalar) {
        MaterialParameterValue removed = materialParameters.remove(MaterialParameterValue.key(
                MaterialParameterValue.kind(scalar, null), Math.max(slot, ALL_SLOTS), parameterName));
        if (removed != null) {
            if (removed.slot != ALL_SLOTS && --slotParameterCount == 0) {
                slotMaterials = null;
            }
            materialParameterVersion++;
            drawStateChanged();
        }
    }

    /**
     * A resource-pack texture for {@code namespace:path.png}, a registered texture source with its default settings
     * for its id, otherwise an imported texture by name.
     */
    static TextureBinding textureFromText(@Nullable String texture) {
        if (texture == null || texture.isBlank()) {
            return TextureBinding.NONE;
        }
        String text = texture.trim();
        ResourceLocation location = text.endsWith(".png") && text.indexOf(':') > 0 && !text.contains("(")
                ? ResourceLocation.tryParse(text)
                : null;
        if (location != null) {
            return TextureBinding.of(new GameTextureSource(location));
        }
        TextureSourceType<?> source = TextureSourceTypes.byId(text);
        return source != null ? TextureBinding.of(source.create()) : TextureBinding.named(text);
    }

    /**
     * Keeps a value, and what it is drawn moving from (see {@link #withParameterValues}): set in a client tick when the
     * tick before set it too, it moves from where that tick left it; set again in the same tick, it still moves from
     * there, to the newer value; set anywhere else, or after a tick that left it alone, it does not move.
     */
    private void setMaterialParameter(
            int slot, @Nullable String name, boolean scalar, float[] values, @Nullable TextureBinding texture) {
        if (name == null || name.isEmpty()) {
            return;
        }
        String key = MaterialParameterValue.key(MaterialParameterValue.kind(scalar, texture), slot, name);
        long tick = texture == null && smoothParameters ? FrameTime.tickInProgress() : FrameTime.NO_TICK;
        MaterialParameterValue set = materialParameters.get(key);
        if (set == null) {
            set = new MaterialParameterValue(name, scalar, slot, values, texture);
            set.tick = tick;
            materialParameters.put(key, set);
            if (slot != ALL_SLOTS) {
                slotParameterCount++;
            }
            materialParameterVersion++;
            drawStateChanged();
            return;
        }
        if (tick == FrameTime.NO_TICK) {
            set.continued = false;
        } else if (set.tick == tick - 1) {
            set.continued = true;
            set.from = set.values;
        } else if (set.tick != tick) {
            set.continued = false;
        }
        if (!Arrays.equals(set.values, values) || !Objects.equals(set.texture, texture)) {
            set.values = values;
            set.texture = texture;
            materialParameterVersion++;
            drawStateChanged();
        }
        set.tick = tick;
        set.moving = set.continued && !Arrays.equals(set.from, set.values);
        if (set.moving) {
            movingTick = tick;
        }
    }

    /** The value as the shader's parameter holds it; null where the kinds do not meet. */
    @Nullable
    private static MaterialValue valueFor(MaterialParamType type, MaterialParameterValue value) {
        if (value.texture != null) {
            return type == MaterialParamType.TEXTURE ? MaterialValue.texture(value.texture) : null;
        }
        float[] v = value.values;
        return switch (type) {
            case FLOAT -> value.scalar ? MaterialValue.scalar(v[0]) : null;
            case VEC3 -> value.scalar ? null : MaterialValue.vec3(v[0], v[1], v[2]);
            case VEC4 -> value.scalar ? null : MaterialValue.vec4(v[0], v[1], v[2], v[3]);
            case COLOR -> value.scalar ? null : MaterialValue.color(v[0], v[1], v[2], v[3]);
            default -> null;
        };
    }

    /** A moving number {@code along} the way from where it was to where it was set, as the shader holds it. */
    @Nullable
    private static MaterialValue valueBetween(MaterialParamType type, MaterialParameterValue value, float along) {
        float[] a = value.from;
        float[] b = value.values;
        return switch (type) {
            case FLOAT -> value.scalar ? MaterialValue.scalar(between(a[0], b[0], along)) : null;
            case VEC3 ->
                value.scalar
                        ? null
                        : MaterialValue.vec3(
                                between(a[0], b[0], along), between(a[1], b[1], along), between(a[2], b[2], along));
            case VEC4 ->
                value.scalar
                        ? null
                        : MaterialValue.vec4(
                                between(a[0], b[0], along),
                                between(a[1], b[1], along),
                                between(a[2], b[2], along),
                                between(a[3], b[3], along));
            case COLOR ->
                value.scalar
                        ? null
                        : MaterialValue.color(
                                between(a[0], b[0], along),
                                between(a[1], b[1], along),
                                between(a[2], b[2], along),
                                between(a[3], b[3], along));
            default -> null;
        };
    }

    private static float between(float from, float to, float along) {
        return from + (to - from) * along;
    }

    // ------------------------------------------------------------------ custom primitive data (doc 77 §9)

    /**
     * What this renderer's custom primitive data starts as, and goes back to on {@link #resetCustomPrimitiveData}:
     * saved with it, edited in its Details. Unreal's {@code UPrimitiveComponent::CustomPrimitiveData}, shown there as
     * Custom Primitive Data Defaults.
     */
    @Persisted
    private float[] customPrimitiveDataDefaults = NO_CUSTOM_PRIMITIVE_DATA;

    /**
     * Every renderer's defaults while it has none, one array for them all: a draw asks each renderer every frame, and
     * one of its own would be a read from memory not otherwise touched, per renderer, for nothing.
     */
    private static final float[] NO_CUSTOM_PRIMITIVE_DATA = new float[0];

    /** What is drawn, made from the defaults the first time it is asked for; dropped when they are loaded anew. */
    @Nullable
    private transient CustomPrimitiveData customPrimitiveData;

    /** Bumped by the Details buttons, whose edits change which rows there are ({@link #detailsEpoch}). */
    private transient int customPrimitiveDataRows;

    private CustomPrimitiveData runtimeCustomPrimitiveData() {
        CustomPrimitiveData data = customPrimitiveData;
        if (data == null) {
            data = customPrimitiveData = new CustomPrimitiveData();
            data.reset(customPrimitiveDataDefaults);
        }
        return data;
    }

    private CustomPrimitiveData customPrimitiveDataToWrite() {
        drawStateChanged();
        return runtimeCustomPrimitiveData();
    }

    /**
     * What a draw of this renderer this frame gives the parameters that read custom primitive data, or null for none
     * set, which they read as 0. Render thread; not to be kept past the frame, nor written.
     */
    @Nullable
    public float[] customPrimitiveDataForDraw() {
        // by identity, no read of the array: an empty one that is not the shared one only costs the longer way to null
        if (customPrimitiveData == null && customPrimitiveDataDefaults == NO_CUSTOM_PRIMITIVE_DATA) {
            return null;
        }
        return runtimeCustomPrimitiveData().forDraw(smoothParameters);
    }

    /** The defaults to keep: the shared array for none. */
    private static float[] customPrimitiveDataDefaults(@Nullable float[] defaults) {
        return defaults == null || defaults.length == 0 ? NO_CUSTOM_PRIMITIVE_DATA : defaults;
    }

    /**
     * Sets one number of this renderer's custom primitive data: what a material parameter that reads from there reads
     * for this renderer alone, so renderers drawn with one material differ in it and are still drawn together. Set
     * tick after tick, it is drawn moving smoothly from one tick's value to the next, as Smooth Parameters says. A
     * change on this renderer only: not saved, not sent to the other side.
     *
     * @param dataIndex which number, 0 to 35
     * @param value     its value
     * @implNote Unreal's {@code SetCustomPrimitiveDataFloat}; the smoothing is ours, see {@link #withParameterValues}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setCustomPrimitiveDataFloat(int dataIndex, float value) {
        customPrimitiveDataToWrite().set(dataIndex, value, smoothParameters);
    }

    /**
     * Sets two numbers of this renderer's custom primitive data at once, from that index on.
     *
     * @param dataIndex where the first goes, 0 to 35; one past 35 is dropped
     * @param value     x, then y
     * @implNote Unreal's {@code SetCustomPrimitiveDataVector2}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setCustomPrimitiveDataVector2(int dataIndex, Vector2f value) {
        if (value != null) {
            customPrimitiveDataToWrite().set(dataIndex, new float[] {value.x, value.y}, smoothParameters);
        }
    }

    /**
     * Sets three numbers of this renderer's custom primitive data at once, from that index on.
     *
     * @param dataIndex where the first goes, 0 to 35; those past 35 are dropped
     * @param value     x, y, then z
     * @implNote Unreal's {@code SetCustomPrimitiveDataVector3}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setCustomPrimitiveDataVector3(int dataIndex, Vector3f value) {
        if (value != null) {
            customPrimitiveDataToWrite().set(dataIndex, new float[] {value.x, value.y, value.z}, smoothParameters);
        }
    }

    /**
     * Sets four numbers of this renderer's custom primitive data at once, from that index on: a colour, say, red green
     * blue alpha in x y z w.
     *
     * @param dataIndex where the first goes, 0 to 35; those past 35 are dropped
     * @param value     x, y, z, then w
     * @implNote Unreal's {@code SetCustomPrimitiveDataVector4}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setCustomPrimitiveDataVector4(int dataIndex, Vector4f value) {
        if (value != null) {
            customPrimitiveDataToWrite()
                    .set(dataIndex, new float[] {value.x, value.y, value.z, value.w}, smoothParameters);
        }
    }

    /**
     * Sets as many numbers of this renderer's custom primitive data as are given, from that index on.
     *
     * @param dataIndex where the first goes, 0 to 35; those past 35 are dropped
     * @param values    the numbers, in order
     * @implNote Unreal's {@code SetCustomPrimitiveDataFloatArray}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setCustomPrimitiveDataFloatArray(int dataIndex, List<Float> values) {
        customPrimitiveDataToWrite().set(dataIndex, floats(values), smoothParameters);
    }

    /**
     * Sets the custom primitive data a scalar parameter of that name reads: the first material this renderer draws
     * with that has one says where. Nothing happens when none does, or its parameter does not read from there.
     *
     * @param parameterName the parameter's name in the shader
     * @param value         its value
     * @implNote Unreal's {@code SetScalarParameterForCustomPrimitiveData}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setScalarParameterForCustomPrimitiveData(String parameterName, float value) {
        MaterialParam param = customPrimitiveDataParameter(parameterName, true);
        if (param != null && param.usesCustomPrimitiveData()) {
            customPrimitiveDataToWrite().set(param.primitiveDataIndex(), value, smoothParameters);
        }
    }

    /**
     * Sets the custom primitive data a vector or colour parameter of that name reads, as many numbers as it has: the
     * first material this renderer draws with that has one says where. Nothing happens when none does, or its
     * parameter does not read from there.
     *
     * @param parameterName the parameter's name in the shader
     * @param value         its value, x y z w; a parameter with fewer numbers takes the first of them
     * @implNote Unreal's {@code SetVectorParameterForCustomPrimitiveData}, which always writes four: its vector
     *     parameters all have four, ours may have two or three, and a fourth written past them would land on what
     *     another parameter reads.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setVectorParameterForCustomPrimitiveData(String parameterName, Vector4f value) {
        MaterialParam param = customPrimitiveDataParameter(parameterName, false);
        if (value != null && param != null && param.usesCustomPrimitiveData()) {
            customPrimitiveDataToWrite().set(param.primitiveDataIndex(), declared(param, value), smoothParameters);
        }
    }

    /**
     * Where in custom primitive data a scalar parameter of that name reads its value: the first material this renderer
     * draws with that has one answers.
     *
     * @param parameterName the parameter's name in the shader
     * @return the index of its number, or -1 when no material has one or it does not read from there
     * @implNote Unreal's {@code GetCustomPrimitiveDataIndexForScalarParameter}, which asks the slots' materials; we ask
     *     the overlays after them, which are drawn with the same data.
     */
    @ScriptCallable(pure = true, category = "es_material")
    public int getCustomPrimitiveDataIndexForScalarParameter(String parameterName) {
        MaterialParam param = customPrimitiveDataParameter(parameterName, true);
        return param == null ? -1 : param.primitiveDataIndex();
    }

    /**
     * Where in custom primitive data a vector or colour parameter of that name reads its value: the first material this
     * renderer draws with that has one answers.
     *
     * @param parameterName the parameter's name in the shader
     * @return the index of its first number, or -1 when no material has one or it does not read from there
     * @implNote Unreal's {@code GetCustomPrimitiveDataIndexForVectorParameter}; overlays as for scalars.
     */
    @ScriptCallable(pure = true, category = "es_material")
    public int getCustomPrimitiveDataIndexForVectorParameter(String parameterName) {
        MaterialParam param = customPrimitiveDataParameter(parameterName, false);
        return param == null ? -1 : param.primitiveDataIndex();
    }

    /**
     * Puts this renderer's custom primitive data back to its defaults, from the next frame on.
     *
     * @implNote Unreal's {@code ResetCustomPrimitiveData}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void resetCustomPrimitiveData() {
        if (customPrimitiveData != null) {
            customPrimitiveData.reset(customPrimitiveDataDefaults);
        }
        drawStateChanged();
    }

    /**
     * Sets one number of this renderer's custom primitive data defaults, and puts the data back to them. Saved with the
     * renderer when set in the editor; a change made while the game runs is not saved, nor sent to the other side.
     *
     * @param dataIndex which number, 0 to 35
     * @param value     its value
     * @implNote Unreal's {@code SetDefaultCustomPrimitiveDataFloat}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setDefaultCustomPrimitiveDataFloat(int dataIndex, float value) {
        setDefaultCustomPrimitiveData(dataIndex, new float[] {value});
    }

    /**
     * Sets two numbers of this renderer's custom primitive data defaults at once, from that index on, and puts the
     * data back to them.
     *
     * @param dataIndex where the first goes, 0 to 35; one past 35 is dropped
     * @param value     x, then y
     * @implNote Unreal's {@code SetDefaultCustomPrimitiveDataVector2}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setDefaultCustomPrimitiveDataVector2(int dataIndex, Vector2f value) {
        if (value != null) {
            setDefaultCustomPrimitiveData(dataIndex, new float[] {value.x, value.y});
        }
    }

    /**
     * Sets three numbers of this renderer's custom primitive data defaults at once, from that index on, and puts the
     * data back to them.
     *
     * @param dataIndex where the first goes, 0 to 35; those past 35 are dropped
     * @param value     x, y, then z
     * @implNote Unreal's {@code SetDefaultCustomPrimitiveDataVector3}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setDefaultCustomPrimitiveDataVector3(int dataIndex, Vector3f value) {
        if (value != null) {
            setDefaultCustomPrimitiveData(dataIndex, new float[] {value.x, value.y, value.z});
        }
    }

    /**
     * Sets four numbers of this renderer's custom primitive data defaults at once, from that index on, and puts the
     * data back to them.
     *
     * @param dataIndex where the first goes, 0 to 35; those past 35 are dropped
     * @param value     x, y, z, then w
     * @implNote Unreal's {@code SetDefaultCustomPrimitiveDataVector4}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setDefaultCustomPrimitiveDataVector4(int dataIndex, Vector4f value) {
        if (value != null) {
            setDefaultCustomPrimitiveData(dataIndex, new float[] {value.x, value.y, value.z, value.w});
        }
    }

    /**
     * Sets as many numbers of this renderer's custom primitive data defaults as are given, from that index on, and puts
     * the data back to them.
     *
     * @param dataIndex where the first goes, 0 to 35; those past 35 are dropped
     * @param values    the numbers, in order
     * @implNote Unreal's {@code SetDefaultCustomPrimitiveDataFloatArray}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setDefaultCustomPrimitiveDataFloatArray(int dataIndex, List<Float> values) {
        setDefaultCustomPrimitiveData(dataIndex, floats(values));
    }

    /**
     * Sets the default a scalar parameter of that name reads from custom primitive data, and puts the data back to the
     * defaults: the first material this renderer draws with that has one says where.
     *
     * @param parameterName the parameter's name in the shader
     * @param value         its value
     * @implNote Unreal's {@code SetScalarParameterForDefaultCustomPrimitiveData}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setScalarParameterForDefaultCustomPrimitiveData(String parameterName, float value) {
        MaterialParam param = customPrimitiveDataParameter(parameterName, true);
        if (param != null && param.usesCustomPrimitiveData()) {
            setDefaultCustomPrimitiveData(param.primitiveDataIndex(), new float[] {value});
        }
    }

    /**
     * Sets the default a vector or colour parameter of that name reads from custom primitive data, as many numbers as
     * it has, and puts the data back to the defaults: the first material this renderer draws with that has one says
     * where.
     *
     * @param parameterName the parameter's name in the shader
     * @param value         its value, x y z w; a parameter with fewer numbers takes the first of them
     * @implNote Unreal's {@code SetVectorParameterForDefaultCustomPrimitiveData}; as many as it has for the reason
     *     {@link #setVectorParameterForCustomPrimitiveData} gives.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setVectorParameterForDefaultCustomPrimitiveData(String parameterName, Vector4f value) {
        MaterialParam param = customPrimitiveDataParameter(parameterName, false);
        if (value != null && param != null && param.usesCustomPrimitiveData()) {
            setDefaultCustomPrimitiveData(param.primitiveDataIndex(), declared(param, value));
        }
    }

    /**
     * Makes this renderer's custom primitive data defaults what its materials say: as many numbers as their parameters
     * read, each parameter's own value where it reads; what is set past the last one they read is dropped. The data is
     * put back to the defaults.
     *
     * @implNote Unreal's {@code SetupDefaultCustomPrimitiveDataFromMaterials}, which keeps what is set below that
     *     last number where no parameter reads, as {@code SetNumZeroed} does; materials as for the index lookups.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setupDefaultCustomPrimitiveDataFromMaterials() {
        List<MaterialParam> read = new ArrayList<>();
        List<MaterialData> from = new ArrayList<>();
        int floats = 0;
        for (MaterialData material : drawnMaterialData()) {
            for (MaterialParam param : material.shader().params()) {
                if (param.usesCustomPrimitiveData()) {
                    read.add(param);
                    from.add(material);
                    floats = Math.max(
                            floats, param.primitiveDataIndex() + param.type().floats());
                }
            }
        }
        float[] next = Arrays.copyOf(
                customPrimitiveDataDefaults, Math.min(floats, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS));
        for (int i = 0; i < read.size(); i++) {
            MaterialValue value = from.get(i).param(read.get(i).name());
            if (value != null && value.type() == read.get(i).type()) {
                next = CustomPrimitiveData.withDefaults(next, read.get(i).primitiveDataIndex(), value.floats());
            }
        }
        if (!Arrays.equals(next, customPrimitiveDataDefaults)) {
            customPrimitiveDataDefaults = customPrimitiveDataDefaults(next);
            resetCustomPrimitiveData();
        }
    }

    /** A copy of the custom primitive data as last set: Unreal's {@code GetCustomPrimitiveData}. */
    public float[] getCustomPrimitiveData() {
        return customPrimitiveData == null ? customPrimitiveDataDefaults.clone() : customPrimitiveData.values();
    }

    /** A copy of the custom primitive data defaults: Unreal's {@code GetDefaultCustomPrimitiveData}. */
    public float[] getDefaultCustomPrimitiveData() {
        return customPrimitiveDataDefaults.clone();
    }

    /** Unreal's {@code SetDefaultCustomPrimitiveData}: the data goes back to the defaults only when they changed. */
    private void setDefaultCustomPrimitiveData(int dataIndex, float[] values) {
        float[] next = CustomPrimitiveData.withDefaults(customPrimitiveDataDefaults, dataIndex, values);
        if (next != customPrimitiveDataDefaults) {
            customPrimitiveDataDefaults = next;
            resetCustomPrimitiveData();
        }
    }

    /**
     * The first parameter of that name and kind in a material this renderer draws with, whether it reads custom
     * primitive data or not, as Unreal answers with the first material that has the name; null for none.
     */
    @Nullable
    private MaterialParam customPrimitiveDataParameter(@Nullable String name, boolean scalar) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        for (MaterialData material : drawnMaterialData()) {
            MaterialParam param = material.shader().param(name);
            if (param != null
                    && (scalar
                            ? param.type() == MaterialParamType.FLOAT
                            : param.type().floats() > 1)) {
                return param;
            }
        }
        return null;
    }

    /** The materials with a shader this renderer draws with: its slots', in slot order, then its overlays. */
    private List<MaterialData> drawnMaterialData() {
        resolve();
        List<MaterialData> out = new ArrayList<>();
        for (Material material : resolvedMaterials) {
            if (material instanceof MaterialData data) {
                out.add(data);
            }
        }
        for (Material material : resolvedOverlays) {
            if (material instanceof MaterialData data) {
                out.add(data);
            }
        }
        for (List<Material> slot : resolvedSlotOverlays) {
            for (Material material : slot) {
                if (material instanceof MaterialData data) {
                    out.add(data);
                }
            }
        }
        return out;
    }

    /** As many of {@code value}'s numbers as the parameter has. */
    private static float[] declared(MaterialParam param, Vector4f value) {
        return Arrays.copyOf(
                new float[] {value.x, value.y, value.z, value.w}, param.type().floats());
    }

    private static float[] floats(@Nullable List<Float> values) {
        if (values == null) {
            return NO_VALUES;
        }
        float[] out = new float[values.size()];
        for (int i = 0; i < out.length; i++) {
            Float value = values.get(i);
            out[i] = value == null ? 0f : value;
        }
        return out;
    }

    // ------------------------------------------------------------------ overlays (doc 48 §5.5)

    /**
     * The first overlay that is set; Get Overlay Materials gives the whole list.
     *
     * @param getMaterialSlot read the slot's own overlays rather than this renderer's
     * @param slotIndex       which slot, when {@code getMaterialSlot}
     * @return the material's reference, or empty for none
     * @implNote Unreal's {@code GetOverlayMaterial}, where there is only one overlay.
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
     * Sets the overlay to that one material, or clears the overlays for an empty one. A change on this renderer only:
     * not sent to the other side.
     *
     * @param newOverlayMaterial the material, or empty for none
     * @param setMaterialSlot    set one slot's overlays rather than this renderer's
     * @param slotIndex          which slot, when {@code setMaterialSlot}
     * @implNote Unreal's {@code SetOverlayMaterial}, which at runtime is not replicated either.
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
     * <p>A slot this renderer's mesh does not have is ignored.
     *
     * @param newOverlayMaterials the materials, in the order they are drawn
     * @param setMaterialSlot     set one slot's overlays rather than this renderer's
     * @param slotIndex           which slot, when {@code setMaterialSlot}
     * @implNote The slot rule follows Unreal, which grows its per-slot list only up to the mesh's material count.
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

    /**
     * How far from the camera overlays are still drawn; 0 for always.
     *
     * @implNote Unreal's {@code GetOverlayMaterialMaxDrawDistance}.
     */
    @ScriptCallable(pure = true, category = "es_material")
    public float getOverlayMaterialMaxDrawDistance() {
        return overlayMaxDrawDistance;
    }

    /**
     * Sets how far from the camera overlays are still drawn.
     *
     * @param maxDrawDistance blocks from the camera, 0 for always
     * @implNote Unreal's {@code SetOverlayMaterialMaxDrawDistance}.
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setOverlayMaterialMaxDrawDistance(float maxDrawDistance) {
        overlayMaxDrawDistance = Math.max(0f, maxDrawDistance);
        drawStateChanged();
    }

    public boolean castsShadow() {
        return castShadow;
    }

    public LightSampling lightSampling() {
        return lightSampling;
    }

    /** Sets where this mesh takes the level's light from. A change on this renderer only: not sent to the other side. */
    @ConfigSetter(field = "lightSampling")
    public void setLightSampling(LightSampling sampling) {
        lightSampling = sampling == null ? LightSampling.AUTO : sampling;
        drawStateChanged();
    }

    /**
     * Sets whether this mesh casts a shadow. A change on this renderer only: not sent to the other side.
     *
     * @param newCastShadow whether to cast a shadow
     * @implNote Unreal's {@code SetCastShadow}, which is not replicated either.
     */
    @ScriptCallable(each = true, category = "es_rendering")
    @ConfigSetter(field = "castShadow")
    public void setCastShadow(boolean newCastShadow) {
        castShadow = newCastShadow;
        drawStateChanged();
    }

    public boolean smoothsParameters() {
        return smoothParameters;
    }

    /**
     * Sets whether numbers set on the materials every tick are drawn moving smoothly between the ticks. Turned off,
     * a value on its way shows where it was last set from the next frame on. A change on this renderer only: not sent
     * to the other side.
     *
     * @param smooth whether to smooth them
     */
    @ScriptCallable(each = true, category = "es_material")
    public void setSmoothParameters(boolean smooth) {
        smoothParameters = smooth;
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
     * Whether this renderer's deformed vertices should be cached in a buffer — the author's answer, or
     * {@link DeformCacheUsage#AUTO} to let the renderer decide. Always {@code AUTO} here and overridden by the skinned
     * renderer: the cache is only for skinned meshes, so on a static mesh the choice would be a row that means nothing,
     * saved into every prefab that has one.
     */
    public DeformCacheUsage deformCacheUsage() {
        return DeformCacheUsage.AUTO;
    }

    /**
     * Whether this renderer may join an instanced batch; {@link #sortMode} whether its triangles are depth-sorted.
     * Both are settings of {@link MeshRendererComponent}, the renderer with translucent props that overlap themselves
     * (a sorted draw cannot be a shared one). Declared here so the drawer asks every renderer instead of testing its
     * type.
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
        drawStateChanged();
    }

    /** Every material it names: its slots', the overlays on all of them and each slot's own. */
    public List<String> materialRefs() {
        List<String> refs = new ArrayList<>();
        for (String slot : materials) {
            if (slot != null && !slot.isEmpty()) {
                refs.add(slot);
            }
        }
        refs.addAll(overlayMaterials);
        for (SlotOverlays overlays : slotOverlays) {
            refs.addAll(overlays.materials());
        }
        return refs;
    }

    private static final AtomicLong MATERIAL_REVISION = new AtomicLong();

    /** Bumped when a material asset is saved in the editor so live renderers re-resolve immediately. */
    public static void notifyMaterialsChanged() {
        MATERIAL_REVISION.incrementAndGet();
    }

    /** How many times {@link #notifyMaterialsChanged} has been called: what a holder of a resolved material compares. */
    public static long materialRevision() {
        return MATERIAL_REVISION.get();
    }

    private long seenMaterialRevision = -1L;

    protected void resolve() {
        long materialRev = MATERIAL_REVISION.get();
        // the common case, asked several times per renderer per frame: the very reference it resolved, which is
        // replaced and never changed, so its string is not read
        if (mesh == resolvedRef && seenMaterialRevision == materialRev && resolvedMesh != null && materialsResolved) {
            return;
        }
        boolean same = mesh.ref().equals(resolvedFor) && seenMaterialRevision == materialRev;
        // materialsResolved, not just "the mesh resolved": the library indexes providers on its own schedule, so a
        // material can still be missing on the pass that first finds the mesh, and latching it to null there leaves an
        // unassigned-looking slot that never repairs itself
        if (same && ((resolvedMesh != null && materialsResolved) || mesh.isEmpty())) {
            return;
        }
        if (same && retry.waiting()) {
            return; // unresolved: retry, but not on every call
        }
        resolvedFor = mesh.ref();
        resolvedRef = mesh;
        seenMaterialRevision = materialRev;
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
        // the @Configurable rows, the mesh's among them: without this call no annotated field here is rendered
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
                    "es.renderer.slot_overlays",
                    "es.renderer.slot_overlays.tips",
                    () -> s < slotOverlays.size() ? slotOverlays.get(s).materials() : List.of(),
                    list -> setOverlayMaterials(list, true, s)));
        }
        father.addConfigurator(overlayRows(
                "es.renderer.overlay_materials",
                "es.renderer.overlay_materials.tips",
                () -> overlayMaterials,
                list -> setOverlayMaterials(list, false, 0)));
        NumberConfigurator distance = new NumberConfigurator(
                "es.renderer.overlay_max_draw_distance",
                () -> overlayMaxDrawDistance,
                value -> setOverlayMaterialMaxDrawDistance(value.floatValue()),
                0f,
                true);
        distance.setRange(0f, 1024f);
        father.addConfigurator(distance.setTips("es.renderer.overlay_max_draw_distance.tips"));
        addCustomPrimitiveDataRows(father);
        addMorphRows(father);
    }

    /**
     * The custom primitive data defaults: a row for each parameter of this renderer's materials that reads from there,
     * named for it, then one for each number set that none of them reads now; nothing while there is neither.
     *
     * @implNote Unreal's Custom Primitive Data Defaults customization ({@code FCustomPrimitiveDataCustomization}), with
     *     its overlap warning and its Undeclared rows; its array add button is left out, as a number no material reads
     *     draws nothing.
     */
    private void addCustomPrimitiveDataRows(ConfiguratorGroup father) {
        List<MaterialParam> read = customPrimitiveDataParameters();
        boolean[] readAt = new boolean[MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS];
        for (MaterialParam param : read) {
            for (int i = param.primitiveDataIndex(); i < end(param); i++) {
                readAt[i] = true;
            }
        }
        List<Integer> unread = new ArrayList<>();
        for (int i = 0; i < customPrimitiveDataDefaults.length; i++) {
            if (!readAt[i]) {
                unread.add(i);
            }
        }
        if (read.isEmpty() && unread.isEmpty()) {
            return;
        }
        ConfiguratorGroup group = new ConfiguratorGroup("es.renderer.custom_primitive_data");
        group.setTips("es.renderer.custom_primitive_data.tips");
        for (MaterialParam param : read) {
            addCustomPrimitiveDataRow(group, param, read);
        }
        for (int index : unread) {
            group.addConfigurator(new NumberConfigurator(
                            "",
                            () -> defaultCustomPrimitiveDataAt(index),
                            value -> setDefaultCustomPrimitiveData(index, new float[] {value.floatValue()}),
                            0f,
                            false)
                    .setLabel(Component.translatable("es.renderer.custom_primitive_data.undeclared", index))
                    .setTips("es.renderer.custom_primitive_data.undeclared.tips"));
        }
        Configurator actions = new Configurator("");
        actions.addInlineChild(customPrimitiveDataButton(
                actions,
                "es.renderer.custom_primitive_data.from_materials",
                this::setupDefaultCustomPrimitiveDataFromMaterials));
        actions.addInlineChild(customPrimitiveDataButton(actions, "es.renderer.custom_primitive_data.clear", () -> {
            customPrimitiveDataDefaults = NO_CUSTOM_PRIMITIVE_DATA;
            resetCustomPrimitiveData();
        }));
        group.addConfigurator(actions);
        father.addConfigurator(group);
    }

    /** One parameter's rows: a number, a colour, or a number per axis, each saying which index it is. */
    private void addCustomPrimitiveDataRow(ConfiguratorGroup group, MaterialParam param, List<MaterialParam> read) {
        int index = param.primitiveDataIndex();
        List<Component> tips = new ArrayList<>();
        tips.add(
                param.tip().isEmpty()
                        ? Component.translatable("es.renderer.custom_primitive_data.param.tips", param.name())
                        : Component.literal(param.tip()));
        LinkedHashSet<String> overlapping = new LinkedHashSet<>();
        for (MaterialParam other : read) {
            if (!other.name().equals(param.name()) && other.primitiveDataIndex() < end(param) && index < end(other)) {
                overlapping.add(other.name());
            }
        }
        if (!overlapping.isEmpty()) {
            tips.add(Component.translatable(
                    "es.renderer.custom_primitive_data.overlap", String.join(", ", overlapping)));
        }
        Component[] tip = tips.toArray(Component[]::new);
        switch (param.type()) {
            case COLOR ->
                group.addConfigurator(new HDRColorConfigurator(
                                "[" + index + "] " + param.name(),
                                () -> {
                                    float[] rgba = new float[4];
                                    for (int i = 0; i < 4; i++) {
                                        rgba[i] = defaultCustomPrimitiveDataAt(index + i);
                                    }
                                    return HDRColor.fromPremultiplied(rgba[0], rgba[1], rgba[2], rgba[3]);
                                },
                                value -> {
                                    Vector4f rgba = value.toVector4f();
                                    setDefaultCustomPrimitiveData(index, new float[] {rgba.x, rgba.y, rgba.z, rgba.w});
                                },
                                HDRColor.fromPremultiplied(0f, 0f, 0f, 0f),
                                false,
                                true)
                        .setTips(tip));
            case FLOAT -> {
                NumberConfigurator row = new NumberConfigurator(
                        "[" + index + "] " + param.name(),
                        () -> defaultCustomPrimitiveDataAt(index),
                        value -> setDefaultCustomPrimitiveData(index, new float[] {value.floatValue()}),
                        0f,
                        false);
                if (param.max() > param.min()) {
                    row.setRange(param.min(), param.max()).setWheel((param.max() - param.min()) / 20f);
                }
                group.addConfigurator(row.setTips(tip));
            }
            default -> {
                String[] axes = {"x", "y", "z", "w"};
                for (int i = index; i < end(param); i++) {
                    int at = i;
                    group.addConfigurator(new NumberConfigurator(
                                    "[" + at + "] " + param.name() + "." + axes[at - index],
                                    () -> defaultCustomPrimitiveDataAt(at),
                                    value -> setDefaultCustomPrimitiveData(at, new float[] {value.floatValue()}),
                                    0f,
                                    false)
                            .setTips(tip));
                }
            }
        }
    }

    /** A button on the defaults' last row: an edit the Inspector records, after which the rows are built again. */
    private Button customPrimitiveDataButton(Configurator row, String key, Runnable edit) {
        Button button = new Button();
        button.setText(key, true)
                .setOnClick(event -> {
                    // through the row's writer: in a simulation's Inspector this is the server's copy, on its thread
                    row.write(() -> {
                        edit.run();
                        customPrimitiveDataRows++;
                    });
                    row.notifyChanges();
                })
                .layout(l -> l.flex(1).height(14));
        button.style(style -> style.tooltips(Component.translatable(key + ".tips")));
        return button;
    }

    /**
     * The parameters this renderer's materials read from custom primitive data, each once, by index: what its Details
     * rows are built from.
     */
    private List<MaterialParam> customPrimitiveDataParameters() {
        Map<String, MaterialParam> found = new LinkedHashMap<>();
        for (MaterialData material : drawnMaterialData()) {
            for (MaterialParam param : material.shader().params()) {
                if (param.usesCustomPrimitiveData()) {
                    found.putIfAbsent(param.name() + "|" + param.primitiveDataIndex() + "|" + param.type(), param);
                }
            }
        }
        List<MaterialParam> sorted = new ArrayList<>(found.values());
        sorted.sort((a, b) -> a.primitiveDataIndex() != b.primitiveDataIndex()
                ? Integer.compare(a.primitiveDataIndex(), b.primitiveDataIndex())
                : a.name().compareTo(b.name()));
        return sorted;
    }

    /** One past the last index a parameter reads, no further than there are numbers. */
    private static int end(MaterialParam param) {
        return Math.min(param.primitiveDataIndex() + param.type().floats(), MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS);
    }

    private float defaultCustomPrimitiveDataAt(int index) {
        return index < customPrimitiveDataDefaults.length ? customPrimitiveDataDefaults[index] : 0f;
    }

    /**
     * The custom primitive data rows follow the parameters the materials read and how many numbers are set, so they
     * move this too.
     */
    @Override
    public int detailsEpoch() {
        int epoch = 31 * (31 * super.detailsEpoch() + customPrimitiveDataRows) + customPrimitiveDataDefaults.length;
        for (MaterialParam param : customPrimitiveDataParameters()) {
            epoch = 31 * epoch + Objects.hash(param.name(), param.primitiveDataIndex(), param.type(), param.tip());
        }
        return epoch;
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
     * One row per morph target the resolved mesh carries (doc 31 §3.5). From the mesh's shapes, not the weight table,
     * as the material rows come from its slots: the mesh decides what exists, and a row per stored weight would show
     * nothing on the neutral face an author wants to start posing.
     *
     * <p>A shape an animation curve is driving is marked as such and shows what is drawn: the curve's, until a value
     * set here overrides it (Unreal's {@code SetMorphTarget}); dragging it back to 0 hands it to the curve.
     */
    private void addMorphRows(ConfiguratorGroup father) {
        Mesh resolved = mesh();
        if (resolved == null) {
            return;
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (int s = 0; s < resolved.submeshCount(); s++) {
            SubMesh submesh = resolved.submesh(s);
            for (int t = 0; t < submesh.morphTargetCount(); t++) {
                names.add(submesh.morphTarget(t).name());
            }
        }
        for (String name : names) {
            var row = new NumberConfigurator(
                    name, () -> morphWeight(name), value -> setMorphWeight(name, value.floatValue()), 0f, false);
            row.setRange(0f, 1f);
            if (isCurveDriven(name)) {
                row.setTips(Component.translatable("es.renderer.morph.curve_driven"));
            }
            father.addConfigurator(row);
        }
    }

    /**
     * Drops what was resolved: a load can change the mesh reference, and the next resolve re-sizes {@link #materials}
     * to its slot count, which the inspector rows are derived from.
     */
    @Override
    public void afterDeserialize() {
        invalidate();
        customPrimitiveDataDefaults = customPrimitiveDataDefaults(customPrimitiveDataDefaults);
        // set from the defaults just loaded the next time it is asked for
        customPrimitiveData = null;
    }
}
