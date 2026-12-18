package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Turn Window — a span of a montage in which the body turns another way than it usually does: not at all, after the
 * push, after the camera with no key held ("放 laser 的时候鼠标转就直接控制角色转向"), or after a warp target — at a rate
 * of the window's own. Whatever the body's own rules are, they come back when the window closes.
 *
 * <p>A {@link TurnOverride} pushed on the body's mover for the span ({@link MovementComponent#pushTurnOverride}): the
 * facing goes into each request as it is gathered and the rate beside it, so the server and every replay turn the
 * body as the client did. Under a montage's root motion the turn goes on — {@link TurnMode#LOCKED} excepted, which
 * leaves the facing to the clip. A player vanilla moves takes it on their body's own facing instead
 * ({@link BodyFacing#pushTurnOverride}): their client turns the body and every other copy holds it where it says.
 *
 * <p>Windows nest: the last one opened is the one in force, and a {@link TurnMode#DEFAULT} window inside another is
 * a span of the body's own rules. {@link SteeredBy} picks the bodies it holds: a montage a player wears and a boss
 * plays can let the mouse steer the player's swing and leave the boss's to its brain.
 *
 * <p>Ours: Unreal has no such notify. A project there writes a notify state that flips its character's rotation
 * settings and back; Motion Warping's Facing window ({@link MotionWarpNotify}) is the engine's one way of turning a
 * body over a span, after a target, as root motion.
 */
public final class TurnWindowNotify extends ConfiguredStateNotify<TurnWindowNotify.Open> {

    public static final String ID = "es:turn_window";
    public static final NotifyType<TurnWindowNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, TurnWindowNotify::new)
                    .color(0xFF50B8E0)
                    .build());

    @Configurable(name = "es.notify.turn.mode", tips = "es.notify.turn.mode.tips")
    private TurnMode mode = TurnMode.LOCKED;

    @Configurable(name = "es.notify.turn.rate", tips = "es.notify.turn.rate.tips")
    @ConfigNumber(
            range = {-1, 3600},
            wheel = 15)
    private float rate = 360f;

    @Configurable(name = "es.notify.turn.warp_target", tips = "es.notify.turn.warp_target.tips")
    private String warpTarget = "";

    @Configurable(name = "es.notify.window.steered_by", tips = "es.notify.window.steered_by.tips")
    private SteeredBy steeredBy = SteeredBy.ANYONE;

    /**
     * What one open window pushed, on what — so its end takes back exactly that: on a mover, or on a player's body
     * vanilla moves ({@code body}, {@link BodyFacing#pushTurnOverride}).
     */
    public record Open(@Nullable MovementComponent mover, @Nullable Entity body, TurnOverride override) {}

    public TurnWindowNotify() {}

    public TurnWindowNotify(TurnMode mode, float rate) {
        setMode(mode);
        this.rate = rate;
    }

    public TurnMode mode() {
        return mode;
    }

    public TurnWindowNotify setMode(@Nullable TurnMode mode) {
        this.mode = mode == null ? TurnMode.DEFAULT : mode;
        return this;
    }

    public float rate() {
        return rate;
    }

    public TurnWindowNotify setRate(float rate) {
        this.rate = rate;
        return this;
    }

    public String warpTarget() {
        return warpTarget;
    }

    public TurnWindowNotify setWarpTarget(@Nullable String warpTarget) {
        this.warpTarget = warpTarget == null ? "" : warpTarget;
        return this;
    }

    public SteeredBy steeredBy() {
        return steeredBy;
    }

    /** Which bodies it holds — every one that plays it, or only a player's, or only one no player steers. */
    public TurnWindowNotify setSteeredBy(@Nullable SteeredBy steeredBy) {
        this.steeredBy = steeredBy == null ? SteeredBy.ANYONE : steeredBy;
        return this;
    }

    /** The override it pushes, as configured now. */
    public TurnOverride override() {
        return new TurnOverride(mode, rate, warpTarget);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /**
     * The mode and, where it turns, how fast: {@code control_rotation 45°/s}, {@code locked}. Not the dropdown's
     * translated name: the label is also what a notify listener filters on ({@code NotifyFire.name}), and a dedicated
     * server and each client would translate it differently. The bar shows {@link #displayLabel()}.
     */
    @Override
    public String label() {
        return withRate(mode.name().toLowerCase(Locale.ROOT));
    }

    /** The bar's: the mode by the name its dropdown gives it — {@code Control Rotation 45°/s}, {@code Locked}. */
    @Override
    public String displayLabel() {
        return withRate(Component.translatable(TurnMode.class.getName() + "." + mode.name())
                .getString());
    }

    private String withRate(String name) {
        if (mode == TurnMode.DEFAULT || mode == TurnMode.LOCKED) {
            return name;
        }
        String target = mode == TurnMode.WARP_TARGET && !warpTarget.isEmpty() ? " " + warpTarget : "";
        return name + target + (rate < 0f ? " ∞" : String.format(Locale.ROOT, " %.0f°/s", rate));
    }

    @Override
    @Nullable
    public Open begin(NotifyContext ctx) {
        Entity body = MoveWindowHosts.entityOf(ctx.host());
        if (body == null || !steeredBy.holds(body)) {
            return null; // a preview, or a body the window is not for
        }
        TurnOverride override = override();
        MovementComponent mover = MoveWindowHosts.moverOf(ctx.host());
        if (mover != null) {
            mover.pushTurnOverride(override);
            return new Open(mover, null, override);
        }
        // a player vanilla moves (doc 89 §3.6); anything else nothing of ours turns
        return BodyFacing.pushTurnOverride(body, override) ? new Open(null, body, override) : null;
    }

    /** Takes back on what it pushed on — not on whatever the host resolves to now. */
    @Override
    public void end(NotifyContext ctx, @Nullable Open open) {
        if (open == null) {
            return;
        }
        if (open.mover() != null) {
            open.mover().popTurnOverride(open.override());
        } else if (open.body() != null) {
            BodyFacing.popTurnOverride(open.body(), open.override());
        }
    }
}
