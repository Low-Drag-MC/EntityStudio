package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.NoiseEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.PredictionEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.PredictionSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TeamSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TeamStimulusEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TouchEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TouchSense;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;

/**
 * Perception from a script (doc 50 §6) — Unreal's static Blueprint functions:
 * {@code UAISense_Hearing::ReportNoiseEvent}, {@code AActor::MakeNoise}, {@code UAISense_Damage::ReportDamageEvent},
 * {@code UAISense_Touch::ReportTouchEvent}, {@code UAISense_Prediction::RequestPawnPredictionEvent},
 * {@code UAIPerceptionSystem::ReportPerceptionEvent}, {@code RegisterPerceptionStimuliSource} and
 * {@code GetSenseClassForStimulus}; and a team event, which Unreal reports from C++ alone. Each report has a Java
 * twin of the same name taking the level and the event. Server only, as perception is.
 *
 * <p>As Unreal's, a report for a sense nobody in the level has is dropped: there is nobody to hear it.
 */
@ScriptClass(category = "es_ai/es_perception")
public final class PerceptionLibrary {

    private PerceptionLibrary() {}

    /**
     * Makes a noise: heard by every listener with hearing whose range times the loudness — and the max range times the
     * loudness, when it has one — reaches it; its maker the source. A noise nobody made is not heard.
     *
     * @param noiseLocation where the noise is made
     * @param loudness      how loud: heard as far as a listener's hearing range times this
     * @param instigator    who made it — what a listener perceives
     * @param maxRange      no farther than this times the loudness, blocks; 0 for no limit but the listener's own
     * @param tag           what kind of noise, for whoever hears it to tell apart
     * @implNote Unreal's {@code ReportNoiseEvent}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"noise", "sound", "hear", "make noise"})
    public static void reportNoiseEvent(
            ScriptContext run,
            Vector3dc noiseLocation,
            @ScriptPin(defaultValue = "1") float loudness,
            @Nullable Entity instigator,
            float maxRange,
            String tag) {
        if (instigator == null || !(run.level() instanceof ServerLevel server)) {
            return;
        }
        reportNoiseEvent(
                server,
                new Vec3(noiseLocation.x(), noiseLocation.y(), noiseLocation.z()),
                loudness,
                instigator,
                maxRange,
                tag);
    }

    /** The same from Java. */
    public static void reportNoiseEvent(
            ServerLevel level, Vec3 location, float loudness, Entity instigator, float maxRange, @Nullable String tag) {
        PerceptionSystem system = PerceptionSystem.existing(level);
        HearingSense hearing = system == null ? null : system.existingSense(HearingSense.ID, HearingSense.class);
        if (hearing != null) {
            hearing.registerEvent(
                    new NoiseEvent(location, loudness, instigator, maxRange, tag == null ? "" : tag, false));
        }
    }

