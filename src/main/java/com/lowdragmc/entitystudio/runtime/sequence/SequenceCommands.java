package com.lowdragmc.entitystudio.runtime.sequence;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * {@code /es sequence …}: playing a sequence by hand.
 *
 * <ul>
 *   <li>{@code play <sequence> [targets]} — the targets fill its roles in the order the sequence lists them; laid out
 *       from the first target, or from whoever ran the command; watched by the player who ran it</li>
 *   <li>{@code demo [targets] [attackerAnimation] [victimAnimation]} — {@link SequenceDemo}</li>
 *   <li>{@code clip} — {@link SequenceDemo#clip}: a camera move laid over the player's own camera</li>
 *   <li>{@code pause}, {@code resume}, {@code seek <seconds>}, {@code rate <rate>}, {@code stop} — everything playing
 *       in the level</li>
 * </ul>
 */
public final class SequenceCommands {

    private SequenceCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("sequence")
                .then(Commands.literal("play")
                        // a resource location, not a string: a string argument stops at the colon of mymod:finisher
                        .then(Commands.argument("sequence", ResourceLocationArgument.id())
                                .executes(context -> play(context, List.of()))
                                .then(Commands.argument("targets", EntityArgument.entities())
                                        .executes(context -> play(
                                                context, ordered(EntityArgument.getEntities(context, "targets")))))))
                .then(Commands.literal("demo")
                        .executes(context -> demo(context, List.of(), "", ""))
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(context ->
                                        demo(context, ordered(EntityArgument.getEntities(context, "targets")), "", ""))
                                .then(Commands.argument("attackerAnimation", StringArgumentType.string())
                                        .executes(context -> demo(
                                                context,
                                                ordered(EntityArgument.getEntities(context, "targets")),
                                                StringArgumentType.getString(context, "attackerAnimation"),
                                                ""))
                                        .then(Commands.argument("victimAnimation", StringArgumentType.string())
                                                .executes(context -> demo(
                                                        context,
                                                        ordered(EntityArgument.getEntities(context, "targets")),
                                                        StringArgumentType.getString(context, "attackerAnimation"),
                                                        StringArgumentType.getString(context, "victimAnimation")))))))
                .then(Commands.literal("clip").executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    if (SequenceDemo.playClip(player) == null) {
                        context.getSource().sendFailure(Component.literal("the clip could not be played here"));
                        return 0;
                    }
                    return 1;
                }))
                .then(Commands.literal("pause").executes(context -> each(context, "paused", SequencePlayer::pause)))
                .then(Commands.literal("resume").executes(context -> each(context, "resumed", SequencePlayer::resume)))
                .then(Commands.literal("stop").executes(context -> each(context, "stopped", SequencePlayer::stop)))
                .then(Commands.literal("seek")
                        .then(Commands.argument("seconds", FloatArgumentType.floatArg(0f))
                                .executes(context -> {
                                    float seconds = FloatArgumentType.getFloat(context, "seconds");
                                    return each(context, "moved to " + seconds + " s", player -> player.seek(seconds));
                                })))
                .then(Commands.literal("rate")
                        .then(Commands.argument("rate", FloatArgumentType.floatArg(0f))
                                .executes(context -> {
                                    float rate = FloatArgumentType.getFloat(context, "rate");
                                    return each(context, "set to rate " + rate, player -> player.setRate(rate));
                                })));
    }

    private static List<Entity> ordered(Iterable<? extends Entity> entities) {
        List<Entity> list = new ArrayList<>();
        entities.forEach(list::add);
        return list;
    }

    private static int play(CommandContext<CommandSourceStack> context, List<Entity> targets) {
        CommandSourceStack source = context.getSource();
        ServerLevel level = source.getLevel();
        String ref = ResourceLocationArgument.getId(context, "sequence").toString();
        Sequence sequence = Sequences.find(ref, false);
        if (sequence == null) {
            source.sendFailure(Component.literal("there is no sequence '" + ref + "'"));
            return 0;
        }
        SequencePlayback playback = Sequences.play(level, ref);
        int next = 0;
        List<String> filled = new ArrayList<>();
        for (SequenceBinding binding : sequence.bindings()) {
            if (binding.kind() == SequenceBinding.Kind.ROLE && next < targets.size()) {
                playback.bind(binding.name(), targets.get(next));
                filled.add(binding.name() + " = #" + targets.get(next).getId());
                next++;
            }
        }
        Entity from = !targets.isEmpty() ? targets.get(0) : source.getEntity();
        if (from != null) {
            playback.origin(from);
        } else {
            playback.origin(source.getPosition(), source.getRotation().y);
        }
        if (source.getEntity() instanceof ServerPlayer player) {
            playback.viewers(player);
        }
        SequencePlayer playing = playback.start();
        if (playing == null) {
            source.sendFailure(Component.literal("'" + ref + "' could not be played"));
            return 0;
        }
        source.sendSuccess(
                () -> Component.literal("playing '" + ref + "' (" + sequence.duration() + " s)"
                        + (filled.isEmpty() ? "" : ": " + String.join(", ", filled))),
                true);
        return 1;
    }

    private static int demo(
            CommandContext<CommandSourceStack> context, List<Entity> targets, String attacker, String victim)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        if (!targets.isEmpty() && targets.size() < 2) {
            source.sendFailure(Component.literal("the demo wants two bodies: the first attacks the second"));
            return 0;
        }
        SequencePlayer playing = SequenceDemo.play(player, targets, attacker, victim);
        if (playing == null) {
            source.sendFailure(Component.literal("the demo could not be played here"));
            return 0;
        }
        source.sendSuccess(
                () -> Component.literal("playing the demo finisher (" + SequenceDemo.DURATION + " s)"), true);
        return 1;
    }

    private static int each(CommandContext<CommandSourceStack> context, String done, Consumer<SequencePlayer> action) {
        CommandSourceStack source = context.getSource();
        List<SequencePlayer> playing = Sequences.playing(source.getLevel());
        if (playing.isEmpty()) {
            source.sendFailure(Component.literal("no sequence is playing here"));
            return 0;
        }
        playing.forEach(action);
        source.sendSuccess(() -> Component.literal(playing.size() + " sequence(s) " + done), true);
        return playing.size();
    }
}
