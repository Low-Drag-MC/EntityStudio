package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.EsEnglish;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * A kind of component is an object, and the things that are true of every component of that kind are
 * its fields.
 *
 * <p>They were once spread over four places agreeing by convention (the factory here, two client-side maps keyed by the
 * same string, "one per object" in {@link ESObject}), and a mistyped string in one map was a component silently never
 * drawn.
 *
 * <p>The registry is process-wide and every test in this run shares it, so nothing here asserts an absolute index;
 * what matters is that an index is stable, distinct, and never mistaken for the id.
 */
class ESComponentTypeTest {

    static final class Probe extends ESComponent {
        @Override
        public String type() {
            return "es_test_probe";
        }
    }

    /** Several to an object, the default; {@link Pair} is the same class under a second id. */
    static final class Twin extends ESComponent {
        @Override
        public String type() {
            return "es_test_twin";
        }
    }

    /**
     * A second id for the same class, so no two tests declare one id differently. Registering keeps the first type for
     * an id, so two tests declaring one id differently fight over JUnit's order, which is deterministic but arbitrary
     * and so passes; {@code ESComponents.register} warns about it.
     */
    static final class Pair extends ESComponent {
        @Override
        public String type() {
            return "es_test_pair";
        }
    }

    // ---- registration ----

    @Test
    void registeringGivesATypeAnIndexAndKeepsIt() {
        ESComponentType first = ESComponents.register(ESComponentType.of("es_test_probe", Probe::new));
        assertTrue(first.isRegistered());
        assertTrue(first.localIndex() >= 0);

        ESComponentType again = ESComponents.register(ESComponentType.of("es_test_probe", Probe::new));

        assertSame(
                first,
                again,
                "re-registering keeps the first, so the index cannot shift under a "
                        + "side table that was built against it");
        assertEquals(first.localIndex(), again.localIndex());
        assertSame(first, ESComponents.of("es_test_probe"));
    }

    /**
     * An id nobody registered is an ordinary case, not an error: every test that declares a component class inline has
     * one, and so does {@link UnknownComponent}. It must answer questions about itself rather than force a null check
     * at every call site, and answer the same object each time, because components cache what they are given.
     */
    @Test
    void anUnregisteredIdStillHasAType() {
        ESComponentType type = ESComponents.of("es_test_nobody_registered_this");

        assertFalse(type.isRegistered());
        assertEquals(-1, type.localIndex(), "no index, so nothing draws it and nothing advances it");
        assertSame(type, ESComponents.of("es_test_nobody_registered_this"), "the same one every time");
        assertNull(ESComponents.create("es_test_nobody_registered_this"));
    }

    /**
     * A second, differently-declared registration is ignored, and warned about. Keeping the first is right: an index
     * that moved would move under every side table built against it. Silently, somebody could add a declaration and
     * watch it do nothing (see {@link Pair}).
     */
    @Test
    void aSecondDifferentDeclarationIsIgnoredRatherThanMerged() {
        ESComponentType first = ESComponents.register(ESComponentType.of("es_test_conflict", Probe::new));
        ESComponentType second = ESComponents.register(
                ESComponentType.of("es_test_conflict", Probe::new).disallowMultiple());

        assertSame(first, second, "the first declaration is the one that stands");
        assertTrue(second.allowsMultiple(), "and the second one did not quietly take effect");
    }

    @Test
    void twoKindsGetTwoIndices() {
        ESComponentType a = ESComponents.register(ESComponentType.of("es_test_probe", Probe::new));
        ESComponentType b = ESComponents.register(ESComponentType.of("es_test_pair", Pair::new));

        assertNotSame(a, b);
        assertTrue(a.localIndex() != b.localIndex(), "an index is a slot in a side table, not a label");
    }

    /**
     * The index is local; the id is the identity. The index follows registration order, the same on both sides only
     * because one fixed sequence registers everything. Anything that must mean the same across that boundary (the
     * replication shape hash, the type written beside every saved slot) uses the id; "just use the index, it is
     * faster" would be a mistake.
     */
    @Test
    void theIdIsWhatTravelsAndTheIndexIsNot() {
        ESComponentType type = ESComponents.register(ESComponentType.of("es_test_probe", Probe::new));
        Probe component = new Probe();

        assertEquals("es_test_probe", type.id());
        assertEquals(type.id(), component.type(), "what a component reports IS the registry key");
        assertSame(type, component.componentType());
    }

