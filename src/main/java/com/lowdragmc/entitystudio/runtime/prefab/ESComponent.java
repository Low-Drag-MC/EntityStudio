package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.rpc.ESRpcSchema;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.state.ESStateShadow;
import com.lowdragmc.entitystudio.core.util.Destroyable;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * A component attached to an {@link ESObject} — Unity's Component, and the framework's main extension point:
 * rendering, animation, collision, FX all attach here. Components are behaviour and data; the object owns the
 * transform and the hierarchy.
 *
 * <p>No {@code draw} here (doc 17 §3'.1). Every component exists on both sides — the server has to know that an
 * object carries a renderer, which bone it hangs off and how big it is — but only the client draws. So drawing is a
 * separate drawer registered against the component's type ({@code client/prefab/IComponentDrawer}), and this class
 * holds only structure and state. Unreal's dedicated server keeps its SkeletalMeshComponents for the same reason.
 *
 * <p>Annotated fields are the component's data: {@link IConfigurable} turns {@code @Configurable} fields into
 * Inspector rows and {@link IPersistedSerializable} writes them (plus {@code @Persisted} ones) to NBT, so the usual
 * component writes no serialization code. Not mandatory: what is awkward as a field — dynamic row counts, the
 * replication payload — stays an ordinary method.
 *
 * <p>A field initialiser must not touch a Minecraft registry — no {@code ItemStack.EMPTY}, no
 * {@code Blocks.AIR.defaultBlockState()}. {@code ESCommonComponentsTest} constructs one of every shipped type in a
 * plain JUnit JVM, where those throw "Not bootstrapped", and the test cannot bootstrap them (NeoForge's
 * {@code FeatureFlags} needs FML's mod list). Default such a field to null and resolve it where used; LDLib2 persists
 * and restores a null field as null ({@code IDirectAccessor.readField}), so the saved shape is unaffected.
 *
 * <p>From a script (doc 47) what every component has — its switch, its object — is called on a component wired in:
 * there is no one kind of component to look for below an object ({@code MemberTargets}).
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
     * Which update hooks a class overrides, worked out once per class and never declared.
     *
     * <p>Derived because a declaration can disagree with the class. Taking part used to be an opt-out
     * ({@code ESComponentType.neverTicks()}, since opt-in's mistake — "overrode it and forgot to say so" — is silent),
     * paid for by virtual-calling an empty method on every component with nothing to do, and the reflection test that
     * caught disagreements covered only this mod's types. With the class as the one source of truth, add-ons get the
     * same guarantee without a test, and a component with no per-tick work is in no list.
     *
     * <p>{@link ClassValue}: the JDK's class-keyed cache, which does not hold a class loader alive. Read once per
     * component construction; per tick it is a field read of {@link #updates}.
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
                if (method.getName().equals(name) && Arrays.equals(method.getParameterTypes(), params)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Which of the four hook bits above this component's class takes part in. */
    private final int updates = OVERRIDDEN_HOOKS.get(getClass());

    @Nullable
    protected ESObject owner;

    /**
     * Persistent identity (Unity's component fileID), unique per object. References and overrides use
     * it instead of an index, which reordering would silently retarget (doc 42 §2.2). Saved in the
     * envelope beside {@link #type()}, not in {@link #serialize()}.
     */
    @Nullable
    private UUID id; // minted on first use: copies and loads assign one, so most never need a random one

    /**
     * Whether this component runs — Unity's {@code Behaviour.enabled}, Unreal's {@code bIsActive}. Declared here
     * rather than per component.
     *
     * <p>{@code @Persisted}, not {@code @Configurable}, only so it is not a row: it sits at the start of the
     * component's header bar, as Unity and Unreal draw it ({@code ESObjectInspector.decorateComponentBar}). LDLib2
     * saves either under the field name, so the bytes are the same as when it was a row.
     */
    @Persisted
    private boolean enabled = true;

    /**
     * Whether what the server changes about this component's base state reaches clients: whether it is on, and for a
     * kind that shows something, which thing ({@code ESStateField.OPT_IN}). Off by default — most components are set up
     * the same way on both sides, by the prefab and by scripts, which run on both. Unreal's {@code bReplicates} on a
     * component.
     *
     * <p>Only that layer: a value a component declares {@code NET} goes whatever this says.
     */
    @Persisted
    private boolean replicates = replicatesByDefault();

    /**
     * Whether this component is running — the pushed answer {@link #isActive()} reads, and equally "has
     * {@link #onEnable()} been delivered without an {@link #onDisable()} after it". One field because one fact: every
     * walk that changes the answer hands it to {@link #setTreeActive}, which compares against this, so the transition
     * check and the value everybody reads cannot drift apart.
     *
     * <p>A remembered answer, so it is checked against the walk it replaced, {@link #isActiveByWalk()}, over whole
     * trees in {@code ComponentActiveCacheTest}.
     */
    private boolean notifiedActive;

    /** Whether {@link #onLoaded()} has run. Once ever, not once per activation. */
    private boolean loaded;

    /**
     * Who listens for this component starting and stopping ({@link ComponentEvents}): made on the first, as hardly
     * any component is listened to and every one would otherwise carry two.
     */
    @Nullable
    private MulticastDelegate<ESComponent> activated;

    @Nullable
    private MulticastDelegate<ESComponent> deactivated;

    /** Stable registry key used for serialization dispatch (see {@link ESComponents}). */
    public abstract String type();

    /**
     * Everything true of this kind of component — how it is drawn, whether two may share an object, what a menu calls
     * it. See {@link ESComponentType}.
     *
     * <p>Resolved from {@link #type()} once and kept: the per-frame draw walk asks most, and wants an array subscript,
     * not a map lookup per component per frame. Never null — an id nobody registered gets an unregistered type rather
     * than a special case at every call site.
     */
    public final ESComponentType componentType() {
        ESComponentType resolved = cachedType;
        if (resolved == null) {
            resolved = ESComponents.of(type());
            // only a registered answer is remembered: an unregistered one means "not declared yet", and a component
            // built before its type was declared would keep it for ever — no index, so never drawn or animated, and
            // ticks and duplicates as the defaults guess, not as the kind declares. All silent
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
        return UUID.nameUUIDFromBytes((object + "|" + type + "|" + indexOfType).getBytes(StandardCharsets.UTF_8));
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
     * The tree this component is part of, or null when it is not in one. Where it runs hangs off it: the asset library,
     * the host entity, the play gate, whether it may write to the host — and, through {@link PrefabInstance#entity()},
     * the other trees mounted on the same entity (how wings on a boss read the boss's mover).
     *
     * <p>Null is ordinary and must be handled: a detached component, or one on a tree built and not yet adopted, is
     * nowhere.
     */
    @Nullable
    protected PrefabInstance tree() {
        return owner == null ? null : owner.tree();
    }

    /**
     * The entity this component's tree runs on, or null — the editor previews a tree with no entity. Public for the
     * client-side drawers in another package (a material naming the wearer's skin, an item renderer reading the
     * wearer's inventory): "which body is this on" is about the tree, so it is answered once, here.
     */
    @Nullable
    public Entity hostEntity() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.host();
    }

    /**
     * The level this component's tree is in — its entity's, or the one it was put in by itself — or null in an
     * editor. Ask this, not {@link #hostEntity()}, for a level or a side: a tree standing in the level with no entity
     * under it has one.
     */
    @Nullable
    public Level level() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.level();
    }

    /**
     * Whether this component's tree is being looked at rather than played — the prefab document, and every preview
     * viewport ({@link PrefabInstance#isEditor()}). Public for the same reason as {@link #hostEntity()}: a drawer may
     * stand in for a missing host in a preview and nowhere else.
     */
    public boolean isEditorTree() {
        PrefabInstance tree = tree();
        return tree != null && tree.isEditor();
    }

    /**
     * The asset library of the side this component's tree is on. Never a global: the same class runs in the editor, on
     * a client entity and on a server entity in one process, with different libraries (the server's loads no
     * client-only kind). The answer travels with the tree ({@link PrefabInstance#assets()}).
     *
     * <p>A component with no tree resolves only what is built in code: it is nowhere, so no library is meant.
     */
    protected ESAssets assets() {
        PrefabInstance tree = tree();
        return tree == null ? ESAssets.NONE : tree.assets();
    }

    /** Whether its tree stands by for its body's next tick — {@link PrefabInstance#isStandingBy()}. */
    public final boolean isStandingBy() {
        PrefabInstance tree = tree();
        return tree != null && tree.isStandingBy();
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
     * Whether this component is actually running: its own flag, its object's, every ancestor's, and whether the tree
     * is owned by anything.
     *
     * <p>One field read, because the answer is pushed: every path that can change it — a flag flipped up the chain, a
     * branch reparented, a tree adopted or destroyed — walks the affected subtree and tells each component in the same
     * call. So it is true without waiting for a tick, which matters: {@code drivingMover} asks this to decide whether
     * vanilla or a mover moves a body, and a tick late would be a tick of nothing moving it. A read, not a walk,
     * because of where it is asked: every vanilla suppression ({@code DrivenEntities.isDriven} → {@code drivingMover}),
     * the per-tick pump ({@link #pollTick()}) and the per-frame animator walk, per component.
     *
     * <p>Checked against the walk it replaces, {@link #isActiveByWalk()}, over whole trees after every operation that
     * can change it — Unreal's own pattern for such a cache
     * ({@code checkSlow(OwnerPrivate == GetActorOwnerNoninline())}), also used for {@link ESObject#tree()}.
     */
    public final boolean isActive() {
        return notifiedActive;
    }

    /**
     * The same answer worked out from the flags — the reference answer, so a test can assert the two agree. Not for
     * production: it walks to the root. A pushed answer that misses a path fails silently and badly: a running mover
     * that reports it is not hands its body straight back to vanilla.
     */
    final boolean isActiveByWalk() {
        return enabled && owner != null && owner.isActiveInTree();
    }

    /**
     * Switches this component on or off — the switch on its bar in the Inspector. Off, a component stops ticking, a
     * script stops hearing input, rpc and montage events, a renderer stops drawing.
     *
     * @param enabled on or off
     * @implNote Delivering {@link #onEnable} or {@link #onDisable} now. Unity's {@code Behaviour.enabled}.
     */
    @ScriptCallable(name = "setComponentEnabled")
    public void setEnabled(boolean enabled) {
        if (this.enabled == enabled) {
            return;
        }
        this.enabled = enabled;
        markStateDirty();
        setTreeActive(owner != null && owner.isActiveInTree());
    }

    /** Whether this component sends its base state — see {@link #replicates}. */
    public final boolean isReplicated() {
        return replicates;
    }

    /**
     * Switches {@link #replicates}. Part of what the tree is, as adding a component is: it decides which components the
     * entity's state is numbered by, so set it the same on both sides — in the prefab, or before the tree runs. A
     * server switching it alone on a running tree leaves the two sides numbering differently, and the entity's state
     * stops arriving.
     */
    public final void setReplicated(boolean replicates) {
        if (this.replicates == replicates) {
            return;
        }
        this.replicates = replicates;
        markStateDirty();
        if (owner != null) {
            owner.noteShapeChanged();
        }
    }

    /**
     * What {@link #replicates} starts as — true for a kind that only works when it is on, as Unreal's
     * {@code SetIsReplicatedByDefault}. Called from the field initialiser, so return a constant.
     */
    public boolean replicatesByDefault() {
        return false;
    }

    /** Whether this is a component with a switch of its own — false only for {@link ESObjectState}, an object's. */
    boolean hasSwitch() {
        return true;
    }

    /**
     * The two switches every component has, for a stand-in that keeps a component's saved bytes without its class
     * ({@link UnknownComponent}): its slot has to say on and off as the real one's does on the other side.
     */
    final void readSwitches(CompoundTag data) {
        if (data.contains("enabled")) {
            enabled = data.getBoolean("enabled");
        }
        if (data.contains("replicates")) {
            replicates = data.getBoolean("replicates");
        }
    }

    /**
     * Delivers a change of {@link #isActive()}, given the owning object's answer for itself and its ancestors — passed
     * in because the caller is usually walking a subtree and already knows it. Called by {@link ESObject}; nothing
     * else should.
     */
    final void setTreeActive(boolean ownerActive) {
        setTreeActive(ownerActive, false);
    }

    /**
     * @param leaving whether the component is stopping because it leaves its tree — removed, its branch taken out,
     *     the tree destroyed — rather than being switched off. Its listeners hear only a switching off
     *     ({@link ComponentEvents#ON_COMPONENT_DEACTIVATED}).
     */
    final void setTreeActive(boolean ownerActive, boolean leaving) {
        boolean active = ownerActive && enabled;
        if (active == notifiedActive) {
            if (active && !playBegun) {
                // running on, its branch maybe moved out of a tree not in play into one that is: it begins there.
                // One moved the other way keeps having begun, as Unreal's component renamed into another actor does
                PrefabInstance tree = tree();
                if (tree != null) {
                    tree.started(this);
                }
            }
            return;
        }
        notifiedActive = active;
        if (active) {
            if (!loaded) {
                loaded = true;
                onLoaded();
            }
            onEnable();
            if (activated != null) {
                activated.broadcast(this);
            }
            PrefabInstance tree = tree();
            if (tree != null) {
                tree.started(this);
            }
        } else {
            playBegun = false;
            EndPlayReason was = stopping;
            stopping = leaving ? leavingFor() : EndPlayReason.DISABLED;
            try {
                onDisable();
            } finally {
                stopping = was;
            }
            if (deactivated != null && !leaving) {
                deactivated.broadcast(this);
            }
        }
    }

    /** A component leaving its tree goes with the tree's reason, or alone (removed, its branch taken out) for good. */
    private EndPlayReason leavingFor() {
        PrefabInstance tree = tree();
        EndPlayReason ending = tree == null ? null : tree.endingFor();
        return ending != null ? ending : EndPlayReason.DESTROYED;
    }

    /**
     * Why this component is stopping, inside {@link #onDisable()}; null anywhere else. {@link EndPlayReason#DISABLED}
     * when it, its object or an ancestor was switched off; otherwise its tree's reason
     * ({@link PrefabInstance#endingFor()}), or {@link EndPlayReason#DESTROYED} when it alone left the tree.
     *
     * @implNote Unreal's {@code EndPlay(EEndPlayReason)} argument, read rather than passed so every override of
     *     {@code onDisable} keeps its signature.
     */
    @Nullable
    protected final EndPlayReason stopReason() {
        return stopping;
    }

    @Nullable
    private EndPlayReason stopping;

    /**
     * Hears this component start running, every time it does: added to a running tree, its tree built, switched on,
     * its object or an ancestor switched on. Told after {@link #onEnable()}.
     *
     * @implNote Unreal's {@code OnComponentActivated}, without its {@code bReset}: nothing here restarts a component
     *     that is already running.
     */
    public final Subscription onActivated(Consumer<? super ESComponent> listener) {
        MulticastDelegate<ESComponent> made = activated;
        if (made == null) {
            activated = made = new MulticastDelegate<>();
        }
        return made.add(listener);
    }

    /**
     * Hears this component stop running because it, its object or an ancestor was switched off. Not when it leaves its
     * tree: removed, its tree destroyed. Told after {@link #onDisable()}.
     *
     * @implNote Unreal's {@code OnComponentDeactivated}, which {@code Deactivate} fires and destroying does not.
     */
    public final Subscription onDeactivated(Consumer<? super ESComponent> listener) {
        MulticastDelegate<ESComponent> made = deactivated;
        if (made == null) {
            deactivated = made = new MulticastDelegate<>();
        }
        return made.add(listener);
    }

    // ---- lifecycle ----

    /**
     * Called once the component is on an object. The owner is all it is promised: the object may have no parent, no
     * children and no tree yet (deserialization attaches a component before the object's children, and the tree is
     * adopted later still). A component looking around here silently finds half a document and no library; use
     * {@link #onLoaded()} for anything that needs the tree.
     */
    public void onAttach() {}

    public void onDetach() {}

    /**
     * The tree is whole, owned and about to run — Unity's {@code Awake}, Unreal's {@code InitializeComponent}. Called
     * once, immediately before the first {@link #onEnable()}: every object exists, the parent chain is complete and
     * {@code tree()} answers, so a component may resolve references, look up a sibling or ask which side it is on.
     *
     * <p>Structural, not a tick: it comes the instant a {@link PrefabInstance} takes ownership. A component disabled at
     * that point waits: like {@code Awake}, this arrives on the first activation and never for one never switched on.
     */
    public void onLoaded() {}

    /**
     * This component has started running: its flag, its object's and every ancestor's are on, and the tree has an
     * owner. Fires on every activation, not just the first — including one caused by an ancestor, which the component
     * has no way to notice.
     */
    public void onEnable() {}

    /**
     * This component has begun play — Unreal's {@code BeginPlay}. Once each time it starts running in a tree that is in
     * play, after {@link #onEnable()}, and before it ticks; so again after every time it is switched off and on, which
     * Unreal's does not ({@link #onDisable()} is its {@code EndPlay}):
     *
     * <ul>
     *   <li>its tree is put into play ({@link PrefabInstance#beginPlay()}): a prefab spawned into the world the moment
     *       it is spawned, once what it was spawned with is set; any other tree on an entity — on the server and on
     *       every client's copy alike — in its first tick, once the entity's runtime has numbered its state and remote
     *       calls and before any of its components ticks;
     *   <li>it starts running in a tree already in play — switched on, its object or an ancestor switched on, added, its
     *       branch moved in — once the whole walk that started it is over, so a branch is running as a whole when its
     *       components begin, as Unreal's component registered on an actor that has begun play begins there and then.
     * </ul>
     *
     * <p>Every component's before those that {@link #beginsPlayLast() begin last}, as Unreal's components begin before
     * the actor's blueprint does: what a script reads in its Begin Play, a component may set up here. Not in an editor's
     * document, which is never put into play.
     */
    public void onBeginPlay() {}

    /**
     * Whether {@link #onBeginPlay()} comes after every other component's that begins with it: true for a script, the
     * actor blueprint of its prefab, whose {@code ReceiveBeginPlay} Unreal runs after its components' {@code BeginPlay}.
     */
    protected boolean beginsPlayLast() {
        return false;
    }

    /** Whether {@link #onBeginPlay()} has been delivered since this component last started running. */
    public final boolean hasBegunPlay() {
        return playBegun;
    }

    private boolean playBegun;

    /** {@link #onBeginPlay()}, once for this run, while it still runs in {@code tree}. Called by {@link PrefabInstance}. */
    final void beginPlayIfDue(PrefabInstance tree) {
        if (playBegun || !notifiedActive || tree() != tree) {
            return;
        }
        playBegun = true;
        onBeginPlay();
    }

    /**
     * This component has stopped running — switched off, its object or an ancestor switched off, detached from the
     * tree, removed, or its tree destroyed.
     *
     * <p>Where a component lets go of what it holds on the rest of the tree's behalf: {@code PoseSourceComponent}
     * hands the bones back their own transforms, because a rig bound to a pose nobody evaluates freezes mid-stride and
     * nothing says why.
     *
     * <p>Always paired with an earlier {@link #onEnable()}, and always delivered while the component can still reach
     * what it must release — before {@link #onDetach()}, before {@link #onDestroy()}, before the owner is cleared.
     */
    public void onDisable() {}

    /**
     * This component is finished with: the last call it ever gets. Two ways here, both final:
     *
     * <ul>
     *   <li>the tree is gone — an entity despawned, a mount removed, a level unloaded, a document closed
     *       ({@code PrefabInstance.destroy()});
     *   <li>the component was taken off its object — the Inspector's remove button, an importer stripping one component
     *       before adding another ({@link ESObject#removeComponent}).
     * </ul>
     *
     * <p>Only one of the two used to fire it, so a handle closed here was released on despawn and leaked on deletion.
     * {@link #onDetach()} is not enough either: it is the mirror image, firing on removal and not on teardown. Unreal
     * fires {@code OnComponentDestroyed} on both paths, and Unity {@code OnDestroy}.
     *
     * <p>{@link #onDisable()} has already run, so releasing belongs there — the call promised it can still reach the
     * tree. This is for what only makes sense once: closing a handle, dropping a cache keyed on this instance.
     */
    public void onDestroy() {}

    /** Set by {@link #destroy()}; see there for why once really has to mean once. */
    private boolean destroyed;

    /**
     * Delivers {@link #onDestroy()} once ever. Called by {@link ESObject}; nothing else should.
     *
     * <p>Guarded by a flag because both ways in can happen to one component: a tree is destroyed, then something
     * removes a component from it (an editor closing a document and rebuilding its Inspector over the top). A second
     * {@code onDestroy} is not harmless: it is where a handle gets closed, so it would close it again.
     * {@code PrefabInstance.destroy()} guards the same way one level up.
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
     * garbage ({@code DestroyComponent}, or its actor's {@code DestroyActor}).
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
     * Advances one simulation tick. Both sides run this.
     *
     * <p>The clock both sides have; {@link #updateFrame} is the one only a client drives. Drawing is neither: it is
     * {@code client/prefab/IComponentDrawer}, a separate object registered against a component type, because a draw
     * names {@code PoseStack} and a dedicated server has to be able to load every component class.
     *
     * <p>Overriding this is the whole of taking part: a class that overrides it is in the tick list, one that does not
     * is not ({@link #participatesInTick()}). Nothing to declare, so nothing can disagree with the class.
     *
     * @param deltaSeconds the time this call accounts for: {@link ESUpdateList#TICK_SECONDS}, times the interval for a
     *                     component that asked to run less often ({@link #setTickInterval(int)}) — handed a twentieth
     *                     whatever its interval, it would integrate a fraction of its motion and nothing would say
     *                     why. A component whose behaviour must not vary with it ignores it: {@code MovementComponent}
     *                     steps a fixed 1/20, because a solver replayed during client prediction has to take the same
     *                     step every time.
     */
    public void updateTick(float deltaSeconds) {}

    /**
     * Advances by the display's clock. Only a client calls this, once per rendered frame.
     *
     * <p>Minecraft has two clocks where Unreal has one: Unreal's {@code TickComponent} is the frame, while Minecraft
     * simulates at a fixed 20 Hz and draws as fast as it can. So "advance the simulation" and "advance what is being
     * looked at" are different hooks. Here goes anything whose rate is the display's — a playhead, an interpolation, a
     * pose; anything another machine has to agree with is {@link #updateTick}, which both sides run.
     *
     * <p>Not called at all on a dedicated server, on purpose: a server has no honest answer to "how long since the
     * last frame".
     *
     * @param deltaSeconds real time since the previous frame, in seconds, already clamped for a stalled frame; worked
     *                     out once per frame by the driver ({@code ESFrameDriver}), not per component
     */
    public void updateFrame(float deltaSeconds) {}

    /**
     * Changes whenever the set of Details rows this component would build has changed under the Inspector — the rows,
     * not a value on one: a script component whose script was saved over with a new exposed variable. The editor polls
     * it for the object on show and rebuilds the pane when it moves. Editor only; nothing in a game world reads it, so
     * a component may resolve its asset afresh in here.
     */
    public int detailsEpoch() {
        return 0;
    }

    /**
     * The rest of this component's frame, on whatever thread the driver has spare.
     *
     * <p>Called right after {@link #updateFrame}, for the same frame, so a component overriding both declares a split:
     * what has to happen on the render thread and what does not. Overriding only {@code updateFrame} changes nothing.
     * The split exists because pose evaluation was 5.98 ms of a 6.17 ms frame, on one core, while the others idled;
     * Unreal splits in the same place ({@code ParallelAnimationEvaluation}) for the same reason.
     *
     * <p>The contract, which nothing can check: this runs concurrently with the same method on other components and
     * with nothing else (the driver joins before the frame is drawn, and Minecraft's client tick is the render thread).
     * So:
     *
     * <ul>
     *   <li>reading the world, the entity or another tree is safe: nothing writes them while this runs — except a tree
     *       this one is attached to ({@link ESObject#attachTarget}), which is written first: such trees run in waves, on
     *       one thread, the target's before this one's;</li>
     *   <li>writing anything outside this component's own tree is not — including lazily filling a shared cache, which
     *       is how this goes wrong without looking like it;</li>
     *   <li>anything that has to touch shared state belongs in {@link #updateFrame}, which is why the two are separate
     *       calls rather than a flag.</li>
     * </ul>
     */
    public void evaluateFrame() {}

    /**
     * The end of this component's frame, back on the render thread after every worker half has been joined.
     *
     * <p>{@link #updateFrame} runs before the fork and may touch shared state; {@link #evaluateFrame} may run on a
     * worker and may not; this runs after the join, so it may touch shared state and read every worker's result. It is
     * where an animation delivers the notifies its pose walk queued (to a handler that spawns a particle, to an Event
     * Graph entry) — Unreal's {@code ConditionallyDispatchQueuedAnimEvents} after
     * {@code CompleteParallelAnimationEvaluation}.
     *
     * <p>Called once per frame for a component that overrides it, whether or not its {@link #updateFrame} ran this
     * frame; one that only wants to act when it did keeps that fact itself. Overriding it is the whole of taking part.
     * Not called on a dedicated server; a component with the same need on a tick delivers from {@link #updateTick},
     * already on the thread that may touch the world.
     *
     * @param deltaSeconds the frame's delta, as {@link #updateFrame} was given it
     */
    public void afterFrame(float deltaSeconds) {}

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
     * Whether this instance lets its worker half leave the render thread. Per instance and authorable, where
     * {@link #participatesInParallelFrame()} is per class — Unreal's same pair
     * ({@code bUseMultiThreadedAnimationUpdate} is set by the compiler, then editable per instance). Off runs
     * {@link #evaluateFrame()} inline right after {@link #updateFrame}, as if the class had never declared a split.
     *
     * <p>The escape hatch for the {@link #evaluateFrame()} contract ("touch nothing outside this component's own
     * tree"), which nothing can check for a component this project did not write — the first thing to try if a modded
     * blueprint misbehaves only in a crowd. Turn it off when the worker half:
     *
     * <ul>
     *   <li>writes anything shared — another entity, a level, a static cache, a particle or sound queue (reading the
     *       world is safe; writing is not, as two workers can do it at once);</li>
     *   <li>calls into a library documented as main-thread only;</li>
     *   <li>is being debugged: a breakpoint in a worker is a breakpoint in eight of them. Unreal forces the game thread
     *       for this reason ({@code UAnimInstance::NeedsImmediateUpdate} checks for breakpoints).</li>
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
     * Whether this component wants its {@link #updateTick} called — Unreal's {@code SetComponentTickEnabled}. Per
     * instance and at runtime, where {@link #participatesInTick()} is per class: for a component that has finished
     * (one waiting for a reference to resolve, once it has) to stand down without its owner knowing.
     *
     * <p>Off does not take it out of the list, on purpose: the list is rebuilt from {@code structureEpoch}, so a
     * component toggling itself would rebuild every list it is in, twice per toggle. It stays and {@link #pollTick()}
     * skips it. Not saved: it is what this copy is doing now, not the asset.
     */
    private boolean tickEnabled = true;

    /** The same switch for {@link #updateFrame}. See {@link #tickEnabled}. */
    private boolean frameEnabled = true;

    /** Turns this component's frame update on or off. See {@link #frameEnabled}. */
    public final void setFrameEnabled(boolean frameEnabled) {
        this.frameEnabled = frameEnabled;
    }

    public final boolean isFrameEnabled() {
        return frameEnabled;
    }

    /**
     * Run once every this many ticks — Unreal's {@code TickInterval}, in ticks rather than seconds because the
     * simulation is fixed-rate. For work that is checking something (has this asset been re-saved, has this reference
     * started resolving), where doing it every tick is waste and doing it once and giving up is a component that never
     * recovers.
     */
    private short tickInterval = 1;

    /**
     * Ticks remaining before the next run. Starts at zero, so a fresh component runs at once rather than waiting out
     * its first interval: one authored with a slow retry would otherwise do nothing for its first seconds, unexplained.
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
     * Runs {@link #updateTick} once every {@code ticks} ticks, and hands it that much time. Clamped to at least 1: zero
     * would mean the countdown never came round.
     *
     * <p>Changing the interval schedules the next run a whole new interval away; setting the value it already has does
     * nothing. Both matter: a retrying component calls {@code setTickInterval(RETRY)} from inside every attempt, and
     * must neither reschedule itself to never (if repeats reset the countdown) nor run twice in a row on the way up
     * from a shorter interval (if changes did not).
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
     * Whether this component runs this tick, and the counting that goes with saying yes. Called once per component per
     * tick by {@link ESUpdateList}; nothing else should.
     *
     * <p>Three field reads and no walk: the framework's whole per-component tick cost. Reading the pushed
     * {@link #notifiedActive} is also what makes the flat list safe to iterate while a component restructures the tree
     * from inside its own tick: anything that left the tree was pushed {@code false} in the same call that detached it.
     * The countdown only moves when the component is otherwise ready to run, so time switched off does not use up an
     * interval.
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
     * Whether this component runs this frame. Called once per component per frame by {@link ESUpdateList}; nothing
     * else should.
     *
     * <p>No interval, on purpose: "every N ticks" is a fixed amount of simulation, "every N frames" a different amount
     * of time on every machine. A component that wants to do frame work less often measures the seconds it is handed.
     *
     * @param ownerSeen whether whatever owns this tree was drawn recently. A component whose kind says
     *                  {@link ESComponentType.FrameVisibility#WHEN_DRAWN} — the default — does no work for something
     *                  nobody is looking at.
     */
    final boolean pollFrame(boolean ownerSeen) {
        if (!notifiedActive || !frameEnabled) {
            return false;
        }
        return ownerSeen || componentType().frameVisibility() == ESComponentType.FrameVisibility.ALWAYS;
    }

    /**
     * The last few ticks did not happen: a movement correction rolled the simulation back and replayed it.
     *
     * <p>The simulation needs nothing from this — its state is restored and its inputs re-run. This is for what watched
     * it and cannot be re-run: a playhead that advanced, an effect spawned, a sound started, a value cached because
     * recomputing it was expensive. Called at most once per correction, not per replayed tick: treat it as
     * "resynchronise", not "step backwards N times".
     *
     * <p>Unreal's {@code OnPostSimulationRollback} broadcast, which exists for exactly this. The mover's blackboards
     * are not a watcher's business: by the time this is called the mover has cleared the one and wound the other back.
     */
    public void onSimulationRollback() {}

    /**
     * This component's object, or an object above it, was just put somewhere as a teleport — a script's Set Position
     * or Set Rotation with Teleport on: a jump, not a move. What follows the object physically goes along with it,
     * not pushed, swept or swung across the gap: a kinematic body is put there rather than driven, a simulation hanging
     * off it is carried along. Called where the write ran, on that side only.
     *
     * @implNote Unreal's {@code OnUpdateTransform} with a teleport type other than {@code None}.
     */
    public void onTeleported() {}

    // ---- authored data (the asset) ----

    /**
     * The component's authored state — the fields it annotated. {@code @Configurable} makes a field authored
     * (Inspector row and saved), {@code @Persisted} saved only; between them a component normally writes no
     * serialization code. Data that is not a field — a row count derived from a mesh, a reference fixed up after a
     * copy — stays in methods rather than being contorted into annotations.
     *
     * <p>Not the replicated state: {@link #defineState} declares a different payload with different rules. This is the
     * asset — keyed, versionable, read by an editor; that is what a running world decided, sent as a difference and
     * saved beside it.
     *
     * <p>Overridable on purpose: annotations are the easy path, not the only one. A component whose state is not a set
     * of fields should write the tag itself rather than bend its shape until an annotation fits.
     */
    public CompoundTag serialize() {
        return serializeNBT(ESRegistries.lookup());
    }

    /**
     * Reads this component's values back, under {@link InspectorRefresh#whileLoading()}: a {@code @ConfigSetter} runs
     * on this path as well as the Inspector's, several ask the editor to rebuild its panel, and loading is not somebody
     * editing — see that method for what it cost.
     */
    public void deserialize(CompoundTag tag) {
        try (var ignored = InspectorRefresh.whileLoading()) {
            deserializeNBT(ESRegistries.lookup(), tag);
        }
    }

    // ---- replicated state ----

    /**
     * What this component can be told to do from the other side of the wire — its remote calls, declared the way
     * {@link #defineState} declares replicated fields (doc 24 §6.2):
     *
     * <pre>{@code
     * b.as(AttackComponent.class)
     *  .server("attack", RpcArgs.of(RpcArgType.INT), AttackComponent::onAttack, AttackComponent::validateAttack)
     *  .client("attack_rejected", RpcArgs.of(RpcArgType.LONG), AttackComponent::onRejected)
     *  .multicast("attack_fx", RpcArgs.of(RpcArgType.VEC3), AttackComponent::onFx);
     * }</pre>
     *
     * <p>Call {@code super} first, and declare per class, not per instance: a call's index is its position here and
     * both ends must agree on it. Calling one is {@link #rpc}.
     */
    protected void defineRpcs(ESRpcSchema.Builder<ESComponent> builder) {}

    private static final Map<Class<?>, ESRpcSchema<ESComponent>> RPC_SCHEMAS = new ConcurrentHashMap<>();

    /**
     * The calls this component declares — built once per class from {@link #defineRpcs}. A component whose calls come
     * from data rather than code ({@code ScriptComponent}) overrides this and tells its entity's runtime when the table
     * changes.
     */
    public ESRpcSchema<ESComponent> rpcSchema() {
        var cached = RPC_SCHEMAS.get(getClass());
        if (cached == null) {
            ESRpcSchema.Builder<ESComponent> builder = ESRpcSchema.builder();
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
        return ESRpc.call(this, name, args);
    }

    /**
     * Declares which of this component's values are sent to clients and which are saved — Unreal's
     * {@code GetLifetimeReplicatedProps}, declared on the component, not on what carries it: the entity is an address
     * and holds no copy.
     *
     * <p>One line per value, accessor pair included, and nowhere else: no separate write, read or change detection.
     * The shape this replaces took four edits per value — why {@code FSavedMove_Character} is the part of Unreal nobody
     * extends, and why Mover 2.0 exists.
     *
     * <p>Nothing is replicated by default: most components derive entirely on the client from the prefab and the
     * entity's own motion, and sending them buys a second source of truth that can disagree. {@code ESStateField.NET}
     * and {@code ESStateField.SAVE} are separate for the reason Unreal has {@code Replicated} and {@code SaveGame}: a
     * movement mode is decided again on the first tick after a load, while a blueprint that gameplay chose has to come
     * back.
     *
     * <p>What was saved is there from the component's second tick after a load on: its tree is built in the entity's first
     * tick and runs once as the prefab has it. What is decided from a saved value waits for that tick.
     *
     * <p>Call {@code super} first: field order is the wire format and parents come first, so a subclass appending never
     * renumbers the base. Per class, not per instance: called once per class and cached, so it must not read instance
     * state.
     *
     * <p>A client that has to act when one value changes gives it an {@linkplain ESStateSchema.Builder#onRep onRep};
     * {@link #onStateReceived} is told of every message, whatever it changed.
     */
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {}

    /**
     * Last chance to settle a declared value before anything reads it — for state decided lazily: a mover's mode is
     * filled in from its mode table the first time the table is consulted, so a mover asked to publish before it ever
     * ticked would send "undecided", which is not a mode.
     *
     * <p>Called right before a capture or a write, on both the delta and the full paths, so what it settles is what is
     * compared as well as sent. Keep it cheap and idempotent; it is not a tick.
     */
    protected void beforeStateWrite() {}

    /** Public so the wire layer can call it — see {@link #beforeStateWrite}. */
    public final void settleState() {
        beforeStateWrite();
    }

    /**
     * Whether replicated state is welcome here right now. Almost always yes.
     *
     * <p>The exception is a component predicting the values the server broadcasts: a broadcast left the server a round
     * trip ago, so applying it to a copy that has simulated past it replaces predicted state with stale state — without
     * the rollback and replay that would make the rest agree. What comes out is a mover whose position is from this
     * tick and whose movement mode is from two ticks ago. Such a component has its own channel, a correction that names
     * the move it refers to and is replayed on top; refusing here keeps the two from fighting, which is why Unreal
     * sends an autonomous proxy {@code ClientAdjustPosition} rather than the simulated proxy's {@code FRepMovement}.
     *
     * <p>Refusal is per slot: the frame length lets the reader step over exactly this component, so a blueprint
     * reference on the same entity still arrives. A component that starts refusing must arrange to be caught up when it
     * stops — see {@code ESStateReceiver} and {@link #requestFullState()}.
     */
    public boolean acceptsState() {
        return true;
    }

    /**
     * The fields a copy {@linkplain #acceptsState() refusing} the rest still takes: whether it runs. Predicting its
     * values is not predicting its switch — the server turning off the mover a player drives must reach that player.
     */
    public final long takenWhileRefusing() {
        return hasSwitch() ? 1L : 0L;
    }

    /**
     * A replicated message was just read into this component, and the server frame it is true at — client side,
     * straight after the read. For state a copy shows on the timeline watched bodies are drawn on
     * ({@code ProxyTimeline}) rather than when it arrives: a mover files the state under its frame and draws it when
     * the timeline gets there, as a blueprint does its montages, so a body's swing and its travel are drawn together.
     * {@code ProxyTimeline.NONE} when the message came with no frame.
     */
    protected void onStateReceived(long frame) {}

    /** Public so the wire layer can call it — see {@link #onStateReceived}. */
    public final void stateReceived(long frame) {
        onStateReceived(frame);
    }

    /**
     * Says this component has missed things and needs the whole state again — for when it stops
     * {@linkplain #acceptsState() refusing}: what changed meanwhile was skipped, and a change-driven channel will not
     * mention it again until it changes once more, which may be never.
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

    private record CachedSchema(int generation, ESStateSchema<ESComponent> schema) {}

    private static final Map<Class<?>, CachedSchema> SCHEMAS = new ConcurrentHashMap<>();

    /**
     * What this class replicates — built once per class from {@link #defineState}. Also held on the instance: it is
     * asked for every replicating component of every changed entity every tick, and a concurrent map probe costs
     * measurably more than the comparison. The generation check keeps the copy honest
     * ({@link ESStateSchema#generation()}).
     */
    public final ESStateSchema<ESComponent> stateSchema() {
        int generation = ESStateSchema.generation();
        if (schema != null && schemaGeneration == generation) {
            return schema;
        }
        CachedSchema cached = SCHEMAS.get(getClass());
        if (cached == null || cached.generation() != generation) {
            ESStateSchema.Builder<ESComponent> builder = ESStateSchema.builder();
            if (hasSwitch()) {
                // first, so it is the same field on a stand-in that has no class (UnknownComponent)
                builder.bool("enabled", ESStateField.OPT_IN, ESComponent::isEnabled, ESComponent::setEnabled);
            }
            defineState(builder);
            cached = new CachedSchema(generation, builder.build());
            SCHEMAS.put(getClass(), cached);
        }
        schema = cached.schema();
        schemaGeneration = generation;
        return schema;
    }

    /**
     * What was last published, so "this component changed" can become "these two fields did". Server side only: a
     * client never publishes, so never allocates one. Remade if the schema was rebuilt underneath it, at the cost of
     * one full resend. Matched to the schema it was sized for rather than to the generation, which a block registering
     * on another thread may move between the caller's reading the schema and this.
     */
    public final ESStateShadow stateShadow(ESStateSchema<ESComponent> schema) {
        if (!hasStateShadow(schema)) {
            stateShadow = schema.newShadow();
            shadowSchema = schema;
        }
        return stateShadow;
    }

    /**
     * Whether {@link #stateShadow} would hand back what was last published under {@code schema}, rather than be made
     * new and know nothing.
     */
    public final boolean hasStateShadow(ESStateSchema<ESComponent> schema) {
        return stateShadow != null && shadowSchema == schema;
    }

    /**
     * What this component sends its watchers: the fields its class declares {@code NET}, and while {@link #replicates}
     * is on its {@code OPT_IN} ones.
     */
    public final long watcherMask(ESStateSchema<ESComponent> schema) {
        return replicates ? schema.netMask() | schema.optInMask() : schema.netMask();
    }

    /** Whether anything at all is sent about this component — to its watchers or to its owner. */
    public final boolean replicatesState() {
        ESStateSchema<ESComponent> schema = stateSchema();
        return (watcherMask(schema) | schema.ownerMask()) != 0L;
    }

    /** Whether anything at all about this component is written to the entity's save data. */
    public final boolean persistsState() {
        return stateSchema().saveMask() != 0L;
    }

    /**
     * Something worth replicating changed; call this from whatever changed it.
     *
     * <p>Coarse on purpose — "look at me", not "field three": which fields moved is then measured exactly against
     * {@link #stateShadow}, so a forgotten call costs latency rather than correctness, and a spurious one costs
     * nothing. The flag buys the per-tick cost: comparing every field of every component every tick is exact but was
     * measured at 4 µs per entity per tick, to find that 99.98% had not changed.
     *
     * <p>A forgotten call is still silent, so it is audited rather than trusted: {@code ESStateSync} compares a small
     * share of entities each tick whatever they declared, and names the field it found
     * ({@code ESStateSync.AUDIT_PERIOD}).
     */
    public final void markStateDirty() {
        stateDirty = true;
    }

    /**
     * Whether every change to this component's replicated state is announced with {@link #markStateDirty()}. The sync
     * audit reports an unannounced change as a missing call; a component that deliberately publishes a moving value at
     * a lower rate answers false while it does, and is not reported.
     */
    public boolean declaresEveryStateChange() {
        return true;
    }

    /** Whether this component has declared a change since it was last collected. */
    public final boolean isStateDirty() {
        return stateDirty;
    }

    /** Called by the collector once the change has been captured. */
    public final void clearStateDirty() {
        stateDirty = false;
    }

    private boolean stateDirty = true; // fresh components have never been sent

    @Nullable
    private ESStateShadow stateShadow;

    @Nullable
    private ESStateSchema<ESComponent> shadowSchema;

    @Nullable
    private ESStateSchema<ESComponent> schema;

    private int schemaGeneration = -1;
}
