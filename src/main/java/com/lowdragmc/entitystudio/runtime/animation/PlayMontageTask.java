package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.MontagePlays;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import org.jetbrains.annotations.Nullable;

/**
 * Plays a montage and calls back — Unreal's {@code Play Montage} node, {@code UPlayMontageCallbackProxy}: the montage's
 * later life comes back as its delegates, each with the notify's name on the two notify ones. Works in a character's
 * script and in an ability alike; {@code Montage Play} is the one without callbacks.
 *
 * <p>What Unreal's has not got, kept: {@code On Blended In}; the play's instance, length and prediction key, read off the
 * task ({@code Async Task}) for the {@code On Montage} events that hear every play and for a Server RPC to send the key
 * with — since nothing in vanilla Unreal replicates a montage played outside an ability; and how this play's root motion
 * mixes with the movement mode's, Unreal's {@code PlayMoverMontage}.
 */
@ScriptClass(category = "es_montage")
public final class PlayMontageTask implements ScriptTask {

    /**
     * What each delegate hands over.
     *
     * @param notifyName on the two notify delegates, the notify's name; empty on the others
     * @implNote Unreal's {@code FOnMontagePlayDelegate}.
     */
    @ScriptStruct
    @ScriptClass(category = "es_montage")
    public record MontageEvent(@ScriptProperty String notifyName) {
        public static final MontageEvent NONE = new MontageEvent("");
    }

    /**
     * The blend-in finished and the montage is fully on.
     *
     * @implNote Unreal's {@code OnBlendedIn}, which its proxy has not got.
     */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onBlendedIn = new MulticastDelegate<>();

    /** It played to its end. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onCompleted = new MulticastDelegate<>();

    /** It began blending out, not interrupted. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onBlendOut = new MulticastDelegate<>();

    /** Something cut it short — or it could not play at all. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onInterrupted = new MulticastDelegate<>();

    /** A notify window of this play opened. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onNotifyBegin = new MulticastDelegate<>();

    /** A notify window of this play closed. */
    @ScriptDelegate
    public final MulticastDelegate<MontageEvent> onNotifyEnd = new MulticastDelegate<>();

    private final ScriptTaskHost host;

    @Nullable
    private final ScriptContext context;

    @Nullable
    private final ESObject object;

    @Nullable
    private final String montage;

    private final float playRate;
    private final float startingPosition;

    @Nullable
    private final String startingSection;

    private final boolean stopAllMontages;
    private final int predictionKey;
    private final RootMotionMix mix;
    private MontagePlays.Played played = MontagePlays.Played.NONE;

    @Nullable
    private MontageListener listener;

    private boolean interruptedBeforeBlendingOut;

    private PlayMontageTask(
            ScriptTaskHost host,
            @Nullable ScriptContext context,
            @Nullable ESObject object,
            @Nullable String montage,
            float playRate,
            float startingPosition,
            @Nullable String startingSection,
            boolean stopAllMontages,
            int predictionKey,
            RootMotionMix mix) {
        this.host = host;
        this.context = context;
        this.object = object;
        this.montage = montage;
        this.playRate = playRate;
        this.startingPosition = startingPosition;
        this.startingSection = startingSection;
        this.stopAllMontages = stopAllMontages;
        this.predictionKey = predictionKey;
        this.mix = mix;
    }

