package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.core.movement.settings.StanceSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The bundles of authored numbers one mover carries</b> — Unreal's
 * {@code UMoverComponent::SharedSettings}, a {@code TArray<TObjectPtr<UObject>>} looked up by type.
 *
 * <h2>⭐ Why this is a collection and not a struct</h2>
 *
 * <p>It was a struct: one {@code MoveSettings} with every number anybody shared, and a rule I
 * invented to keep it from growing — "at least two modes have to read it". The rule had two costs
 * and Unreal pays neither.
 *
 * <ul>
 *   <li><b>A third party could not add one.</b> Extending movement meant editing our struct, which
 *       is exactly the {@code UCharacterMovementComponent} shape Mover 2.0 exists to replace. Here
 *       a mod registers a {@link MovementSettingsType} and declares it from its own mode.</li>
 *   <li><b>Numbers that failed the rule were exiled onto single modes, where a modifier could not
 *       reach them.</b> The swimming and flying speeds were fields on {@code SwimmingMode} and
 *       {@code FlyingMode}, so a slow debuff — which works by deriving a tick's settings — <b>did
 *       nothing at all once you stepped into water</b>. Silently.</li>
 * </ul>
 *
 * <h2>Who decides what is in it</h2>
 *
 * <p>The modes and transitions a mover was built from, each declaring the types it reads
 * ({@link MovementMode#sharedSettingsClasses()}, {@link MoveTransition#sharedSettingsClasses()}),
 * plus whatever the component itself declares. {@code MovementComponent.refreshSharedSettings()}
 * materialises the union — Unreal's {@code RefreshSharedSettings}, same job, same trigger.
 *
 * <p>⚠️ <b>Nothing is guaranteed to be here.</b> {@link #get} returns null for a type nobody
 * declared, which is Unreal's {@code FindSharedSettings} exactly, and Unreal's own modes check for
 * it ({@code SimpleWalkingMode.cpp:62}). A mode reading its own declared type will never see one;
 * anything reading somebody else's might.
 *
 * <h2>⭐ Found by {@code IsA}, so a bundle is extended by subclassing it</h2>
 *
 * <p>There is <b>one slot per root type</b> — {@link MovementSettingsType#root()} — and it holds an
 * instance of that root or of any class descended from it. {@link #get} answers with whatever is
 * in the slot <i>if it is an instance of what was asked for</i>, which is Unreal's
 * {@code SettingsObj->IsA(ByType)} ({@code MoverComponent.cpp:2590}). So a project that subclasses
 * {@link CharacterMovementSettings} and declares its subclass from its own mode gets <b>one</b>
 * character bundle, of its own class: the shipped modes ask for the base and read the base fields,
 * the project's mode asks for the subclass and reads its own.
 *
 * <p>⚠️ Stricter than Unreal on one point, and deliberately. Unreal's refresh keeps the first
 * instance that is {@code IsA} what a mode declared and creates another otherwise, so a base
 * declared before its subclass leaves <b>two</b> bundles, and which one a mode is handed depends on
 * the order the modes were added in. Here the <b>most derived</b> class declared wins the slot
 * whatever the order, and two unrelated subclasses of one root — which cannot both be the one
 * bundle — are an error on the spot rather than two answers.
 *
 * <p>Reached by array index, because this is on the per-mover per-tick path.
 */
public final class SharedSettings {

    /** Indexed by {@code type.root().index()}; slots of non-root types stay empty. */
    private MovementSettings[] bySlot = new MovementSettings[0];

    /**
     * This mover's bundle of that kind, or null when nothing it was built from asked for one.
     *
     * <p>⭐ {@code IsA}: asking for a base type is answered by an instance of any subclass of it,
     * and asking for a subclass is answered only when the slot really holds one.
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends MovementSettings> T get(MovementSettingsType<T> type) {
        int slot = type.root().index();
        MovementSettings held = slot < bySlot.length ? bySlot[slot] : null;
        return held != null && type.javaClass().isInstance(held) ? (T) held : null;
    }

    /**
     * Makes sure this mover has a bundle that {@code IsA} {@code type}, creating one with its
     * defaults if not.
     *
     * <ul>
     *   <li>An existing bundle that already is one is <b>kept</b>, so refreshing after a mode is
     *       added does not throw away numbers an author already set — and a base declared after its
     *       subclass does not demote the subclass.</li>
     *   <li>An existing bundle of an <i>ancestor</i> class is <b>replaced</b> by one of
     *       {@code type}, with the ancestor's values copied across, so declaring the subclass after
     *       the base still ends with the subclass.</li>
     *   <li>An existing bundle of an <i>unrelated</i> descendant of the same root is an
     *       {@link IllegalStateException}: two classes each claiming to be this mover's one
     *       character bundle is a conflict between the code that declared them, and picking one
     *       would hand half the modes numbers the other half never sees.</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    public <T extends MovementSettings> T install(MovementSettingsType<T> type) {
        int slot = type.root().index();
        if (slot >= bySlot.length) {
            MovementSettings[] grown = new MovementSettings[MovementSettingsTypes.count()];
            System.arraycopy(bySlot, 0, grown, 0, bySlot.length);
            bySlot = grown;
        }
        MovementSettings held = bySlot[slot];
        if (held == null) {
            T made = type.create();
            bySlot[slot] = made;
            return made;
        }
        if (type.javaClass().isInstance(held)) {
            return (T) held;
        }
        if (held.getClass().isAssignableFrom(type.javaClass())) {
            T made = type.create();
            made.copyFrom(held);
            bySlot[slot] = made;
            return made;
        }
        throw new IllegalStateException("two settings classes claim this mover's "
                + type.root().id() + " bundle and neither extends the other: "
                + held.getClass().getName() + " is already here and something declared "
                + type.javaClass().getName());
    }

    /** Whether this mover carries a bundle that {@code IsA} that kind. */
    public boolean has(MovementSettingsType<?> type) {
        return get(type) != null;
    }

    /** Forgets every bundle — what a refresh starts from when the mover's modes have changed. */
    public void clear() {
        bySlot = new MovementSettings[0];
    }

    /**
     * <b>Becomes a copy of {@code other}</b>, bundle for bundle and class for class.
     *
     * <p>This is the whole of how a tick's settings are derived: the authored collection is copied
     * here and then the active modifiers change <i>this</i>. ⚠️ Values are copied <b>into</b> the
     * existing objects rather than the objects being shared, for the reason
     * {@link MovementSettings#copyFrom} gives.
     *
     * <p>⚠️⚠️ And each copy is made in the source's <b>own class</b>. Made from the slot's type it
     * would be the base class, and every field a subclass added would be missing from every tick's
     * derived settings — while every base field was still there, so nothing would look wrong.
     */
    public void copyFrom(SharedSettings other) {
        if (bySlot.length < other.bySlot.length) {
            MovementSettings[] grown = new MovementSettings[other.bySlot.length];
            System.arraycopy(bySlot, 0, grown, 0, bySlot.length);
            bySlot = grown;
        }
        for (int i = 0; i < bySlot.length; i++) {
            MovementSettings source = i < other.bySlot.length ? other.bySlot[i] : null;
            if (source == null) {
                // the source does not carry this kind, so neither may the copy — a derived
                // collection holding a bundle the author's does not is a mode reading numbers
                // nobody set
                bySlot[i] = null;
                continue;
            }
            MovementSettings mine = bySlot[i];
            if (mine == null || mine.getClass() != source.getClass()) {
                mine = sameClassAs(source);
                bySlot[i] = mine;
            }
            mine.copyFrom(source);
        }
    }

    private static MovementSettings sameClassAs(MovementSettings source) {
        MovementSettingsType<?> own = MovementSettingsTypes.byClass(source.getClass());
        if (own == null) {
            // Cannot happen through install(), which only ever creates registered classes. Loud,
            // because the quiet alternative is a copy of the base that drops the subclass's fields.
            throw new IllegalStateException(source.getClass().getName()
                    + " is in a mover's settings but has no MovementSettingsType of its own");
        }
        return own.create();
    }

    /**
     * Every bundle this mover carries, in the {@linkplain MovementSettingsTypes#sorted() id order}
     * of the slots they fill — one per root, whichever class is in it.
     */
    public List<MovementSettings> all() {
        List<MovementSettings> out = new ArrayList<>();
        for (MovementSettingsType<?> type : MovementSettingsTypes.sorted()) {
            if (!type.isRoot()) {
                continue;
            }
            MovementSettings one = bySlot.length > type.index() ? bySlot[type.index()] : null;
            if (one != null) {
                out.add(one);
            }
        }
        return out;
    }

    /**
     * A collection with every shipped bundle installed.
     *
     * <p>What a mover built from all the shipped modes ends up with, and what a test that only
     * wants "the ordinary numbers" should start from rather than assembling the list by hand — a
     * test that installed some of them would be testing a mover nothing can build.
     */
    public static SharedSettings defaults() {
        SharedSettings settings = new SharedSettings();
        settings.install(CharacterMovementSettings.TYPE);
        settings.install(StanceSettings.TYPE);
        settings.install(PlanarConstraintSettings.TYPE);
        settings.install(SwimmingSettings.TYPE);
        settings.install(FlightSettings.TYPE);
        return settings;
    }

    /**
     * The numbers the character modes share, or null on a mover none of whose modes asked for them
     * — which is every mover that is not built from those modes.
     */
    @Nullable
    public CharacterMovementSettings characterMovement() {
        return get(CharacterMovementSettings.TYPE);
    }

    // ---- which mode is which ----
    //
    // ⭐ Unreal's GroundMovementModeName / AirMovementModeName / SwimmingMovementModeName, read
    // through here rather than from the bundle so the "no character bundle" fallback is written
    // once. A mode that names its successor with a literal — which every one of ours did — cannot
    // be reused by a mover that spells its walk differently, which is the whole reason Unreal put
    // these three in its settings rather than in its modes.
    //
    // ⚠️ The fallback is the shipped id, and it is harmless rather than a guess: a request for a
    // mode this mover's table does not have is ignored by the solver.

    /** The mode to hand over to on landing. */
    public String groundMode() {
        CharacterMovementSettings characterMovement = characterMovement();
        return characterMovement == null ? MovementModes.WALKING
                : characterMovement.groundMovementMode;
    }

    /** The mode to hand over to on leaving the ground. */
    public String airMode() {
        CharacterMovementSettings characterMovement = characterMovement();
        return characterMovement == null ? MovementModes.FALLING
                : characterMovement.airMovementMode;
    }

    /** The mode to hand over to on entering deep enough fluid. */
    public String swimmingMode() {
        CharacterMovementSettings characterMovement = characterMovement();
        return characterMovement == null ? MovementModes.SWIMMING
                : characterMovement.swimmingMovementMode;
    }

    /** {@link #groundMode()} or {@link #airMode()}, by whether the body is standing on something. */
    public String groundOrAirMode(boolean onGround) {
        return onGround ? groundMode() : airMode();
    }
}
