package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigClock;
import com.lowdragmc.entitystudio.core.rigvm.RigEasingType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;

/**
 * Time, and the shapes a value moves in over it.
 *
 * @implNote Unreal's {@code RigVMFunction_AnimEasing}, {@code _GetDeltaTime} and {@code _GetWorldTime}. Not here:
 *     Ease Type, which only holds a value for other pins and is the generic Constant; the two curve nodes, which
 *     wait for a pin that edits a curve; and the two that go between frames and seconds, which wait for there to
 *     be a frame rate to go by.
 */
public final class RigAnimationUnits {

    private RigAnimationUnits() {}

    private static final String CATEGORY = "Animation";

    /**
     * A number moved from one range to another along a shape instead of a straight line.
     *
     * @param value         the number
     * @param type          the shape
     * @param sourceMinimum where the range it is in starts; below it the number counts as this
     * @param sourceMaximum where it ends; above it the number counts as this
     * @param targetMinimum what the start of the shape comes to
     * @param targetMaximum what its end comes to
     */
    @RigUnit(id = "anim.ease", name = "Ease", category = CATEGORY, keywords = "easing,curve,smooth,in,out", pure = true)
    public static float ease(
            float value,
            @RigUnit.Pin(value = "CUBIC_EASE_IN_OUT") RigEasingType type,
            float sourceMinimum,
            @RigUnit.Pin(value = "1") float sourceMaximum,
            float targetMinimum,
            @RigUnit.Pin(value = "1") float targetMaximum) {
        float span = sourceMaximum - sourceMinimum;
        float share = Math.abs(span) <= 1e-8f ? (value >= sourceMaximum ? 1f : 0f) : (value - sourceMinimum) / span;
        share = type.ease(share < 0f ? 0f : Math.min(share, 1f));
        return targetMinimum + (targetMaximum - targetMinimum) * share;
    }

    /** How long this frame is, in seconds. */
    @RigUnit(id = "time.delta_time", name = "Delta Time", category = CATEGORY, keywords = "frame,dt", pure = true)
    public static float deltaTime(@RigUnit.Context RigClock clock) {
        return clock.deltaTime();
    }

    /** How long what the graph runs in has been running, in seconds. */
    @RigUnit(
            id = "time.absolute_time",
            name = "Absolute Time",
            category = CATEGORY,
            keywords = "elapsed,total",
            pure = true)
    public static float absoluteTime(@RigUnit.Context RigClock clock) {
        return clock.absoluteTime();
    }

    /**
     * The date and the time of day, by the clock of the machine the game runs on.
     *
     * @param year           the year
     * @param month          the month, from 1
     * @param day            the day of the month, from 1
     * @param weekDay        the day of the week: 0 for Monday to 6 for Sunday
     * @param hours          the hour, from 0 to 23
     * @param minutes        the minute
     * @param seconds        the second, with its thousandths
     * @param overallSeconds seconds counted without a stop since the game started: for measuring how long
     *                       something took, not for telling the time
     */
    @RigUnit(
            id = "time.now",
            name = "Now",
            category = CATEGORY,
            keywords = "date,clock,world time",
            pure = true,
            varying = true)
    public static void now(
            @RigUnit.Out FloatRef year,
            @RigUnit.Out FloatRef month,
            @RigUnit.Out FloatRef day,
            @RigUnit.Out FloatRef weekDay,
            @RigUnit.Out FloatRef hours,
            @RigUnit.Out FloatRef minutes,
            @RigUnit.Out FloatRef seconds,
            @RigUnit.Out FloatRef overallSeconds) {
        long millis = System.currentTimeMillis();
        long local = millis + ZONE.getOffset(millis);
        long days = Math.floorDiv(local, 86_400_000L);
        long ofDay = Math.floorMod(local, 86_400_000L);
        // the calendar date of a count of days since 1970, by the usual arithmetic of 400-year eras
        long z = days + 719_468L;
        long era = Math.floorDiv(z, 146_097L);
        long dayOfEra = z - era * 146_097L;
        long yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365;
        long dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100);
        long shifted = (5 * dayOfYear + 2) / 153;
        long monthOfYear = shifted < 10 ? shifted + 3 : shifted - 9;
        year.value = yearOfEra + era * 400 + (monthOfYear <= 2 ? 1 : 0);
        month.value = monthOfYear;
        day.value = dayOfYear - (153 * shifted + 2) / 5 + 1;
        // the first day of 1970 was a Thursday
        weekDay.value = Math.floorMod(days + 3, 7L);
        hours.value = ofDay / 3_600_000L;
        minutes.value = ofDay / 60_000L % 60;
        seconds.value = ofDay % 60_000L / 1000f;
        overallSeconds.value = (System.nanoTime() - STARTED) / 1.0e9f;
    }

    private static final long STARTED = System.nanoTime();

    /**
     * The machine's time zone, asked for once: asking for it hands out a copy each time, and Now is read every
     * frame. Summer time is still followed, which is the zone's own to work out from the moment asked about.
     */
    private static final java.util.TimeZone ZONE = java.util.TimeZone.getDefault();
}
