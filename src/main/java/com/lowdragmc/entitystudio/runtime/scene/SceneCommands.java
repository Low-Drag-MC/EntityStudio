package com.lowdragmc.entitystudio.runtime.scene;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.TemplateMirrorArgument;
import net.minecraft.commands.arguments.TemplateRotationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

/**
 * {@code /es scene} (doc 65 §10.20, §10.26, §10.27): a scene put into the level the command runs in, as
 * {@code /place template} puts a structure — the box it fills starting at the position, turned and mirrored, over what
 * is there as the blocks argument says, with or without its entities, the entities already in its box cleared first or
 * not, its record kept or not — and the placements kept there: listed, found where they are, released.
 *
 * <pre>{@code
 * /es scene place es:arenas/wither ~ ~ ~ clockwise_90 none skip_air true
 * /es scene place es:arenas/wither ~ ~ ~ none none all true true false
 * /es scene placements
 * /es scene placements at ~ ~ ~
 * /es scene placements release 3
 * }</pre>
 */
public final class SceneCommands {

    private static final DynamicCommandExceptionType UNKNOWN_BLOCKS =
            new DynamicCommandExceptionType(given -> Component.literal("blocks is one of "
                    + Arrays.stream(ScenePlacing.BlockMode.values())
                            .map(ScenePlacing.BlockMode::argument)
                            .toList() + ", not " + given));

    private SceneCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("scene")
                .then(Commands.literal("place")
                        .then(Commands.argument("scene", ResourceLocationArgument.id())
                                .suggests(SceneCommands::suggestScenes)
                                .executes(context -> place(context, 0))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(context -> place(context, 1))
                                        .then(Commands.argument("rotation", TemplateRotationArgument.templateRotation())
                                                .executes(context -> place(context, 2))
                                                .then(Commands.argument(
                                                                "mirror", TemplateMirrorArgument.templateMirror())
                                                        .executes(context -> place(context, 3))
                                                        .then(Commands.argument("blocks", StringArgumentType.word())
                                                                .suggests(SceneCommands::suggestBlocks)
                                                                .executes(context -> place(context, 4))
                                                                .then(Commands.argument(
                                                                                "entities", BoolArgumentType.bool())
                                                                        .executes(context -> place(context, 5))
                                                                        .then(Commands.argument(
                                                                                        "clear_entities",
                                                                                        BoolArgumentType.bool())
                                                                                .executes(context -> place(context, 6))
                                                                                .then(Commands.argument(
                                                                                                "record",
                                                                                                BoolArgumentType.bool())
                                                                                        .executes(
                                                                                                context -> place(
                                                                                                        context,
                                                                                                        7)))))))))))
                .then(Commands.literal("placements")
                        .executes(SceneCommands::placements)
                        .then(Commands.literal("at")
                                .executes(context -> placementsAt(
                                        context,
                                        BlockPos.containing(context.getSource().getPosition())))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(context ->
                                                placementsAt(context, BlockPosArgument.getBlockPos(context, "pos")))))
                        .then(Commands.literal("release")
                                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                                        .suggests(SceneCommands::suggestPlacements)
                                        .executes(SceneCommands::release))));
    }

    private static CompletableFuture<Suggestions> suggestScenes(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggestResource(SceneLoader.list(), builder);
    }

    private static CompletableFuture<Suggestions> suggestBlocks(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(
                Arrays.stream(ScenePlacing.BlockMode.values()).map(ScenePlacing.BlockMode::argument), builder);
    }

    private static CompletableFuture<Suggestions> suggestPlacements(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(
                ScenePlacements.of(context.getSource().getLevel()).all().stream()
                        .map(placement -> Integer.toString(placement.id())),
                builder);
    }

    /**
     * Started at once, told of once it is all in: a large one goes in over several ticks. {@code given} is how many of
     * the arguments after the scene there are; the rest are as {@code /place template} has them, every block, its
     * entities too, nothing cleared first, its record kept.
     */
    private static int place(CommandContext<CommandSourceStack> context, int given) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ResourceLocation scene = ResourceLocationArgument.getId(context, "scene");
        BlockPos at =
                given >= 1 ? BlockPosArgument.getBlockPos(context, "pos") : BlockPos.containing(source.getPosition());
        Rotation rotation = given >= 2 ? TemplateRotationArgument.getRotation(context, "rotation") : Rotation.NONE;
        Mirror mirror = given >= 3 ? TemplateMirrorArgument.getMirror(context, "mirror") : Mirror.NONE;
        ScenePlacing.BlockMode blocks = ScenePlacing.BlockMode.ALL;
        if (given >= 4) {
            String argument = StringArgumentType.getString(context, "blocks");
            blocks = ScenePlacing.BlockMode.byArgument(argument);
            if (blocks == null) {
                throw UNKNOWN_BLOCKS.create(argument);
            }
        }
        boolean entities = given < 5 || BoolArgumentType.getBool(context, "entities");
        boolean clearEntities = given >= 6 && BoolArgumentType.getBool(context, "clear_entities");
        boolean record = given < 7 || BoolArgumentType.getBool(context, "record");
        ServerLevel level = source.getLevel();
        ScenePlacing.place(
                        level,
                        scene,
                        at,
                        rotation,
                        mirror,
                        ScenePlacing.Options.DEFAULT
                                .withBlocks(blocks)
                                .withEntities(entities)
                                .withClearEntities(clearEntities)
                                .withRecord(record))
                .whenComplete((placed, failed) -> {
                    Throwable why = failed instanceof CompletionException && failed.getCause() != null
                            ? failed.getCause()
                            : failed;
                    if (why instanceof ScenePlacing.Refused refused) {
                        source.sendFailure(refused.reason());
                    } else if (why != null) {
                        source.sendFailure(Component.literal("could not place " + scene + ": " + why.getMessage()));
                    } else {
                        source.sendSuccess(() -> Component.literal("placed " + describe(placed)), true);
                    }
                });
        return 1;
    }

    private static String describe(ScenePlacement placement) {
        return placement + ": " + placement.objects().size() + " object(s), "
                + placement.anchors().size() + " anchor(s), "
                + placement.later().size() + " kept for later";
    }

    private static int placements(CommandContext<CommandSourceStack> context) {
        Collection<ScenePlacement> all =
                ScenePlacements.of(context.getSource().getLevel()).all();
        return list(context.getSource(), all, "no scene placement is kept in this level");
    }

    private static int placementsAt(CommandContext<CommandSourceStack> context, BlockPos pos) {
        List<ScenePlacement> found =
                ScenePlacements.of(context.getSource().getLevel()).at(pos);
        return list(
                context.getSource(),
                found,
                "no scene placement kept here holds " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
    }

    private static int list(CommandSourceStack source, Collection<ScenePlacement> placements, String none) {
        if (placements.isEmpty()) {
            source.sendSuccess(() -> Component.literal(none), false);
            return 0;
        }
        for (ScenePlacement placement : placements) {
            source.sendSuccess(() -> Component.literal(describe(placement)), false);
        }
        return placements.size();
    }

    private static int release(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        int id = IntegerArgumentType.getInteger(context, "id");
        if (!ScenePlacements.of(source.getLevel()).release(id)) {
            source.sendFailure(Component.literal("no scene placement #" + id + " is kept in this level"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("released scene placement #" + id), true);
        return 1;
    }
}