    /**
     * {@code noiseMaker} makes a noise: where it stands unless a place is given (a zero vector is none), its instigator
     * the one given — or, with none given, a projectile's owner, or else the maker itself.
     *
     * @param noiseMaker      the body the noise comes from
     * @param loudness        how loud: heard as far as a listener's hearing range times this
     * @param noiseInstigator who made it — what a listener perceives; none for the maker's owner, or the maker
     * @param noiseLocation   where the noise is made; the zero vector for where the maker stands
     * @param maxRange        no farther than this times the loudness, blocks; 0 for no limit but the listener's own
     * @param tag             what kind of noise, for whoever hears it to tell apart
     * @implNote Unreal's {@code AActor::MakeNoise}; a projectile's owner stands for Unreal's fallback to the actor's own
     *           instigator.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"noise", "sound", "hear"})
    public static void makeNoise(
            Entity noiseMaker,
            @ScriptPin(defaultValue = "1") float loudness,
            @Nullable Entity noiseInstigator,
            Vector3dc noiseLocation,
            float maxRange,
            String tag) {
        if (noiseMaker == null || !(noiseMaker.level() instanceof ServerLevel server)) {
            return;
        }
        Entity instigator = noiseInstigator != null
                ? noiseInstigator
                : noiseMaker instanceof Projectile projectile && projectile.getOwner() != null
                        ? projectile.getOwner()
                        : noiseMaker;
        Vec3 at = noiseLocation.lengthSquared() == 0.0
                ? noiseMaker.position()
                : new Vec3(noiseLocation.x(), noiseLocation.y(), noiseLocation.z());
        reportNoiseEvent(server, at, loudness, instigator, maxRange, tag);
    }

    /**
     * Reports a hurt: {@code damagedActor}'s perception perceives {@code instigator}, whatever the distance, strength the
     * damage. A place left as the zero vector is none: where it came from falls back on where it landed, and that on the
     * hurt body. A hurt nobody did is not perceived.
     *
     * @param damagedActor  the body hurt, whose perception perceives it
     * @param instigator    who did it — what that perception perceives
     * @param damageAmount  how much: the stimulus's strength
     * @param eventLocation where it came from; the zero vector for none
     * @param hitLocation   where it landed; the zero vector for none
     * @param tag           what kind of hurt, for whoever feels it to tell apart
     * @implNote Unreal's {@code ReportDamageEvent}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"damage", "hurt", "hit"})
    public static void reportDamageEvent(
            ScriptContext run,
            Entity damagedActor,
            @Nullable Entity instigator,
            float damageAmount,
            Vector3dc eventLocation,
            Vector3dc hitLocation,
            String tag) {
        if (damagedActor == null || instigator == null || !(run.level() instanceof ServerLevel server)) {
            return;
        }
        reportDamageEvent(
                server,
                new DamageEvent(
                        damagedActor,
                        instigator,
                        damageAmount,
                        placeOrNull(eventLocation),
                        placeOrNull(hitLocation),
                        tag == null ? "" : tag));
    }

    /** The same from Java. */
    public static void reportDamageEvent(ServerLevel level, DamageEvent event) {
        PerceptionSystem system = PerceptionSystem.existing(level);
        DamageSense damage = system == null ? null : system.existingSense(DamageSense.ID, DamageSense.class);
        if (damage != null) {
            damage.registerEvent(event);
        }
    }

    /**
     * Reports a touch: {@code touchReceiver}'s perception perceives {@code otherActor} there, at strength 1, unless its
     * touch config leaves that kind of body out.
     *
     * @param touchReceiver the body touched, whose perception perceives it
     * @param otherActor    who touched it — what that perception perceives
     * @param location      where
     * @implNote Unreal's {@code ReportTouchEvent}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"touch", "bump", "contact"})
    public static void reportTouchEvent(
            ScriptContext run, Entity touchReceiver, @Nullable Entity otherActor, Vector3dc location) {
        if (touchReceiver == null || otherActor == null || !(run.level() instanceof ServerLevel server)) {
            return;
        }
        reportTouchEvent(
                server, new TouchEvent(touchReceiver, otherActor, new Vec3(location.x(), location.y(), location.z())));
    }

    /** The same from Java. */
    public static void reportTouchEvent(ServerLevel level, TouchEvent event) {
        PerceptionSystem system = PerceptionSystem.existing(level);
        TouchSense touch = system == null ? null : system.existingSense(TouchSense.ID, TouchSense.class);
        if (touch != null) {
            touch.registerEvent(event);
        }
    }

    /**
     * Tells {@code broadcaster}'s team about {@code enemy}: every listener with the team sense on the broadcaster's team,
     * within {@code eventRange} of where it stands now, perceives the enemy at {@code lastKnownLocation}, the news as old
     * as {@code informationAge}.
     *
     * @param broadcaster       who tells — its team is who hears
     * @param enemy             whom about — what they perceive
     * @param lastKnownLocation where the enemy was last known to be
     * @param eventRange        how far from the broadcaster a teammate hears it, blocks
     * @param informationAge    how old the news is, seconds
     * @param strength          the stimulus's strength
     * @implNote Unreal's {@code FAITeamStimulusEvent}, which Unreal reports from C++ alone.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"team", "alert", "call", "shout", "ally"})
    public static void reportTeamEvent(
            ScriptContext run,
            Entity broadcaster,
            @Nullable Entity enemy,
            Vector3dc lastKnownLocation,
            @ScriptPin(defaultValue = "20") float eventRange,
            float informationAge,
            @ScriptPin(defaultValue = "1") float strength) {
        if (broadcaster == null || enemy == null || !(run.level() instanceof ServerLevel server)) {
            return;
        }
        reportTeamEvent(
                server,
                TeamStimulusEvent.of(
                        broadcaster,
                        enemy,
                        new Vec3(lastKnownLocation.x(), lastKnownLocation.y(), lastKnownLocation.z()),
                        eventRange,
                        informationAge,
                        strength));
    }

    /** The same from Java. */
    public static void reportTeamEvent(ServerLevel level, TeamStimulusEvent event) {
        PerceptionSystem system = PerceptionSystem.existing(level);
        TeamSense team = system == null ? null : system.existingSense(TeamSense.ID, TeamSense.class);
        if (team != null) {
            team.registerEvent(event);
        }
    }

