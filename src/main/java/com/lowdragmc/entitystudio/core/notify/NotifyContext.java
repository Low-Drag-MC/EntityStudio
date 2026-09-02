package com.lowdragmc.entitystudio.core.notify;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Everything a {@link NotifyHandler} is handed for one delivery — the {@code MeshComp} and
 * {@code EventReference} arguments of Unreal's {@code UAnimNotify::Notify}
 * ({@code AnimNotify.h:85}), rolled into one because a Java method taking six loose parameters is
 * a method whose callers all have to change together.
 *
 * <p><b>This is where per-entity state comes from</b>, and the only place. The handler is shared by
 * every entity playing the clip (see {@link NotifyHandler}); {@link #host()} is the one thing here
 * that differs between them.
 *
 * <p>{@link #host()} is an {@code Object} because {@code core} may not name an entity or a prefab
 * object (design doc 01 §3). The runtime hands in the {@code ESObject} the animation is playing on —
 * the same thing {@code AnimGraphInstance.host()} holds — and a handler that wants the entity walks
 * to it through that object's tree, which is a walk that also works in an editor preview where there
 * is no entity at all. A richer, typed context (side, role, entity) is the gameplay blueprint
 * context of doc 24 §5 and arrives with it.
 */
public final class NotifyContext {

    private final NotifyFire fire;
    @Nullable
    private final Object host;

    public NotifyContext(NotifyFire fire, @Nullable Object host) {
        this.fire = fire;
        this.host = host;
    }

    public NotifyFire fire() {
        return fire;
    }

    public NotifyEvent event() {
        return fire.event();
    }

    public NotifyPhase phase() {
        return fire.phase();
    }

    /** The event's name. */
    public String name() {
        return fire.name();
    }

    /** The author's arguments, without copying — a handler reads, it does not keep. */
    public CompoundTag args() {
        return fire.event().argsView();
    }

    /** The clip (or montage) the notify sits on. */
    public Object source() {
        return fire.ref().source();
    }

    /** The source's share of the pose when the notify crossed. */
    public float weight() {
        return fire.ref().weight();
    }

    /** The source's playhead, in its own seconds, when the notify crossed. */
    public float atTime() {
        return fire.ref().atTime();
    }

    /** What the animation is playing on — see the class note. Null in a bare preview. */
    @Nullable
    public Object host() {
        return host;
    }

    /** {@link NotifyPhase#BEGIN}: the window's length. */
    public float totalDuration() {
        return fire.totalDuration();
    }

    /** {@link NotifyPhase#TICK}: seconds since the previous dispatch. */
    public float frameDelta() {
        return fire.frameDelta();
    }

    /** {@link NotifyPhase#END}: the window was passed in full rather than cut short. */
    public boolean reachedEnd() {
        return fire.reachedEnd();
    }

    /** Which activation this is; a state keeps one id from begin to end. */
    public int instanceId() {
        return fire.instanceId();
    }

    /** Which montage play produced it, or {@code 0} from a clip player. */
    public int montageInstanceId() {
        return fire.ref().montageInstanceId();
    }
}
