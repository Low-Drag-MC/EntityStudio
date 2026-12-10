package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * What a kind of component is — Unreal's Class Default Object, Unity's type plus its attributes.
 *
 * <p>A type used to be a {@code String} and a {@code Supplier}, and everything else about a kind lived elsewhere,
 * keyed by that string and agreeing by convention: how it is drawn, how it is advanced per frame, whether two may sit
 * on one object (hard-coded into {@link ESObject}). Now it is one registered object and what is true of every
 * component of the kind is its fields, including where the kind sits in each update pass ({@link #tickOrder(int)},
 * {@link #frameOrder(int)}) and whether it does frame work off screen ({@link FrameVisibility}), all three of which
 * Unreal declares on the Class Default Object. Drawing is not a field: the client's drawer and icon tables are keyed
 * by this object ({@link #localIndex()}), not by the string.
 *
 * <p>Whether a kind takes part in an update at all is not declared here, though it used to be: it is derived from the
 * class ({@code ESComponent.participatesInTick()}), because a declaration could disagree with the class and then
 * silently did nothing.
 *
 * <p>{@link #localIndex()} must stay local. It lets a client find a drawer by array subscript instead of hashing a
 * string per component per frame, and it is assigned in registration order, which agrees on both sides today only
 * because {@code ESCommonComponents} is one fixed sequence; an add-on registering on one side only would shift it. So
 * it is never written down or sent: what identifies a component across that boundary is {@link #id()}, in
 * {@code ESEntityRuntime.rebuildSlots} (whose shape hash must mean the same on both ends) and {@code ESStateSync}
 * (which writes the id beside every saved slot).
 */
public final class ESComponentType {

    /** Categories the Add Component menu groups by. Lang keys, not an enum — add-ons need their own. */
    public static final String RENDERING = "es.category.rendering";

    public static final String ANIMATION = "es.category.animation";
    public static final String MOVEMENT = "es.category.movement";
    public static final String CONTROL = "es.category.control";
    /**
     * Query volumes. Not movement: the one box that moves a body is {@code body_shape}, under Movement, while
     * everything a collider does is answer questions (doc 28 §2).
     */
    public static final String COLLISION = "es.category.collision";
    /**
     * The gameplay layer: the ability system component and what will sit beside it. Neither control (who steers) nor
     * animation (how it looks), but what the body is and can do, which every other category asks it about.
     */
    public static final String GAMEPLAY = "es.category.gameplay";
    /** What a body sounds like, apart from what its animations and cues play at a moment. */
    public static final String AUDIO = "es.category.audio";
    /** The category of a kind that names none (Unity's Miscellaneous). */
    public static final String MISCELLANEOUS = "es.category.miscellaneous";

    /**
     * Where a kind of component sits in a tick, lower first — Unreal's {@code ETickingGroup} with the dependency graph
     * left out.
     *
     * <p>Unreal also has {@code AddPrerequisite} for arbitrary edges between tick functions. One integer on purpose:
     * the only real ordering constraint here is "whatever reads the movement runs after it decided", and an integer
     * says that without a graph to build, cycle-check and explain. Numbers with gaps rather than an enum, as the
     * categories are lang keys, so an add-on's component can sit between two of ours.
     */
    public static final class TickOrder {
        /** Movement, which almost everything else is downstream of. */
        public static final int MOVEMENT = -100;
        /** Where a kind that says nothing lands. */
        public static final int DEFAULT = 0;
        /** Anything that reads the result: blueprints, and whatever a pose feeds. */
        public static final int ANIMATION = 100;
        /**
         * Query volumes, which follow a bone and so run after the pose that moved it. After {@link #ANIMATION} rather
         * than beside it: a collider that read the pose before it was evaluated would be a hurt box a whole tick
         * behind its owner, invisible standing still and felt in every fight.
         */
        public static final int COLLISION = 200;

        private TickOrder() {}
    }

    /**
     * Whether a kind of component does its frame work for something nobody is looking at — Unreal's
     * {@code EVisibilityBasedAnimTickOption}, which has five values for the same question and the same default.
     *
     * <p>A declaration because it used to be a side effect: poses were evaluated from inside the renderer, so "off
     * screen means frozen playhead" held only because of where the call sat. Moving the frame update onto its own
     * driver would have quietly made every off-screen entity evaluate (1726 of them cost 5.98 ms of a 6.17 ms frame).
     *
     * <p>Two values rather than Unreal's five, montages included: Unreal's extra values keep an undrawn mesh's
     * montages advancing, and here the component that owns them does that itself
     * ({@code AnimationBlueprintComponent.tickMontages} reads the same "drawn recently" window and advances them on the
     * tick when no frame is coming). An enum so that a value needing its own shape can still be added.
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
    private boolean allowsMultiple = true;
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
        this.displayName = id; // the ids are already lang keys for the types that have one
    }

    /**
     * Declares a type. Chain the setters, then hand it to {@link ESComponents#register}. Undeclared, a type allows
     * several per object, is listed under {@link #MISCELLANEOUS}, and is labelled with its id.
     */
    public static ESComponentType of(String id, Supplier<? extends ESComponent> factory) {
        @SuppressWarnings("unchecked")
        Supplier<ESComponent> widened = (Supplier<ESComponent>) factory;
        return new ESComponentType(id, widened);
    }

    /**
     * A type nothing registered — what {@link ESComponents#of} answers for an id it does not know. An ordinary case,
     * not an error: every component class a test builds inline has one, and so does {@link UnknownComponent}. It
     * answers the defaults and has no index, so nothing draws it. Whether it updates is read off the class, the same
     * rule as for a registered type.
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
     * One of these to an object at most — Unity's {@code [DisallowMultipleComponent]}. An object takes several of a
     * kind otherwise, as in Unity (and Unreal, which never refuses one). For a kind a second of which would be ignored
     * or fight the first (the mover, the box Minecraft pushes, the camera), not one that would merely be odd twice.
     */
    public ESComponentType disallowMultiple() {
        this.allowsMultiple = false;
        return this;
    }

    /**
     * A kind that exists on the side that draws and nowhere else, such as an FX player. A server tree never carries
     * one: it gets an {@link UnknownComponent} standing in with the data intact, as a dedicated server (which never
     * registers the type) does.
     *
     * <p>Registering the type from client setup alone does not keep it off the server, which is why this flag exists:
     * the registry is process-wide and a single-player game runs its server in the same process. The integrated server
     * once built the real component on the server thread, which asked Photon for an FX, compiled shaders from the
     * wrong thread and broke every Photon material for the session. The side is the tree's, not the process's; see
     * {@code PrefabInstance}.
     */
    public ESComponentType clientOnly() {
        this.clientOnly = true;
        return this;
    }

    /**
     * Types that are brought along when this one is added — Unity's {@code [RequireComponent]}. For a component that
     * cannot do its job alone and cannot say so: {@code player_input} runs a script when an input action fires, but
     * which keys produce an action is a separate {@code input_context}; without one, nothing binds a key, the script
     * never runs, and nothing on screen says a component is missing.
     *
     * <p>Brought along, not welded on: Unity's also refuses to remove the companion, and this does not, because "my
     * controls come from the vehicle I am riding" is a real prefab and deleting the row is how an author says it.
     * Skipped for a companion the object already carries.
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
     * One way of adding this kind that the Add Component menu offers by name, like Unreal's {@code Box Collision} /
     * {@code Sphere Collision}. The component is the same kind whichever way it was added; only its starting values
     * differ.
     *
     * @param id          addresses the row, unique within the kind
     * @param displayName a lang key
     * @param factory     makes the component as this way starts it
     */
    public record Preset(String id, String displayName, Supplier<? extends ESComponent> factory) {}

    /**
     * The ways this kind is offered in the Add Component menu, shown as a folder instead of a single row: the
     * collider's Hurt Box / Shield / Attack Volume / Trigger (doc 41 §4.2), whose defaults Unreal takes from the
     * component class and we, having one class, take from the way it was added.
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
     * Where this kind sits in the tick, lower first — see {@link TickOrder}. The order spans every mount on an entity,
     * which is why the ticking list is flat: a boss and its wings are two prefabs, the wings' blueprint reads the
     * boss's mover, and no traversal of either tree can order those two.
     */
    public ESComponentType tickOrder(int order) {
        this.tickOrder = order;
        return this;
    }

    /** Where this kind sits in the frame update, lower first. The same idea, the other clock. */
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
     * <p>Named for the trap: a slot in a local side table and nothing else. On the wire or in a save, two installations
     * that registered in different orders would decode one component's bytes into another's. Called
     * {@code localIndex} so that {@code hash = hash * 31 + type.localIndex()} reads wrong where it is written, because
     * no test will catch it: both sides register through one fixed sequence, so today the indices agree and the
     * multi-client suite passes with that mistake in place.
     */
    public int localIndex() {
        return index;
    }

    public String displayName() {
        return displayName;
    }

    /**
     * The name to show: {@link #displayName()}'s text, or where no language file has that key, the id's path in words
     * ({@code mymod:my_turret} reads My Turret) rather than the id itself.
     */
    public Component label() {
        return Component.translatableWithFallback(displayName, MemberDocs.words(id.substring(id.indexOf(':') + 1)));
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
     * Whether {@code other} declares the same things as this. Not the factory, which is a fresh lambda for every
     * {@code Foo::new} and would make every re-registration look like a conflict.
     *
     * <p>Every declaration has to be in here: a second registration of an id is ignored
     * ({@link ESComponents#register}), and a field left out is a setting somebody can change, watch do nothing, and get
     * no warning about.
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
        List<String> names = new ArrayList<>(presets.size() * 2);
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
