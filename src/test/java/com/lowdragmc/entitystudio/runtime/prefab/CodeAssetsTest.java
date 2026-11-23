package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * {@link CodeAssets}: an asset of any kind registered in Java, found by its id through every library and listed with
 * what else Java registered.
 *
 * <p>With no library at all ({@link ESAssets#NONE}) — what a dedicated server, with no editor and no project, has.
 */
class CodeAssetsTest {

    private static CompoundTag tree(String name) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        return tag;
    }

    @Test
    void anAssetOfAKindWithNoRegistryOfItsOwnIsFoundByItsId() {
        CompoundTag tree = tree("patrol");
        CodeAssets.register(ESAssetKinds.STATE_TREE, "estest:code/patrol", tree);
        assertSame(tree, ESAssets.NONE.get(ESAssetKinds.STATE_TREE, "estest:code/patrol"));
        assertSame(tree, ESAssets.registeredAsset(ESAssetKinds.STATE_TREE, "estest:code/patrol"));
    }

    /** What a pick from the editor's registered folder stores resolves as the bare id does, on a side with no editor. */
    @Test
    void thePanelsSpellingResolvesToTheSameObject() {
        CompoundTag tree = tree("guard");
        CodeAssets.register(ESAssetKinds.STATE_TREE, ResourceLocation.parse("estest:code/guard"), tree);
        assertSame(tree, ESAssets.NONE.get(ESAssetKinds.STATE_TREE, RegistryRefs.pickerRef("estest:code/guard")));
    }

    /** One asset, one derived value: a pick from the panel does not compile a second copy of what the id names. */
    @Test
    void aValueDerivedFromARegisteredAssetIsMadeOnceForBothSpellings() {
        ESAssetKind<CompoundTag> base =
                ESAssetKind.builder("estest_code_base", CompoundTag.class).build();
        AtomicInteger made = new AtomicInteger();
        ESAssetKind<String> derived = ESAssetKind.builder("estest_code_derived", String.class)
                .derivedFrom(base, (ref, tag) -> {
                    made.incrementAndGet();
                    return tag.getString("name") + "!";
                })
                .build();
        CodeAssets.register(base, "estest:code/derived", tree("derived"));
        ESAssets assets = ESAssets.of();

        String byId = assets.get(derived, "estest:code/derived");
        assertEquals("derived!", byId);
        assertSame(byId, assets.get(derived, RegistryRefs.pickerRef("estest:code/derived")));
        assertEquals(1, made.get());
    }

    @Test
    void registeringTwiceKeepsTheFirst() {
        CompoundTag first = tree("first");
        assertSame(first, CodeAssets.register(ESAssetKinds.SENSE, "estest:code/twice", first));
        assertSame(first, CodeAssets.register(ESAssetKinds.SENSE, "estest:code/twice", tree("second")));
        assertSame(first, CodeAssets.get(ESAssetKinds.SENSE, "estest:code/twice"));
        assertEquals(
                1,
                CodeAssets.ids(ESAssetKinds.SENSE).stream()
                        .filter("estest:code/twice"::equals)
                        .count());
    }

    @Test
    void anUnregisteredIdIsGoneInBothSpellingsAndCanBeRegisteredAgain() {
        CodeAssets.register(ESAssetKinds.SENSE, "estest:code/gone", tree("first"));
        CodeAssets.unregister(ESAssetKinds.SENSE, "estest:code/gone");
        assertNull(CodeAssets.get(ESAssetKinds.SENSE, "estest:code/gone"));
        assertNull(CodeAssets.get(ESAssetKinds.SENSE, RegistryRefs.pickerRef("estest:code/gone")));
        assertTrue(!CodeAssets.ids(ESAssetKinds.SENSE).contains("estest:code/gone"));

        CompoundTag again = tree("again");
        assertSame(again, CodeAssets.register(ESAssetKinds.SENSE, "estest:code/gone", again));
        CodeAssets.unregister(ESAssetKinds.SENSE, "estest:code/never");
    }

    /** Listed in the order registered, and with what every other registered source lists for the kind. */
    @Test
    void theIdsAreListedForTheEditorsRegisteredFolder() {
        // a kind nothing else in the run lists: the registry outlives each test
        CodeAssets.register(ESAssetKinds.SCRIPT, "estest:code/a", tree("a"));
        CodeAssets.register(ESAssetKinds.SCRIPT, "estest:code/b", tree("b"));
        List<String> ids = CodeAssets.ids(ESAssetKinds.SCRIPT);
        assertTrue(ids.indexOf("estest:code/a") >= 0 && ids.indexOf("estest:code/a") < ids.indexOf("estest:code/b"));
        assertTrue(ESAssets.registeredRefs(ESAssetKinds.SCRIPT).containsAll(List.of("estest:code/a", "estest:code/b")));
        // the bare id only: the panel's spelling is a second way to name the same entry, not a second entry
        assertTrue(ESAssets.registeredRefs(ESAssetKinds.SCRIPT).stream().noneMatch(RegistryRefs::isPickerRef));
    }

    /** A real effect, so what refuses it is the kind, not the value. */
    @Test
    void aKindWithARegistryOfItsOwnIsRefused() {
        EffectDef effect =
                EffectDef.instant("estest:code/effect", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
        IllegalArgumentException refused = assertThrows(
                IllegalArgumentException.class,
                () -> CodeAssets.register(ESAssetKinds.EFFECT, "estest:code/effect", effect));
        assertTrue(refused.getMessage().contains("own registry"), refused.getMessage());
        assertNull(CodeAssets.get(ESAssetKinds.EFFECT, "estest:code/effect"));
    }

    @Test
    void anIdThatCouldNotBeToldApartFromAPathIsRefused() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CodeAssets.register(ESAssetKinds.SCRIPT, "file(estest)", tree("x")));
        assertThrows(IllegalArgumentException.class, () -> CodeAssets.register(ESAssetKinds.SCRIPT, "", tree("x")));
    }

    @Test
    void aValueOfAnotherClassIsRefused() {
        @SuppressWarnings({"unchecked", "rawtypes"})
        ESAssetKind<Object> script = (ESAssetKind) ESAssetKinds.SCRIPT;
        assertThrows(IllegalArgumentException.class, () -> CodeAssets.register(script, "estest:code/odd", "text"));
    }
}
