package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * One time a sense perceived something, or lost it: which sense, where, how strongly, how long ago, and whether it is
 * perceived now.
 *
 * <p>A lost one keeps the strength it was perceived with. A stimulus of strength 0 or less counts as never having
 * happened.
 *
 * @param sense              the sense, by id
 * @param age                seconds since it was sensed, in steps of the perception system's aging
 * @param expirationAge      the age it expires at — its sense's max age; the largest float for never
 * @param strength           how strongly: 1 for a sight, the loudness of a noise, the damage of a hit
 * @param stimulusLocation   where the thing perceived was — seen at, the noise, where the damage came from
 * @param receiverLocation   where the one perceiving was — its eyes; for damage, where it was hit
 * @param tag                what kind of it, as its reporter said — a noise's tag, a game event's id
 * @param successfullySensed whether this is the sense perceiving it, rather than losing it
 * @param expired            whether it aged past {@code expirationAge}
 * @param onlyOnChange       whether its sense tells only when perceiving it changes — sight — rather than every time
 * @implNote Unreal's {@code FAIStimulus}; strength 0 or less never having happened is its {@code GetAge}.
 *           A sense reports a lost stimulus with strength −1 (Unreal's {@code SensingFailed} constructor), but such a
 *           one is never stored: the listener marks the one it holds for that sense as no longer sensed, keeping its
 *           strength, as Unreal's {@code ProcessStimuli} does, and that is what a script is told and reads; with none
 *           held, nothing is stored. A value: aging makes a new one, where Unreal's {@code FAIStimulus} is aged in place.
 */
@ScriptStruct
@ScriptClass(category = "es_ai/es_perception")
public record AIStimulus(
        @ScriptProperty String sense,
        @ScriptProperty float age,
        @ScriptProperty float expirationAge,
        @ScriptProperty float strength,
        Vec3 stimulusLocation,
        Vec3 receiverLocation,
        @ScriptProperty String tag,
        @ScriptProperty boolean successfullySensed,
        @ScriptProperty boolean expired,
        boolean onlyOnChange) {

    /** Unreal's {@code FAIStimulus::NeverHappenedAge}. */
    public static final float NEVER_HAPPENED = Float.MAX_VALUE;

    /** Where the thing perceived was: where it was seen, where the noise was made, where the damage came from. */
    @ScriptProperty(name = "stimulusLocation")
    public Vector3f stimulusLocationVector() {
        return new Vector3f((float) stimulusLocation.x, (float) stimulusLocation.y, (float) stimulusLocation.z);
    }

    /** Where the one perceiving was: its eyes; for damage, where it was hit. */
    @ScriptProperty(name = "receiverLocation")
    public Vector3f receiverLocationVector() {
        return new Vector3f((float) receiverLocation.x, (float) receiverLocation.y, (float) receiverLocation.z);
    }

    /** Perceived — Unreal's constructor with {@code SensingSucceeded}. */
    public static AIStimulus sensed(
            AISense sense, float strength, Vec3 stimulusLocation, Vec3 receiverLocation, String tag) {
        return new AIStimulus(
                sense.id(),
                0f,
                NEVER_HAPPENED,
                strength,
                stimulusLocation,
                receiverLocation,
                tag == null ? "" : tag,
                true,
                false,
                sense.notifyType() == AISense.NotifyType.ON_PERCEPTION_CHANGE);
    }

    /** Lost — Unreal's constructor with {@code SensingFailed}: strength −1. */
    public static AIStimulus failed(AISense sense, Vec3 stimulusLocation, Vec3 receiverLocation, String tag) {
        return new AIStimulus(
                sense.id(),
                0f,
                NEVER_HAPPENED,
                -1f,
                stimulusLocation,
                receiverLocation,
                tag == null ? "" : tag,
                false,
                false,
                sense.notifyType() == AISense.NotifyType.ON_PERCEPTION_CHANGE);
    }

    /** Its age, or {@link #NEVER_HAPPENED} for one of no strength — Unreal's {@code GetAge}. */
    public float effectiveAge() {
        return strength > 0f ? age : NEVER_HAPPENED;
    }

    /** Sensed, and something that happened — Unreal's {@code IsActive}. */
    public boolean isActive() {
        return successfullySensed && effectiveAge() < NEVER_HAPPENED;
    }

    /** Something that happened — Unreal's {@code IsValid}. */
    public boolean isValid() {
        return !sense.isEmpty() && effectiveAge() < NEVER_HAPPENED;
    }

    /** Aged by {@code seconds} — Unreal's {@code AgeStimulus}, which says whether it is still short of expiring. */
    public AIStimulus aged(float seconds) {
        return new AIStimulus(
                sense,
                age + seconds,
                expirationAge,
                strength,
                stimulusLocation,
                receiverLocation,
                tag,
                successfullySensed,
                expired,
                onlyOnChange);
    }

    /** Whether it is still short of its expiration age. */
    public boolean beforeExpiry() {
        return age < expirationAge;
    }

    public AIStimulus withExpirationAge(float expirationAge) {
        return new AIStimulus(
                sense,
                age,
                expirationAge,
                strength,
                stimulusLocation,
                receiverLocation,
                tag,
                successfullySensed,
                expired,
                onlyOnChange);
    }

    public AIStimulus withAge(float age) {
        return new AIStimulus(
                sense,
                age,
                expirationAge,
                strength,
                stimulusLocation,
                receiverLocation,
                tag,
                successfullySensed,
                expired,
                onlyOnChange);
    }

    /** No longer perceived — Unreal's {@code MarkNoLongerSensed}. */
    public AIStimulus noLongerSensed() {
        return new AIStimulus(
                sense,
                age,
                expirationAge,
                strength,
                stimulusLocation,
                receiverLocation,
                tag,
                false,
                expired,
                onlyOnChange);
    }

    /** Expired, and so no longer perceived — Unreal's {@code MarkExpired}. */
    public AIStimulus markedExpired() {
        return new AIStimulus(
                sense,
                age,
                expirationAge,
                strength,
                stimulusLocation,
                receiverLocation,
                tag,
                false,
                true,
                onlyOnChange);
    }
}
