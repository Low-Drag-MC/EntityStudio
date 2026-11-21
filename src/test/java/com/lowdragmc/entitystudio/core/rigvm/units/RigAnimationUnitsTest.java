package com.lowdragmc.entitystudio.core.rigvm.units;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigClock;
import com.lowdragmc.entitystudio.core.rigvm.RigEasingType;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** The easing shapes and the clock nodes. */
class RigAnimationUnitsTest {

    private static final float EPS = 1e-5f;

    @Test
    void everyShapeStartsAtNothingAndEndsAtAll() {
        for (RigEasingType type : RigEasingType.values()) {
            assertEquals(0f, type.ease(0f), 1e-4f, type + " at the start");
            assertEquals(1f, type.ease(1f), 1e-4f, type + " at the end");
        }
    }

    @Test
    void theShapesAreTheOnesTheirNamesSay() {
        // worked out by hand at a quarter, a half and three quarters of the way
        assertEquals(0.25f, RigEasingType.LINEAR.ease(0.25f), EPS);
        assertEquals(0.0625f, RigEasingType.QUADRATIC_EASE_IN.ease(0.25f), EPS);
        assertEquals(0.4375f, RigEasingType.QUADRATIC_EASE_OUT.ease(0.25f), EPS);
        assertEquals(0.125f, RigEasingType.QUADRATIC_EASE_IN_OUT.ease(0.25f), EPS);
        assertEquals(0.875f, RigEasingType.QUADRATIC_EASE_IN_OUT.ease(0.75f), EPS);
        assertEquals(0.015625f, RigEasingType.CUBIC_EASE_IN.ease(0.25f), EPS);
        assertEquals(0.578125f, RigEasingType.CUBIC_EASE_OUT.ease(0.25f), EPS);
        assertEquals(0.0625f, RigEasingType.CUBIC_EASE_IN_OUT.ease(0.25f), EPS);
        assertEquals(0.9375f, RigEasingType.CUBIC_EASE_IN_OUT.ease(0.75f), EPS);
        assertEquals(0.00390625f, RigEasingType.QUARTIC_EASE_IN.ease(0.25f), EPS);
        assertEquals(0.68359375f, RigEasingType.QUARTIC_EASE_OUT.ease(0.25f), EPS);
        assertEquals(0.03125f, RigEasingType.QUARTIC_EASE_IN_OUT.ease(0.25f), EPS);
        assertEquals(0.96875f, RigEasingType.QUARTIC_EASE_IN_OUT.ease(0.75f), EPS);
        assertEquals(0.03125f, RigEasingType.QUINTIC_EASE_IN.ease(0.5f), EPS);
        assertEquals(0.96875f, RigEasingType.QUINTIC_EASE_OUT.ease(0.5f), EPS);
        assertEquals(0.015625f, RigEasingType.QUINTIC_EASE_IN_OUT.ease(0.25f), EPS);
        // a sine's quarter wave: one less the cosine of sixty degrees going in, the sine of thirty going out
        assertEquals(1f - (float) Math.cos(Math.PI / 6), RigEasingType.SINE_EASE_IN.ease(1f / 3f), EPS);
        assertEquals(0.5f, RigEasingType.SINE_EASE_OUT.ease(1f / 3f), EPS);
        assertEquals(0.5f, RigEasingType.SINE_EASE_IN_OUT.ease(0.5f), EPS);
        // a quarter circle: at three fifths along, four fifths of the way up from the top
        assertEquals(0.2f, RigEasingType.CIRCULAR_EASE_IN.ease(0.6f), EPS);
        assertEquals(0.8f, RigEasingType.CIRCULAR_EASE_OUT.ease(0.4f), EPS);
        assertEquals(0.1f, RigEasingType.CIRCULAR_EASE_IN_OUT.ease(0.3f), EPS);
        assertEquals(0.9f, RigEasingType.CIRCULAR_EASE_IN_OUT.ease(0.7f), EPS);
        // two to the power of ten times the way short of the end
        assertEquals(1f / 32f, RigEasingType.EXPONENTIAL_EASE_IN.ease(0.5f), EPS);
        assertEquals(31f / 32f, RigEasingType.EXPONENTIAL_EASE_OUT.ease(0.5f), EPS);
        assertEquals(1f / 64f, RigEasingType.EXPONENTIAL_EASE_IN_OUT.ease(0.25f), EPS);
        assertEquals(63f / 64f, RigEasingType.EXPONENTIAL_EASE_IN_OUT.ease(0.75f), EPS);
    }

