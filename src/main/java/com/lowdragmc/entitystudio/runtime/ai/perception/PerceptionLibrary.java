package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.NoiseEvent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

/**
 * <b>Perception from a script</b> (doc 50 §6) — Unreal's static Blueprint functions: {@code UAISense_Hearing::
 * ReportNoiseEvent}, {@code AActor::MakeNoise}, {@code UAISense_Damage::ReportDamageEvent}, {@code UAIPerceptionSystem::
 * RegisterPerceptionStimuliSource} and {@code GetSenseClassForStimulus}. Server only, as perception is.
 *
 * <p>As Unreal's, a report for a sense nobody in the level has is dropped: there is nobody to hear it.
 */
@ScriptClass(category = "es_ai/es_perception")
public final class PerceptionLibrary {

    private PerceptionLibrary() {
    }

    /**
     * <b>Makes a noise</b> — Unreal's {@code ReportNoiseEvent}: heard by every listener with hearing whose range times
     * the loudness — and the max range times the loudness, when it has one — reaches it; its maker the source. A noise
     * nobody made is not heard.
     *
     * @param noiseLocation where the noise is made
     * @param loudness      how loud: heard as far as a listener's hearing range times this
     * @param instigator    who made it — what a listener perceives
     * @param maxRange      no farther than this times the loudness, blocks; 0 for no limit but the listener's own
     * @param tag           what kind of noise, for whoever hears it to tell apart
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY, keywords = {"noise", "sound", "hear", "make noise"})
    public static void reportNoiseEvent(ScriptContext run, Vector3fc noiseLocation,
                                        @ScriptPin(defaultValue = "1") float loudness, @Nullable Entity instigator,
                                        float maxRange, String tag) {
        if (instigator == null || !(run.level() instanceof ServerLevel server)) {
            return;
        }
        reportNoiseEvent(server, new Vec3(noiseLocation.x(), noiseLocation.y(), noiseLocation.z()), loudness,
                instigator, maxRange, tag);
    }

    /** The same from Java. */
    public static void reportNoiseEvent(ServerLevel level, Vec3 location, float loudness, Entity instigator,
                                        float maxRange, @Nullable String tag) {
        PerceptionSystem system = PerceptionSystem.existing(level);
        HearingSense hearing = system == null ? null : system.existingSense(HearingSense.ID, HearingSense.class);
        if (hearing != null) {
            hearing.registerEvent(new NoiseEvent(location, loudness, instigator, maxRange, tag == null ? "" : tag,
                    false));
        }
    }

    /**
     * <b>{@code noiseMaker} makes a noise</b> — Unreal's {@code AActor::MakeNoise}: where it stands unless a place is
     * given (a zero vector is none), its instigator the one given — or, as Unreal's falls back to the actor's own
     * instigator, a projectile's owner, or else the maker itself.
     *
     * @param noiseMaker      the body the noise comes from
     * @param loudness        how loud: heard as far as a listener's hearing range times this
     * @param noiseInstigator who made it — what a listener perceives; none for the maker's owner, or the maker
     * @param noiseLocation   where the noise is made; the zero vector for where the maker stands
     * @param maxRange        no farther than this times the loudness, blocks; 0 for no limit but the listener's own
     * @param tag             what kind of noise, for whoever hears it to tell apart
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY, keywords = {"noise", "sound", "hear"})
    public static void makeNoise(Entity noiseMaker, @ScriptPin(defaultValue = "1") float loudness,
                                 @Nullable Entity noiseInstigator, Vector3fc noiseLocation, float maxRange,
                                 String tag) {
        if (noiseMaker == null || !(noiseMaker.level() instanceof ServerLevel server)) {
            return;
        }
        Entity instigator = noiseInstigator != null ? noiseInstigator
                : noiseMaker instanceof Projectile projectile && projectile.getOwner() != null ? projectile.getOwner()
                : noiseMaker;
        Vec3 at = noiseLocation.lengthSquared() == 0f ? noiseMaker.position()
                : new Vec3(noiseLocation.x(), noiseLocation.y(), noiseLocation.z());
        reportNoiseEvent(server, at, loudness, instigator, maxRange, tag);
    }

    /**
     * <b>Reports a hurt</b> — Unreal's {@code ReportDamageEvent}: {@code damagedActor}'s perception perceives
     * {@code instigator}, whatever the distance, strength the damage. A place left as the zero vector is none: where it
     * came from falls back on where it landed, and that on the hurt body. A hurt nobody did is not perceived.
     *
     * @param damagedActor  the body hurt, whose perception perceives it
     * @param instigator    who did it — what that perception perceives
     * @param damageAmount  how much: the stimulus's strength
     * @param eventLocation where it came from; the zero vector for none
     * @param hitLocation   where it landed; the zero vector for none
     * @param tag           what kind of hurt, for whoever feels it to tell apart
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY, keywords = {"damage", "hurt", "hit"})
    public static void reportDamageEvent(ScriptContext run, Entity damagedActor, @Nullable Entity instigator,
                                         float damageAmount, Vector3fc eventLocation, Vector3fc hitLocation,
                                         String tag) {
        if (damagedActor == null || instigator == null || !(run.level() instanceof ServerLevel server)) {
            return;
        }
        reportDamageEvent(server, new DamageEvent(damagedActor, instigator, damageAmount, placeOrNull(eventLocation),
                placeOrNull(hitLocation), tag == null ? "" : tag));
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
     * <b>Makes {@code targetActor} a source of {@code sense}</b> — Unreal's {@code RegisterPerceptionStimuliSource}: from
     * the next tick. False when the sense is not one anybody declared.
     *
     * @param sense       the sense it is to be perceived by
     * @param targetActor the body
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY, keywords = {"stimuli", "source", "register"})
    public static boolean registerPerceptionStimuliSource(ScriptContext run,
                                                          @ScriptPin(kind = "ai_sense") String sense,
                                                          @Nullable Entity targetActor) {
        if (targetActor == null || sense == null || !AISenses.contains(sense)
                || !(run.level() instanceof ServerLevel server)) {
            return false;
        }
        PerceptionSystem.of(server).registerSource(targetActor, sense);
        return true;
    }

    /**
     * <b>Which sense a stimulus is of</b> — Unreal's {@code GetSenseClassForStimulus}: its id.
     *
     * @param stimulus the stimulus
     */
    @ScriptCallable(pure = true)
    public static String getSenseClassForStimulus(AIStimulus stimulus) {
        return stimulus == null ? "" : stimulus.sense();
    }

    @Nullable
    private static Vec3 placeOrNull(Vector3fc place) {
        return place == null || place.lengthSquared() == 0f ? null : new Vec3(place.x(), place.y(), place.z());
    }
}
