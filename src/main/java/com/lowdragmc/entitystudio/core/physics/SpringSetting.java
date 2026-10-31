package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

import java.util.Objects;

/**
 * A spring and damper as an author writes one (doc 56 §17.2): a frequency and a damping ratio, which move any mass alike —
 * how fast it springs back and how many times it swings before it stops — or, in physical mode, a stiffness and a damper
 * in physical units, which heavier bodies follow more slowly (UE's acceleration mode off).
 */
public final class SpringSetting {

    public enum Mode {
        FREQUENCY,
        PHYSICAL
    }

    @Configurable(name = "es.physics.spring.mode", tips = "es.physics.spring.mode.tips")
    public Mode mode = Mode.FREQUENCY;
    /** Hz */
    @Configurable(name = "es.physics.spring.frequency", tips = "es.physics.spring.frequency.tips")
    @ConfigNumber(range = {0, 100}, wheel = 0.1)
    public float frequency;
    /** 1 stops without swinging past; less swings, more is sluggish */
    @Configurable(name = "es.physics.spring.damping_ratio", tips = "es.physics.spring.damping_ratio.tips")
    @ConfigNumber(range = {0, 10}, wheel = 0.05)
    public float dampingRatio = 1;
    /** N/m, or N·m/rad for an angle */
    @Configurable(name = "es.physics.spring.stiffness", tips = "es.physics.spring.stiffness.tips")
    @ConfigNumber(range = {0, 10000000}, wheel = 1)
    public float stiffness;
    /** N·s/m, or N·m·s/rad */
    @Configurable(name = "es.physics.spring.damping", tips = "es.physics.spring.damping.tips")
    @ConfigNumber(range = {0, 1000000}, wheel = 0.1)
    public float damping;

    public SpringSetting() {
    }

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

    /** Per unit of mass, the row's own mass multiplying it — the simulation's acceleration mode. */
    public boolean perUnitMass() {
        return mode == Mode.FREQUENCY;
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
        return o instanceof SpringSetting s && mode == s.mode && Float.compare(frequency, s.frequency) == 0
                && Float.compare(dampingRatio, s.dampingRatio) == 0 && Float.compare(stiffness, s.stiffness) == 0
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
