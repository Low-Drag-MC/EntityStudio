package com.lowdragmc.entitystudio.runtime.ability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.RegisteredRefs;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@link GameplayAssets#REGISTRIES}: the Java registries as the source every library asks first.
 *
 * <p>Mostly with no library at all ({@link ESAssets#NONE}) — a dedicated server has no resource
 * browser and no project, so this is what it can still answer.
 */
class GameplayAssetsTest {

    private static final String REGISTERED = "estest:assets_damage";

    private static EffectDef registerOne() {
        return GameplayEffects.define(
                EffectDef.instant(REGISTERED, EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));
    }

    @Test
    void aRegisteredEffectResolvesWithNoLibraryAtAll() {
        registerOne();
        assertNotNull(ESAssets.NONE.get(ESAssetKinds.EFFECT, REGISTERED));
    }

    /**
     * The spelling the resource browser hands out still resolves on a machine that has no browser.
     *
     * <p>A registered effect is offered in the Resources panel as a built-in, and an asset-ref field stores what the
     * browser calls it — {@code built-in(estest:…)}, from {@code getPathWithType} — while the registry is keyed by the
     * bare id. If that gap is not closed on this side, an effect picked in the editor resolves there and is null on a
     * dedicated server, while the author sees it working in every place they can look.
     */
    @Test
    void theBrowsersSpellingOfABuiltInResolvesWithoutTheBrowser() {
        registerOne();
        assertNotNull(ESAssets.NONE.get(ESAssetKinds.EFFECT, "built-in(" + REGISTERED + ")"));
        // as the panel really spells one: its provider's name first (BuiltinResourceProvider.createSubPath) — the
        // spelling above was the only one tested, and nothing picked from the panel resolved
        assertNotNull(ESAssets.NONE.get(ESAssetKinds.EFFECT, "built-in(registered:" + REGISTERED + ")"));
    }

    /**
     * As the registered folder's picker names it, the folder before the id ({@code built-in(registered:estest:…)}):
     * the test above wrote the spelling without the folder, and so passed while every effect picked from that folder
     * resolved to nothing. That this is LDLib2's own spelling is {@code RegisteredRefsGameTest}'s to show: its path
     * classes need the mods loaded.
     */
    @Test
    void anEffectPickedFromTheRegisteredFolderResolves() {
        registerOne();
        assertNotNull(ESAssets.NONE.get(ESAssetKinds.EFFECT, RegisteredRefs.pickerRef(REGISTERED)));
        assertNotNull(ESAssets.NONE.get(ESAssetKinds.ATTRIBUTE_SET, RegisteredRefs.pickerRef(AttributeSets.VITALS)));
    }

    /** And an ordinary file reference is not mangled on the way past. */
    @Test
    void aFileReferenceIsLeftAlone() {
        assertNull(
                ESAssets.NONE.get(ESAssetKinds.EFFECT, "file(./ldlib2/whatever.es_effect.nbt)"),
                "no library, so nothing — but it must not have been read as a built-in either");
    }

    /**
     * The built-in attribute sets, by both spellings. These are the three an Ability System has in
     * its field by default, so this is the reference an author is most likely to have.
     */
    @Test
    void theBuiltInAttributeSetsResolveByEitherSpelling() {
        assertEquals(
                AttributeSets.get(AttributeSets.VITALS),
                ESAssets.NONE.get(ESAssetKinds.ATTRIBUTE_SET, AttributeSets.VITALS));
        assertEquals(
                AttributeSets.get(AttributeSets.VITALS),
                ESAssets.NONE.get(ESAssetKinds.ATTRIBUTE_SET, "built-in(" + AttributeSets.VITALS + ")"));
    }

    /** A project cannot shadow a set the framework reasons about with one of its own (doc 33 §8 Q2). */
    @Test
    void aLibraryEntryOfTheSameNameDoesNotShadowTheRegistry() {
        AttributeSetDef impostor = new AttributeSetDef(AttributeSets.VITALS, List.of());
        ESAssets library = ESAssets.of(AssetSource.of(ESAssetKinds.ATTRIBUTE_SET, ref -> impostor));
        assertSame(
                AttributeSets.get(AttributeSets.VITALS), library.get(ESAssetKinds.ATTRIBUTE_SET, AttributeSets.VITALS));
    }

    @Test
    void nothingIsNothing() {
        assertNull(ESAssets.NONE.get(ESAssetKinds.EFFECT, null));
        assertNull(ESAssets.NONE.get(ESAssetKinds.EFFECT, ""));
        assertNull(ESAssets.NONE.get(ESAssetKinds.ABILITY, ""));
        assertNull(ESAssets.NONE.get(ESAssetKinds.ATTRIBUTE_SET, ""));
        assertNull(GameplayAssets.get(ESAssetKinds.EFFECT, null, REGISTERED + "_missing"));
    }
}
