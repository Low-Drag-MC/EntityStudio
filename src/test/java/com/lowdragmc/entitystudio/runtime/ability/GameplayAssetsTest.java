package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link GameplayAssets}: the one place a reference is turned into the thing it names.
 *
 * <p>Without a tree, which is the half that matters here — a dedicated server has no resource
 * browser and no project, so everything below is what it can still answer.
 */
class GameplayAssetsTest {

    private static final String REGISTERED = "estest:assets_damage";

    private static EffectDef registerOne() {
        return GameplayEffects.define(EffectDef.instant(REGISTERED,
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
    }

    @Test
    void aRegisteredEffectResolvesWithNoLibraryAtAll() {
        registerOne();
        assertNotNull(GameplayAssets.effect((com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance) null,
                REGISTERED));
    }

    /**
     * ⭐⭐⭐ <b>The spelling the resource browser hands out still resolves on a machine that has no
     * browser.</b>
     *
     * <p>A registered effect is offered in the Resources panel as a built-in, and an asset-ref field
     * stores what the browser calls it — {@code built-in(estest:…)}, from {@code getPathWithType}.
     * The registry is keyed by the bare id. If that gap is not closed <b>on this side</b>, an effect
     * picked in the editor resolves there (the editor has a library to fall back on) and is null on
     * a dedicated server — the author sees it working in every place they can look.
     *
     * <p>⚠️ Closed here rather than in the picker on purpose: a picker that stored the bare name
     * would store something the <i>library</i> lookup cannot find, which is how kinds with no
     * registry behind them resolve — materials among them.
     */
    @Test
    void theBrowsersSpellingOfABuiltInResolvesWithoutTheBrowser() {
        registerOne();
        assertNotNull(GameplayAssets.effect(
                (com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance) null,
                "built-in(" + REGISTERED + ")"));
    }

    /** ⚠️ And an ordinary file reference is not mangled on the way past. */
    @Test
    void aFileReferenceIsLeftAlone() {
        assertNull(GameplayAssets.effect(
                (com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance) null,
                "file(./ldlib2/whatever.es_effect.nbt)"),
                "no library, so nothing — but it must not have been read as a built-in either");
    }

    /**
     * The built-in attribute sets, by both spellings. These are the three an Ability System has in
     * its field by default, so this is the reference an author is most likely to have.
     */
    @Test
    void theBuiltInAttributeSetsResolveByEitherSpelling() {
        assertEquals(AttributeSets.get(AttributeSets.VITALS),
                GameplayAssets.attributeSet(
                        (com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance) null,
                        AttributeSets.VITALS));
        assertEquals(AttributeSets.get(AttributeSets.VITALS),
                GameplayAssets.attributeSet(
                        (com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance) null,
                        "built-in(" + AttributeSets.VITALS + ")"));
    }

    @Test
    void nothingIsNothing() {
        var noTree = (com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance) null;
        assertNull(GameplayAssets.effect(noTree, null));
        assertNull(GameplayAssets.effect(noTree, ""));
        assertNull(GameplayAssets.ability(noTree, ""));
        assertNull(GameplayAssets.attributeSet(noTree, ""));
    }
}
