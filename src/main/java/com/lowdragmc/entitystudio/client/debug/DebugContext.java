package com.lowdragmc.entitystudio.client.debug;

import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReport;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a {@link ComponentDebugger} is looking at</b>: one component on one body, this client's copy
 * of it, and the newest reading the server took of it.
 *
 * <p>A window's tab keeps one for as long as it is open and asks it every tick whether its component is
 * still there ({@link #hold}); {@code F3 + E} makes one per component per frame. Both are cheap — the
 * client copy is found once and kept while it is still on its tree.
 *
 * @param <C> the component class — or interface — the debugger was registered for
 */
public final class DebugContext<C> {

    /** Where the server's side of the answer stands. */
    public enum ServerState {
        /** Nothing the server could read applies to this component — it is a client-only answer. */
        NOT_ASKED,
        /** Asked, and nothing has come back yet. */
        WAITING,
        /** The server read it. */
        FOUND,
        /** The server has no such component — see {@link ComponentAddress} for when that happens. */
        NOT_FOUND,
        /** The server will not say: debugging needs a singleplayer world or operator permission. */
        REFUSED
    }

    private Entity entity;
    private final ComponentAddress address;

    @Nullable
    private ESComponent local;
    /** The component {@link #hold} last answered for — what a tab's sections were built against. */
    private ESComponent held;
    /** The component's class — what a rebuilt mount or a replacement body has to carry there to be followed. */
    private final Class<?> componentClass;
    /** Whether any server reading applies — fixed by the component's class. */
    private final boolean asksServer;
    /** Who this is to the server — see {@link #id}. */
    private final UUID id = UUID.randomUUID();

    private DebugContext(Entity entity, ComponentAddress address, ESComponent local) {
        this.entity = entity;
        this.address = address;
        this.local = local;
        this.held = local;
        this.componentClass = local.getClass();
        this.asksServer = !ComponentReadings.forClass(componentClass).isEmpty();
    }

    /**
     * A context for a component this client has.
     *
     * @return null when it is on no body's mount, so nothing could name it to the server
     */
    @Nullable
    public static <C> DebugContext<C> of(ESComponent component) {
        ComponentAddress address = ComponentAddress.of(component);
        Entity host = address == null ? null : component.owner().tree().host();
        return host == null ? null : new DebugContext<>(host, address, component);
    }

    /** The component, as this debugger's type — for a debugger in the component's chain. */
    @SuppressWarnings("unchecked")
    <D> DebugContext<D> as() {
        return (DebugContext<D>) this;
    }

    // ---------------------------------------------------------------------------------- reading

    /** Which component this is. */
    public ComponentAddress address() {
        return address;
    }

    /**
     * Who looks — this surface, a window's tab — as something it holds on the server knows it (doc 55: a state tree's
     * recording). ⚠️ The same across the component it follows being replaced: the sections are built again against the new
     * one, and what they hold has to pass from the old ones to the new without being let go of in between.
     */
    public UUID id() {
        return id;
    }

    /** This client's copy of the body. */
    public Entity entity() {
        return entity;
    }

    /**
     * <b>This client's own copy</b> of the component — what this machine predicts, plays and draws.
     *
     * @return null when this client's copy of the body no longer has it
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public C local() {
        ESComponent component = local;
        if (component == null
                || component.owner() == null
                || component.owner().tree() == null
                || component.owner().tree().host() != entity) {
            // ⚠️ A body that is gone — removed, or left behind in a level this client has left (a new
            // LocalPlayer replaces the old one on respawn and on changing dimension, with the same id) —
            // is not looked through: resolving goes via its level's runtime, and asking for an unloaded
            // level's runtime puts one back for it, holding the whole world.
            if (entity.isRemoved() || entity.level() != Minecraft.getInstance().level) {
                local = null;
                return null;
            }
            // gone from its tree — the mount was rebuilt: look again
            component = address.resolveOn(entity);
            local = component;
        }
        return (C) component;
    }

    /**
     * <b>The newest reading the server took</b> of this component, of one kind.
     *
     * @return null while none has arrived, or when the server had nothing of that kind to say
     */
    @Nullable
    public <R> R reading(ComponentReading<? super C, R> reading) {
        ComponentReport readings = DebugReceiver.latest(address);
        return readings == null ? null : readings.get(reading);
    }

    /**
     * <b>Every reading the server took of this component that arrived after number {@code after}</b>, oldest first — for a
     * surface that keeps a history of them, where {@link #reading} is the newest alone: a client that stopped drawing for a
     * moment takes several at once. The surface keeps the number of the last it took ({@link DebugReceiver#since}).
     */
    public List<DebugReceiver.NumberedReport> readingsAfter(long after) {
        return DebugReceiver.since(address, after);
    }

    /** Where the server's answer stands. */
    public ServerState serverState() {
        if (!asksServer) {
            return ServerState.NOT_ASKED;
        }
        if (DebugReceiver.refused()) {
            return ServerState.REFUSED;
        }
        ComponentReport readings = DebugReceiver.latest(address);
        if (readings == null) {
            return ServerState.WAITING;
        }
        return readings.found() ? ServerState.FOUND : ServerState.NOT_FOUND;
    }

    /**
     * {@link #serverState()} said as a line — the one both surfaces show, so they cannot come to say it two
     * ways. "Waiting" and "nothing to show" are different answers, and one blank for both is how a tool that
     * works looks broken.
     */
    public DebugLine serverStateLine() {
        return switch (serverState()) {
            case NOT_ASKED -> new DebugLine("this client's copy", DebugLine.DIM);
            case WAITING -> new DebugLine("waiting for the server's reading…", DebugLine.DIM);
            // see ComponentAddress: something built at runtime has a different id on each side
            case NOT_FOUND ->
                new DebugLine("the server has no such component — only this client's copy is shown", DebugLine.BAD);
            case REFUSED ->
                new DebugLine(
                        "the server will not say: debugging needs a singleplayer world or " + "operator permission",
                        DebugLine.BAD);
            case FOUND -> {
                ComponentReport readings = DebugReceiver.latest(address);
                // ⚠️ found, with nothing in it: every reading threw or had nothing to say — not the same as a
                // reading of something quiet, and the server's log has the why
                yield readings != null && !readings.readings().isEmpty()
                        ? new DebugLine("server reading", DebugLine.SERVER_ONLY)
                        : new DebugLine("the server found it, but no reading had anything to say", DebugLine.DIM);
            }
        };
    }

    // --------------------------------------------------------------------------- for the surfaces

    /**
     * Asks the server for readings of this component for another frame — what a surface calls each
     * frame it shows it. Nothing is asked for a component no server reading applies to.
     */
    public void want() {
        if (asksServer) {
            DebugReceiver.want(address);
        }
    }

    /** Whether a context still has its component — what an open tab asks every tick. */
    enum Hold {
        /** Still the one it was. */
        SAME,
        /**
         * Replaced by another at the same place: its mount was rebuilt (the prefab saved in the editor, a
         * remount), or its body was replaced under the same id (a respawn, a change of dimension, where the
         * client makes a new player). What was built against the old one has to be built again.
         */
        REBOUND,
        /**
         * Not there this moment, but its body still says it carries the mount: the tree is being built again —
         * see {@link #building}.
         */
        BUILDING,
        /** Gone: the body left, or no longer carries it there. */
        GONE
    }

    /**
     * How many of its body's ticks a mount may be "being built" before it is taken as gone: a reload rebuilds on
     * the next and a respawned body's mounts arrive within a few, so anything longer is a mount that will not
     * build. ⚠️ The body's ticks, not the clock's: trees are built in the body's tick, and a paused game or a
     * frozen one ({@code /tick freeze}) builds nothing however long it waits — every tab closed after five
     * seconds of it.
     */
    private static final int BUILDING_GRACE_TICKS = 100;
    /** The body {@link #hold} has been answering {@link Hold#BUILDING} about, and its tick count then; null if not. */
    @Nullable
    private Entity buildingOn;

    private int buildingSince;

    /**
     * Whether this still has its component, following it onto a rebuilt mount and its body onto a replacement
     * under the same id.
     *
     * <p>⚠️ Compared against what was last answered here, not against {@link #local()}'s own memo: anything
     * may call that (the window naming its tabs between two ticks), and the swap it found would then never be
     * reported.
     *
     * <p>⚠️ Asked of this client's own level: a body in a level this client has left is not looked through
     * ({@link #local()}), and the one under its id in the level it is in now is the replacement, if any.
     */
    Hold hold() {
        ESComponent now = (ESComponent) local();
        if (now == null) {
            Level level = Minecraft.getInstance().level;
            Entity body = level == null ? null : level.getEntity(address.entityId());
            if (body == null) {
                return Hold.GONE;
            }
            now = body == entity ? null : address.resolveOn(body);
            if (now == null) {
                return building(body) ? Hold.BUILDING : Hold.GONE;
            }
            entity = body;
            local = now;
        }
        buildingOn = null;
        // the same id on another class: a different prefab mounted there, not this component rebuilt
        if (now.getClass() != componentClass) {
            return Hold.GONE;
        }
        if (now == held) {
            return Hold.SAME;
        }
        held = now;
        return Hold.REBOUND;
    }

    /**
     * Whether a body that does not have the component right now is about to: it declares the mount (or, a
     * replacement body, has not been told its mounts yet) and has no tree for it. ⚠️ Not "gone" — saving the prefab
     * in the editor drops every tree and the next tick builds them again, a respawned player's mounts arrive a
     * few ticks after it does, and the window draws in between: tabs closed themselves on every save.
     */
    private boolean building(Entity body) {
        // a replacement body that has not been told its mounts yet may still be about to carry it
        boolean pending = body.getExistingDataOrNull(ESAttachments.MOUNTS) == null
                ? body != entity && ESEntityRuntime.instance(body, address.mountId()) == null
                : mountPending(body, address.mountId());
        if (!pending) {
            buildingOn = null;
            return false;
        }
        if (buildingOn != body) {
            buildingOn = body;
            buildingSince = body.tickCount;
        }
        return body.tickCount - buildingSince < BUILDING_GRACE_TICKS;
    }

    /**
     * Whether a body declares a mount it has no tree for right now — the tree is being built again: the prefab
     * was saved in the editor (every tree dropped, built on the next tick), or the mount was put on a moment ago.
     */
    private static boolean mountPending(Entity body, String mountId) {
        ESMounts mounts = body.getExistingDataOrNull(ESAttachments.MOUNTS);
        return mounts != null && mounts.find(mountId) != null && ESEntityRuntime.instance(body, mountId) == null;
    }
}
