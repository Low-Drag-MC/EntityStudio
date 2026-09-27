package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The stretch of code a prediction key covers</b> — Unreal's {@code FScopedPredictionWindow}
 * ({@code GameplayPrediction.cpp:387–535}), as a try-with-resources.
 *
 * <p>Two forms, one per side, and each does nothing on the other:
 *
 * <ul>
 *   <li>{@link #client} — on a client, a <b>new key</b> tied to the one already open
 *       ({@link PredictionKey#generateDependentPredictionKey}), so what is predicted from here on is
 *       filed under it; the old key comes back when the window closes.</li>
 *   <li>{@link #server} — on the authority, the <b>key the client sent</b> installed as the one in
 *       force, so what the server does in reply is filed under the same number; and when the window
 *       closes that key is <b>acknowledged</b> on the owner-only wire, which is how the client learns
 *       it may drop what it predicted. A key the server made itself is never acknowledged.</li>
 * </ul>
 */
public final class ScopedPredictionWindow implements AutoCloseable {

    @Nullable
    private final AbilitySystemComponent owner;
    private final PredictionKey restore;
    private final boolean clearScopedKey;
    private final boolean acknowledge;

    private ScopedPredictionWindow(@Nullable AbilitySystemComponent owner, PredictionKey restore,
                                   boolean clearScopedKey, boolean acknowledge) {
        this.owner = owner;
        this.restore = restore;
        this.clearScopedKey = clearScopedKey;
        this.acknowledge = acknowledge;
    }

    /** The server's window under the client's {@code key}, acknowledged when it closes. */
    public static ScopedPredictionWindow server(@Nullable AbilitySystemComponent system, PredictionKey key) {
        return server(system, key, true);
    }

    /**
     * @param acknowledge false for a window that replays something already acknowledged — Unreal's
     *                    {@code CallReplicatedTargetDataDelegatesIfSet}, which installs the cached key
     *                    and does not send it a second time
     */
    public static ScopedPredictionWindow server(@Nullable AbilitySystemComponent system, PredictionKey key,
                                                boolean acknowledge) {
        if (system == null || !system.isAuthority()) {
            return new ScopedPredictionWindow(null, PredictionKey.NONE, false, false);
        }
        PredictionKey previous = system.scopedPredictionKey();
        system.setScopedPredictionKey(key == null ? PredictionKey.NONE : key);
        return new ScopedPredictionWindow(system, previous, true, acknowledge);
    }

    /**
     * A client's window: with {@code canGenerateNewKey}, a fresh key dependent on the one open now.
     * Nothing on the authority, which predicts nothing.
     */
    public static ScopedPredictionWindow client(@Nullable AbilitySystemComponent system, boolean canGenerateNewKey) {
        if (system == null || system.isAuthority() || !canGenerateNewKey) {
            return new ScopedPredictionWindow(null, PredictionKey.NONE, false, false);
        }
        PredictionKey previous = system.scopedPredictionKey();
        // ⚠️ Dependent even on no key at all (a fresh one then), and not at all on a server key,
        // which "can't have dependent keys" and stays in force — Unreal's GenerateDependentPredictionKey
        system.setScopedPredictionKey(previous.generateDependentPredictionKey());
        return new ScopedPredictionWindow(system, previous, true, false);
    }

    /**
     * {@code key} put back in force, on either side, for a run that happens after the window it was asked for in has
     * closed — a resume queued behind the run that asked for it. Generates nothing and acknowledges nothing: Unreal's
     * latent pins fire inside the window, synchronously, and this is only what makes a queued one do the same.
     */
    public static ScopedPredictionWindow reinstall(@Nullable AbilitySystemComponent system, PredictionKey key) {
        if (system == null) {
            return new ScopedPredictionWindow(null, PredictionKey.NONE, false, false);
        }
        PredictionKey previous = system.scopedPredictionKey();
        system.setScopedPredictionKey(key);
        return new ScopedPredictionWindow(system, previous, true, false);
    }

    /**
     * ⚠️ The acknowledgement goes out only for a <b>valid client key</b> — Unreal's rule
     * ({@code GameplayPrediction.cpp:510–533}): sending a zero would overwrite a slot the client has not
     * read yet, and a server key would stomp one of the client's with a number it never made.
     */
    @Override
    public void close() {
        if (owner == null) {
            return;
        }
        if (acknowledge) {
            PredictionKey key = owner.scopedPredictionKey();
            if (key.isValidKey() && !key.isServerInitiated()) {
                owner.acknowledgePredictionKey(key);
            }
        }
        if (clearScopedKey) {
            owner.setScopedPredictionKey(restore);
        }
    }
}
