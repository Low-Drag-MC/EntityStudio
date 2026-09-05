package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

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
     * The material for one submesh slot, or null when the slot is unassigned or unresolved.
     *
     * <p>Public because the drawer is a separate object in another package — which is the point:
     * the component holds what a material assignment <i>is</i>, and drawing reads it.
     */
    @Nullable
    public MaterialData materialForSlot(int slot) {
        return slot >= 0 && slot < resolvedMaterials.length ? resolvedMaterials[slot] : null;
    }

    /**
     * The entity this renderer's tree runs on, or null — the editor previews a tree with no entity,
     * and so does a tree that is built and not yet adopted.
     *
     * <p>For the drawer, and for one reason: a material may name the wearer's own skin
     * ({@link MaterialData#PLAYER_SKIN}), and which texture that is depends on who is wearing the
     * mesh. Nothing else about drawing needs the entity, so nothing else is exposed.
     */
    @Nullable
    public Entity hostEntity() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.host();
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
        resolvedMesh = assets().mesh(mesh.ref());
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
                resolvedMaterials[slot] = assets().material(materials[slot]);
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
