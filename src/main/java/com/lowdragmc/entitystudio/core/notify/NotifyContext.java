package com.lowdragmc.entitystudio.core.notify;

import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Everything a {@link Notify} is handed for one delivery — the {@code MeshComp}, {@code Animation}
 * and {@code EventReference} arguments of Unreal's {@code UAnimNotify::Notify}
 * ({@code AnimNotify.h:85}), rolled into one.
 *
 * <p><b>This is where per-entity state comes from</b>, and the only place. The notify is shared by
 * every entity playing the asset; what differs between them is here.
 *
 * <ul>
 *   <li>{@link #host()} is what the animation is playing on — the {@code ESObject} — as an
 *       {@code Object}, because {@code core} may not name a prefab object (design doc 01 §3). A
 *       notify that wants the entity walks to it through that object's tree; an editor preview
 *       hands in its document's root, so the walk works there too and finds no entity, which is
 *       the honest answer.</li>
 *   <li>{@link #namedTarget()} is Unreal's {@code UAnimInstance}: where a named notify goes.</li>
 *   <li>{@link #montages()} is the player whose montage produced a montage notify, so it can be
 *       told without walking anywhere.</li>
 *   <li>{@link #env()} is the place: preview or not, dedicated or not, where the bones are.</li>
 * </ul>
 *
 * <p>Made per delivery and not to be kept: a state that needs to remember something returns it
 * from {@link StateNotify#begin}.
 */
public final class NotifyContext {

    private final NotifyFire fire;
    private final Object host;
    @Nullable
    private final NamedNotifyTarget namedTarget;
    @Nullable
    private final MontagePlayer montages;
    private final NotifyEnvironment env;

    public NotifyContext(NotifyFire fire, Object host, @Nullable NamedNotifyTarget namedTarget,
                         @Nullable MontagePlayer montages, NotifyEnvironment env) {
        this.fire = fire;
        this.host = host;
        this.namedTarget = namedTarget;
        this.montages = montages;
        this.env = env;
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

    /** The event's label — see {@link NotifyEvent#label()}. */
    public String name() {
        return fire.name();
    }

    /** The clip (or montage) the notify sits on. */
    public Object source() {
        return fire.ref().source();
    }

    public String sourceName() {
        return fire.ref().sourceName();
    }

    /** The source's share of the pose when the notify crossed. */
    public float weight() {
        return fire.ref().weight();
    }

    /** The source's playhead, in its own seconds, when the notify crossed. */
    public float atTime() {
        return fire.ref().atTime();
    }

    /** What the animation is playing on — see the class note. Never null; may have no entity behind it. */
    public Object host() {
        return host;
    }

    /** Where a named notify goes; null for a player with no Event Graph. */
    @Nullable
    public NamedNotifyTarget namedTarget() {
        return namedTarget;
    }

    /** The montage player the animated object carries; null where there is none. */
    @Nullable
    public MontagePlayer montages() {
        return montages;
    }

    public NotifyEnvironment env() {
        return env;
    }

    /** Shorthand for {@code env().curves().curve(name)}: the pose's curve, or {@code NaN} when it has none by that name. */
    public float curve(String name) {
        return env.curves().curve(name);
    }

    /** Shorthand for {@code env().bones()}. */
    public BoneLocator bones() {
        return env.bones();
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
