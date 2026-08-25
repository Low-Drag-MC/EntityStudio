package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * <b>What a kind of component is</b> — Unreal's Class Default Object, Unity's type plus its
 * attributes, in the one place both of them keep it.
 *
 * <p>A component type used to be a {@code String} and a {@code Supplier}, and everything else anyone
 * wanted to know about a kind of component had to live somewhere else and be keyed by that string
 * again: how it is drawn in one map, how it is advanced per frame in another, whether two of them
 * may sit on one object hard-coded into {@link ESObject}, what to call it in the Add Component menu
 * nowhere at all. Three registries and a hard-coded policy, all agreeing by convention.
 *
 * <p>They agree by construction now. A type is an object, it is registered once, and the things that
 * are true of every component of that kind are its fields.
 *
 * <h2>⚠️ {@link #localIndex()} is local and must stay local</h2>
 *
 * <p>The index exists so a client can find a drawer with an array subscript instead of hashing a
 * string once per component per frame. It is assigned by <b>registration order</b>, which is the same
 * on both sides today only because {@code ESCommonComponents} is one fixed sequence — an add-on
 * registering on one side and not the other would shift it.
 *
 * <p>So it may never be written down or sent. The two places that identify a component across that
 * boundary both use {@link #id()} and must keep doing so: {@code ESEntityRuntime.rebuildSlots}
 * (whose shape hash has to mean the same thing on both ends) and {@code ESStateSync} (which writes
 * the id beside every saved slot). Both say so in their own javadoc.
 */
public final class ESComponentType {

    /** Categories the Add Component menu groups by. Lang keys, not an enum — add-ons need their own. */
    public static final String STRUCTURE = "es.category.structure";
    public static final String RENDERING = "es.category.rendering";
    public static final String ANIMATION = "es.category.animation";
    public static final String MOVEMENT = "es.category.movement";
    public static final String CONTROL = "es.category.control";

    private final String id;
    @Nullable
    private final Supplier<ESComponent> factory;
    private String displayName;
    private String category = STRUCTURE;
    private boolean allowsMultiple;
    private int index = -1;

    private ESComponentType(String id, @Nullable Supplier<ESComponent> factory) {
        this.id = id;
        this.factory = factory;
        this.displayName = id;   // the ids are already lang keys for the types that have one
    }

    /**
     * Declares a type. Chain the setters, then hand it to {@link ESComponents#register}.
     *
     * <p>Defaults are today's behaviour exactly: unique per object, category "structure", and the id
     * as the label — so a type that declares nothing behaves as it always did.
     */
    public static ESComponentType of(String id, Supplier<? extends ESComponent> factory) {
        @SuppressWarnings("unchecked")
        Supplier<ESComponent> widened = (Supplier<ESComponent>) factory;
        return new ESComponentType(id, widened);
    }

    /**
     * A type nothing registered — what {@link ESComponents#of} answers for an id it does not know.
     *
     * <p>An ordinary case rather than an error: every test that builds a component class inline has
     * one, and so does {@link UnknownComponent}, which stands in for a type this installation has no
     * class for. It answers the defaults and has no index, so nothing draws it and nothing advances
     * it — which is what "we do not know what this is" should mean.
     */
    static ESComponentType unregistered(String id) {
        return new ESComponentType(id, null);
    }

    // ---- declaration ----

    /** The label in the Add Component menu — a lang key. Defaults to the id. */
    public ESComponentType displayName(String key) {
        this.displayName = key;
        return this;
    }

    public ESComponentType category(String key) {
        this.category = key;
        return this;
    }

    /**
     * Lets one object carry several of these — Unity's default, which we invert.
     *
     * <p>Ours defaults to unique because that is what {@link ESObject#addComponent} has always
     * enforced for everybody. The difference is that it is now a property of the kind of component
     * rather than a rule written into the tree, so a type that genuinely wants several can say so
     * instead of the framework deciding for it.
     */
    public ESComponentType allowMultiple() {
        this.allowsMultiple = true;
        return this;
    }

    // ---- what it is ----

    /** The stable identity: the NBT key, the wire key, and the lang key. */
    public String id() {
        return id;
    }

    /**
     * Registration order, or -1 for a type nothing registered.
     *
     * <p>⚠️ <b>Named for the trap.</b> It is a slot in a local side table and nothing else — put it
     * on the wire or in a save and two installations that registered in different orders will decode
     * one component's bytes into another's. It is called {@code localIndex} rather than {@code index}
     * so that a line like {@code hash = hash * 31 + type.localIndex()} reads wrong where it is
     * written, because <b>nothing else will tell you</b>: the multi-client suite was run against
     * exactly that mutation on 2026-08-25 and <b>passed</b> — both sides register through one fixed
     * sequence, so today the indices happen to agree. The protection here is the name and the
     * discipline, not a test, and pretending otherwise would be worse than having neither.
     */
    public int localIndex() {
        return index;
    }

    public String displayName() {
        return displayName;
    }

    public String category() {
        return category;
    }

    public boolean allowsMultiple() {
        return allowsMultiple;
    }

    /**
     * Whether {@code other} says the same things about a kind of component as this does.
     *
     * <p>Only the <b>declarations</b> — not the factory, which is a fresh lambda every time somebody
     * writes {@code Foo::new} and would make every re-registration look like a conflict.
     */
    boolean declaresTheSameAs(ESComponentType other) {
        return allowsMultiple == other.allowsMultiple
                && displayName.equals(other.displayName)
                && category.equals(other.category);
    }

    /** Whether anything registered this type — false for {@link #unregistered}. */
    public boolean isRegistered() {
        return index >= 0;
    }

    @Nullable
    ESComponent create() {
        return factory == null ? null : factory.get();
    }

    /** Called once, by {@link ESComponents#register}. */
    void assignIndex(int index) {
        this.index = index;
    }

    @Override
    public String toString() {
        return "ESComponentType(" + id + (index < 0 ? ", unregistered)" : ", #" + index + ")");
    }
}
