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

    /**
     * How long to wait before asking the library again for a prefab it did not have.
     *
     * <p>A referenced prefab may simply not have been scanned yet — the library refreshes on a timer —
     * so giving up after one look would be a sword that never appears. Re-reading the folder every
     * tick is the other failure, and it is the one that is silent.
     */
    private static final int RETRY_TICKS = 60;

    @Nullable
    private ESObject expanded;
    @Nullable
    private String expandedFor;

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
        lookAgain();
    }

    /**
     * Something that could change the answer happened — resolve on the next tick, at full rate.
     *
     * <p>Needed because {@link #resolve()} switches its own tick off once there is nothing left for it
     * to do, which is the normal state of a nested prefab reference: resolved, and never asked again
     * for the rest of the entity's life. Every way the answer can change has to come back through
     * here, or it changes and nothing notices.
     */
    private void lookAgain() {
        setTickInterval(1);
        setTickEnabled(true);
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
     *
     * <p>Ticks first of everything ({@code TickOrder.STRUCTURE}), because this is what puts objects in
     * the tree that the rest of the tick is about.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        resolve();
    }

    /**
     * Coming back into a running tree is a reason to look again: the library may have gained the
     * prefab while this was switched off, and there is nothing else that would notice.
     */
    @Override
    public void onEnable() {
        lookAgain();
    }

    @Override
    public void onDetach() {
        detachExpanded();
        expandedFor = null;
        lookAgain();
    }

    /**
     * Instantiates the referenced prefab under the owner, and then <b>stops asking</b>.
     *
     * <p>The three states this can be in are the whole of it, and each one says how often to come back:
     *
     * <ul>
     *   <li><b>Settled</b> — expanded, or naming nothing. Switches its own tick off; only
     *       {@link #lookAgain()} brings it back, and every way the answer can change goes through there.
     *   <li><b>Waiting</b> — names a prefab this side has not got. Once every {@link #RETRY_TICKS},
     *       because the library refreshes on a timer and this may simply be early.
     *   <li><b>Changed</b> — the reference is not the one that was expanded. Do it now.
     * </ul>
     *
     * <p>All three used to be one hand-written countdown, and there were five of those in this
     * codebase before {@link #setTickInterval} existed.
     */
    private void resolve() {
        ResourceLocation id = prefabId();
        if (prefab.equals(expandedFor)) {
            if (expanded != null || id == null) {
                setTickEnabled(false);
                return;
            }
            setTickInterval(RETRY_TICKS);
        }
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
        setTickEnabled(false);
    }

    /**
     * Takes the space it is being dropped into back out of the nested prefab's own scale.
     *
     * <p>glTF has no unit convention, so two prefabs from two sources are routinely authored at
     * wildly different scales — the Khronos fox is 79 model units tall, a Mixamo rig about 1 — and
     * each carries, on its own root, the scale that puts <i>it</i> into blocks. A nested prefab sits
     * inside a space that has already been scaled by its host's, so leaving its own scale on top
     * would square the conversion: a correctly mounted sword is a sub-pixel speck at the
     * character's hand — positioned perfectly, and invisible.
     *
     * <p>What is divided out is the scale <b>accumulated down to this object</b>, straight off
     * {@code localToWorld}, so the content's root ends up at exactly the world scale its asset asks
     * for. ⚠️ Not "the scale of the nearest ancestor that records a height", which is the obvious
     * reading and is wrong the moment anything nests twice: <i>this</i> method has already rewritten
     * that ancestor's scale, so a gem in a sword in a character divided by the sword's <i>adjusted</i>
     * number and came out a hundred times too small. The accumulated matrix has no such memory, and
     * it also picks up a scale on an intermediate bone, which the old ratio silently ignored.
     */
    private void matchUnitScale(ESObject content) {
        if (owner == null) {
            return;
        }
        // allocated rather than pooled: this runs once, when a nested prefab is expanded
        float enclosing = owner.transform().localToWorld().getScale(new org.joml.Vector3f()).x();
        if (enclosing > 1e-6f) {
            content.transform().localScale().div(enclosing);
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