    /**
     * Asks where {@code predictedActor} will be: {@code requestor}'s perception is told, as a prediction stimulus, where
     * the body will be in {@code predictionTime} seconds — where it is now plus its velocity times that.
     *
     * @param requestor      the body asking, whose perception is told
     * @param predictedActor the body foreseen
     * @param predictionTime how far ahead, seconds
     * @implNote Unreal's {@code RequestPawnPredictionEvent}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"predict", "foresee", "lead", "intercept"})
    public static void requestPawnPredictionEvent(
            ScriptContext run,
            Entity requestor,
            @Nullable Entity predictedActor,
            @ScriptPin(defaultValue = "1") float predictionTime) {
        if (requestor == null || predictedActor == null || !(run.level() instanceof ServerLevel server)) {
            return;
        }
        requestPawnPredictionEvent(server, new PredictionEvent(requestor, predictedActor, predictionTime));
    }

    /** The same from Java — Unreal's pawn and controller requests both, the controller being on the body here. */
    public static void requestPawnPredictionEvent(ServerLevel level, PredictionEvent event) {
        PerceptionSystem system = PerceptionSystem.existing(level);
        PredictionSense prediction =
                system == null ? null : system.existingSense(PredictionSense.ID, PredictionSense.class);
        if (prediction != null) {
            prediction.registerEvent(event);
        }
    }

    /**
     * Reports something to a sense written as a graph: the sense's next {@code On Update} is handed it, and is asked for
     * at once. Dropped when the level has no such sense — nobody has it to be told.
     *
     * @param sense      the sense asset it is for
     * @param instigator who it is about, or who made it
     * @param targetActor whom it is for, where it is for one body
     * @param location    where
     * @param strength    how strongly
     * @param tag         what kind, for the sense to tell apart
     * @implNote Unreal's {@code ReportPerceptionEvent}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"report", "perception", "event", "sense"})
    public static void reportPerceptionEvent(
            ScriptContext run,
            @ScriptPin(kind = "ai_sense") String sense,
            @Nullable Entity instigator,
            @Nullable Entity targetActor,
            Vector3dc location,
            @ScriptPin(defaultValue = "1") float strength,
            String tag) {
        if (sense == null || sense.isBlank() || !(run.level() instanceof ServerLevel server)) {
            return;
        }
        reportPerceptionEvent(
                server,
                new SenseEvent(
                        sense,
                        instigator,
                        targetActor,
                        new Vec3(location.x(), location.y(), location.z()),
                        strength,
                        tag));
    }

    /** The same from Java. */
    public static void reportPerceptionEvent(ServerLevel level, SenseEvent event) {
        PerceptionSystem system = PerceptionSystem.existing(level);
        if (system != null && system.existingSense(event.sense()) instanceof ScriptSense sense) {
            sense.registerEvent(event);
        }
    }

    /**
     * Makes {@code targetActor} a source of {@code sense}, from the next tick. False for a sense asset, or for an id that
     * is no sense.
     *
     * @param sense       the sense it is to be perceived by
     * @param targetActor the body
     * @implNote Unreal's {@code RegisterPerceptionStimuliSource}.
     */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"stimuli", "source", "register"})
    public static boolean registerPerceptionStimuliSource(
            ScriptContext run, @ScriptPin(kind = "ai_sense") String sense, @Nullable Entity targetActor) {
        if (targetActor == null
                || sense == null
                || !AISenses.contains(sense)
                || !(run.level() instanceof ServerLevel server)) {
            return false;
        }
        PerceptionSystem.of(server).registerSource(targetActor, sense);
        return true;
    }

    /**
     * Which sense a stimulus is of: its id.
     *
     * @param stimulus the stimulus
     * @implNote Unreal's {@code GetSenseClassForStimulus}.
     */
    @ScriptCallable(pure = true)
    public static String getSenseClassForStimulus(AIStimulus stimulus) {
        return stimulus == null ? "" : stimulus.sense();
    }

    @Nullable
    private static Vec3 placeOrNull(Vector3dc place) {
        return place == null || place.lengthSquared() == 0.0 ? null : new Vec3(place.x(), place.y(), place.z());
    }
}
