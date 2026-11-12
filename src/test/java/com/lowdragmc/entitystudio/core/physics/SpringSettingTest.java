package com.lowdragmc.entitystudio.core.physics;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * <b>UE's acceleration mode switched</b> (doc 56 §21.11.2): the spring and damper constants the simulation gets are the same
 * numbers after as before — what UE's {@code SetAccelerationMode} does to a drive's stiffness and damping.
 */
class SpringSettingTest {

    @Test
    void intoPhysicalUnitsTheConstantsAreKept() {
        SpringSetting spring = new SpringSetting(2, 0.7f);
        float k = spring.springConstant();
        float c = spring.damperConstant();
        spring.setPerUnitMass(false);
        assertEquals(SpringSetting.Mode.PHYSICAL, spring.mode);
        assertFalse(spring.perUnitMass());
        assertEquals(k, spring.springConstant(), 1e-3f * k);
        assertEquals(c, spring.damperConstant(), 1e-3f * c);
    }

    @Test
    void intoAFrequencyTheConstantsAreKept() {
        SpringSetting spring = SpringSetting.physical(50, 1);
        spring.setPerUnitMass(true);
        assertEquals(SpringSetting.Mode.FREQUENCY, spring.mode);
        assertEquals(Math.sqrt(50) / (2 * Math.PI), spring.frequency, 1e-5);
        assertEquals(1 / (2 * Math.sqrt(50)), spring.dampingRatio, 1e-5);
        assertEquals(50, spring.springConstant(), 1e-3);
        assertEquals(1, spring.damperConstant(), 1e-4);
    }

    @Test
    void thereAndBackIsTheSameSpring() {
        SpringSetting spring = new SpringSetting(3.5f, 0.4f);
        spring.setPerUnitMass(false);
        spring.setPerUnitMass(true);
        assertEquals(3.5f, spring.frequency, 1e-4f);
        assertEquals(0.4f, spring.dampingRatio, 1e-4f);
    }

    @Test
    void aDamperAloneStaysPhysicalRatherThanLoseItsDamping() {
        // UE's velocity motor: no stiffness, a damper — a frequency of nothing would damp nothing
        SpringSetting spring = SpringSetting.physical(0, 50);
        assertFalse(spring.setPerUnitMass(true), "said it could not");
        assertEquals(SpringSetting.Mode.PHYSICAL, spring.mode);
        assertEquals(50, spring.damperConstant());
    }

    @Test
    void alreadyThatWayItIsLeftAlone() {
        SpringSetting spring = SpringSetting.physical(10, 2);
        spring.frequency = 7;
        spring.setPerUnitMass(false);
        assertEquals(7, spring.frequency);
        assertEquals(10, spring.stiffness);
    }
}
