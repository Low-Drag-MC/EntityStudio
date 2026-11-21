package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigEasingType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.units.RigSimulationUnits;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Motion that comes of nothing but time passing: elements swaying to and fro in waves, for a tail, an antenna, a
 * row of fins.
 *
 * @implNote Unreal's {@code RigUnit_BoneHarmonics} ({@code FRigUnit_ItemHarmonics}). The elements and where in the
 *     wave each sits are two lists, where Unreal has a list of pairs. Chain Harmonics is not here: its wave is
 *     shaped by a curve typed on the node, which waits for curves as pins.
 */
public final class RigHarmonicsUnits {

    private RigHarmonicsUnits() {}

    /** What {@link #harmonics} remembers: the elements as last found, and how far the waves have run. */
    public static final class Waves {
        final RigHierarchyUnits.Items items = new RigHierarchyUnits.Items();
        final Vector3f time = new Vector3f();
        final Vector3f angles = new Vector3f();
        final Quaternionf turn = new Quaternionf();
        final Trs global = new Trs();
    }

    /**
     * Sways elements with waves: each is turned to and fro about its own axes, by a wave for each axis, and where
     * along the waves an element sits is told by a number given with it, so that a row of them sways one after
     * another. Each frame's turn is added to how the element is turned, so whatever poses the rig has to put the
     * elements back before this runs again.
     *
     * @param items         the elements
     * @param ratios        where in the waves each sits, from 0 to 1; one with none given sits at 0
     * @param waveSpeed     how fast each axis's wave runs, in radians a second
     * @param waveFrequency how much further along each axis's wave an element at 1 is than one at 0, in radians
     * @param waveAmplitude how far each axis's wave turns an element, in degrees
     * @param waveOffset    where each axis's wave starts, in radians
     * @param waveNoise     how much unevenness to put in where along the waves an element is
     * @param waveEase      how the strength of the sway goes from the elements at 0 to those at 1
     * @param waveMinimum   how much of the sway the elements at 0 get
     * @param waveMaximum   how much of the sway the elements at 1 get
     * @param rotationOrder the order the three turns are made in
     */
    @RigUnit(
            id = "hierarchy.harmonics",
            name = "Harmonics",
            category = "Simulation",
            keywords = "wave,sine,sway,wiggle,tail")
    public static void harmonics(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Pin(elements = float.class) RigArray ratios,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc waveSpeed,
            @RigUnit.Pin(value = "1, 0.6, 0.8") Vector3fc waveFrequency,
            @RigUnit.Pin(value = "0, 70, 0") Vector3fc waveAmplitude,
            @RigUnit.Pin(value = "0, 1, 2") Vector3fc waveOffset,
            float waveNoise,
            RigEasingType waveEase,
            @RigUnit.Pin(value = "0.5") float waveMinimum,
            @RigUnit.Pin(value = "1") float waveMaximum,
            @RigUnit.Pin(value = "YZX") EulerRotationOrder rotationOrder,
            @RigUnit.State Waves state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        for (int i = 0, n = items.size(); i < n; i++) {
            RigTransformElement element = state.items.at(i).transform(context, items.get(i), "Harmonics");
            if (element == null) {
                continue;
            }
            float ratio = i < ratios.size() ? ratios.getFloat(i) : 0f;
            float share = waveEase.ease(Math.max(0f, Math.min(1f, ratio)));
            float strength = waveMinimum + (waveMaximum - waveMinimum) * share;
            float x = state.time.x + waveFrequency.x() * ratio;
            float y = state.time.y + waveFrequency.y() * ratio;
            float z = state.time.z + waveFrequency.z() * ratio;
            if (waveNoise != 0f) {
                // each axis reads the noise somewhere of its own, so the three do not jitter together
                x += RigSimulationUnits.perlin(x + 132.4f) * waveNoise * 2f;
                y += RigSimulationUnits.perlin(y + 9.2f) * waveNoise * 2f;
                z += RigSimulationUnits.perlin(z + 217.9f) * waveNoise * 2f;
            }
            state.angles.set(
                    (float) Math.sin(x + waveOffset.x()) * waveAmplitude.x() * strength,
                    (float) Math.sin(y + waveOffset.y()) * waveAmplitude.y() * strength,
                    (float) Math.sin(z + waveOffset.z()) * waveAmplitude.z() * strength);
            rotationOrder.toQuaternion(state.angles, state.turn);
            h.getGlobalTransform(element, state.global);
            state.global.rotation.mul(state.turn).normalize();
            h.setGlobalTransform(element, state.global, true);
        }
        // after, so that the first frame is the start of the waves
        float dt = context.deltaTime();
        state.time.add(waveSpeed.x() * dt, waveSpeed.y() * dt, waveSpeed.z() * dt);
    }
}