    @Test
    void theShapesThatGoPastTheirEndsDo() {
        // back draws away before it goes: below nothing early in, above all late out
        assertTrue(RigEasingType.BACK_EASE_IN.ease(0.3f) < 0f);
        assertTrue(RigEasingType.BACK_EASE_OUT.ease(0.7f) > 1f);
        assertEquals(0.125f - 0.5f, RigEasingType.BACK_EASE_IN.ease(0.5f), EPS, "an eighth, less half a sine of one");
        assertEquals(0.5f, RigEasingType.BACK_EASE_IN_OUT.ease(0.5f), EPS);
        // elastic swings round its end
        boolean above = false;
        boolean below = false;
        for (float p = 0.05f; p < 1f; p += 0.05f) {
            float eased = RigEasingType.ELASTIC_EASE_OUT.ease(p);
            above |= eased > 1.001f;
            below |= eased < 0.999f;
        }
        assertTrue(above && below);
        assertEquals(0.5f, RigEasingType.ELASTIC_EASE_IN_OUT.ease(0.5f), 1e-4f);
        // bounce lands and comes off the floor: all the way there at four elevenths and at eight elevenths
        assertEquals(1f, RigEasingType.BOUNCE_EASE_OUT.ease(4f / 11f), 1e-4f);
        assertEquals(1f, RigEasingType.BOUNCE_EASE_OUT.ease(8f / 11f), 1e-4f);
        // between them, at six elevenths: 363/40 of 36/121 is 2.7, less 99/10 of 6/11 which is 5.4, and 3.4
        assertEquals(0.7f, RigEasingType.BOUNCE_EASE_OUT.ease(6f / 11f), 1e-4f, "three tenths off it between");
        assertEquals(0.3f, RigEasingType.BOUNCE_EASE_IN.ease(5f / 11f), 1e-4f);
        assertEquals(0.5f, RigEasingType.BOUNCE_EASE_IN_OUT.ease(0.5f), 1e-4f);
        for (RigEasingType type : new RigEasingType[] {
            RigEasingType.BOUNCE_EASE_IN, RigEasingType.BOUNCE_EASE_OUT, RigEasingType.BOUNCE_EASE_IN_OUT
        }) {
            for (float p = 0f; p <= 1f; p += 0.01f) {
                float eased = type.ease(p);
                assertTrue(eased > -1e-4f && eased < 1.0001f, type + " at " + p + " is " + eased);
            }
        }
    }

    @Test
    void easingANumberFromOneRangeToAnother() {
        // halfway through four to eight, straight, into a hundred to two hundred
        assertEquals(150f, RigAnimationUnits.ease(6f, RigEasingType.LINEAR, 4f, 8f, 100f, 200f), EPS);
        // a quarter of the way, squared
        assertEquals(106.25f, RigAnimationUnits.ease(5f, RigEasingType.QUADRATIC_EASE_IN, 4f, 8f, 100f, 200f), EPS);
        // outside the range it counts as the range's end
        assertEquals(200f, RigAnimationUnits.ease(9f, RigEasingType.CUBIC_EASE_IN_OUT, 4f, 8f, 100f, 200f), EPS);
        assertEquals(100f, RigAnimationUnits.ease(1f, RigEasingType.CUBIC_EASE_IN_OUT, 4f, 8f, 100f, 200f), EPS);
        // a range with no width is a step at it
        assertEquals(100f, RigAnimationUnits.ease(3f, RigEasingType.LINEAR, 4f, 4f, 100f, 200f), EPS);
        assertEquals(200f, RigAnimationUnits.ease(4f, RigEasingType.LINEAR, 4f, 4f, 100f, 200f), EPS);
    }

    @Test
    void theClockNodesReadTheClock() {
        RigClock clock = new RigClock() {
            @Override
            public float deltaTime() {
                return 0.25f;
            }

            @Override
            public float absoluteTime() {
                return 12.5f;
            }
        };
        assertEquals(0.25f, RigAnimationUnits.deltaTime(clock));
        assertEquals(12.5f, RigAnimationUnits.absoluteTime(clock));
    }

    @Test
    void nowIsTheDateAndTimeOfDay() {
        FloatRef year = new FloatRef();
        FloatRef month = new FloatRef();
        FloatRef day = new FloatRef();
        FloatRef weekDay = new FloatRef();
        FloatRef hours = new FloatRef();
        FloatRef minutes = new FloatRef();
        FloatRef seconds = new FloatRef();
        FloatRef overall = new FloatRef();
        LocalDateTime before = LocalDateTime.now();
        RigAnimationUnits.now(year, month, day, weekDay, hours, minutes, seconds, overall);
        LocalDateTime after = LocalDateTime.now();
        // the calendar's own answer, either side of the call in case a minute turned between them
        boolean matches = false;
        for (LocalDateTime at : new LocalDateTime[] {before, after}) {
            matches |= year.value == at.getYear()
                    && month.value == at.getMonthValue()
                    && day.value == at.getDayOfMonth()
                    && weekDay.value == at.getDayOfWeek().getValue() - 1
                    && hours.value == at.getHour()
                    && minutes.value == at.getMinute();
        }
        assertTrue(
                matches,
                year.value + "-" + month.value + "-" + day.value + " (" + weekDay.value + ") " + hours.value + ":"
                        + minutes.value + " against " + before);
        assertTrue(seconds.value >= 0f && seconds.value < 60f);
        float first = overall.value;
        RigAnimationUnits.now(year, month, day, weekDay, hours, minutes, seconds, overall);
        assertTrue(overall.value >= first && first >= 0f);
    }
}
