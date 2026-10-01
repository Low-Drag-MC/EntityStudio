package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Playing a montage from a script</b> (doc 24 §4.8, §4.9.3) — the one play every script-facing way of playing goes
 * through: {@code Montage Play}, {@code Play Montage} and {@code Play Montage And Wait}. What it adds over
 * {@link MontagePlayer#play}: the montage named through the tree's library, starting <b>at</b> a section rather than
 * jumping to it, the prediction key a play is filed under, and a predicted play taken back when the server refuses it.
 */
public final class MontagePlays {

    /** How fast a play the server refused fades — Unreal's {@code MONTAGE_PREDICTION_REJECT_FADETIME}. */
    public static final float PREDICTION_REJECT_FADE_SECONDS = 0.25f;

    private MontagePlays() {
    }

    /**
     * What a play answered: the player it went to, this instance, the montage's length, and the prediction key it was
     * made under. {@code instanceId} of -1 means nothing played, and the play has already said why.
     */
    public record Played(@Nullable MontagePlayer player, int instanceId, float length, int key) {
        public static final Played NONE = new Played(null, -1, 0f, 0);

        public boolean played() {
            return instanceId > 0;
        }
    }

    /** The animation blueprint a script plays on through {@code object}: the object's own, else the first below it. */
    @Nullable
    public static AnimationBlueprintComponent blueprintOf(@Nullable ESObject object) {
        return object == null ? null : object.getComponentInChildren(AnimationBlueprintComponent.class);
    }

    /**
     * Plays the montage {@code ref} names on {@code blueprint}'s player.
     *
     * @param predictionKey the key to file it under; 0 to have one made where one is wanted — an ability's run files
     *                      it under the key its two copies share, and the copy steering the body under a new one
     * @param what          the node's name, for what is said
     */
    public static Played play(@Nullable ScriptContext context, @Nullable AnimationBlueprintComponent blueprint,
                              @Nullable String ref, float rate, float startAt, @Nullable String section,
                              boolean stopAll, int predictionKey, RootMotionMix mix, String what) {
        String montageRef = ref == null ? "" : ref;
        if (blueprint == null) {
            String owner = context == null || context.owner() == null ? "?" : context.owner().name();
            WarnOnce.warn("play-montage-no-blueprint:" + what + ":" + owner, "[es] {} on '{}' found no animation "
                    + "blueprint to play on", what, owner);
            return Played.NONE;
        }
        MontagePlayer player = blueprint.montages();
        Montage montage = context == null || context.tree() == null || montageRef.isEmpty() ? null
                : context.tree().assets().get(ESAssetKinds.MONTAGE, montageRef);
        if (montage == null) {
            if (montageRef.isEmpty()) {
                // an unwired, unchosen pin: quietly playing nothing is how a montage lost to a rename goes unnoticed
                WarnOnce.warn("play-montage-empty:" + what, "[es] {} has no montage chosen — pick one or wire the pin",
                        what);
            } else {
                WarnOnce.warn("play-montage-missing:" + montageRef, "[es] {} found no montage at '{}'", what,
                        montageRef);
            }
            return new Played(player, -1, 0f, predictionKey);
        }
        int key = predictionKey;
        AbilityActivation run = context.latent() instanceof AbilityActivation activation ? activation : null;
        if (key == 0 && run != null) {
            // ⚠️ an ability runs on both copies, so both file the play under the key they share — the window's, or the
            // run's own (AbilityActivation.montagePredictionKey)
            key = run.montagePredictionKey();
        }
        if (key == 0 && context.isClient() && context.isLocallyControlled()) {
            // a predicted play: the authority's record confirms it by this rather than arriving as a second play
            key = MontagePlayer.nextPredictionKey();
        }
        float from = startAt;
        boolean sectionNamed = section != null && !section.isEmpty();
        int sectionIndex = sectionNamed ? montage.sectionIndex(section) : -1;
        if (sectionIndex >= 0) {
            // ⚠️ start THERE, rather than at 0 and jump: the root-motion move is anchored where the play starts, and a
            // play that began at the first section for one instant carried that section's travel
            from = montage.sectionStart(sectionIndex);
        } else if (sectionNamed) {
            WarnOnce.warn("play-montage-section:" + montageRef + ":" + section,
                    "[es] {} '{}' names a starting section it has no section for: '{}'", what, montageRef, section);
        }
        int id = player.play(montage, montageRef, rate, from, stopAll, key, mix);
        if (id > 0 && run != null && !run.system().isAuthority()
                && run.system().predictionKeyForNewAction().isValidKey()) {
            // Unreal's OnPredictiveMontageRejected (AbilitySystemComponent_Abilities.cpp:3129–3134): what this client
            // predicted is taken back if the server says no
            int played = id;
            PredictionKeyDelegates.newRejectedDelegate(run.system().predictionKeyForNewAction().current(), () -> {
                MontageInstance instance = player.instance(played);
                if (instance != null && instance.isPlaying()) {
                    player.stopInstance(played, PREDICTION_REJECT_FADE_SECONDS);
                }
            });
        }
        return new Played(player, id, id > 0 ? montage.length() : 0f, key);
    }
}
