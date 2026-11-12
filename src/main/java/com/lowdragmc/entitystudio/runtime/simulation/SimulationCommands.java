package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Arrays;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;

/**
 * {@code /es sim start <prefab> [play|place_living|place_prop] [flat|world]} and {@code /es sim stop}
 * (doc 63 §5.5).
 */
public final class SimulationCommands {

    private SimulationCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("sim")
                .then(Commands.literal("start")
                        .then(Commands.argument("prefab", ResourceLocationArgument.id())
                                .suggests((context, builder) ->
                                        SharedSuggestionProvider.suggestResource(PrefabLoader.list(), builder))
                                .executes(context -> start(context, null, null))
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                names(SimulationMode.values()), builder))
                                        .executes(context ->
                                                start(context, StringArgumentType.getString(context, "mode"), null))
                                        .then(Commands.argument("stage", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        names(SimulationStage.values()), builder))
                                                .executes(context -> start(
                                                        context,
                                                        StringArgumentType.getString(context, "mode"),
                                                        StringArgumentType.getString(context, "stage")))))))
                .then(Commands.literal("stop").executes(SimulationCommands::stop));
    }

    private static int start(
            CommandContext<CommandSourceStack> context, @Nullable String modeName, @Nullable String stageName)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ResourceLocation prefab = ResourceLocationArgument.getId(context, "prefab");
        if (!Simulations.canRead(prefab)) {
            context.getSource()
                    .sendFailure(Component.literal("the server cannot read prefab " + prefab + " — it looked in "
                            + PrefabLoader.fileFor(prefab)));
            return 0;
        }
        SimulationMode mode =
                modeName == null ? Simulations.recommend(prefab) : named(SimulationMode.values(), modeName);
        if (mode == null) {
            context.getSource()
                    .sendFailure(
                            Component.literal("no such mode '" + modeName + "' — play, place_living or place_prop"));
            return 0;
        }
        SimulationStage stage = stageName == null ? SimulationStage.FLAT : named(SimulationStage.values(), stageName);
        if (stage == null) {
            context.getSource().sendFailure(Component.literal("no such stage '" + stageName + "' — flat or world"));
            return 0;
        }
        if (Simulations.start(player, prefab, mode, stage) == null) {
            context.getSource().sendFailure(Component.literal("could not move you into the sandbox"));
            return 0;
        }
        context.getSource()
                .sendSuccess(
                        () -> Component.literal("simulating " + prefab + " ("
                                + mode.getSerializedName() + ", " + stage.getSerializedName()
                                + ") — /es sim stop, or Stop Simulation in the pause menu, ends it"),
                        false);
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!Simulations.isSimulating(player)) {
            context.getSource().sendFailure(Component.literal("you are not simulating anything"));
            return 0;
        }
        if (Simulations.isSimulating(Simulations.stop(player))) {
            context.getSource().sendFailure(Component.literal("could not move you home"));
            return 0;
        }
        return 1;
    }

    private static String[] names(StringRepresentable[] values) {
        return Arrays.stream(values).map(StringRepresentable::getSerializedName).toArray(String[]::new);
    }

    @Nullable
    private static <T extends StringRepresentable> T named(T[] values, String name) {
        return Arrays.stream(values)
                .filter(value -> value.getSerializedName().equals(name))
                .findFirst()
                .orElse(null);
    }
}
