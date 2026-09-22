package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.settings.CommonLegacySettings;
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
 *       nothing at all once you stepped into water</b>. Silently. Unreal keeps the swimming
 *       immersion depths in {@code UCommonLegacyMovementSettings} despite only one mode reading
 *       them, and this is why.</li>
 * </ul>
 *
 * <h2>Who decides what is in it</h2>
 *
 * <p>The modes and transitions a mover was built from, each declaring the types it reads
 * ({@link MovementMode#sharedSettingsClasses()}, {@link MoveTransition#sharedSettingsClasses()}),
 * plus whatever the component itself declares. {@code MovementComponent.refreshSharedSettings()}
 * materialises the union — Unreal's {@code RefreshSharedSettings}, same job, same trigger.
 *
 * <p>⚠️ {@link #get} returns <b>null</b> for a type nobody declared, which is Unreal's
 * {@code FindSharedSettings} exactly. A mode reading its own declared type will never see one; a
 * mode reading somebody else's might, and should say what it does about it rather than assume.
 *
 * <p>Reached by array index, because this is on the per-mover per-tick path.
 */
public final class SharedSettings {

    private MovementSettings[] byIndex = new MovementSettings[0];

    /** This mover's bundle of that kind, or null when nothing it was built from asked for one. */
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends MovementSettings> T get(MovementSettingsType<T> type) {
        int index = type.index();
        return index >= 0 && index < byIndex.length ? (T) byIndex[index] : null;
    }

    /**
     * Makes sure this mover has a bundle of that kind, creating it with its defaults if not.
     *
     * <p>Idempotent: an existing one is kept, so refreshing after a mode is added does not throw
     * away numbers an author already set.
     */
    public <T extends MovementSettings> T install(MovementSettingsType<T> type) {
        int index = type.index();
        if (index >= byIndex.length) {
            MovementSettings[] grown = new MovementSettings[MovementSettingsTypes.count()];
            System.arraycopy(byIndex, 0, grown, 0, byIndex.length);
            byIndex = grown;
        }
        @SuppressWarnings("unchecked")
        T existing = (T) byIndex[index];
        if (existing == null) {
            existing = type.create();
            byIndex[index] = existing;
        }
        return existing;
    }

    /** Whether this mover carries a bundle of that kind. */
    public boolean has(MovementSettingsType<?> type) {
        return get(type) != null;
    }

    /** Forgets every bundle — what a refresh starts from when the mover's modes have changed. */
    public void clear() {
        byIndex = new MovementSettings[0];
    }

    /**
     * <b>Becomes a copy of {@code other}</b>, bundle for bundle.
     *
     * <p>This is the whole of how a tick's settings are derived: the authored collection is copied
     * here and then the active modifiers change <i>this</i>. ⚠️ Values are copied <b>into</b> the
     * existing objects rather than the objects being shared, for the reason
     * {@link MovementSettings#copyFrom} gives.
     */
    public void copyFrom(SharedSettings other) {
        if (byIndex.length < other.byIndex.length) {
            MovementSettings[] grown = new MovementSettings[other.byIndex.length];
            System.arraycopy(byIndex, 0, grown, 0, byIndex.length);
            byIndex = grown;
        }
        for (int i = 0; i < byIndex.length; i++) {
            MovementSettings source = i < other.byIndex.length ? other.byIndex[i] : null;
            if (source == null) {
                // the source does not carry this kind, so neither may the copy — a derived
                // collection holding a bundle the author's does not is a mode reading numbers
                // nobody set
                byIndex[i] = null;
                continue;
            }
            if (byIndex[i] == null) {
                byIndex[i] = MovementSettingsTypes.byIndex(i).create();
            }
            byIndex[i].copyFrom(source);
        }
    }

    /** Every bundle this mover carries, in {@linkplain MovementSettingsTypes#sorted() id order}. */
    public List<MovementSettings> all() {
        List<MovementSettings> out = new ArrayList<>();
        for (MovementSettingsType<?> type : MovementSettingsTypes.sorted()) {
            MovementSettings one = byIndex.length > type.index() ? byIndex[type.index()] : null;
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
        settings.install(CommonLegacySettings.TYPE);
        settings.install(StanceSettings.TYPE);
        settings.install(PlanarConstraintSettings.TYPE);
        settings.install(SwimmingSettings.TYPE);
        settings.install(FlightSettings.TYPE);
        return settings;
    }

    /** The ordinary numbers, or null on a mover whose modes never asked for them. */
    @Nullable
    public CommonLegacySettings common() {
        return get(CommonLegacySettings.TYPE);
    }

    // ---- which mode is which ----
    //
    // ⭐ Unreal's GroundMovementModeName / AirMovementModeName / SwimmingMovementModeName, read
    // through here rather than from the bundle so the "no common settings" fallback is written
    // once. A mode that names its successor with a literal — which every one of ours did — cannot
    // be reused by a mover that spells its walk differently, which is the whole reason Unreal put
    // these three in its settings rather than in its modes.
    //
    // ⚠️ The fallback is the shipped id, and it is harmless rather than a guess: a request for a
    // mode this mover's table does not have is ignored by the solver.

    /** The mode to hand over to on landing. */
    public String groundMode() {
        CommonLegacySettings common = common();
        return common == null ? MovementModes.WALKING : common.groundMovementMode;
    }

    /** The mode to hand over to on leaving the ground. */
    public String airMode() {
        CommonLegacySettings common = common();
        return common == null ? MovementModes.FALLING : common.airMovementMode;
    }

    /** The mode to hand over to on entering deep enough fluid. */
    public String swimmingMode() {
        CommonLegacySettings common = common();
        return common == null ? MovementModes.SWIMMING : common.swimmingMovementMode;
    }

    /** {@link #groundMode()} or {@link #airMode()}, by whether the body is standing on something. */
    public String groundOrAirMode(boolean onGround) {
        return onGround ? groundMode() : airMode();
    }
}
