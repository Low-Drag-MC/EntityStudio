package com.lowdragmc.entitystudio.dev;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.function.Predicate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /es looks}: any of the shipped effects that have a cue, on everything alive near, harmless and for a minute, to
 * see how it looks there. {@code stagger}, {@code knockdown} and {@code knockup} last as long as they do in a fight, or
 * the seconds given; {@code flinch} is a blow from one side that does no damage. {@code hill} puts down a {@link MeshHill} with two mobs on it; {@code off} takes all of it away.
 */
public final class LooksCommand {

    private static final double NEAR = 32;
    private static final float SECONDS = 60f;

    /** What a hit does to a body, seen in how it moves. */
    private static final List<String> HIT =
            List.of(StandardEffects.STAGGER, StandardEffects.KNOCKDOWN, StandardEffects.KNOCKUP);

    private LooksCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> create() {
        var looks = Commands.literal("looks")
                .then(Commands.literal("off").executes(context -> {
                    MeshHill.clear(context.getSource().getLevel());
                    return takeOff(context.getSource());
                }))
                .then(Commands.literal("hill").executes(context -> {
                    CommandSourceStack source = context.getSource();
                    Vec3 ahead = Vec3.directionFromRotation(0f, source.getRotation().y);
                    MeshHill.clear(source.getLevel());
                    MeshHill.place(source.getLevel(), source.getPosition().add(ahead.scale(8)));
                    return 1;
                }));
        for (String effect : shown()) {
            String name = effect.substring(effect.indexOf(':') + 1);
            looks.then(Commands.literal(name).executes(context -> put(context.getSource(), effect)));
        }
        for (String effect : HIT) {
            String name = effect.substring(effect.indexOf(':') + 1);
            looks.then(Commands.literal(name)
                    .executes(context -> hit(context.getSource(), body -> put(body, effect, OptionalDouble.empty())))
                    .then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0.05, 60))
                            .executes(context -> hit(
                                    context.getSource(),
                                    body -> put(
                                            body,
                                            effect,
                                            OptionalDouble.of(DoubleArgumentType.getDouble(context, "seconds")))))));
        }
        var flinch = Commands.literal("flinch");
        for (HitReactionComponent.Side side : HitReactionComponent.Side.values()) {
            flinch.then(Commands.literal(side.name().toLowerCase(Locale.ROOT))
                    .executes(context -> hit(context.getSource(), body -> flinch(body, side))));
        }
        return looks.then(flinch);
    }

    private static int hit(CommandSourceStack source, Predicate<LivingEntity> hit) {
        int count = 0;
        for (LivingEntity body : near(source)) {
            count += hit.test(body) ? 1 : 0;
        }
        int landed = count;
        source.sendSuccess(() -> Component.literal("on " + landed), false);
        return landed;
    }

    /** Has every client told of a blow from that side of {@code body}, which does no damage. */
    public static boolean flinch(LivingEntity body, HitReactionComponent.Side side) {
        Vec3 ahead = Vec3.directionFromRotation(0f, body.yBodyRot);
        Vec3 right = new Vec3(-ahead.z, 0, ahead.x);
        Vec3 from =
                switch (side) {
                    case FRONT -> ahead;
                    case BACK -> ahead.reverse();
                    case LEFT -> right.reverse();
                    case RIGHT -> right;
                };
        var kind = body.damageSources().generic().typeHolder();
        body.level()
                .broadcastDamageEvent(
                        body, new DamageSource(kind, body.position().add(from.scale(2))));
        return true;
    }

    private static List<String> shown() {
        return GameplayEffects.all().stream()
                .filter(id -> id.startsWith(EntityStudio.MODID + ":"))
                .filter(id -> !GameplayEffects.def(id).cues().isEmpty())
                .toList();
    }

    private static int put(CommandSourceStack source, String effect) throws CommandSyntaxException {
        takeOff(source);
        int landed = 0;
        for (LivingEntity body : near(source)) {
            landed += put(body, effect, SECONDS) ? 1 : 0;
        }
        int count = landed;
        source.sendSuccess(() -> Component.literal(effect + " on " + count), false);
        return landed;
    }

    private static List<LivingEntity> near(CommandSourceStack source) {
        Vec3 at = source.getPosition();
        return source.getLevel().getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(NEAR));
    }

    /** Puts a shipped effect on {@code body}, doing no damage; false when it did not land. */
    public static boolean put(Entity body, String effect, float seconds) {
        return put(body, effect, OptionalDouble.of(seconds));
    }

    /** @param seconds how long for, or empty for as long as the effect lasts by itself */
    private static boolean put(Entity body, String effect, OptionalDouble seconds) {
        EffectSpec spec = new EffectSpec(GameplayEffects.def(effect), 1, EffectContext.NONE, null)
                .setByCaller(EsGameplayTags.DATA_HEALING, 1f)
                .setByCaller(EsGameplayTags.DATA_DAMAGE, 0f);
        seconds.ifPresent(lasting -> spec.setByCaller(EsGameplayTags.DATA_DURATION, (float) lasting));
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system == null ? PlainBodyTarget.applyTo(body, null, spec, 0) : system.applyEffect(spec, 0) >= 0;
    }

    private static int takeOff(CommandSourceStack source) throws CommandSyntaxException {
        CommandSourceStack quiet = source.withSuppressedOutput();
        var commands = source.getServer().getCommands().getDispatcher();
        for (String effect : shown()) {
            // not performPrefixedCommand: from inside a command that runs only after it, on what it has put on
            commands.execute("es effect remove @e \"" + effect + "\"", quiet);
        }
        return 1;
    }
}