    /**
     * Plays a montage and calls back as it goes. Starts at the section named, when one is; with nothing to play it says
     * {@code On Interrupted} at once.
     *
     * @param host                  the run holding it
     * @param context               the run
     * @param object                whose animation blueprint plays it — the object's own, else the first below it;
     *                              unwired, the script's own
     * @param montageToPlay         the montage
     * @param playRate              how fast
     * @param startingPosition      where to start, in seconds
     * @param startingSection       the section to start at; empty for the montage's start
     * @param shouldStopAllMontages stop whatever else plays in the montage's group first
     * @param predictionKey         the key this play is made under, for the authority to inherit; 0 where the copy
     *                              steering the body should make one — send it up with a Server RPC and feed it back in
     *                              there, and the two plays are one
     * @param rootMotionMixMode     how this play's root motion combines with the movement mode's
     * @param turnDuringRootMotion  whether the movement may still turn the body while this play carries it
     * @return the task
     * @implNote Unreal's {@code Play Montage}; nothing to play says {@code On Interrupted} at once, as Unreal's does.
     */
    @ScriptCallable
    public static PlayMontageTask playMontage(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            ScriptContext context,
            @ScriptPin(defaultToSelf = true) ESObject object,
            @ScriptPin(kind = "asset:" + ESAssetKinds.MONTAGE_ID) String montageToPlay,
            @ScriptPin(defaultValue = "1") float playRate,
            float startingPosition,
            String startingSection,
            @ScriptPin(defaultValue = "true") boolean shouldStopAllMontages,
            int predictionKey,
            @ScriptPin(defaultValue = "OVERRIDE_ALL") MoveMixMode rootMotionMixMode,
            RootMotionTurn turnDuringRootMotion) {
        return new PlayMontageTask(
                host,
                context,
                object,
                montageToPlay,
                playRate,
                startingPosition,
                startingSection,
                shouldStopAllMontages,
                predictionKey,
                new RootMotionMix(rootMotionMixMode, turnDuringRootMotion));
    }

    /** This play — what the {@code On Montage} events name it by; -1 when nothing played. */
    @ScriptProperty
    public int instanceId() {
        return played.instanceId();
    }

    /**
     * The montage's length in seconds; 0 when nothing played.
     *
     * @implNote What Unreal's {@code Montage_Play} hands back.
     */
    @ScriptProperty
    public float length() {
        return played.length();
    }

    /** The prediction key the play was made under — what to send with the request. */
    @ScriptProperty
    public int key() {
        return played.key();
    }

    @Override
    public void activate() {
        played = MontagePlays.play(
                context,
                MontagePlays.blueprintOf(object),
                montage,
                playRate,
                startingPosition,
                startingSection,
                stopAllMontages,
                predictionKey,
                mix,
                "Play Montage");
        MontagePlayer player = played.player();
        if (!played.played() || player == null) {
            // "Called when Montage has been interrupted (or failed to play)" — Unreal's OnInterrupted
            onInterrupted.broadcast(MontageEvent.NONE);
            host.endTask(this);
            return;
        }
        int id = played.instanceId();
        listener = new MontageListener() {
            @Override
            public void onMontageBlendedIn(MontageInstance instance) {
                if (instance.instanceId() == id) {
                    onBlendedIn.broadcast(MontageEvent.NONE);
                }
            }

            @Override
            public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
                if (instance.instanceId() != id) {
                    return;
                }
                if (interrupted) {
                    interruptedBeforeBlendingOut = true;
                    onInterrupted.broadcast(MontageEvent.NONE);
                } else {
                    onBlendOut.broadcast(MontageEvent.NONE);
                }
            }

            @Override
            public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
                if (instanceId != id) {
                    return;
                }
                if (!interrupted) {
                    onCompleted.broadcast(MontageEvent.NONE);
                } else if (!interruptedBeforeBlendingOut) {
                    onInterrupted.broadcast(MontageEvent.NONE);
                }
                host.endTask(PlayMontageTask.this);
            }

            @Override
            public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                // Unreal's IsNotifyValid: this play's notifies alone
                if (instanceId == id) {
                    onNotifyBegin.broadcast(new MontageEvent(notifyName));
                }
            }

            @Override
            public void onMontageNotifyEnd(int instanceId, String notifyName, NotifyFire fire) {
                if (instanceId == id) {
                    onNotifyEnd.broadcast(new MontageEvent(notifyName));
                }
            }
        };
        player.addListener(listener);
    }

    @Override
    public void cancel() {
        MontagePlayer player = played.player();
        if (listener != null && player != null) {
            player.removeListener(listener);
            listener = null;
        }
    }
}
