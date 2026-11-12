package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * A kind of component is an object, and the things that are true of every component of that kind are
 * its fields.
 *
 * <p>They used to be spread over four places that agreed by convention: this registry held the
 * factory, two client-side maps held the drawer and the animator keyed by the same string, and
 * "one per object" was written into {@link ESObject} for everybody. Nothing checked that the four
 * agreed, and the failure when they did not was silent — a mistyped string in one map is a component
 * that is simply never drawn.
 *
 * <p>⚠️ The registry is process-wide and every test in this run shares it, so nothing here asserts an
 * <b>absolute</b> index. What matters is that an index is stable, distinct, and never mistaken for
 * the id.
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
     * A second id for the same class, so no two tests declare one id differently.
     *
     * <p>⚠️ They did, and it is worth saying why rather than just fixing it: registering keeps the
     * <b>first</b> type for an id, so a test that declared {@code es_test_twin} plainly and a test
     * that declared it {@code allowMultiple} were fighting over which ran first — and JUnit's order
     * is deterministic but arbitrary, so it passed. {@code ESComponents.register} now warns about
     * exactly this, which is what found it.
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
     * An id nobody registered is an ordinary case, not an error.
     *
     * <p>Every test that declares a component class inline has one, and so does
     * {@link UnknownComponent}, which stands in for a class this installation does not have. It must
     * answer questions about itself rather than force a null check at every call site — and it must
     * answer the <i>same object</i> each time, because components cache what they are given.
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
     * <b>A second, differently-declared registration is ignored — and now says so.</b>
     *
     * <p>Keeping the first is right: an index that moved would move under every side table already
     * built against it. What was wrong is that it happened <i>silently</i>, so somebody could add a
     * declaration and watch it do nothing.
     *
     * <p>This project wrote that bug into its own tests within an hour of the feature landing — two
     * of them declared one id {@code allowMultiple} and a third declared the same id plainly, and
     * which won came down to the order JUnit happened to pick. Hence the warning, and hence this.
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
     * ⚠️ <b>The index is local; the id is the identity.</b>
     *
     * <p>The index is assigned by registration order, which is the same on both sides only because
     * one fixed sequence registers everything. Anything that has to mean the same thing across that
     * boundary — the replication shape hash, the type written beside every saved slot — uses the id,
     * and this is here so that "just use the index, it is faster" reads as the mistake it would be.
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

        // ⚠️ Not assertSame on two calls: ESComponents.of interns BOTH answers (TYPES.get, and
        // UNREGISTERED.computeIfAbsent), so identity holds with the component's own cache deleted.
        // What the cache is for is not asking the registry on every draw of every component.
        assertSame(
                ESComponents.of("es_test_probe"),
                component.componentType(),
                "the component answers with the registered type, not a stand-in");
    }

    /**
     * ⚠️ <b>An unregistered answer is not cached, because it is not settled.</b>
     *
     * <p>A component built before its own type was declared would otherwise keep answering "unknown"
     * for the rest of its life: no index, so it is never drawn and never animated; {@code ticks=true}
     * and {@code allowsMultiple=false}, which are the wrong answers to two questions the tree asks.
     * Every one of those failures is silent — the component is there, it is switched on, and nothing
     * happens.
     *
     * <p>Production registers everything at start-up, so this is a latent trap rather than a live
     * bug. It is a cheap one to close and an expensive one to find.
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
     * <b>A refused add does not report a change.</b>
     *
     * <p>{@link ESObject#structureEpoch()} is what every cache over a tree rebuilds against — the
     * ticking list and the replication slots — and it used to be bumped before the refusals rather
     * than after, so an add that changed nothing made both of them rebuild. Harmless per call and
     * exactly wrong as a statement: "the shape changed" was being said about a shape that did not.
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
     * <b>A kind that says nothing gets several</b> — Unity's convention, where
     * {@code [DisallowMultipleComponent]} is the opt-in ({@link ESComponentType#disallowMultiple()}).
     * It used to be one of each, written into {@code ESObject.addComponent} for every kind there will
     * ever be.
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
     * ⚠️ <b>A declaration left out of {@code declaresTheSameAs} is a setting that silently does
     * nothing.</b>
     *
     * <p>Registering keeps the <b>first</b> type for an id and warns when a later one declares
     * something different. A field the comparison does not look at is a field somebody can set on a
     * second registration, watch be discarded, and get no warning about — which is the exact failure
     * that check exists for, and it can only be caught one field at a time.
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
     * <b>A copy keeps an unknown kind as a load does.</b>
     *
     * <p>A copy used to ask the registry for a fresh instance and, getting none, drop the
     * component — so a prefab template that had faithfully kept a stand-in handed out instances
     * without it. A server instantiating a prefab with a client-only component on it is exactly
     * that path.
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
     * The one that ships: a player input component cannot bind a key on its own.
     *
     * <p>It runs a script when an input action fires; which key produces an action is an
     * {@code input_context}, deliberately a separate component — the split Unreal makes between the
     * pawn that binds actions and the controller that owns the mapping contexts. Without the
     * companion, adding the first one and assigning a script binds nothing at all and says nothing
     * about why.
     */
    @Test
    void thePlayerInputComponentBringsAnInputContextAndAController() {
        ESCommonComponents.register();

        // ⚠️ Both, and neither is optional for a prefab that is supposed to walk. On its own this
        // component binds no key (the context is what says which keys exist) and holds no camera
        // (the controller is what turns it) — the two things an author most reasonably assumes
        // "Player Input" already does.
        assertEquals(
                List.of("input_context", "controller"),
                ESComponents.of("player_input").companions());
    }
}
