package com.lowdragmc.entitystudio.runtime.script;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@link MontageFilter}: which of the four shapes an authored value is.
 *
 * <p>⚠️ A reference is recognised by the serialisation contract ({@code typeName(path)}) and not by
 * the literal {@code "file("} it used to look for. The provider types are an open registry, so
 * matching one name by hand read every other kind of reference as a montage <i>name</i> and never
 * matched it — with nothing said, which for a filter means "this entry simply never fires".
 *
 * <p>That the copied pattern is LDLib2's own is asserted in {@code MontageScriptGameTest}: the
 * class holding the original initialises against the game's registries and cannot be loaded here.
 */
class MontageFilterTest {

    @Test
    void everyProviderIsReadAsAReferenceAndAPlainNameIsNot() {
        assertEquals(MontageFilter.Kind.MONTAGE, MontageFilter.kindOf("file(./montages/attack.nbt)"));
        assertEquals(MontageFilter.Kind.MONTAGE, MontageFilter.kindOf("builtin(attack)"));
        assertEquals(MontageFilter.Kind.MONTAGE, MontageFilter.kindOf("pack(entitystudio:attack)"));
        assertEquals(MontageFilter.Kind.NAME, MontageFilter.kindOf("Attack"));
        assertEquals(
                MontageFilter.Kind.NAME,
                MontageFilter.kindOf("attack (2)"),
                "a name with a bracket in the middle is still a name");
        assertEquals(MontageFilter.Kind.TAG, MontageFilter.kindOf("#attack"));
        assertEquals(MontageFilter.Kind.ANY, MontageFilter.kindOf(""));
        assertEquals(MontageFilter.Kind.ANY, MontageFilter.kindOf(null));
    }

    /**
     * A {@code #tag} filter is <b>hierarchical</b>, as every tag question is: {@code #ability.attack}
     * hears a montage tagged {@code ability.attack.light}, and {@code #ability.attack.light} does
     * not hear one tagged only {@code ability.attack}.
     */
    @Test
    void aTagFilterMatchesTheTagAndEverythingUnderIt() {
        Montage light = tagged("Light", "ability.attack.light");
        Montage attack = tagged("Attack", "ability.attack");
        Montage dodge = tagged("Dodge", "ability.dodge");
        assertEquals(true, MontageFilter.accepts("#ability.attack", light, ""));
        assertEquals(true, MontageFilter.accepts("#Ability.Attack.Light", light, ""), "folded");
        assertEquals(true, MontageFilter.accepts("#ability", dodge, ""));
        assertEquals(false, MontageFilter.accepts("#ability.attack.light", attack, ""), "the parent is not the child");
        assertEquals(false, MontageFilter.accepts("#ability.attack", dodge, ""));
        assertEquals(false, MontageFilter.accepts("#not..a.tag", light, ""), "a malformed filter hears nothing");
        assertEquals(false, MontageFilter.accepts("#ability", null, ""), "no montage, no answer");
    }

    private static Montage tagged(String name, String tag) {
        return new Montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment("swing", 0f, 1f)))),
                Montage.defaultSections(),
                MontageBlend.DEFAULT,
                MontageBlend.DEFAULT,
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0],
                new NotifyTrack[0],
                new ClipCurve[0],
                List.of(tag));
    }
}
