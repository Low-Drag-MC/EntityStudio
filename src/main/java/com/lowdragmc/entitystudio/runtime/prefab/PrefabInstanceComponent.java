package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.resources.ResourceLocation;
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

    /**
     * Which prefab, as a {@link ResourceLocation} in text form.
     *
     * <p>Text rather than a {@code ResourceLocation} field because that is what LDLib2's configurator
     * can edit out of the box, and text rather than the {@code AssetRef} picker this used to be
     * because prefabs are no longer a resource-panel resource — they are files named by an id, the
     * same way a model or a texture is. An unparseable value resolves to nothing, which is what a
     * missing prefab already did.
     */
    @Configurable(name = "entitystudio.prefab_instance.prefab")
    private String prefab = "";

    @Nullable
    private ESObject expanded;
    @Nullable
    private String expandedFor;
    private int retryCooldown;

    @Override
    public String type() {
        return "prefab_instance";
    }

    /** The id this names, or null when it is unset or not a legal one. */
    @Nullable
    public ResourceLocation prefabId() {
        return prefab.isEmpty() ? null : ResourceLocation.tryParse(prefab);
    }

    public String prefabRef() {
        return prefab;
    }

    public void setPrefabId(@Nullable ResourceLocation id) {
        setPrefab(id == null ? "" : id.toString());
    }

    /**
     * The one write path. {@code @ConfigSetter} makes LDLib2 call this instead of assigning the
     * field, on the inspector path <b>and</b> on the deserialization path.
     *
     * <p>Belt and braces rather than the thing that makes it work: {@link #resolve()} already
     * notices a changed reference by comparing it against {@link #expandedFor}, so removing this
     * annotation breaks nothing today (verified by deleting it and re-running
     * {@code ComponentInvalidationTest}). It stays because clearing the cache at the moment of the
     * write is the cheaper and more obvious contract, and because the next field added here may not
     * be one {@code resolve()} compares.
     */
    @ConfigSetter(field = "prefab")
    public void setPrefab(String value) {
        String next = value == null ? "" : value;
        if (next.equals(this.prefab)) {
            return;
        }
        this.prefab = next;
        this.expandedFor = null;
    }

    /** The instantiated content, or null while the reference does not resolve. */
    @Nullable
    public ESObject expanded() {
        return expanded;
    }

    /**
     * Expanding a nested prefab is <b>structure</b>, so it happens on the tick and not on the frame.
     *
     * <p>It used to do both, which was harmless only because the server had no trees: a structural
     * change driven by the display would simply never happen on a server, and a nested prefab that
     * exists on one side and not the other cannot have its state addressed.
     */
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
        ResourceLocation id = prefabId();
        if (prefab.equals(expandedFor) && (expanded != null || id == null)) {
            return;
        }
        // a referenced prefab may not have been scanned yet (the library refreshes on a timer), so
        // retry — but on a cooldown, or a missing asset re-reads the folder every frame
        if (prefab.equals(expandedFor) && --retryCooldown > 0) {
            return;
        }
        retryCooldown = 60;
        expandedFor = prefab;
        detachExpanded();
        if (id == null || owner == null) {
            return;
        }
        ESObject content = assets().instantiate(id);
        if (content == null) {
            return;
        }
        content.setDerived(true);
        content.setPrefabBoundary(true);
        matchUnitScale(content);
        owner.addChild(content);
        expanded = content;
    }

    /**
     * The unit height of the prefab this component lives in — the nearest ancestor that declares
     * one, not the outermost root: nest twice and the outermost root is a different asset in a
     * different unit space. See {@link #matchUnitScale} for what it is for.
     */
    private float enclosingUnitHeight() {
        for (ESObject object = owner; object != null; object = object.parent()) {
            if (object.unitHeight() > 0f) {
                return object.unitHeight();
            }
        }
        return 0f;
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
    private void matchUnitScale(ESObject content) {
        if (owner == null) {
            return;
        }
        float hostUnit = enclosingUnitHeight();
        float nestedUnit = content.unitHeight();
        if (hostUnit > 1e-4f && nestedUnit > 1e-4f) {
            float ratio = hostUnit / nestedUnit;
            content.transform().localScale().mul(ratio);
        }
    }

    private void detachExpanded() {
        if (expanded != null) {
            expanded.setParent(null, false);
            expanded = null;
        }
    }

    // serialize / deserialize: none. One annotated field is the whole of this component's data.
}
