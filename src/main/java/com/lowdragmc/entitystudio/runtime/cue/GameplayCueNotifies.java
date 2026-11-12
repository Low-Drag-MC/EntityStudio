package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredInstantNotify;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredStateNotify;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A cue on a montage's timeline</b> — Unreal's {@code UAnimNotify_GameplayCue} and {@code UAnimNotifyState_GameplayCue}
 * ({@code AnimNotify_GameplayCue.cpp}): played on each copy that plays the montage, on that copy alone — the server's
 * plays nothing, every client its own, the editor's preview too. Montage only, as Unreal's {@code CanBePlaced}.
 */
public final class GameplayCueNotifies {

    private GameplayCueNotifies() {}

    /** Class-load trigger for the two types. */
    public static void bootstrap() {
        NotifyTypes.register(Burst.TYPE);
        NotifyTypes.register(Looping.TYPE);
    }

    /**
     * What both are told — Unreal's {@code ProcessGameplayCue} ({@code :14-66}): the body's own as the instigator, and
     * played on the object the montage animates, as Unreal's on its mesh ({@code :55}); the level of the ability whose
     * montage it is when the montage is the body's current one and an ability is animating ({@code :39-49}) — "this may
     * not be able to find the ability level in cases where a blend out is happening or two abilities are trying to play
     * animations", and a copy that only watches the body has no animating ability at all.
     */
    private static GameplayCueParameters parametersFor(NotifyContext ctx, ESObject body) {
        PrefabInstance tree = body.tree();
        Entity host = tree == null ? null : tree.host();
        GameplayCueParameters parameters = GameplayCueParameters.of(EffectContext.from(host, host))
                .withTargetAttachComponent(ctx.host() instanceof ESObject animated ? animated : null);
        AbilitySystemComponent system = AbilitySystems.of(body);
        AbilityActivation animating = system == null ? null : system.getAnimatingAbility();
        MontagePlayer player = ctx.montages();
        MontageInstance montage = player == null ? null : player.instance(ctx.montageInstanceId());
        if (animating != null && montage != null && montage.assetRef().equals(system.getCurrentMontage())) {
            parameters = parameters.withAbilityLevel(animating.level());
        }
        return parameters;
    }

    @Nullable
    private static ESObject bodyOf(NotifyContext ctx) {
        return ctx.host() instanceof ESObject object ? object.root() : null;
    }

    /** The cue's execution at an instant — Unreal's {@code AnimNotify_GameplayCue}, "GameplayCue (Burst)". */
    public static final class Burst extends ConfiguredInstantNotify {

        public static final String ID = "es:gameplay_cue";
        public static final NotifyType<Burst> TYPE =
                NotifyTypes.register(NotifyType.builder(ID, NotifyKind.INSTANT, Burst::new)
                        .montageOnly()
                        .color(0xFF5FD3A0)
                        .build());

        @Configurable(name = "es.notify.gameplay_cue", tips = "es.notify.gameplay_cue.tips")
        private GameplayTag gameplayCue = GameplayTag.NONE;

        public Burst() {}

        public Burst(GameplayTag gameplayCue) {
            this.gameplayCue = gameplayCue == null ? GameplayTag.NONE : gameplayCue;
        }

        public GameplayTag gameplayCue() {
            return gameplayCue;
        }

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        /** Unreal's {@code GetNotifyName}: the tag, "(Burst)". */
        @Override
        public String label() {
            return gameplayCue.isNone() ? "GameplayCue" : gameplayCue.name() + " (Burst)";
        }

        @Override
        public void notify(NotifyContext ctx) {
            ESObject body = bodyOf(ctx);
            if (body != null && gameplayCue.isValid()) {
                GameplayCueManager.executeNonReplicated(body, gameplayCue, parametersFor(ctx, body));
            }
        }
    }

    /**
     * The cue on for a window — Unreal's {@code AnimNotifyState_GameplayCue}, "GameplayCue (Looping)": put on as the
     * window opens, taken off as it closes, however it closes.
     */
    public static final class Looping extends ConfiguredStateNotify<Looping.Held> {

        public static final String ID = "es:gameplay_cue_state";
        public static final NotifyType<Looping> TYPE =
                NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, Looping::new)
                        .montageOnly()
                        .color(0xFF5FD3A0)
                        .build());

        /** What an open window took off again: the body and the tag it put on, and what it was told. */
        public record Held(ESObject body, GameplayTag tag, GameplayCueParameters parameters) {}

        @Configurable(name = "es.notify.gameplay_cue", tips = "es.notify.gameplay_cue.tips")
        private GameplayTag gameplayCue = GameplayTag.NONE;

        public Looping() {}

        public Looping(GameplayTag gameplayCue) {
            this.gameplayCue = gameplayCue == null ? GameplayTag.NONE : gameplayCue;
        }

        public GameplayTag gameplayCue() {
            return gameplayCue;
        }

        @Override
        public NotifyType<?> type() {
            return TYPE;
        }

        /** Unreal's {@code GetNotifyName}: the tag, "(Looping)". */
        @Override
        public String label() {
            return gameplayCue.isNone() ? "GameplayCue" : gameplayCue.name() + " (Looping)";
        }

        @Nullable
        @Override
        public Held begin(NotifyContext ctx) {
            ESObject body = bodyOf(ctx);
            if (body == null || !gameplayCue.isValid()) {
                return null;
            }
            GameplayCueParameters parameters = parametersFor(ctx, body);
            GameplayCueManager.addNonReplicated(body, gameplayCue, parameters);
            return new Held(body, gameplayCue, parameters);
        }

        /** Off on the body it went on, with the tag it went on with — not what this notify says now. */
        @Override
        public void end(NotifyContext ctx, @Nullable Held held) {
            if (held != null) {
                GameplayCueManager.removeNonReplicated(held.body(), held.tag(), held.parameters());
            }
        }
    }
}
