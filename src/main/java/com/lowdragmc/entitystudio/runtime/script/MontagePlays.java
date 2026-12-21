package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.jetbrains.annotations.Nullable;

/**
 * Playing a montage from a script (doc 24 §4.8, §4.9.3): the one play every script-facing way of playing goes
 * through, {@code Montage Play}, {@code Play Montage}, and the ability system's {@code playMontage} that
 * {@code Play Montage And Wait} plays through (doc 33 §35.31). What it adds over {@link MontagePlayer#play}: the
 * montage named through the tree's library, starting at a section rather than jumping to it, the prediction key a play
 * is filed under, and a predicted play taken back when the server refuses it.
 */
public final class MontagePlays {

    /** How fast a play the server refused fades — Unreal's {@code MONTAGE_PREDICTION_REJECT_FADETIME}. */
    public static final float PREDICTION_REJECT_FADE_SECONDS = 0.25f;

    private MontagePlays() {}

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

    /**
     * The animation blueprint a script or ability plays on through {@code object}: on or under {@code object} first,
     * else above it in the same tree, else across the entity's mounts (control-tree first), matching
     * {@code AbilitySystems.of} so an ability or weapon mounted beside the body still plays on the body's blueprint.
     */
    @Nullable
    public static AnimationBlueprintComponent blueprintOf(@Nullable ESObject object) {
        if (object == null) {
            return null;
        }
        AnimationBlueprintComponent own = object.getComponentInChildren(AnimationBlueprintComponent.class);
        if (own != null) {
            return own;
        }
        own = object.getComponentInParent(AnimationBlueprintComponent.class);
        if (own != null) {
            return own;
        }
        PrefabInstance tree = object.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        return entity == null ? null : entity.find(AnimationBlueprintComponent.class);
    }

    /**
     * Plays the montage {@code ref} names on {@code blueprint}'s player.
     *
     * @param predictionKey the key to file it under; 0 to have one made where one is wanted — an ability's run files
     *                      it under the key its two copies share, and the copy steering the body under a new one
     * @param what          the node's name, for what is said
     */
    public static Played play(
            @Nullable ScriptContext context,
            @Nullable AnimationBlueprintComponent blueprint,
            @Nullable String ref,
            float rate,
            float startAt,
            @Nullable String section,
            boolean stopAll,
            int predictionKey,
            RootMotionMix mix,
            String what) {
        AbilityActivation run =
                context != null && context.latent() instanceof AbilityActivation activation ? activation : null;
        return play(
                context == null ? null : context.tree(),
                run,
                context != null && context.isClient() && context.isLocallyControlled(),
                context == null || context.owner() == null
                        ? "?"
                        : context.owner().name(),
                blueprint,
                ref,
                rate,
                startAt,
                section,
                stopAll,
                predictionKey,
                mix,
                what);
    }

    /**
     * The same, for a caller with no script — the ability system's own {@code PlayMontage}.
     *
     * @param tree       whose library the montage is named in
     * @param run        the ability run playing it, if one is: what files it under the key its two copies share, and
     *                   what takes a predicted play back when the server refuses the run
     * @param predicting whether this copy plays the body's montages ahead of the server — the client that steers it
     * @param owner      who is playing it, for what is said
     */
    public static Played play(
            @Nullable PrefabInstance tree,
            @Nullable AbilityActivation run,
            boolean predicting,
            String owner,
            @Nullable AnimationBlueprintComponent blueprint,
            @Nullable String ref,
            float rate,
            float startAt,
            @Nullable String section,
            boolean stopAll,
            int predictionKey,
            RootMotionMix mix,
            String what) {
        String montageRef = ref == null ? "" : ref;
        if (blueprint == null) {
            WarnOnce.warn(
                    "play-montage-no-blueprint:" + what + ":" + owner,
                    "{} on '{}' found no animation " + "blueprint to play on",
                    what,
                    owner);
            return Played.NONE;
        }
        MontagePlayer player = blueprint.montages();
        Montage montage =
                tree == null || montageRef.isEmpty() ? null : tree.assets().get(ESAssetKinds.MONTAGE, montageRef);
        if (montage == null) {
            if (montageRef.isEmpty()) {
                // an unwired, unchosen pin: quietly playing nothing is how a montage lost to a rename goes unnoticed
                WarnOnce.warn(
                        "play-montage-empty:" + what, "{} has no montage chosen — pick one or wire the pin", what);
            } else if (DynamicMontage.isDynamic(montageRef)) {
                WarnOnce.warn(
                        "play-montage-clip-missing:" + montageRef,
                        "{} cannot play the clip '{}' as a montage "
                                + "here — there is no such clip, or it has no length",
                        what,
                        DynamicMontage.clipOf(montageRef));
            } else {
                WarnOnce.warn("play-montage-missing:" + montageRef, "{} found no montage at '{}'", what, montageRef);
            }
            return new Played(player, -1, 0f, predictionKey);
        }
        int key = predictionKey;
        if (key == 0 && run != null) {
            // an ability runs on both copies, so both file the play under the key they share: the window's, or the
            // run's own (AbilityActivation.montagePredictionKey)
            key = run.montagePredictionKey();
        }
        if (key == 0 && predicting) {
            // a predicted play: by this the authority's record of it is known here as this play, not a second one
            key = MontagePlayer.nextPredictionKey();
        }
        float from = startAt;
        boolean sectionNamed = section != null && !section.isEmpty();
        int sectionIndex = sectionNamed ? montage.sectionIndex(section) : -1;
        if (sectionIndex >= 0) {
            // start there rather than at 0 and jump: the root-motion move is anchored where the play starts, and a
            // play that began at the first section for one instant carried that section's travel
            from = montage.sectionStart(sectionIndex);
        } else if (sectionNamed) {
            WarnOnce.warn(
                    "play-montage-section:" + montageRef + ":" + section,
                    "{} '{}' names a starting section it has no section for: '{}'",
                    what,
                    montageRef,
                    section);
        }
        int id = player.play(montage, montageRef, rate, from, stopAll, key, mix);
        if (id > 0
                && run != null
                && !run.system().isAuthority()
                && run.system().predictionKeyForNewAction().isValidKey()) {
            // Unreal's OnPredictiveMontageRejected: what this client predicted is taken back if the server says no
            int played = id;
            PredictionKeyDelegates.newRejectedDelegate(
                    run.system().predictionKeyForNewAction().current(), () -> {
                        MontageInstance instance = player.instance(played);
                        if (instance != null && instance.isPlaying()) {
                            player.stopInstance(played, PREDICTION_REJECT_FADE_SECONDS);
                        }
                    });
        }
        return new Played(player, id, id > 0 ? montage.length() : 0f, key);
    }
}
