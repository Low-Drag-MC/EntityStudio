package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Objects;

/**
 * A spring and damper as an author writes one: a frequency and a damping ratio, which move any mass alike —
 * how fast it springs back and how many times it swings before it stops — or, in physical mode, a stiffness and a damper
 * in physical units, which heavier bodies follow more slowly.
 *
 * @implNote Physical mode is UE's acceleration mode off.
 */
@ScriptStruct
@ScriptClass(category = "es_physics", threadSafe = true)
public final class SpringSetting {

    public enum Mode {
        FREQUENCY,
        PHYSICAL
    }

    /** Which pair it is written in: a frequency and damping ratio, or a physical stiffness and damping. */
    @Configurable(name = "es.physics.spring.mode", tips = "es.physics.spring.mode.tips")
    @ScriptProperty(readOnly = true)
    public Mode mode = Mode.FREQUENCY;
    /** Frequency mode: how many times a second it springs back (Hz). */
    @Configurable(name = "es.physics.spring.frequency", tips = "es.physics.spring.frequency.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.1)
    @ScriptProperty(readOnly = true)
    public float frequency;
    /** Frequency mode: 1 stops without swinging past, less swings, more is sluggish. */
    @Configurable(name = "es.physics.spring.damping_ratio", tips = "es.physics.spring.damping_ratio.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @ScriptProperty(readOnly = true)
    public float dampingRatio = 1;
    /** Physical mode: N per block, or N·m per radian for an angle. */
    @Configurable(name = "es.physics.spring.stiffness", tips = "es.physics.spring.stiffness.tips")
    @ConfigNumber(
            range = {0, 10000000},
            wheel = 1)
    @ScriptProperty(readOnly = true)
    public float stiffness;
    /** Physical mode: N·s per block, or N·m·s per radian. */
    @Configurable(name = "es.physics.spring.damping", tips = "es.physics.spring.damping.tips")
    @ConfigNumber(
            range = {0, 1000000},
            wheel = 0.1)
    @ScriptProperty(readOnly = true)
    public float damping;

    public SpringSetting() {}

    public SpringSetting(float frequency, float dampingRatio) {
        this.frequency = frequency;
        this.dampingRatio = dampingRatio;
    }

    public static SpringSetting physical(float stiffness, float damping) {
        SpringSetting spring = new SpringSetting();
        spring.mode = Mode.PHYSICAL;
        spring.stiffness = stiffness;
        spring.damping = damping;
        return spring;
    }

    /**
     * A spring for a script to hand on, as the physics asset writes one: a frequency and a damping ratio, which move any
     * mass alike, or in Physical mode a stiffness and a damping in physical units, which heavier bodies follow more slowly.
     *
     * @param mode         which pair it is written in
     * @param frequency    Frequency mode: how many times a second it springs back
     * @param dampingRatio Frequency mode: 1 stops without swinging past, less swings, more is sluggish
     * @param stiffness    Physical mode: N per block, or N·m per radian for an angle
     * @param damping      Physical mode: N·s per block, or N·m·s per radian
     * @return the spring
     */
    @ScriptCallable(pure = true)
    public static SpringSetting makeSpringSetting(
            Mode mode, float frequency, float dampingRatio, float stiffness, float damping) {
        SpringSetting spring = new SpringSetting();
        spring.mode = mode == null ? Mode.FREQUENCY : mode;
        spring.frequency = Math.max(0, frequency);
        spring.dampingRatio = Math.max(0, dampingRatio);
        spring.stiffness = Math.max(0, stiffness);
        spring.damping = Math.max(0, damping);
        return spring;
    }

    /** Per unit of mass, the row's own mass multiplying it — the simulation's acceleration mode. */
    public boolean perUnitMass() {
        return mode == Mode.FREQUENCY;
    }

    /**
     * UE's acceleration mode switched, the simulation's spring and damper constants kept as they are — what UE's
     * {@code SetAccelerationMode} does to its stiffness and damping. A damper with no spring (UE's velocity motor) has
     * no frequency to be written as — a frequency of nothing damps nothing — so it is left in physical units, heavier
     * bodies following it more slowly, rather than lose its damping.
     *
     * @return whether it is now as asked
     */
    public boolean setPerUnitMass(boolean perUnitMass) {
        if (perUnitMass == perUnitMass()) {
            return true;
        }
        if (perUnitMass) {
            float k = Math.max(0, stiffness);
            if (k <= 0 && damping > 0) {
                return false;
            }
            frequency = (float) (Math.sqrt(k) / (2 * Math.PI));
            if (k > 0) {
                dampingRatio = (float) (Math.max(0, damping) / (2 * Math.sqrt(k)));
            }
            mode = Mode.FREQUENCY;
        } else {
            stiffness = springConstant();
            damping = damperConstant();
            mode = Mode.PHYSICAL;
        }
        return true;
    }

    /** The simulation's spring constant: ω² in frequency mode (1/s²), otherwise {@link #stiffness}. */
    public float springConstant() {
        if (mode == Mode.PHYSICAL) {
            return stiffness;
        }
        float omega = (float) (2 * Math.PI * frequency);
        return omega * omega;
    }

    /** The simulation's damper constant: 2ζω in frequency mode (1/s), otherwise {@link #damping}. */
    public float damperConstant() {
        return mode == Mode.PHYSICAL ? damping : (float) (2 * dampingRatio * 2 * Math.PI * frequency);
    }

    public SpringSetting set(SpringSetting other) {
        mode = other.mode;
        frequency = other.frequency;
        dampingRatio = other.dampingRatio;
        stiffness = other.stiffness;
        damping = other.damping;
        return this;
    }

    public SpringSetting copy() {
        return new SpringSetting().set(this);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SpringSetting s
                && mode == s.mode
                && Float.compare(frequency, s.frequency) == 0
                && Float.compare(dampingRatio, s.dampingRatio) == 0
                && Float.compare(stiffness, s.stiffness) == 0
                && Float.compare(damping, s.damping) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mode, frequency, dampingRatio, stiffness, damping);
    }

    @Override
    public String toString() {
        return mode == Mode.FREQUENCY ? frequency + " Hz, ζ " + dampingRatio : "k " + stiffness + ", c " + damping;
    }
}
