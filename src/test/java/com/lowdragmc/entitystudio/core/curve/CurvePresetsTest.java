package com.lowdragmc.entitystudio.core.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The curve library's built-in shapes ({@link CurvePresets}): each a curve of its own, from 0 to 1 in time, and Unreal's blend
 * shapes close to the blend option's formula — exactly where the shape is a polynomial a cubic can be.
 */
class CurvePresetsTest {

    /** The presets that are one of Unreal's blend options, and how close each comes to its formula. */
    private static final Map<String, Object[]> BLEND_SHAPES = Map.ofEntries(
            Map.entry("Linear", new Object[] {AlphaBlendOption.LINEAR, 1e-6f}),
            Map.entry("Smooth", new Object[] {AlphaBlendOption.HERMITE_CUBIC, 1e-6f}),
            Map.entry("Quadratic In Out", new Object[] {AlphaBlendOption.QUADRATIC_IN_OUT, 1e-6f}),
            Map.entry("Cubic In Out", new Object[] {AlphaBlendOption.CUBIC_IN_OUT, 1e-6f}),
            Map.entry("Sinusoidal", new Object[] {AlphaBlendOption.SINUSOIDAL, 0.01f}),
            Map.entry("Quartic In Out", new Object[] {AlphaBlendOption.QUARTIC_IN_OUT, 0.01f}),
            Map.entry("Quintic In Out", new Object[] {AlphaBlendOption.QUINTIC_IN_OUT, 0.01f}),
            Map.entry("Circular In", new Object[] {AlphaBlendOption.CIRCULAR_IN, 0.01f}),
            Map.entry("Circular Out", new Object[] {AlphaBlendOption.CIRCULAR_OUT, 0.01f}),
            Map.entry("Circular In Out", new Object[] {AlphaBlendOption.CIRCULAR_IN_OUT, 0.01f}),
            Map.entry("Exp In", new Object[] {AlphaBlendOption.EXP_IN, 0.01f}),
            Map.entry("Exp Out", new Object[] {AlphaBlendOption.EXP_OUT, 0.01f}),
            Map.entry("Exp In Out", new Object[] {AlphaBlendOption.EXP_IN_OUT, 0.01f}));

    @Test
    void eachPresetIsANewCurveFromZeroToOneInTime() {
        Set<String> names = new HashSet<>();
        for (CurvePresets.Preset preset : CurvePresets.ALL) {
            assertTrue(names.add(preset.name()), "one of each name: " + preset.name());
            RichCurve curve = preset.curve().get();
            RichCurve again = preset.curve().get();
            assertNotSame(curve, again, preset.name() + ": copied in, never shared");
            again.key(0).value = 99;
            assertEquals(curve, preset.curve().get(), preset.name() + ": a change to one taken is not the preset's");
            assertEquals(0, curve.firstKey().time, preset.name());
            assertEquals(1, curve.lastKey().time, preset.name());
        }
    }

    @Test
    void unrealsBlendShapesAreCloseToTheirFormulas() {
        for (CurvePresets.Preset preset : CurvePresets.ALL) {
            Object[] shape = BLEND_SHAPES.get(preset.name());
            if (shape == null) {
                continue;
            }
            AlphaBlendOption option = (AlphaBlendOption) shape[0];
            float tolerance = (float) shape[1];
            RichCurve curve = preset.curve().get();
            float worst = 0;
            for (int i = 0; i <= 200; i++) {
                float alpha = i / 200f;
                worst = Math.max(worst, Math.abs(curve.eval(alpha) - option.apply(alpha)));
            }
            assertTrue(worst <= tolerance, preset.name() + " is " + worst + " off " + option + " at worst");
        }
        assertEquals(
                BLEND_SHAPES.size(),
                CurvePresets.ALL.stream()
                        .filter(p -> BLEND_SHAPES.containsKey(p.name()))
                        .count(),
                "every listed shape is a preset");
    }

    /** The other shapes as they are named: ease in and out the square's halves, bump and dip up and down and back. */
    @Test
    void theOtherShapesAreWhatTheirNamesSay() {
        RichCurve easeIn = preset("Ease In");
        RichCurve easeOut = preset("Ease Out");
        RichCurve bump = preset("Bump");
        RichCurve dip = preset("Dip");
        for (int i = 0; i <= 20; i++) {
            float t = i / 20f;
            assertEquals(t * t, easeIn.eval(t), 1e-6f, "Ease In at " + t);
            assertEquals(1 - (1 - t) * (1 - t), easeOut.eval(t), 1e-6f, "Ease Out at " + t);
            assertEquals(1 - t, preset("Linear Down").eval(t), 1e-6f);
            assertEquals(
                    1 - AlphaBlendOption.HERMITE_CUBIC.apply(t),
                    preset("Smooth Down").eval(t),
                    1e-6f);
        }
        assertEquals(1, bump.eval(0.5f), 1e-6f);
        assertEquals(0, bump.eval(0), 1e-6f);
        assertEquals(0, dip.eval(0.5f), 1e-6f);
        assertEquals(1, dip.eval(1), 1e-6f);
    }

    private static RichCurve preset(String name) {
        return CurvePresets.ALL.stream()
                .filter(p -> p.name().equals(name))
                .findFirst()
                .orElseThrow()
                .curve()
                .get();
    }
}
