package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * "This object is an instance of prefab X" — nested prefabs (design doc 17 §3'.2).
 *
 * <p>This is deliberately a component rather than a first-class "an entity has several prefabs":
 * putting a sword on a hand means adding a node under {@code hand.R}, and a flat list of prefabs
 * immediately raises "which of them is mounted on which". Keeping a single root and a single
 * transform hierarchy is what makes mount points expressible at all. Unity's nested prefabs and
 * Unreal's {@code ChildActorComponent} are the same shape.
 *
 * <p>The expanded content is marked {@linkplain ESObject#isDerived() derived}: it belongs to the
 * referenced prefab, so it is never written into the referencing one — editing the sword prefab
 * changes every sword, which is the entire point of the reference.
 */
public class PrefabInstanceComponent extends ESComponent {

    @Configurable(name = "entitystudio.prefab_instance.prefab")
    private String prefabRef = "";

    @Nullable
    private ESObject expanded;
    @Nullable
    private String expandedFor;
    private int retryCooldown;

    @Override
    public String type() {
        return "prefab_instance";
    }

    public String prefabRef() {
        return prefabRef;
    }

    public void setPrefabRef(String prefabRef) {
        String value = prefabRef == null ? "" : prefabRef;
        if (value.equals(this.prefabRef)) {
            return;
        }
        this.prefabRef = value;
        this.expandedFor = null;
    }

    /** The instantiated content, or null while the reference does not resolve. */
    @Nullable
    public ESObject expanded() {
        return expanded;
    }

    @Override
    public void updateFrame(float partialTicks) {
        resolve();
    }

    @Override
    public void updateTick() {
        resolve();
    }

    @Override
    public void onDetach() {
        detachExpanded();
        expandedFor = null;
    }

    private void resolve() {
        if (prefabRef.equals(expandedFor) && (expanded != null || prefabRef.isEmpty())) {
            return;
        }
        // a referenced prefab may not have been scanned yet (the library refreshes on a timer), so
        // retry — but on a cooldown, or a missing asset re-reads the folder every frame
        if (prefabRef.equals(expandedFor) && --retryCooldown > 0) {
            return;
        }
        retryCooldown = 60;
        expandedFor = prefabRef;
        detachExpanded();
        if (prefabRef.isEmpty() || owner == null) {
            return;
        }
        ESObject content = PrefabAssets.instantiatePrefab(prefabRef);
        if (content == null) {
            return;
        }
        content.setDerived(true);
        content.setPoseBoundary(true);
        matchUnitScale(content);
        owner.addChild(content);
        expanded = content;
    }

    /**
     * Rescales the nested prefab into the host's units.
     *
     * <p>glTF has no unit convention, so two prefabs from two sources are routinely authored at
     * wildly different scales — the Khronos Fox is ~100 model units tall, a Mixamo rig ~1. An
     * entity normalises its own root against the height recorded at import
     * ({@link ESObject#unitHeight()}), but a nested prefab sits <i>inside</i> that already-scaled
     * space, so without this a correctly mounted sword is a sub-pixel speck at the character's
     * hand — positioned perfectly, and invisible.
     *
     * <p>Both heights are "how many model units one character-height is", so their ratio is the
     * conversion. Unknown on either side (0) means the asset never recorded one, and guessing would
     * be worse than leaving it alone.
     */
    /**
     * The unit height of the prefab this component lives in — the nearest ancestor that declares
     * one, not the outermost root: nest twice and the outermost root is a different asset in a
     * different unit space.
     */
    private float enclosingUnitHeight() {
        for (ESObject object = owner; object != null; object = object.parent()) {
            if (object.unitHeight() > 0f) {
                return object.unitHeight();
            }
        }
        return 0f;
    }

    private void matchUnitScale(ESObject content) {
        if (owner == null) {
            return;
        }
        float hostUnit = enclosingUnitHeight();
        float nestedUnit = content.unitHeight();
        if (hostUnit > 1e-4f && nestedUnit > 1e-4f) {
            float ratio = hostUnit / nestedUnit;
            content.localScale().mul(ratio);
        }
    }

    private void detachExpanded() {
        if (expanded != null) {
            expanded.setParent(null, false);
            expanded = null;
        }
    }

    @Override
    public CompoundTag serialize() {
        CompoundTag tag = new CompoundTag();
        tag.putString("prefab", prefabRef);
        return tag;
    }

    @Override
    public void deserialize(CompoundTag tag) {
        setPrefabRef(tag.getString("prefab"));
    }
}
