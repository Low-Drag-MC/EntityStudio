package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.state.ESStateShadow;
import com.lowdragmc.entitystudio.core.util.Destroyable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * A component attached to an {@link ESObject} — the Unity Component analog and the framework's
 * primary extension point: rendering, animation, collision (P2), FX all attach here. Components are
 * pure behavior + data; the object owns the transform and the hierarchy.
 *
 * <p><b>There is no {@code draw} here</b> (design doc 17 §3'.1). Every component exists on both
 * sides — the server has to know that an object carries a renderer, which bone it hangs off and how
 * big it is — but only the client executes a draw. So drawing is a <i>capability</i> a component
 * may additionally implement ({@code client/prefab/IPrefabRenderer}), and this base class holds
 * only structure and state. The same reasoning is why Unreal's dedicated server still owns its
 * SkeletalMeshComponents.
 *
 * <p><b>Annotated fields are the component's data.</b> {@link IConfigurable} turns
 * {@code @Configurable} fields into inspector rows and {@link IPersistedSerializable} writes the
 * same fields (plus {@code @Persisted} ones) to NBT, so the usual component declares its state once
 * and writes no serialization code. Annotations are here to remove boilerplate, not to be
 * mandatory: anything genuinely awkward to express — dynamic row counts,
 * the replication payload — stays an ordinary method.
 *
 * <p>⚠️⚠️ <b>A field initialiser here must not touch a Minecraft registry</b> — no
 * {@code ItemStack.EMPTY}, no {@code Blocks.AIR.defaultBlockState()}. {@code ESCommonComponentsTest}
 * constructs one of every shipped type in a plain JUnit JVM, where those throw "Not bootstrapped",
 * and the test side cannot fix it either: NeoForge's {@code FeatureFlags} needs FML's mod list.
 * Default such a field to <b>null</b> and resolve it where it is used — LDLib2 persists and restores
 * a null field as one ({@code IDirectAccessor.readField}), so the saved shape is unaffected.
 *
 * <p><b>From a script</b> (doc 47) what every component has — its switch, its object — is called on a component
 * wired in: there is no one kind of component to look for below an object ({@code MemberTargets}).
 */
@ScriptClass(category = "es_script")
public abstract class ESComponent implements IConfigurable, IPersistedSerializable, ESTarget, Destroyable {

    /** {@link #updates} bit: this class overrides {@link #updateTick}. */
    static final int TICKS = 1;
    /** {@link #updates} bit: this class overrides {@link #updateFrame}. */
    static final int FRAMES = 2;
    /** {@link #updates} bit: this class overrides {@link #evaluateFrame}. */
    static final int PARALLEL = 4;
    /** {@link #updates} bit: this class overrides {@link #afterFrame}. */
    static final int AFTER = 8;

    /**
     * <b>Which update hooks a class overrides</b>, worked out once per class and never declared.
     *
     * <p>⚠️ <b>This replaced a declaration, and the reason is that a declaration can disagree with the
     * class.</b> Taking part used to be {@code ESComponentType.neverTicks()} — opt-<i>out</i>, chosen
     * because opt-in's mistake ("I overrode it and forgot to say so") is silent, and paid for by
     * virtual-calling into an empty method for every component that had nothing to do. There was a
     * reflection test to catch the disagreement, and it could only cover the types this mod ships.
     *
     * <p>Deriving it removes the choice. There is one source of truth — the class — so opt-in is
     * free of its own failure mode, add-ons get the same guarantee as we do without a test, and a
     * component that does no per-tick work is not in any list to be called.
     *
     * <p>{@link ClassValue} rather than a map: it is the JDK's class-keyed cache, it does not hold a
     * class loader alive, and the answer is read once per component <b>construction</b> — never per
     * tick, where it is a field read of {@link #updates}.
     */
    private static final ClassValue<Integer> OVERRIDDEN_HOOKS = new ClassValue<>() {
        @Override
        protected Integer computeValue(Class<?> type) {
            return (overrides(type, "updateTick", float.class) ? TICKS : 0)
                    | (overrides(type, "updateFrame", float.class) ? FRAMES : 0)
                    | (overrides(type, "evaluateFrame") ? PARALLEL : 0)
                    | (overrides(type, "afterFrame", float.class) ? AFTER : 0);
        }
    };

    /**
     * Whether anything between {@code type} and {@link ESComponent} declares {@code name(params)}.
     *
     * <p>Walked rather than asked with {@code getMethod}, which would find the base class's own and
     * answer yes for everybody. Abstract intermediates count: {@code MovementComponent} declares
     * {@code updateTick} and {@code CharacterMovementComponent} inherits it.
     */
    private static boolean overrides(Class<?> type, String name, Class<?>... params) {
        for (Class<?> c = type; c != null && c != ESComponent.class; c = c.getSuperclass()) {
            for (var method : c.getDeclaredMethods()) {
                if (method.getName().equals(name)
                        && java.util.Arrays.equals(method.getParameterTypes(), params)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Which of {@link #TICKS} / {@link #FRAMES} this component's class takes part in. */
    private final int updates = OVERRIDDEN_HOOKS.get(getClass());

    @Nullable
    protected ESObject owner;

    /**
     * Persistent identity (Unity's component fileID), unique per object. References and overrides use
     * it instead of an index, which reordering would silently retarget (doc 42 §2.2). Saved in the
     * envelope beside {@link #type()}, not in {@link #serialize()}.
     */
    @Nullable
    private UUID id;   // minted on first use: copies and loads assign one, so most never need a random one

    /**
     * <b>Whether this component runs</b> — Unity's {@code Behaviour.enabled}, Unreal's
     * {@code bIsActive}. Declared here rather than repeated per component.
     *
     * <p>⚠️ {@code @Persisted} rather than {@code @Configurable}, and the difference is only that it
     * is <b>not</b> a row: it lives on the component's header bar, at the start, the way Unity and
     * Unreal both draw it. LDLib2 reads either annotation for NBT and the key is the field name for
     * both, so the saved bytes are the same as when this was a row. See
     * {@code ESObjectInspector.decorateComponentBar}.
     */
    @Persisted
    private boolean enabled = true;

    /**
     * <b>Whether this component is running</b> — the pushed answer that {@link #isActive()} reads,
     * and equivalently "has {@link #onEnable()} been delivered without an {@link #onDisable()} after
     * it".
     *
     * <p>Those are one field because they are one fact. What every walk that changes the answer does
     * is compute it for a subtree and hand it to {@link #setTreeActive}, which compares it against
     * this — so the comparison that detects a transition and the value everybody reads are the same
     * thing, and cannot drift apart.
     *
     * <p>⚠️ It is a <i>remembered</i> answer, so it is checked against the walk it replaced:
     * {@link #isActiveByWalk()}, over whole trees, in {@code ComponentActiveCacheTest}.
     */
    private boolean notifiedActive;

    /** Whether {@link #onLoaded()} has run. Once ever, not once per activation. */
    private boolean loaded;

    /** Stable registry key used for serialization dispatch (see {@link ESComponents}). */
    public abstract String type();

    /**
     * Everything true of this <b>kind</b> of component — how it is drawn, whether two may share an
     * object, what to call it in a menu. See {@link ESComponentType}.
     *
     * <p>Resolved from {@link #type()} once and kept, because the thing that asks most often is the
     * per-frame draw walk: it wants an array subscript, and a map lookup per component per frame is
     * what this replaced. Never null — an id nobody registered gets an unregistered type rather than
     * a special case at every call site.
     */
    public final ESComponentType componentType() {
        ESComponentType resolved = cachedType;
        if (resolved == null) {
            resolved = ESComponents.of(type());
            // ⚠️ Only a REGISTERED answer is remembered, and that condition is the whole point. An
            // unregistered type is not a settled answer, it is "nothing has declared this yet" — and
            // a component built before its own type was declared would otherwise keep saying that
            // for ever: no index, so never drawn and never animated; ticks and duplicates as the
            // defaults guess, not as the kind declares — two questions the tree asks.
            // Every one of those failures is silent, which is what makes it worth a branch.
            if (resolved.isRegistered()) {
                cachedType = resolved;
            }
        }
        return resolved;
    }

    @Nullable
    private ESComponentType cachedType;

    @Override
    public String getConfigurableName() {
        return type();
    }

    void setOwner(@Nullable ESObject owner) {
        this.owner = owner;
    }

    public final UUID id() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        return id;
    }

    /** Only envelope readers and copies assign ids. */
    void setId(UUID id) {
        this.id = id;
    }

    /**
     * The derived id of a component saved without one: stable across loads, and the formula old
     * {@code {object, type, index}} {@link ESComponentRef}s convert with.
     */
    public static UUID legacyId(UUID object, String type, int indexOfType) {
        return UUID.nameUUIDFromBytes((object + "|" + type + "|" + indexOfType)
                .getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The object this component sits on — the way back from a component to an object pin.
     *
     * @return the object, or nothing for a component on none
     */
    @Nullable
    @ScriptCallable(name = "getComponentOwner", pure = true)
    public ESObject owner() {
        return owner;
    }

    /** A component names the place it sits at: its {@link #owner()}. See {@link ESTarget}. */
    @Override
    @Nullable
    public final ESObject targetObject() {
        return owner;
    }

    /**
     * The tree this component is part of, or null when it is not in one.
     *
     * <p>Everything about where this component is running hangs off it: the asset library, the host
     * entity, the play gate, whether it may write to the host — and, through
     * {@link PrefabInstance#entity()}, the <b>other</b> trees mounted on the same entity, which is
     * how wings on a boss read the boss's mover.
     *
     * <p>Null is ordinary and must be handled rather than assumed away: a component that has been
     * detached, or one on a tree that was built and not yet adopted, is genuinely nowhere.
     */
    @Nullable
    protected PrefabInstance tree() {
        return owner == null ? null : owner.tree();
    }

    /**
     * The entity this component's tree runs on, or null — the editor previews a tree with no entity.
     *
     * <p>Public because what needs it is the client-side drawers, which live in another package: a
     * material may name the wearer's own skin, an item renderer reads the wearer's inventory. "Which
     * body is this on" is a question about the tree rather than about a kind of component, so it is
     * answered once, here.
     */
    @Nullable
    public net.minecraft.world.entity.Entity hostEntity() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.host();
    }

    /**
     * The level this component's tree is in — its entity's, or the one it was put in by itself — or null in an
     * editor. ⚠️ Ask this, not {@link #hostEntity()}, for a level or a side: a tree standing in the level with no
     * entity under it has one.
     */
    @Nullable
    public net.minecraft.world.level.Level level() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.level();
    }

    /**
     * Whether this component's tree is being <b>looked at</b> rather than played — the prefab
     * document, and every preview viewport ({@link PrefabInstance#isEditor()}).
     *
     * <p>Public for the same reason {@link #hostEntity()} is: a drawer may stand in for a missing
     * host in a preview and nowhere else.
     */
    public boolean isEditorTree() {
        PrefabInstance tree = tree();
        return tree != null && tree.isEditor();
    }

    /**
     * The asset library <b>of the side this component's tree is on</b>.
     *
     * <p>Never a global: the same class runs in the editor, on a client entity and on a server
     * entity in one process, and the three have different libraries — the server's deliberately
     * loads no client-only kind. The answer travels with the tree ({@link PrefabInstance#assets()}),
     * so a component gets the right one by asking rather than by being on the right side.
     *
     * <p>A component with no tree resolves only what is built in code: it is not anywhere, so there is
     * no library it could mean.
     */
    protected ESAssets assets() {
        PrefabInstance tree = tree();
        return tree == null ? ESAssets.NONE : tree.assets();
    }

    // ---- the switch ----

    /**
     * Whether this component is switched on — the reading half of Set Component Enabled, its own switch whatever its
     * object's is.
     */
    @ScriptCallable(name = "isComponentEnabled", pure = true)
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * <b>Is this component actually running.</b> Its own flag, its object's, every ancestor's, and
     * whether the tree is owned by anything.
     *
     * <p><b>One field read</b>, because the answer is <i>pushed</i>: every path that can change it —
     * a flag flipped anywhere up the chain, a branch reparented, a tree adopted or destroyed — walks
     * the affected subtree and tells each component, synchronously, inside the same call. So it still
     * does not wait for a tick to become true, which is the property that matters:
     * {@code drivingMover} asks this to decide whether vanilla or a mover moves a body, and an answer
     * that only arrived one tick later would be one tick of nothing moving the body at all.
     *
     * <p>It has to be one read rather than a walk because of where it is asked. Every suppression of
     * vanilla goes through {@code DrivenEntities.isDriven} → {@code drivingMover}; the per-tick pump
     * asks it once per component ({@link #pollTick()}), and so does the per-frame animator walk.
     * Walking to the root for each of those is a walk per component per frame.
     *
     * <p>⚠️ A remembered answer is only worth having if it cannot drift, so it is checked against the
     * walk it replaces — {@link #isActiveByWalk()} — over whole trees, after every operation that can
     * change it. That is Unreal's own pattern for a cached answer of exactly this kind
     * ({@code checkSlow(OwnerPrivate == GetActorOwnerNoninline())}), and this codebase already uses
     * it for {@link ESObject#tree()}.
     */
    public final boolean isActive() {
        return notifiedActive;
    }

    /**
     * The same question worked out from the flags instead of remembered — <b>the reference answer</b>.
     *
     * <p>Not for production: it is a walk to the root, which is the thing {@link #isActive()} exists
     * to avoid. It is here so a test can assert that the two agree, because a pushed answer that
     * misses a path fails silently and in the worst possible way — a mover that is running and
     * reports that it is not hands its body straight back to vanilla.
     */
    final boolean isActiveByWalk() {
        return enabled && owner != null && owner.isActiveInTree();
    }

    /**
     * Switches this component on or off — Unity's {@code Behaviour.enabled}, the switch on its bar in the Inspector.
     * Off, a component stops ticking, a script stops hearing input, rpc and montage events, a renderer stops drawing.
     *
     * @param enabled on or off
     * @implNote Delivering {@link #onEnable} or {@link #onDisable} now.
     */
    @ScriptCallable(name = "setComponentEnabled")
    public void setEnabled(boolean enabled) {
        if (this.enabled == enabled) {
            return;
        }
        this.enabled = enabled;
        setTreeActive(owner != null && owner.isActiveInTree());
    }

    /**
     * Delivers a change of {@link #isActive()}, given what the owning object has worked out about
     * itself and its ancestors. Called by {@link ESObject}; nothing else should.
     *
     * <p>The owner's half is passed in rather than asked for, because the caller is normally walking
     * a subtree and already knows it — asking would be a walk back up to the root per component.
     */
    final void setTreeActive(boolean ownerActive) {
        boolean active = ownerActive && enabled;
        if (active == notifiedActive) {
            return;
        }
        notifiedActive = active;
        if (active) {
            if (!loaded) {
                loaded = true;
                onLoaded();
            }
            onEnable();
        } else {
            onDisable();
        }
    }

    // ---- lifecycle ----

    /**
     * Called once the component is on an object.
     *
     * <p>⚠️ <b>The owner is all it is promised.</b> At this moment the object may have no parent, no
     * children and no tree: deserialization attaches a component before it attaches the object's
     * children, and the whole tree is adopted later still. A component that looks around here finds
     * half a document and no library, and the failure is silent — it resolves nothing and carries on.
     * Use {@link #onLoaded()} for anything that needs the tree.
     */
    public void onAttach() {
    }

    public void onDetach() {
    }

    /**
     * <b>The tree is whole, owned, and about to run</b> — Unity's {@code Awake}, Unreal's
     * {@code InitializeComponent}. Called once, immediately before the first {@link #onEnable()}.
     *
     * <p>The moment {@link #onAttach()} cannot offer: every object of the tree exists, the parent
     * chain is complete, and {@code tree()} answers — so a component may resolve references, look up
     * a sibling, or ask which side it is on.
     *
     * <p>It is a structural moment rather than a tick, so it happens the instant a
     * {@link PrefabInstance} takes ownership. A component that is disabled at that point waits: like
     * {@code Awake}, this arrives on the first activation and never fires for something that is
     * never switched on.
     */
    public void onLoaded() {
    }

    /**
     * <b>This component has started running.</b> Its flag, its object's, and every ancestor's are on,
     * and the tree has an owner.
     *
     * <p>Fires on every activation, not just the first — including one caused entirely by an
     * ancestor, which the component itself has no way to notice.
     */
    public void onEnable() {
    }

    /**
     * <b>The tree has been put into play</b> — Unreal's {@code BeginPlay}, delivered by
     * {@link PrefabInstance#beginPlay()} once whatever spawned it has set what it was spawned with.
     *
     * <p>A prefab placed in the world by itself gets it the moment it is spawned, as an actor spawned in
     * Unreal does. ⚠️ A tree mounted on an entity does not go through it: its scripts begin on their first
     * tick, after the entity's runtime has numbered its remote calls — see {@code ScriptComponent}.
     */
    public void onBeginPlay() {
    }

    /**
     * <b>This component has stopped running</b> — switched off, its object or an ancestor switched
     * off, detached from the tree, removed, or its tree destroyed.
     *
     * <p><b>Where a component lets go.</b> Anything it was holding on the rest of the tree's behalf
     * belongs here: {@code PoseSourceComponent} hands the bones back their own transforms, because a
     * rig still bound to a pose nobody is evaluating freezes mid-stride and nothing says why.
     *
     * <p>Always paired with an {@link #onEnable()} that came before it, and always delivered before
     * the component can no longer reach what it needs to release — before {@link #onDetach()},
     * before {@link #onDestroy()}, before the owner is cleared.
     */
    public void onDisable() {
    }

    /**
     * <b>This component is finished with.</b> The last call it ever gets.
     *
     * <p>Two ways to arrive here, and both are final:
     *
     * <ul>
     *   <li><b>The tree is gone</b> — an entity despawned, a mount was removed, a level unloaded, a
     *       document was closed. {@code PrefabInstance.destroy()}.
     *   <li><b>The component was taken off its object</b> — the Inspector's remove button, an
     *       importer stripping one component before adding another. {@link ESObject#removeComponent}.
     * </ul>
     *
     * <p>Both matter because <b>only one of the two used to fire it</b>, so a component that closed
     * a handle here was released when its entity despawned and leaked when somebody deleted it. That
     * is also why {@link #onDetach()} is not enough on its own: it is the exact mirror image, firing
     * on removal and not on teardown. Unreal fires {@code OnComponentDestroyed} on both paths and so
     * does Unity's {@code OnDestroy}; see {@link ESObject#removeComponent}.
     *
     * <p>{@link #onDisable()} has already run by the time this arrives, so <b>releasing belongs
     * there</b> — that is the call that is promised it can still reach the tree. This is for what only
     * makes sense once: closing a handle, dropping a cache keyed on this instance.
     */
    public void onDestroy() {
    }

    /**
     * Multiplies every <b>distance this component authored</b> by {@code factor} — an offset, a
     * radius, a reach. Nothing else: an angle, a damping and a weight are not lengths.
     *
     * <p>Only {@code PrefabFile}'s "this tree is in the model's old units" migration calls it, and
     * that is the whole reason it exists rather than being folded into deserialization: it is a
     * statement about a <i>file</i>, not about a component. A component with no distances on it —
     * most of them — needs no override.
     */
    public void scaleAuthoredOffsets(float factor) {
    }

    /** Set by {@link #destroy()}; see there for why once really has to mean once. */
    private boolean destroyed;

    /**
     * Delivers {@link #onDestroy()}, <b>once ever</b>. Called by {@link ESObject}; nothing else should.
     *
     * <p>Guarded by a flag rather than by hope, because there are now two ways to arrive and they can
     * both happen to the same component: a tree is destroyed, and then something removes a component
     * from it — an editor closing a document and rebuilding its Inspector over the top. That is the
     * same argument {@code PrefabInstance.destroy()} already makes one level up, and it is not
     * theoretical there either. A second {@code onDestroy} is not a harmless repeat: it is the last
     * call a component gets, which is exactly where a handle gets closed, so the second one closes it
     * again.
     */
    final void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        onDestroy();
        // after onDestroy, which may still want to clear or read its own: what it left behind goes
        // with it, as Unreal clears a destroyed object's timers
        ESTimers timers = timers();
        if (timers != null) {
            timers.clearAll(this);
        }
    }

    /**
     * Whether {@link #destroy()} has run — its tree thrown away, or it taken off its object — Unreal's component marked
     * garbage ({@code DestroyComponent}, {@code ActorComponent.cpp:2204}; its actor's, {@code LevelActor.cpp:1057}).
     */
    @Override
    public boolean isDestroyed() {
        return destroyed;
    }

    /**
     * The tree's timers — Unreal's world timer manager, one per prefab tree ({@link ESTimers}) —
     * or null while this component is on no tree. Set under {@code this} as the owner, so they
     * are cleared when the component is destroyed:
     * <pre>{@code timers().set(this, 1.5f, this::explode);}</pre>
     */
    @Nullable
    public final ESTimers timers() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.timers();
    }

    /**
     * Advances one simulation tick. <b>Both sides run this.</b>
     *
     * <p>The clock both sides have. The other one is {@link #updateFrame}, which only a client
     * drives. Drawing is neither: it is {@code client/prefab/IComponentDrawer}, a separate object
     * registered against a component type, because a draw names {@code PoseStack} and a dedicated
     * server has to be able to load every component class.
     *
     * <p><b>Overriding this is the whole of taking part.</b> A class that overrides it is in the tick
     * list; one that does not is not in it at all — see {@link #participatesInTick()}. There is
     * nothing to declare and so nothing that can disagree with the class.
     *
     * @param deltaSeconds how much time this call is accounting for. {@link ESUpdateList#TICK_SECONDS}
     *                     for the usual component, and {@code interval ×} that for one that asked to
     *                     be run less often ({@link #setTickInterval(int)}) — a component handed a
     *                     twentieth of a second whatever its interval would integrate a fraction of
     *                     the motion it was supposed to, and nothing would say why.
     *
     *                     <p>A component whose behaviour must not vary with it says so and ignores it:
     *                     {@code MovementComponent} steps a fixed 1/20 because a solver that is
     *                     replayed during client prediction has to take the same step every time.
     */
    public void updateTick(float deltaSeconds) {
    }

    /**
     * Advances by the <b>display's</b> clock. <b>Only a client calls this</b>, once per rendered frame.
     *
     * <p>The second of the two clocks, and it exists because Minecraft has two where Unreal has one.
     * Unreal's {@code UActorComponent::TickComponent(float DeltaTime, …)}
     * ({@code ActorComponent.h:976}) <i>is</i> the frame: everything there runs at whatever rate the
     * game is drawing. Minecraft simulates at a fixed 20 Hz and draws as fast as it can, so
     * "advance the simulation" and "advance what is being looked at" are different questions with
     * different answers, and a framework with one hook makes somebody pick the wrong one.
     *
     * <p>What belongs here is anything whose <b>rate is the display's</b>: a playhead, an
     * interpolation, a pose. What does not is anything another machine has to agree with — that is
     * {@link #updateTick}, which both sides run.
     *
     * <p>⚠️ It is not called at all on a dedicated server, and that is the point rather than a
     * limitation: a server has no honest answer to "how long since the last frame".
     *
     * @param deltaSeconds real time since the previous frame, in seconds, already clamped for a
     *                     stalled frame. Computed once per frame by the driver, not per component —
     *                     see {@code ESFrameDriver}.
     */
    public void updateFrame(float deltaSeconds) {
    }

    /**
     * A number that changes whenever the <b>set of Details rows</b> this component would build has
     * changed under the Inspector — not a value on a row, which the row itself follows, but the
     * rows: a script component whose script was saved over with a new exposed variable. The editor
     * polls it for the object on show and rebuilds the pane when it moves. Editor only; nothing in
     * a game world reads it, so a component may resolve its asset afresh in here.
     */
    public int detailsEpoch() {
        return 0;
    }

    /**
     * The rest of this component's frame, <b>on whatever thread the driver has spare</b>.
     *
     * <p>Called immediately after {@link #updateFrame} and only for the same frame — so a component
     * that overrides both is really declaring a split: what has to happen on the render thread, and
     * what does not. A component that overrides only {@code updateFrame} is unaffected and keeps
     * running exactly where it always did.
     *
     * <p>The split exists because pose evaluation was 5.98 ms of a 6.17 ms frame at 1726 entities,
     * on one core, while the others were idle. Unreal splits in the same place
     * ({@code ParallelAnimationEvaluation}) and for the same reason.
     *
     * <h2>⚠️ The contract, which nothing can check for you</h2>
     *
     * <p>This runs concurrently with the same method on <b>other</b> components — never with anything
     * else, because the driver joins before the frame is drawn and Minecraft's client tick is the
     * render thread. So:
     *
     * <ul>
     *   <li><b>Reading</b> the world, the entity, or another tree is safe: nothing is writing them
     *       while this runs.</li>
     *   <li><b>Writing</b> anything outside this component's own tree is not. That includes lazily
     *       filling a shared cache, which is the way this goes wrong without looking like it.</li>
     *   <li>Anything that has to touch shared state belongs in {@link #updateFrame}, which is exactly
     *       why the two are separate calls rather than a flag.</li>
     * </ul>
     */
    public void evaluateFrame() {
    }

    /**
     * The end of this component's frame, <b>back on the render thread, after every worker half has
     * been joined</b>.
     *
     * <p>The third moment of a frame, and the one where a component may act on what the other two
     * found. {@link #updateFrame} runs before the fork and may touch shared state; {@link #evaluateFrame}
     * may run on a worker and may not; this runs after the join, so it may touch shared state
     * <i>and</i> read every worker's result. It is where an animation delivers the notifies its
     * pose walk queued — to a handler that spawns a particle, to an Event Graph entry — which is
     * exactly Unreal's {@code ConditionallyDispatchQueuedAnimEvents} after
     * {@code CompleteParallelAnimationEvaluation}.
     *
     * <p>Called once per frame for a component that overrides it, whether or not its
     * {@link #updateFrame} ran this frame — a component that only wants to act when it did keeps
     * that fact itself. Overriding this is the whole of taking part, like the other two.
     *
     * <p>Not called on a dedicated server, for the same reason {@link #updateFrame} is not. A
     * component with the same need on a tick delivers from {@link #updateTick}, where the thread is
     * already the one that may touch the world.
     *
     * @param deltaSeconds the frame's delta, as {@link #updateFrame} was given it
     */
    public void afterFrame(float deltaSeconds) {
    }

    /**
     * Whether this component's class takes part in the simulation tick — see {@link #OVERRIDDEN_HOOKS}.
     * A field read; never reflection at run time.
     */
    public final boolean participatesInTick() {
        return (updates & TICKS) != 0;
    }

    /**
     * Whether this component's class takes part in the frame pass — it overrides
     * {@link #updateFrame}, {@link #afterFrame}, or both.
     */
    public final boolean participatesInFrame() {
        return (updates & (FRAMES | AFTER)) != 0;
    }

    /** Whether this component's class has an {@link #afterFrame} half. */
    public final boolean participatesInAfterFrame() {
        return (updates & AFTER) != 0;
    }

    /** Whether this component's class has a worker-thread half — see {@link #evaluateFrame()}. */
    public final boolean participatesInParallelFrame() {
        return (updates & PARALLEL) != 0;
    }

    /**
     * Whether this <b>instance</b> allows its worker half to leave the render thread.
     *
     * <p>Per instance and authorable, where {@link #participatesInParallelFrame()} is per class:
     * Unreal has the same pair ({@code bUseMultiThreadedAnimationUpdate} is set by the compiler and
     * then editable per instance). Off means {@link #evaluateFrame()} runs inline, immediately after
     * {@link #updateFrame}, exactly as if the class had never declared a split.
     *
     * <h2>⚠️ When to turn it off</h2>
     *
     * <p>The contract on {@link #evaluateFrame()} is "touch nothing outside this component's own
     * tree". Nothing can check that for a component this project did not write, so this is the escape
     * hatch — and it is the first thing to try if a modded blueprint misbehaves only in a crowd.
     * Concretely, turn it off when the worker half:
     *
     * <ul>
     *   <li><b>writes anything shared</b> — another entity, a level, a static cache, a particle or
     *       sound queue. Reading the world is safe (nothing is writing it during the render);
     *       writing it is not, because two workers can do it at once;</li>
     *   <li>calls into a library that is documented as main-thread only;</li>
     *   <li>is being debugged — a breakpoint in a worker is a breakpoint in eight of them. Unreal
     *       forces the game thread for exactly this reason
     *       ({@code UAnimInstance::NeedsImmediateUpdate} checks for breakpoints).</li>
     * </ul>
     */
    public final boolean isParallelFrameEnabled() {
        return parallelFrameEnabled;
    }

    public final void setParallelFrameEnabled(boolean enabled) {
        this.parallelFrameEnabled = enabled;
    }

    /** @see #isParallelFrameEnabled() */
    private boolean parallelFrameEnabled = true;

    // ---- the two switches ----

    /**
     * Whether this component wants its {@link #updateTick} called — Unreal's
     * {@code SetComponentTickEnabled}.
     *
     * <p>Per <b>instance</b> and at runtime, where {@link #participatesInTick()} is per class and for
     * ever. The case it exists for is a component that has finished: one waiting for a reference to
     * resolve has nothing left to do once it has, until somebody changes it, and it can stand down
     * without its owner knowing anything about it.
     *
     * <p>⚠️ Switching it off does <b>not</b> take the component out of the list, and that is
     * deliberate: the list is rebuilt from {@code structureEpoch}, so leaving and re-entering it would
     * make a component that toggles itself rebuild every list it is in, twice, per toggle. It stays in
     * the list and {@link #pollTick()} skips it — one field read.
     *
     * <p>Not saved. It is a statement about what this copy is doing now, not about the asset.
     */
    private boolean tickEnabled = true;

    /** The same switch for {@link #updateFrame}. See {@link #tickEnabled}. */
    private boolean frameEnabled = true;

    /** Turns this component's frame update on or off. See {@link #frameEnabled}. */
    public final void setFrameEnabled(boolean frameEnabled) {
        this.frameEnabled = frameEnabled;
    }

    /**
     * Run once every this many ticks — Unreal's {@code TickInterval}, in ticks rather than seconds
     * because ours is a fixed-rate simulation and a fraction of a tick is not a thing.
     *
     * <p>Five hand-written countdowns in this codebase were each re-implementing this. What they all
     * got right and it would have been easy to get wrong: an interval is for work that is
     * <i>checking</i> something — has this asset been re-saved, has this reference started resolving —
     * where doing it sixty times a second is pure waste and doing it once and giving up is a component
     * that never recovers.
     */
    private short tickInterval = 1;

    /**
     * Ticks remaining before the next run. Starts at zero, so a fresh component runs immediately
     * rather than waiting out its first interval — a component that did nothing for its first three
     * seconds because it was authored with a slow retry would be a bug nobody could find.
     */
    private short tickCountdown;

    public final boolean isTickEnabled() {
        return tickEnabled;
    }

    /** Turns this component's tick on or off. See {@link #tickEnabled}. */
    public final void setTickEnabled(boolean tickEnabled) {
        this.tickEnabled = tickEnabled;
    }

    public final int tickInterval() {
        return tickInterval;
    }

    /**
     * Runs {@link #updateTick} once every {@code ticks} ticks, and hands it that much time.
     *
     * <p>Clamped to at least 1 — "every tick" is the floor, and zero would mean the countdown never
     * came round.
     *
     * <p><b>Changing the interval schedules the next run a whole new interval away</b>, and setting it
     * to what it already is does nothing at all. Both halves of that matter for the shape this
     * replaced: a component retrying something writes {@code setTickInterval(RETRY)} from inside the
     * attempt, every attempt, and it must neither reschedule itself to never (if repeats reset the
     * countdown) nor run twice in a row on the way up from a shorter interval (if they do not).
     */
    public final void setTickInterval(int ticks) {
        int clamped = Math.clamp(ticks, 1, Short.MAX_VALUE);
        if (clamped == tickInterval) {
            return;
        }
        tickInterval = (short) clamped;
        tickCountdown = (short) clamped;
    }

    /**
     * <b>Whether this component runs this tick</b>, and the counting that goes with saying yes.
     * Called once per component per tick by {@link ESUpdateList}; nothing else should.
     *
     * <p>Three field reads and no walk, which is the entire per-component cost of the framework's
     * tick. The active check is {@link #notifiedActive} rather than {@link #isActive()} on purpose:
     * that one is a walk to the root, and this is also what makes the flat list safe to iterate while
     * a component restructures the tree from inside its own tick — anything that left the tree was
     * pushed a {@code false} on its way out, in the same call that detached it.
     *
     * <p>The countdown only moves when the component is otherwise ready to run, so time spent switched
     * off does not consume an interval.
     */
    final boolean pollTick() {
        if (!notifiedActive || !tickEnabled) {
            return false;
        }
        if (--tickCountdown > 0) {
            return false;
        }
        tickCountdown = tickInterval;
        return true;
    }

    /**
     * <b>Whether this component runs this frame.</b> Called once per component per frame by
     * {@link ESUpdateList}; nothing else should.
     *
     * <p>No interval, deliberately. "Every N ticks" is a fixed amount of simulation; "every N frames"
     * is a different amount of time on every machine, which is not a knob anyone can author against.
     * A component that wants to do frame work less often measures the seconds it is handed.
     *
     * @param ownerSeen whether whatever owns this tree was drawn recently. A component whose kind says
     *                  {@link ESComponentType.FrameVisibility#WHEN_DRAWN} — the default — does no work
     *                  for something nobody is looking at.
     */
    final boolean pollFrame(boolean ownerSeen) {
        if (!notifiedActive || !frameEnabled) {
            return false;
        }
        return ownerSeen || componentType().frameVisibility() == ESComponentType.FrameVisibility.ALWAYS;
    }

    /**
     * <b>The last few ticks did not happen.</b> Called after a movement correction rolled the
     * simulation back and replayed it.
     *
     * <p>The simulation itself needs nothing from this — its state is restored and its inputs are
     * re-run, which is what makes it a simulation. This is for everything that <i>watched</i> it and
     * cannot be re-run: a playhead that advanced, an effect that was spawned, a sound that started,
     * a value cached because recomputing it was expensive. Those were produced from a history that
     * has just been withdrawn.
     *
     * <p>Called at most once per correction, not once per replayed tick — a component reacting to it
     * should treat it as "resynchronise", not as "step backwards N times".
     *
     * <p>Unreal's {@code OnPostSimulationRollback} broadcast ({@code MoverComponent.cpp:1139-1151}),
     * which exists for exactly this. The mover's blackboards are not a watcher's business: by the
     * time this is called the mover has cleared the one and wound the other back.
     */
    public void onSimulationRollback() {
    }

    // ---- authored data (the asset) ----

    /**
     * The component's authored state — <b>the fields it annotated</b>.
     *
     * <p>{@code @Configurable} declares a field authored (inspector row + persisted) and
     * {@code @Persisted} declares it persisted only; between them a component normally writes no
     * serialization code at all. What still belongs in Java is the data that is not a field in the
     * first place — a row count derived from a mesh, a reference fixed up after a copy — and those
     * stay as methods rather than being contorted into annotations.
     *
     * <p><b>Not the replicated state.</b> {@link #defineState} declares a different payload with
     * different rules: this one is the asset — keyed, versionable, read by an editor — and that one
     * is what a running world decided, which is sent as a difference and saved beside it.
     *
     * <p>Left overridable on purpose. Every component that ships here is annotation-driven, but
     * "declare the fields and stop" is meant to be the easy path, not the only one — a component
     * whose state genuinely is not a set of fields should write the tag itself rather than have the
     * shape bent until an annotation fits it.
     */
    public CompoundTag serialize() {
        return serializeNBT(ESRegistries.lookup());
    }

    /**
     * Reads this component's values back.
     *
     * <p>Under {@link InspectorRefresh#whileLoading()}, because a {@code @ConfigSetter} runs on this
     * path as well as on the inspector's, and several of them ask the editor to rebuild its panel.
     * Reading a value out of NBT is not somebody editing it — see that method for what it cost.
     */
    public void deserialize(CompoundTag tag) {
        try (var ignored = InspectorRefresh.whileLoading()) {
            deserializeNBT(ESRegistries.lookup(), tag);
        }
    }

    // ---- replicated state ----

    /**
     * <b>Declares which of this component's values are sent to clients and which are saved.</b>
     *
     * <p>One line per value, and that line is the only place it appears — the accessor pair goes in
     * the declaration, so there is no separate write, no separate read, and nothing to notice a
     * change with. That is the whole point: the shape this replaces took four edits per value, which
     * is why {@code FSavedMove_Character} is the part of Unreal nobody extends and why Mover 2.0
     * exists. It is also Unreal's {@code GetLifetimeReplicatedProps} — <b>declared on the component,
     * not on the thing that carries it</b>. The entity is an address and holds no copy.
     *
     * <p>Nothing is replicated by default, and that is not laziness: most components are entirely
     * derivable on the client from the prefab plus the entity's own motion, and sending them buys a
     * second source of truth that can disagree with the first.
     * {@link ESStateField#NET} and {@link ESStateField#SAVE} are separate flags for the same reason
     * Unreal has both {@code Replicated} and {@code SaveGame}: a movement mode is decided again on
     * the first tick after a load, and a blueprint gameplay chose has to come back.
     *
     * <p>Call {@code super} first. Field order is the wire format and parents come first, so
     * appending in a subclass never renumbers what the base declared.
     *
     * <p><b>Per class, not per instance.</b> This is called once for the whole class and cached, so
     * it must not read instance state — two components of the same class always have the same shape,
     * only different values.
     */
    /**
     * <b>What this component can be told to do from the other side of the wire</b> — its remote
     * calls, declared the way {@link #defineState} declares replicated fields (doc 24 §6.2):
     *
     * <pre>{@code
     * b.as(AttackComponent.class)
     *  .server("attack", RpcArgs.of(RpcArgType.INT), AttackComponent::onAttack, AttackComponent::validateAttack)
     *  .client("attack_rejected", RpcArgs.of(RpcArgType.LONG), AttackComponent::onRejected)
     *  .multicast("attack_fx", RpcArgs.of(RpcArgType.VEC3), AttackComponent::onFx);
     * }</pre>
     *
     * <p>Call {@code super} first, and declare per class, not per instance: the index of a call is
     * its position here and both ends must agree on it. Calling one is {@link #rpc}.
     */
    protected void defineRpcs(com.lowdragmc.entitystudio.core.rpc.ESRpcSchema.Builder<ESComponent> builder) {
    }

    private static final java.util.Map<Class<?>, com.lowdragmc.entitystudio.core.rpc.ESRpcSchema<ESComponent>> RPC_SCHEMAS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The calls this component declares — built once per class from {@link #defineRpcs}. A
     * component whose calls come from data rather than code ({@code ScriptComponent}) overrides
     * this and tells its entity's runtime when the table changes.
     */
    public com.lowdragmc.entitystudio.core.rpc.ESRpcSchema<ESComponent> rpcSchema() {
        var cached = RPC_SCHEMAS.get(getClass());
        if (cached == null) {
            com.lowdragmc.entitystudio.core.rpc.ESRpcSchema.Builder<ESComponent> builder =
                    com.lowdragmc.entitystudio.core.rpc.ESRpcSchema.builder();
            defineRpcs(builder);
            cached = builder.build();
            RPC_SCHEMAS.put(getClass(), cached);
        }
        return cached;
    }

    /** Whether this component declares any remote call — what gives it an rpc slot on its entity. */
    public final boolean hasRpcs() {
        return !rpcSchema().isEmpty();
    }

    /**
     * Calls one of this component's remote calls by name, routed by its kind — see
     * {@code ESRpc.call}. A server call made on the server runs at once; one made on a client that
     * does not own the entity is absorbed and returns false.
     */
    public final boolean rpc(String name, Object... args) {
        return com.lowdragmc.entitystudio.runtime.rpc.ESRpc.call(this, name, args);
    }

    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
    }

    /**
     * Last chance to settle a declared value before anything reads it.
     *
     * <p>For state that is decided lazily rather than held: a mover's mode is filled in from its
     * mode table the first time the table is consulted, so a mover asked to publish before it has
     * ever ticked would otherwise send "undecided" — which is not a mode, and a receiver that took
     * it would be pointing at nothing.
     *
     * <p>Called immediately before a capture or a write, on both the delta and the full paths, so
     * whatever it settles is what gets compared as well as what gets sent. Keep it cheap and
     * idempotent; it is not a tick.
     */
    protected void beforeStateWrite() {
    }

    /** Public so the wire layer can call it — see {@link #beforeStateWrite}. */
    public final void settleState() {
        beforeStateWrite();
    }

    /**
     * <b>Whether replicated state is welcome here right now.</b>
     *
     * <p>Almost always yes. The exception is a component that is <i>predicting</i> the same values
     * the server is broadcasting: a broadcast says "this is how it is", and it left the server a
     * round trip ago, so applying it to a copy that has already simulated past it replaces predicted
     * state with stale state — and does so <b>without</b> rolling back and replaying, which is the
     * only thing that would make the rest of the state agree with it. What comes out is a mover
     * whose position is from this tick and whose movement mode is from two ticks ago.
     *
     * <p>Such a component has its own channel — a correction, which names the move it refers to and
     * is replayed on top. Refusing here is what keeps the two from fighting, and it is why Unreal
     * sends an autonomous proxy {@code ClientAdjustPosition} rather than the simulated proxy's
     * {@code FRepMovement}.
     *
     * <p>Refusal is <b>per slot</b>: the frame length lets the reader step over exactly this
     * component and carry on, so a blueprint reference on the same entity still arrives.
     *
     * <p>A component that starts refusing must arrange to be caught up when it stops — see
     * {@code ESStateReceiver} and {@link #requestFullState()}.
     */
    public boolean acceptsState() {
        return true;
    }

    /**
     * <b>A replicated message was just read into this component</b>, and the server frame it is true
     * at — client side, straight after the read.
     *
     * <p>For state a copy shows on the timeline watched bodies are drawn on ({@code ProxyTimeline})
     * rather than the moment it arrives: a mover files the state under its frame and draws it when
     * the timeline gets there, and so does a blueprint's montages, so a body's swing and its travel
     * are drawn at the same moment. {@code ProxyTimeline.NONE} when the message came with no frame.
     */
    protected void onStateReceived(long frame) {
    }

    /** Public so the wire layer can call it — see {@link #onStateReceived}. */
    public final void stateReceived(long frame) {
        onStateReceived(frame);
    }

    /**
     * Says this component has missed things and needs the whole state again.
     *
     * <p>For the moment a component stops {@linkplain #acceptsState() refusing}: everything that
     * changed while it was refusing was skipped, and a change-driven channel will not mention it
     * again until it changes once more — which may be never.
     */
    public final void requestFullState() {
        wantsFullState = true;
    }

    /** Read and cleared by the receiver once it has asked. */
    public final boolean takeFullStateRequest() {
        boolean wanted = wantsFullState;
        wantsFullState = false;
        return wanted;
    }

    private boolean wantsFullState;

    private record CachedSchema(int generation, ESStateSchema<ESComponent> schema) {
    }

    private static final java.util.Map<Class<?>, CachedSchema> SCHEMAS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * What this class replicates — built once per class from {@link #defineState}.
     *
     * <p>Held on the instance as well as in the per-class table, because this is asked for every
     * replicating component of every changed entity every tick and a concurrent map probe is
     * measurably more than the comparison it guards. The generation check is what keeps the copy
     * honest; see {@link ESStateSchema#generation()}.
     */
    public final ESStateSchema<ESComponent> stateSchema() {
        int generation = ESStateSchema.generation();
        if (schema != null && schemaGeneration == generation) {
            return schema;
        }
        CachedSchema cached = SCHEMAS.get(getClass());
        if (cached == null || cached.generation() != generation) {
            ESStateSchema.Builder<ESComponent> builder = ESStateSchema.builder();
            defineState(builder);
            cached = new CachedSchema(generation, builder.build());
            SCHEMAS.put(getClass(), cached);
        }
        schema = cached.schema();
        schemaGeneration = generation;
        return schema;
    }

    /**
     * What was last published, so that "this component changed" can become "these two fields did".
     *
     * <p>Server side only — a client never publishes, so it never allocates one. Thrown away and
     * remade if the schema was rebuilt underneath it, which costs one full resend and is the correct
     * answer to "the shape you were describing no longer exists".
     */
    public final ESStateShadow stateShadow(ESStateSchema<ESComponent> schema) {
        int generation = ESStateSchema.generation();
        if (stateShadow == null || shadowGeneration != generation) {
            stateShadow = schema.newShadow();
            shadowGeneration = generation;
        }
        return stateShadow;
    }

    /** Whether anything at all is sent about this component — to its watchers or to its owner. */
    public final boolean replicatesState() {
        ESStateSchema<ESComponent> schema = stateSchema();
        return (schema.netMask() | schema.ownerMask()) != 0L;
    }

    /** Whether anything at all about this component is written to the entity's save data. */
    public final boolean persistsState() {
        return stateSchema().saveMask() != 0L;
    }

    /**
     * <b>Something worth replicating changed.</b> Call this from whatever changed it.
     *
     * <p>Coarse on purpose — it says "look at me", not "field three". Which fields actually moved is
     * then measured exactly, by comparing each against {@link #stateShadow}, so a forgotten
     * {@code markStateDirty} costs latency rather than correctness and a spurious one costs nothing
     * at all. What the flag buys is the per-tick cost: the alternative, comparing every field of
     * every component every tick, is exact and was measured at <b>4 µs per entity per tick</b> —
     * 6.9 ms of server tick at seventeen hundred entities, to discover that 99.98% had not changed.
     *
     * <p>Forgetting one is still silent, so it is audited rather than trusted: {@code ESStateSync}
     * compares a small share of entities each tick whatever they declared, and names the field it
     * found. See {@code ESStateSync.AUDIT_PERIOD}.
     */
    public final void markStateDirty() {
        stateDirty = true;
    }

    /** Whether this component has declared a change since it was last collected. */
    /**
     * Whether every change to this component's replicated state is announced with
     * {@link #markStateDirty()}. The sync audit reports a change nobody announced as a missing
     * call; a component that deliberately publishes a moving value at a lower rate answers false
     * while it does, and is not reported.
     */
    public boolean declaresEveryStateChange() {
        return true;
    }

    public final boolean isStateDirty() {
        return stateDirty;
    }

    /** Called by the collector once the change has been captured. */
    public final void clearStateDirty() {
        stateDirty = false;
    }

    private boolean stateDirty = true;   // fresh components have never been sent
    @Nullable
    private ESStateShadow stateShadow;
    private int shadowGeneration = -1;
    @Nullable
    private ESStateSchema<ESComponent> schema;
    private int schemaGeneration = -1;
}
