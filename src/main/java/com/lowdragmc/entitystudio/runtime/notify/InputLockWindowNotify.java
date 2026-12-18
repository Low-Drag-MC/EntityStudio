package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.movement.MoveWindows;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.MoveInputDocs;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Input Lock Window — a span of a montage in which the body may not walk, jump or crouch (each ticked separately), and
 * after which moving ends the move if the author says so: "攻击的时候不可以一边打一边跳", and the walk out of a swing's
 * tail with no script.
 *
 * <p>Locks the ticked fields on the body's mover ({@link MovementComponent#inputLocks()}) for the span: every request
 * its producers gather, a player's keys and an AI's path alike, has them taken out. Any field a block declared lockable
 * is offered, so another mod's button is lockable here with nothing written for it. A body Minecraft moves — the
 * built-in player, a mob — has the same locks and the same end on its own input ({@link MoveWindows}), for the fields
 * that input has.
 *
 * <p>Move ends it after: ticked, the window passed in full arms its play, and from its end until the play is over the
 * first request that asks to move ends it ({@link MovementComponent#endOnMove}) — the ability playing it ends
 * ({@code End Ability}), and a montage nothing plays is stopped with its own blend out. Armed only at the window's end,
 * never "playing and not locked": a dodge is pressed with a direction held, and a test that is true before the window
 * opens ends it on its first frame.
 *
 * <p>Local on every side that plays the animation, as a {@link TagWindowNotify} is; the side whose requests count is
 * the one that makes them — the player's client, the server for an AI
 * ({@link com.lowdragmc.entitystudio.core.movement.MoveInputLocks}).
 *
 * <p>Ours: Unreal has no such notify — a project writes one, or an ability calls {@code SetIgnoreMoveInput} around its
 * montage and listens for input itself.
 */
public final class InputLockWindowNotify extends ConfiguredStateNotify<InputLockWindowNotify.Open> {

    public static final String ID = "es:input_lock_window";
    public static final NotifyType<InputLockWindowNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, InputLockWindowNotify::new)
                    .color(0xFFE0A050)
                    .build());

    /** What a fresh window locks: walking — the push and a path follower's velocity — jumping and crouching. */
    public static final String DEFAULT_FIELDS = MoveInputField.qualifiedIds(List.of(
            CharacterIntentBlock.MOVE,
            CharacterIntentBlock.VELOCITY,
            CharacterIntentBlock.JUMP,
            CharacterIntentBlock.CROUCH));

    /** The locked fields as {@link MoveInputField#qualifiedIds} writes them — drawn as a checklist, not as text. */
    @Persisted
    private String fields = DEFAULT_FIELDS;

    @Configurable(name = "es.notify.input_lock.ends_on_move", tips = "es.notify.input_lock.ends_on_move.tips")
    private boolean endsOnMove;

    @Configurable(name = "es.notify.window.steered_by", tips = "es.notify.window.steered_by.tips")
    private SteeredBy steeredBy = SteeredBy.ANYONE;

    /**
     * {@link #fields} resolved, kept with the text it was resolved from and the registry generation, so a block another
     * mod registers later (its class loaded later) is found the next time. Replaced, never changed.
     */
    @Nullable
    private volatile Resolved resolved;

    private record Resolved(String from, int generation, List<MoveInputField> fields) {}

    /** What one open window took, on what — so its end gives back exactly that. */
    public record Open(MoveWindows windows, List<MoveInputField> locked) {}

    public InputLockWindowNotify() {}

    public InputLockWindowNotify(List<MoveInputField> fields, boolean endsOnMove) {
        setFields(fields);
        this.endsOnMove = endsOnMove;
    }

    // ---- the settings ----

    /** The fields it locks, in the order their blocks declare them; any it names that are not lockable are dropped. */
    public List<MoveInputField> fields() {
        Resolved now = resolved;
        String from = fields;
        int generation = MoveIntentBlocks.generation();
        if (now == null || !now.from().equals(from) || now.generation() != generation) {
            List<MoveInputField> found = new ArrayList<>();
            for (String id : from.split(",")) {
                MoveInputField field = id.isBlank() ? null : MoveIntentBlocks.field(id.trim());
                if (field != null && field.lockable() && !found.contains(field)) {
                    found.add(field);
                }
            }
            now = new Resolved(from, generation, List.copyOf(found));
            resolved = now;
        }
        return now.fields();
    }

    public InputLockWindowNotify setFields(List<MoveInputField> fields) {
        this.fields = MoveInputField.qualifiedIds(
                fields.stream().filter(MoveInputField::lockable).toList());
        return this;
    }

    public boolean endsOnMove() {
        return endsOnMove;
    }

    public InputLockWindowNotify setEndsOnMove(boolean endsOnMove) {
        this.endsOnMove = endsOnMove;
        return this;
    }

    public SteeredBy steeredBy() {
        return steeredBy;
    }

    /** Which bodies it holds — every one that plays it, or only a player's, or only one no player steers. */
    public InputLockWindowNotify setSteeredBy(@Nullable SteeredBy steeredBy) {
        this.steeredBy = steeredBy == null ? SteeredBy.ANYONE : steeredBy;
        return this;
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /** The bar reads what is locked — {@code move · jump} — and a {@code →} when moving ends the move after it. */
    @Override
    public String label() {
        StringBuilder out = new StringBuilder();
        for (MoveInputField field : fields()) {
            if (!out.isEmpty()) {
                out.append(" · ");
            }
            out.append(field.id());
        }
        return endsOnMove ? out.append(" →").toString() : out.toString();
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurator(MoveInputDocs.lockableFieldChecklist(() -> fields, picked -> fields = picked));
        ConfiguratorParser.createConfigurators(father, this);
    }

    // ---- the window ----

    @Override
    @Nullable
    public Open begin(NotifyContext ctx) {
        Entity body = MoveWindowHosts.entityOf(ctx.host());
        MoveWindows windows = MoveWindows.of(body);
        List<MoveInputField> locking = fields();
        if (windows == null || !steeredBy.holds(body)) {
            // a preview, a body nothing moves, a copy that does not move it, or one the window is not for: nothing to
            // hold back
            return null;
        }
        for (MoveInputField field : locking) {
            windows.inputLocks().lock(field, true);
        }
        return new Open(windows, locking);
    }

    /** Gives back on the windows that took it — not on whatever the host resolves to now. */
    @Override
    public void end(NotifyContext ctx, @Nullable Open open) {
        if (open == null) {
            return;
        }
        for (MoveInputField field : open.locked()) {
            open.windows().inputLocks().lock(field, false);
        }
        MontagePlayer montages = ctx.montages();
        int play = ctx.montageInstanceId();
        if (endsOnMove && ctx.reachedEnd() && montages != null && play != 0) {
            open.windows().endOnMove(new EndPlayOnMove(ctx.host(), montages, play));
        }
    }

    /**
     * Ends one montage play on a request to move: the ability whose montage it is, by {@code End Ability}, and the play
     * itself, stopped with its own blend out.
     */
    private record EndPlayOnMove(Object host, MontagePlayer montages, int play) implements MovementComponent.EndOnMove {

        @Override
        public boolean live() {
            MontageInstance instance = montages.instance(play);
            return instance != null && instance.isActive();
        }

        @Override
        public void end() {
            AbilitySystemComponent system = AbilitySystems.of(host);
            AbilityActivation playing = system == null ? null : system.abilityPlaying(play);
            if (playing != null) {
                playing.endAbility();
            }
            // and the play itself, whoever made it: one an ability made goes with it only if its Play Montage And Wait
            // says so (Stop When Ability Ends), and walking out of a swing is the swing ending — the other side stops
            // its own, as the ability's end reaches it
            MontageInstance instance = montages.instance(play);
            if (instance != null && instance.isActive()) {
                montages.stopInstance(play, instance.montage().blendOut().time());
            }
        }
    }
}
