package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.RegisteredRefs;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * What Java registered, named as the asset library's {@code registered} folder names it — LDLib2's own spelling, made by
 * its built-in provider ({@code built-in(registered:<id>)}) — resolves where it is played, with no library to ask: an
 * effect, an attribute set, a sequence.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RegisteredRefsGameTest {

    private static final String EFFECT = "estest:registered_refs_damage";
    private static final String SEQUENCE = "estest:registered_refs_sequence";

    /** As the folder's picker writes it. */
    private static String picked(String id) {
        return new BuiltinResourceProvider<>(RegisteredRefs.FOLDER, null)
                .createSubPath(id)
                .getPathWithType();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatIsPickedFromTheRegisteredFolderResolves(GameTestHelper helper) {
        GameplayEffects.define(EffectDef.instant(EFFECT, EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
        if (!Sequences.defined().containsKey(SEQUENCE)) {
            Sequences.define(SEQUENCE, Sequence.builder().duration(1f).build());
        }
        assertEq(helper, "⭐ the spelling is LDLib2's", picked(EFFECT), RegisteredRefs.pickerRef(EFFECT));
        assertTrue(helper, "⭐ an effect", ESAssets.NONE.get(ESAssetKinds.EFFECT, picked(EFFECT)) != null);
        assertTrue(
                helper,
                "⭐ an attribute set",
                ESAssets.NONE.get(ESAssetKinds.ATTRIBUTE_SET, picked(AttributeSets.VITALS)) != null);
        assertTrue(helper, "⭐ a sequence", Sequences.find(picked(SEQUENCE), false) != null);
        helper.succeed();
    }
}