    @Test
    void aComponentResolvesItsKindOnceAndKeepsIt() {
        ESComponents.register(ESComponentType.of("es_test_probe", Probe::new));
        Probe component = new Probe();

        // Not assertSame on two calls: ESComponents.of interns both answers (TYPES.get and
        // UNREGISTERED.computeIfAbsent), so identity holds with the component's own cache deleted. The cache is there
        // so the registry is not asked on every draw of every component.
        assertSame(
                ESComponents.of("es_test_probe"),
                component.componentType(),
                "the component answers with the registered type, not a stand-in");
    }

    /**
     * An unregistered answer is not cached, because it is not settled. A component built before its own type was
     * declared would otherwise answer "unknown" for life: no index, so never drawn or animated, and the defaults
     * instead of what its type declares. Every one of those failures is silent. Production registers everything at
     * start-up, so this is a latent trap rather than a live bug: cheap to close, expensive to find.
     */
    @Test
    void aTypeRegisteredAfterTheComponentWasBuiltIsStillPickedUp() {
        Unsettled component = new Unsettled();
        assertFalse(component.componentType().isRegistered(), "nothing has declared it yet");

        ESComponentType registered = ESComponents.register(
                ESComponentType.of(Unsettled.TYPE, Unsettled::new).category(ESComponentType.CONTROL));

        assertSame(
                registered,
                component.componentType(),
                "the component picks up the real type rather than keeping the stand-in");
        assertTrue(component.componentType().isRegistered());
        assertEquals(
                ESComponentType.CONTROL, component.componentType().category(), "and gets what it actually declares");
    }

    /** Its id is registered by exactly one test, so "before it was declared" is reachable. */
    static final class Unsettled extends ESComponent {
        static final String TYPE = "es_test_unsettled";

        @Override
        public String type() {
            return TYPE;
        }
    }

    // ---- how many may share an object ----

    /** Declared {@code disallowMultiple}, by every test that registers it. */
    static final class Single extends ESComponent {
        @Override
        public String type() {
            return "es_test_single";
        }
    }

    @Test
    void aKindThatDisallowsSeveralGetsOne() {
        ESComponents.register(ESComponentType.of("es_test_single", Single::new).disallowMultiple());
        ESObject object = new ESObject("o");
        Single first = object.addComponent(new Single());
        Single second = object.addComponent(new Single());

        assertEquals(1, object.components().size());
        assertSame(first, object.getComponent(Single.class));
        assertFalse(object.components().contains(second), "refused, and handed back unattached");
    }

    /**
     * A refused add does not report a change. {@link ESObject#structureEpoch()} is what every cache over a tree
     * rebuilds against (the ticking list, the replication slots); bumped before the refusals, an add that changed
     * nothing made both rebuild.
     */
    @Test
    void aRefusedAddDoesNotClaimTheShapeChanged() {
        ESComponents.register(ESComponentType.of("es_test_single", Single::new).disallowMultiple());
        ESObject object = new ESObject("o");
        object.addComponent(new Single());
        int settled = object.structureEpoch();

        object.addComponent(new Single());

        assertEquals(settled, object.structureEpoch(), "nothing was added, so nothing changed");
    }

    /** The same for a removal of something that was never there. */
    @Test
    void removingSomethingThatWasNotThereDoesNotClaimTheShapeChanged() {
        ESObject object = new ESObject("o");
        int settled = object.structureEpoch();

        object.removeComponent(new Probe());

        assertEquals(settled, object.structureEpoch());
    }

    /**
     * A kind that says nothing gets several: Unity's convention, where {@code [DisallowMultipleComponent]} is the
     * opt-in ({@link ESComponentType#disallowMultiple()}).
     */
    @Test
    void aKindThatSaysNothingGetsSeveral() {
        ESComponents.register(ESComponentType.of("es_test_twin", Twin::new));
        ESObject object = new ESObject("o");

        Twin first = object.addComponent(new Twin());
        Twin second = object.addComponent(new Twin());

        assertEquals(2, object.components().size());
        assertSame(first, object.getComponent(Twin.class), "the first is still what a singular ask gets");
        assertTrue(object.components().contains(second));
    }

    @Test
    void bothOfThemTickAndBothOfThemAreFound() {
        ESComponents.register(ESComponentType.of("es_test_twin", Twin::new));
        ESObject object = new ESObject("o");
        object.addComponent(new Twin());
        object.addComponent(new Twin());

        var found = object.getComponentsInChildren(Twin.class, new ArrayList<Twin>());

        assertEquals(2, found.size(), "the plural search sees both, or allowing two would be a lie");
    }

    // ---- label ----

