package com.lowdragmc.entitystudio.dev;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /es looks}: any of the shipped effects that have a cue, on everything alive near, harmless and for a minute, to
 * see how it looks there. {@code hill} puts down a {@link MeshHill} with two mobs on it; {@code off} takes all of it away.
 */
public final class LooksCommand {

    private static final double NEAR = 32;
    private static final float SECONDS = 60f;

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
        return looks;
    }

    private static List<String> shown() {
        return GameplayEffects.all().stream()
                .filter(id -> id.startsWith(EntityStudio.MODID + ":"))
                .filter(id -> !GameplayEffects.def(id).cues().isEmpty())
                .toList();
    }

    private static int put(CommandSourceStack source, String effect) throws CommandSyntaxException {
        takeOff(source);
        Vec3 at = source.getPosition();
        int landed = 0;
        for (LivingEntity body :
                source.getLevel().getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(NEAR))) {
            landed += put(body, effect, SECONDS) ? 1 : 0;
        }
        int count = landed;
        source.sendSuccess(() -> Component.literal(effect + " on " + count), false);
        return landed;
    }

    /** Puts a shipped effect on {@code body}, doing no damage; false when it did not land. */
    public static boolean put(Entity body, String effect, float seconds) {
        EffectSpec spec = new EffectSpec(GameplayEffects.def(effect), 1, EffectContext.NONE, null)
                .setByCaller(EsGameplayTags.DATA_DURATION, seconds)
                .setByCaller(EsGameplayTags.DATA_HEALING, 1f)
                .setByCaller(EsGameplayTags.DATA_DAMAGE, 0f);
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
