package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventCall;
import com.lowdragmc.entitystudio.runtime.input.MappingContexts;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * What one run of a script is for: the object it runs on, the tree and entity that object belongs to, which side and
 * which copy this is, the time owed to the run, and whatever the host that started the run wants the nodes to reach
 * (doc 24 §5.2).
 *
 * <p>Unreal has three different {@code self}s for three kinds of blueprint (the AnimInstance, the shared const notify
 * object, the actor component), and each reaches its owner and its role by a different getter. Here every script gets
 * the same context, and the host that started the run says what it is for through {@link #extra(Class)}: a
 * {@code ScriptInputHost} for an input entry, a {@code NotifyContext} for a notify entry, nothing at all for
 * {@code Begin Play}.
 *
 * <p>Bound for one run and read by nodes through {@link EsScriptEnv#context()}. Everything derived (the tree, the
 * entity, the level, the role) is read off the owner when asked for, so a context built before an entity was attached
 * still answers correctly afterwards; nothing here is a snapshot.
 *
 * <p>No owner is a legitimate context. A test drives a runner with a stub, and the editor pulls a pin to draw it; both
 * get a context with no tree behind it, which answers as a standalone authority with no entity: every "get" node
 * answers its declared default and every "is" node answers as if this were a single-player world.
 *
 * <p>From a script (doc 47) its queries are the run's own: no target pin, the run supplies it (Unreal's hidden
 * {@code WorldContext}), and a pull with no run behind it asks {@link #STANDALONE} ({@code BuiltInMemberTargets}).
 */
@ScriptClass(category = "es_script")
public final class ScriptContext {

    /** A context with nothing behind it: what a script's queries answer when no run is. */
    public static final ScriptContext STANDALONE = standalone(null, 0f);

    @Nullable
    private final ESObject owner;

    @Nullable
    private final ESComponent component;

    private final float deltaSeconds;

    @Nullable
    private final Object extra;
    /** See {@link #latent()}: null means "derive it from the component". */
    @Nullable
    private final LatentHost latentHost;
    /** See {@link #withScope}. */
    @Nullable
    private final RunScope scope;
    /** See {@link #clocked}: where the time owed comes from when a context outlives one run. */
    @Nullable
    private final Clock clock;
    /** See {@link #whileLive}: null for a run that is always wanted. */
    @Nullable
    private final BooleanSupplier live;
    /** See {@link #inLevel}: the world of a run with no tree to be in one through. */
    @Nullable
    private final Level world;

    /** The time owed to whichever run a context kept between runs is serving now. */
    @FunctionalInterface
    public interface Clock {
        float deltaSeconds();
    }

    /**
     * What a run is wrapped in: opened as the run starts and closed as it ends, whenever that is, which for a run
     * queued behind another is later than the context was made.
     */
    @FunctionalInterface
    public interface RunScope {
        /** @return what closes it */
        Runnable open();
    }

    private ScriptContext(
            @Nullable ESObject owner,
            @Nullable ESComponent component,
            float deltaSeconds,
            @Nullable Object extra,
            @Nullable LatentHost latentHost,
            @Nullable RunScope scope) {
        this(owner, component, deltaSeconds, extra, latentHost, scope, null, null, null);
    }

    private ScriptContext(
            @Nullable ESObject owner,
            @Nullable ESComponent component,
            float deltaSeconds,
            @Nullable Object extra,
            @Nullable LatentHost latentHost,
            @Nullable RunScope scope,
            @Nullable Clock clock,
            @Nullable BooleanSupplier live,
            @Nullable Level world) {
        this.owner = owner;
        this.component = component;
        this.deltaSeconds = deltaSeconds;
        this.extra = extra;
        this.latentHost = latentHost;
        this.scope = scope;
        this.clock = clock;
        this.live = live;
        this.world = world;
    }

    /**
     * A context with no tree but a world: a level's sense written as a graph (doc 50 §6), which belongs to no body and
     * still looks at the world round its listeners, as Unreal's Blueprint sense has its {@code GetWorld}.
     */
    public static ScriptContext inLevel(Level level, @Nullable Object extra) {
        return new ScriptContext(null, null, 0f, extra, null, null, null, null, level);
    }

    /**
     * A context kept from one run to the next (an Animation Blueprint's, made once per entity so a frame allocates
     * nothing), whose time owed is read from {@code clock} as each run asks, rather than frozen at the first.
     */
    public static ScriptContext clocked(
            @Nullable ESObject owner, @Nullable ESComponent component, Clock clock, @Nullable Object extra) {
        return new ScriptContext(owner, component, 0f, extra, null, null, clock, null, null);
    }

    /**
     * The same, its waits coming back through {@code latentHost}: an Animation Blueprint's run, Unreal's AnimInstance.
     */
    public static ScriptContext clocked(
            @Nullable ESObject owner,
            @Nullable ESComponent component,
            Clock clock,
            @Nullable Object extra,
            @Nullable LatentHost latentHost) {
        return new ScriptContext(owner, component, 0f, extra, latentHost, null, clock, null, null);
    }

    /**
     * @param owner        the object the script runs on: the component's object, or the animated object for a notify
     * @param component    the component that started the run, when one did
     * @param deltaSeconds the time owed to this run: a tick's, a frame's, a notify's step; 0 for an event that has no
     *                     duration
     * @param extra        what the starting host lets nodes reach (see the class note)
     */
    public static ScriptContext of(
            @Nullable ESObject owner, @Nullable ESComponent component, float deltaSeconds, @Nullable Object extra) {
        return new ScriptContext(owner, component, deltaSeconds, extra, null, null);
    }

    /**
     * The same, for a run whose latent host is not the component that started it: an ability activation
     * (doc 33 §4.4). A waiting node comes back through the run's latent host, and an ability's waits have to come back
     * into the ability's graph and be swept up when the ability ends, which only the activation knows. Derived from
     * the component, an ability's {@code Wait Delay} would resume in the character's script, where the node it names
     * does not exist.
     */
    public static ScriptContext of(
            @Nullable ESObject owner,
            @Nullable ESComponent component,
            float deltaSeconds,
            @Nullable Object extra,
            @Nullable LatentHost latentHost) {
        return new ScriptContext(owner, component, deltaSeconds, extra, latentHost, null);
    }

    /** A context with nothing behind it but the extra: what a test's stub host gets. */
    public static ScriptContext standalone(@Nullable Object extra, float deltaSeconds) {
        return new ScriptContext(null, null, deltaSeconds, extra, null, null);
    }

    /**
     * The same context, its run wrapped in {@code scope}: an ability's prediction key, put back around a run that was
     * asked for inside a window and queued until after it closed.
     */
    public ScriptContext withScope(RunScope scope) {
        return new ScriptContext(owner, component, deltaSeconds, extra, latentHost, scope, clock, live, world);
    }

    /**
     * The same context, for a run that is only still wanted while {@code live} answers true, asked as the run starts,
     * which for a run queued behind another is later than the context was made: a Per Actor ability's chain asked for
     * by one of its runs, still queued when its next run has begun, is not run as that one's.
     */
    public ScriptContext whileLive(BooleanSupplier live) {
        return new ScriptContext(owner, component, deltaSeconds, extra, latentHost, scope, clock, live, world);
    }

    /** Whether the run this context is for is still wanted ({@link #whileLive}). */
    public boolean isLive() {
        return live == null || live.getAsBoolean();
    }

    /** Opens what the run is wrapped in; runs the returned closer when it ends. */
    public Runnable openScope() {
        return scope == null ? NO_SCOPE : scope.open();
    }

    private static final Runnable NO_SCOPE = () -> {};

    // ---- what the run is on ----

    /**
     * The object the script runs on — the one its component sits on. What every target pin means when left unwired;
     * wire this when the same object is wanted explicitly.
     *
     * @return the object, or nothing when no prefab is behind the run
     * @implNote Unreal's {@code Self}.
     */
    @Nullable
    @ScriptCallable(name = "getOwner", pure = true)
    public ESObject owner() {
        return owner;
    }

    /** The component that started this run, or null for a run nothing on the tree started. */
    @Nullable
    public ESComponent component() {
        return component;
    }

    /** The prefab instance (Unreal's actor slot), or null when the owner is not in one. */
    @Nullable
    public PrefabInstance tree() {
        return owner == null ? null : owner.tree();
    }

    /**
     * The Minecraft entity this script's prefab is mounted on. Feed it to the entity, action and world nodes:
     * position, health, damage, sounds, particles.
     *
     * @return the entity, or nothing where there is none: a document in the editor, a prefab put in the level by itself
     *         (a client's reticle)
     * @implNote Unreal's {@code GetOwner}.
     */
    @Nullable
    @ScriptCallable(name = "getHostEntity", pure = true)
    public Entity hostEntity() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.host();
    }

    /**
     * The world this script is running in — its entity's, or the one its prefab was placed in: what every node of
     * the world library takes (the entities in a radius, what block is where, a raycast).
     *
     * @return the world, or nothing for a document in the editor, which is in none
     */
    @Nullable
    @ScriptCallable(name = "getLevel", pure = true)
    public Level level() {
        PrefabInstance tree = tree();
        return tree == null ? world : tree.level();
    }

    /**
     * The player playing on this machine, in this script's world: on a client, its own player; on a server, nobody —
     * a server plays as no one. What a prompt shown to one player alone asks after (is it them who is near, who can
     * do it?), since everything else a script holds is the same body on every machine.
     *
     * @return the player, or nothing on a server, in a world the player is not in, or in an editor's document
     * @implNote Unreal's {@code GetPlayerCharacter(0)} on a client; on a server Unreal answers its first player,
     *     here nobody: a dedicated server's "first player" is whoever joined first, and a script asking it there has
     *     a mistake to be told of, not a stranger to act on.
     */
    @Nullable
    @ScriptCallable(
            name = "getLocalPlayer",
            pure = true,
            keywords = {"player character", "player pawn", "me"})
    public Player localPlayer() {
        Level level = level();
        if (level == null || !level.isClientSide()) {
            return null;
        }
        for (Player player : level.players()) {
            if (player.isLocalPlayer()) {
                return player;
            }
        }
        return null;
    }

    // ---- which copy ----

    /**
     * Which copy this is: {@code AUTHORITY} on the server, or in a world without one; {@code AUTONOMOUS} on the client
     * steering this entity; {@code SIMULATED} on a client watching it.
     *
     * <p>A prefab with no entity under it is nobody's copy — a document in the editor, or one put in the level by itself
     * on either side, such as a client's reticle — and answers {@code AUTHORITY}.
     *
     * @return the role
     * @implNote Unreal's {@code GetLocalRole}. A prefab with no entity answers as an actor Unreal spawns on one machine
     * does: every such actor starts as its own authority ({@code SetRole(ROLE_Authority)} in
     * {@code AActor::InitializeDefaults}); only one a connection sent has its roles swapped.
     */
    @ScriptCallable(name = "getNetRole", pure = true)
    public NetRole role() {
        Entity host = hostEntity();
        if (host == null) {
            // one put in a client's level used to answer AUTONOMOUS, so that "am I the server" nodes would not do a
            // server's work on a client's copy of a server's tree. That was stricter than Unreal, and such a copy no
            // longer exists: what a server puts in the level for everyone rides an entity.
            return NetRole.AUTHORITY;
        }
        return NetRole.of(host.level().isClientSide(), host.isControlledByLocalInstance());
    }

    /**
     * True on the server, and in a world with no server to defer to — single player's integrated server, the
     * editor. Gate what changes the world on this: clients predict, the server decides.
     *
     * @implNote Unreal's {@code HasAuthority}.
     */
    @ScriptCallable(pure = true)
    public boolean isServer() {
        return role().hasAuthority();
    }

    /**
     * True on a copy that is told what happened rather than deciding it — the opposite of Is Server. Effects,
     * sounds and camera work live here.
     */
    @ScriptCallable(pure = true)
    public boolean isClient() {
        return !isServer();
    }

    /**
     * True on a dedicated server: no player is looking at this process, so skip anything visual or audible.
     *
     * @implNote Unreal's {@code GetNetMode() == NM_DedicatedServer}, which is what a "play a sound" notify checks before
     * doing work nobody will hear.
     */
    @ScriptCallable(pure = true)
    public boolean isDedicatedServer() {
        Level level = level();
        if (level == null) {
            return false;
        }
        MinecraftServer server = level.getServer();
        return server != null && server.isDedicatedServer();
    }

    /**
     * True when the thing steering this entity is on this machine — the local player's own character. Predicted plays
     * and input belong here.
     *
     * <p>On a client that is the local player and whatever it drives. On a server it is every body
     * no player steers; a player's body, and whatever a player drives, is steered from that player's
     * client — including the host's in a single-player world, whose integrated server is a copy the
     * player is not looking through.
     *
     * @implNote {@link ESEntityRuntime#isLocallyControlled}, the one answer the ability system gives too. Unreal's
     * {@code IsLocallyControlled}.
     */
    @ScriptCallable(pure = true)
    public boolean isLocallyControlled() {
        Entity host = hostEntity();
        return host != null && ESEntityRuntime.isLocallyControlled(host);
    }

    // ---- the local player's keys ----

    /**
     * Adds an input context to the player's for a while: its keys mean what it says above every context of lower
     * priority, until Remove Mapping Context takes it away. An ability that aims adds one in which the mouse buttons
     * confirm and cancel.
     *
     * <p>On the machine whose player steers this body and nowhere else — on a server, or another player's copy, it
     * does nothing. Counted: a context added twice is removed twice; leaving the world takes every one away.
     *
     * @param mappingContext the input context
     * @param ignoreAllPressedKeysUntilRelease a key already down as the context takes effect means nothing to an
     *                                         on/off action it binds until it has been let go. On by default
     * @implNote Unreal's {@code AddMappingContext}; only on the steering player's machine, as Unreal's local player
     * subsystem is only there. The pin is Unreal's {@code bIgnoreAllPressedKeysUntilRelease}, on by default there too.
     */
    @ScriptCallable(category = "es_input", keywords = "enhanced input")
    public void addMappingContext(
            @ScriptPin(kind = "asset:" + ESAssetKinds.INPUT_CONTEXT_ID) String mappingContext,
            @ScriptPin(defaultValue = "true") boolean ignoreAllPressedKeysUntilRelease) {
        if (isClient() && isLocallyControlled()) {
            MappingContexts.add(mappingContext, ignoreAllPressedKeysUntilRelease);
        }
    }

    /**
     * Takes back one of the times the context was added — for the player steering this body, on their machine.
     * Removing one never added does nothing.
     *
     * @param mappingContext the input context
     * @param ignoreAllPressedKeysUntilRelease a key already down as the context goes means nothing to what it binds
     *                                         underneath until it has been let go: the click that put an aim down is
     *                                         not also a swing. On by default
     * @implNote Unreal's {@code RemoveMappingContext}. The pin is Unreal's {@code bIgnoreAllPressedKeysUntilRelease},
     * on by default there too.
     */
    @ScriptCallable(category = "es_input", keywords = "enhanced input")
    public void removeMappingContext(
            @ScriptPin(kind = "asset:" + ESAssetKinds.INPUT_CONTEXT_ID) String mappingContext,
            @ScriptPin(defaultValue = "true") boolean ignoreAllPressedKeysUntilRelease) {
        if (isClient() && isLocallyControlled()) {
            MappingContexts.remove(mappingContext, ignoreAllPressedKeysUntilRelease);
        }
    }

    // ---- the run itself ----

    /** Seconds owed to the current run: a tick's, a frame's, a notify state's step. Zero for an event with none. */
    @ScriptCallable(pure = true)
    public float deltaSeconds() {
        return clock != null ? clock.deltaSeconds() : deltaSeconds;
    }

    /**
     * What the starting host lets nodes reach, as the type a node wants, or null. A run started by an event (at an
     * entry, or back at the {@code Bind Event} that bound it) answers with the firing and its payload too, so a node
     * reading a hit reads it the same way whichever way the run came in.
     */
    @Nullable
    public <T> T extra(Class<T> type) {
        if (type.isInstance(extra)) {
            return type.cast(extra);
        }
        ESEventCall call = firingOf(extra);
        if (call == null) {
            return null;
        }
        if (type.isInstance(call)) {
            return type.cast(call);
        }
        return type.isInstance(call.payload()) ? type.cast(call.payload()) : null;
    }

    /**
     * Whether this run answers a hit another end decides: a client hearing its own copy of one, on a different tick
     * from the server's ({@link Hit#authority()}). Whatever moves a body in answer to it (an instant movement effect)
     * would otherwise land twice, once from each end's copy; hits are the server's.
     */
    public boolean answersAHitDecidedElsewhere() {
        Hit hit = extra(Hit.class);
        return hit != null && !hit.authority();
    }

    /** The time a firing carries (an input frame's, a root-motion tick's), owed to the run it starts; else 0. */
    public static float timeOf(@Nullable Object extra) {
        ESEventCall call = firingOf(extra);
        return call != null && call.payload() instanceof ESEvent.Timed timed ? timed.deltaSeconds() : 0f;
    }

    @Nullable
    private static ESEventCall firingOf(@Nullable Object extra) {
        return extra instanceof ESEventCall call
                ? call
                : extra instanceof EsDelegateNodes.BoundEventFired fired ? fired.call() : null;
    }

    /**
     * The host a latent node waits on and comes back through: the one the run was given, else the script component
     * this run belongs to, else null for a run nothing can resume (a notify script, a standalone run).
     */
    @Nullable
    public LatentHost latent() {
        return latentHost != null ? latentHost : component instanceof LatentHost host ? host : null;
    }

    @Override
    public String toString() {
        return "ScriptContext{owner=" + (owner == null ? "none" : owner.name()) + ", role=" + role() + ", extra="
                + (extra == null ? "none" : extra.getClass().getSimpleName()) + "}";
    }
}
