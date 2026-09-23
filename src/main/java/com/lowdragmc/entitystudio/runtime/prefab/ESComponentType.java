package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

import java.util.List;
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
 * <p>Where a kind sits in each of the two update passes belongs here ({@link #tickOrder(int)},
 * {@link #frameOrder(int)}), and so does whether it does frame work for something off screen
 * ({@link FrameVisibility}) — Unreal declares all three on the Class Default Object.
 *
 * <p>⚠️ <b>Whether it takes part at all does NOT belong here</b>, and used to. It is derived from the
 * class, because a declaration can disagree with the class and this one silently did nothing when it
 * was wrong — see {@code ESComponent.participatesInTick()}.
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
    public static final String RENDERING = "es.category.rendering";
    public static final String ANIMATION = "es.category.animation";
    public static final String MOVEMENT = "es.category.movement";
    public static final String CONTROL = "es.category.control";
    /**
     * Query volumes. <b>Not movement</b>, and its own category for that reason: the one box that
     * moves a body is {@code body_shape} and lives under Movement, while everything a collider does
     * is answer questions (doc 28 §2).
     */
    public static final String COLLISION = "es.category.collision";
    /**
     * The gameplay layer — the ability system component and what will sit beside it. Its own
     * category because it is neither control (who steers) nor animation (what it looks like): it
     * is what the body <i>is</i> and <i>can do</i>, which every other category asks it about.
     */
    public static final String GAMEPLAY = "es.category.gameplay";
    /**
     * Where a kind that names no category is listed — Unity's Miscellaneous. It used to be
     * "Structure", which was the nested prefab component's category and a fallback by accident;
     * that component is gone (doc 42 §7.2), and a folder called Structure holding whatever an add-on
     * forgot to categorise said something untrue about all of it.
     */
    public static final String MISCELLANEOUS = "es.category.miscellaneous";

    /**
     * Where a kind of component sits in a tick, lower first — Unreal's {@code ETickingGroup} with the
     * dependency graph left out.
     *
     * <p>Unreal has four named groups <i>and</i> {@code AddPrerequisite} for arbitrary edges between
     * individual tick functions. We have one integer, on purpose: the only real ordering constraint
     * this project has is "whatever reads the movement runs after it decided", and an integer says
     * that without a graph to build, cycle-check and explain.
     *
     * <p>The gaps are for add-ons. Numbers rather than an enum for the same reason the categories are
     * lang keys: somebody else's component has to be able to sit between two of ours.
     */
    public static final class TickOrder {
        /** Movement, which almost everything else is downstream of. */
        public static final int MOVEMENT = -100;
        /** Where a kind that says nothing lands. */
        public static final int DEFAULT = 0;
        /** Anything that reads the result: blueprints, and whatever a pose feeds. */
        public static final int ANIMATION = 100;
        /**
         * Query volumes, which follow a bone and therefore run after the pose that moved it.
         *
         * <p>⚠️ After {@link #ANIMATION} rather than beside it, and the difference is a whole tick:
         * a collider that read the pose before it was evaluated would be a hurt box permanently one
         * tick behind the thing it belongs to — which nobody would see standing still and everybody
         * would feel in a fight.
         */
        public static final int COLLISION = 200;

        private TickOrder() {
        }
    }

    /**
     * <b>Whether a kind of component does its frame work for something nobody is looking at</b> —
     * Unreal's {@code EVisibilityBasedAnimTickOption} ({@code SkinnedMeshComponent.h:96}), which has
     * five values for the same question and the same default.
     *
     * <p>It is a declaration here because it used to be a <i>side effect</i>: pose evaluation was
     * called from inside the renderer, so "off screen means frozen playhead" was true because of where
     * the call happened to sit, and nothing said so. Moving the frame update onto its own driver would
     * have quietly made every off-screen entity evaluate — 1726 of them cost 5.98 ms of the 6.17 ms
     * frame — so the saving had to become something a kind of component declares.
     *
     * <p><b>Still two values rather than Unreal's five, montages and all.</b> Unreal's extra values
     * exist because a mesh nothing has drawn recently must keep advancing its montages; ours does
     * that without a third value here, because the component that owns them notices for itself —
     * {@code AnimationBlueprintComponent.tickMontages} reads the same "drawn recently" window and
     * advances the montages on the tick when no frame is coming. It is an enum so that a value
     * which genuinely needs its own shape can still be added without changing anything that reads
     * this one.
     */
    public enum FrameVisibility {
        /** Skip the frame update while nothing has drawn the owner recently. The default. */
        WHEN_DRAWN,
        /** Run every frame regardless — for work whose result is not what is on screen. */
        ALWAYS
    }

    private final String id;
    @Nullable
    private final Supplier<ESComponent> factory;
    private String displayName;
    private String category = MISCELLANEOUS;
    private boolean allowsMultiple;
    private boolean clientOnly;
    private List<String> companions = List.of();
    private List<Preset> presets = List.of();
    private int tickOrder = TickOrder.DEFAULT;
    private int frameOrder = TickOrder.DEFAULT;
    private FrameVisibility frameVisibility = FrameVisibility.WHEN_DRAWN;
    private int index = -1;

    private ESComponentType(String id, @Nullable Supplier<ESComponent> factory) {
        this.id = id;
        this.factory = factory;
        this.displayName = id;   // the ids are already lang keys for the types that have one
    }

    /**
     * Declares a type. Chain the setters, then hand it to {@link ESComponents#register}.
     *
     * <p>Defaults are what a type that declares nothing gets: unique per object, listed under
     * {@link #MISCELLANEOUS}, and the id as the label.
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
     * class for. It answers the defaults and has no index, so nothing draws it — which is what "we do
     * not know what this is" should mean.
     *
     * <p>⚠️ <b>Whether it updates is not one of the things it answers</b>, and that used to be the
     * awkward case: taking part was declared on the type, so an unregistered type had to default to
     * "yes, ticks" or every component a test built inline would silently never run. Taking part is
     * read off the class now, so registered and unregistered are the same rule and this has nothing
     * to say about it.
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

    /**
     * A kind that exists on the side that draws and nowhere else — an FX player, a component that
     * owns a particle runtime. <b>A server tree never carries one</b>: it gets an
     * {@link UnknownComponent} standing in with the data intact, exactly what a dedicated server
     * (which never registers the type) gets.
     *
     * <p>⚠️ Registering such a type from client setup alone is <i>not</i> enough to keep it off the
     * server, and that is why this flag exists. The registry is process-wide, and a single-player
     * game runs its server in the same process: the integrated server loaded a prefab, found the
     * client's type in the registry, built the real component on the <b>server thread</b> and
     * enabled it — which asked Photon for an FX, which compiled shaders from the wrong thread and
     * left every Photon material broken for the rest of the session. The side is the tree's, not
     * the process's; see {@code PrefabInstance}.
     */
    public ESComponentType clientOnly() {
        this.clientOnly = true;
        return this;
    }

    /**
     * Types that are brought along when this one is added — Unity's {@code [RequireComponent]}.
     *
     * <p>⚠️ <b>What this is for is a component that cannot do its job alone and cannot say so.</b>
     * {@code player_input} runs a script when an input action fires; which keys produce an action is
     * an {@code input_context}, deliberately a separate component. Without this, adding the first one
     * and assigning a script binds <b>no key at all</b> — the actions the script names are never
     * evaluated, nothing fires, the graph never runs, and there is nothing on screen to say a second
     * component is missing. That was reported as "what use is player input".
     *
     * <p><b>Brought along, not welded on.</b> Unity's version also refuses to remove the companion;
     * this does not, because "my controls come from the vehicle I am riding" is a real prefab and
     * deleting the row is how an author says it. What is bought here is a working default, not a
     * constraint.
     *
     * <p>Ignored for a companion the object already carries, so adding a second producer to a prefab
     * that already declares a context does not declare it twice.
     */
    public ESComponentType companions(String... typeIds) {
        this.companions = List.of(typeIds);
        return this;
    }

    /** See {@link #companions(String...)}. Empty for almost every type. */
    public List<String> companions() {
        return companions;
    }

    /**
     * One way of adding this kind that the Add Component menu offers by name — Unreal's
     * {@code Box Collision} / {@code Sphere Collision}, which are one component class started three
     * ways. The component is the same kind whichever way it was added; only its starting values differ.
     *
     * @param id          addresses the row, unique within the kind
     * @param displayName a lang key
     * @param factory     makes the component as this way starts it
     */
    public record Preset(String id, String displayName, Supplier<? extends ESComponent> factory) {
    }

    /**
     * The ways this kind is offered in the Add Component menu. A kind with presets is shown as a
     * folder of them instead of a single row — the collider's Hurt Box / Shield / Attack Volume /
     * Trigger (doc 41 §4.2), whose defaults Unreal takes from the component class and we, having one
     * class, take from the way it was added.
     */
    public ESComponentType presets(Preset... presets) {
        this.presets = List.of(presets);
        return this;
    }

    /** See {@link #presets(Preset...)}. Empty for almost every type. */
    public List<Preset> presets() {
        return presets;
    }

    /**
     * Where this kind sits in the tick, lower first — see {@link TickOrder}.
     *
     * <p>The order spans <b>every mount on an entity</b>, not one tree. That is the whole reason the
     * ticking list is flat: a boss and its wings are two prefabs, the wings' blueprint reads the
     * boss's mover, and no traversal of either tree can put those two in the right order — whichever
     * prefab was attached first would win.
     */
    public ESComponentType tickOrder(int order) {
        this.tickOrder = order;
        return this;
    }

    /** Where this kind sits in the <b>frame</b> update, lower first. The same idea, the other clock. */
    public ESComponentType frameOrder(int order) {
        this.frameOrder = order;
        return this;
    }

    /** See {@link FrameVisibility}. Defaults to {@link FrameVisibility#WHEN_DRAWN}. */
    public ESComponentType frameVisibility(FrameVisibility visibility) {
        this.frameVisibility = visibility;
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

    /** Whether a server tree replaces this kind with an {@link UnknownComponent} — see {@link #clientOnly()}. */
    public boolean isClientOnly() {
        return clientOnly;
    }

    /** Lower runs first, across every mount on an entity — see {@link #tickOrder(int)}. */
    public int tickOrder() {
        return tickOrder;
    }

    /** Lower runs first, across every mount on an entity — see {@link #frameOrder(int)}. */
    public int frameOrder() {
        return frameOrder;
    }

    public FrameVisibility frameVisibility() {
        return frameVisibility;
    }

    /**
     * Whether {@code other} says the same things about a kind of component as this does.
     *
     * <p>Only the <b>declarations</b> — not the factory, which is a fresh lambda every time somebody
     * writes {@code Foo::new} and would make every re-registration look like a conflict.
     *
     * <p>⚠️ Every declaration has to be in here. What this guards is the second registration of an id
     * being <i>ignored</i> ({@link ESComponents#register}); a field left out is a setting somebody can
     * add, watch do nothing, and get no warning about.
     */
    boolean declaresTheSameAs(ESComponentType other) {
        return allowsMultiple == other.allowsMultiple
                && clientOnly == other.clientOnly
                && companions.equals(other.companions)
                && presetNames().equals(other.presetNames())
                && tickOrder == other.tickOrder
                && frameOrder == other.frameOrder
                && frameVisibility == other.frameVisibility
                && displayName.equals(other.displayName)
                && category.equals(other.category);
    }

    /** The presets' ids and labels — what they declare, without the factories (see above). */
    private List<String> presetNames() {
        List<String> names = new java.util.ArrayList<>(presets.size() * 2);
        for (Preset preset : presets) {
            names.add(preset.id());
            names.add(preset.displayName());
        }
        return names;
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