    /** A mod's kind with no language entry reads as its id's path in words, not as the id. */
    @Test
    void aKindNoLanguageFileNamesIsLabelledByItsIdInWords() {
        EsEnglish.speak();
        try {
            assertEquals(
                    "My Turret",
                    ESComponentType.of("mymod:my_turret", Probe::new).label().getString());
            assertEquals(
                    "My Turret",
                    ESComponentType.of("mymod:my_turret", Probe::new)
                            .displayName("mymod.component.my_turret")
                            .label()
                            .getString(),
                    "a key with no entry falls back the same way");
            assertEquals(
                    "Motion Warping",
                    ESComponents.of("motion_warping").label().getString(),
                    "one the language file names reads as it says");
        } finally {
            EsEnglish.restore();
        }
    }

    // ---- companions ----

    /** Almost every type has none, and that is the answer a caller has to be able to take. */
    @Test
    void aTypeThatSaysNothingBringsNothing() {
        assertTrue(ESComponentType.of("es_test_probe", Probe::new).companions().isEmpty());
        assertTrue(ESComponents.of("es_test_nobody_declared_companions")
                .companions()
                .isEmpty());
    }

    @Test
    void aTypeCanNameWhatItCannotWorkWithout() {
        ESComponentType type =
                ESComponentType.of("es_test_probe", Probe::new).companions("es_test_twin", "es_test_pair");

        assertEquals(
                List.of("es_test_twin", "es_test_pair"),
                type.companions(),
                "in the order declared: the first one added is the first one an author sees");
    }

    /**
     * A declaration left out of {@code declaresTheSameAs} is a setting that silently does nothing. Registering keeps
     * the first type for an id and warns when a later one differs; a field the comparison ignores can be set on a
     * second registration and discarded with no warning. It can only be caught one field at a time.
     */
    @Test
    void twoDeclarationsThatDifferOnlyInCompanionsAreNotTheSame() {
        ESComponentType plain = ESComponentType.of("es_test_probe", Probe::new);
        ESComponentType withCompanion =
                ESComponentType.of("es_test_probe", Probe::new).companions("es_test_twin");

        assertFalse(
                plain.declaresTheSameAs(withCompanion),
                "or a second registration could add a companion and have it quietly dropped");
        assertTrue(plain.declaresTheSameAs(ESComponentType.of("es_test_probe", Probe::new)));
    }

    /** The same guard for the side declaration — the one an FX player carries. */
    @Test
    void twoDeclarationsThatDifferOnlyInClientOnlyAreNotTheSame() {
        ESComponentType plain = ESComponentType.of("es_test_probe", Probe::new);
        ESComponentType clientOnly =
                ESComponentType.of("es_test_probe", Probe::new).clientOnly();

        assertFalse(plain.isClientOnly());
        assertTrue(clientOnly.isClientOnly());
        assertFalse(
                plain.declaresTheSameAs(clientOnly),
                "or a second registration could declare a kind client-only and have it quietly dropped");
    }

    // ---- what stands in for a kind this installation has no class for ----

    /**
     * A copy keeps an unknown kind as a load does. A copy that asked the registry for a fresh instance and, getting
     * none, dropped the component made a template that kept a stand-in hand out instances without it; a server
     * instantiating a prefab with a client-only component on it is that path.
     */
    @Test
    void aDeepCopyKeepsAnUnknownComponentAndItsBytes() {
        ESObject object = new ESObject("o");
        UnknownComponent unknown = new UnknownComponent("es_test_nobody_registered_this");
        CompoundTag payload = new CompoundTag();
        payload.putString("note", "keep me");
        unknown.deserialize(payload);
        object.addComponent(unknown);

        ESObject copy = object.copy();

        assertEquals(1, copy.components().size(), "kept, not dropped");
        assertTrue(copy.components().get(0) instanceof UnknownComponent);
        assertEquals("es_test_nobody_registered_this", copy.components().get(0).type());
        assertEquals("keep me", copy.components().get(0).serialize().getString("note"));
    }

    /**
     * The one that ships: a player input component cannot bind a key on its own. It runs a script when an input
     * action fires; which key produces an action is an {@code input_context}, deliberately a separate component (the
     * split Unreal makes between the pawn that binds actions and the controller that owns the mapping contexts).
     * Without the companion, adding it and assigning a script binds nothing and says nothing about why.
     */
    @Test
    void thePlayerInputComponentBringsAnInputContextAndAController() {
        ESCommonComponents.register();

        // Both, and neither is optional for a prefab that walks: on its own this component binds no key (the context
        // says which keys exist) and holds no camera (the controller turns it), the two things an author most
        // reasonably assumes "Player Input" already does.
        assertEquals(
                List.of("input_context", "controller"),
                ESComponents.of("player_input").companions());
    }
}
