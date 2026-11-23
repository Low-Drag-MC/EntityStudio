package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * What every kind's registry class keeps ({@link AssetRegistry}), on kinds of its own so nothing else in the run lists
 * what it registers. With no library at all ({@link ESAssets#NONE}): a dedicated server's case.
 */
class AssetRegistryTest {

    private static CompoundTag tree(String name) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        return tag;
    }

    private static ESAssetKind<CompoundTag> kind(String id) {
        return ESAssetKind.builder("estest_registry_" + id, CompoundTag.class).build();
    }

    @Test
    void aRegisteredValueIsFoundByEveryLibraryInBothSpellings() {
        ESAssetKind<CompoundTag> kind = kind("found");
        AssetRegistry<CompoundTag> registry = AssetRegistry.of(kind);
        CompoundTag tree = tree("patrol");
        registry.register("estest:patrol", tree);

        assertSame(tree, ESAssets.NONE.get(kind, "estest:patrol"));
        assertSame(tree, ESAssets.NONE.get(kind, RegistryRefs.pickerRef("estest:patrol")));
        assertSame(tree, ESAssets.registeredAsset(kind, "estest:patrol"));
    }

    @Test
    void registeringTwiceKeepsTheFirst() {
        AssetRegistry<CompoundTag> registry = AssetRegistry.of(kind("twice"));
        CompoundTag first = tree("first");
        assertSame(first, registry.register("estest:twice", first));
        assertSame(first, registry.register("estest:twice", tree("second")));
        assertEquals(List.of("estest:twice"), registry.ids());
    }

    /** Listed in the order registered, bare ids only: the picker's spelling is a second name, not a second entry. */
    @Test
    void theIdsAreListedInOrderForTheEditorsRegisteredFolder() {
        ESAssetKind<CompoundTag> kind = kind("listed");
        AssetRegistry<CompoundTag> registry = AssetRegistry.of(kind);
        registry.register("estest:a", tree("a"));
        registry.register("estest:b", tree("b"));

        assertEquals(List.of("estest:a", "estest:b"), registry.ids());
        assertEquals(List.of("estest:a", "estest:b"), ESAssets.registeredRefs(kind));
    }

    @Test
    void anUnregisteredIdIsGoneInBothSpellingsAndCanBeRegisteredAgain() {
        ESAssetKind<CompoundTag> kind = kind("gone");
        AssetRegistry<CompoundTag> registry = AssetRegistry.of(kind);
        registry.register("estest:gone", tree("first"));
        registry.unregister("estest:gone");

        assertNull(ESAssets.NONE.get(kind, "estest:gone"));
        assertNull(registry.get(RegistryRefs.pickerRef("estest:gone")));
        assertFalse(ESAssets.registeredRefs(kind).contains("estest:gone"));

        CompoundTag again = tree("again");
        assertSame(again, registry.register("estest:gone", again));
        registry.unregister("estest:never");
        registry.unregister(null);
    }

    /** Code standing where an asset would is listed for the editor, and found only through its own registry. */
    @Test
    void aListingRegistryHandsNothingOverAsTheKind() {
        ESAssetKind<CompoundTag> kind = kind("listing");
        AssetRegistry<Runnable> registry = AssetRegistry.listing(kind);
        Runnable code = () -> {};
        registry.register("estest:code", code);

        assertTrue(ESAssets.registeredRefs(kind).contains("estest:code"));
        assertNull(ESAssets.NONE.get(kind, "estest:code"));
        assertSame(code, registry.get(RegistryRefs.pickerRef("estest:code")));
    }

    /** One asset, one derived value: a pick from the panel does not compile a second copy of what the id names. */
    @Test
    void aValueDerivedFromARegisteredAssetIsMadeOnceForBothSpellings() {
        ESAssetKind<CompoundTag> base = kind("base");
        AtomicInteger made = new AtomicInteger();
        ESAssetKind<String> derived = ESAssetKind.builder("estest_registry_derived", String.class)
                .derivedFrom(base, (ref, tag) -> {
                    made.incrementAndGet();
                    return tag.getString("name") + "!";
                })
                .build();
        AssetRegistry.of(base).register("estest:derived", tree("derived"));
        ESAssets assets = ESAssets.of();

        String byId = assets.get(derived, "estest:derived");
        assertEquals("derived!", byId);
        assertSame(byId, assets.get(derived, RegistryRefs.pickerRef("estest:derived")));
        assertEquals(1, made.get());
    }

    @Test
    void anIdThatCouldNotBeToldApartFromAFileReferenceIsRefused() {
        AssetRegistry<CompoundTag> registry = AssetRegistry.of(kind("refused"));
        assertThrows(IllegalArgumentException.class, () -> registry.register("file(estest)", tree("x")));
        assertThrows(IllegalArgumentException.class, () -> registry.register("", tree("x")));
        assertThrows(IllegalArgumentException.class, () -> registry.register("estest:nothing", null));
    }
}
