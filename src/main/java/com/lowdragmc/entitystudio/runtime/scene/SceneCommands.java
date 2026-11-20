package com.lowdragmc.entitystudio.runtime.scene;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Collection;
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
 * {@code /es scene} (doc 65 §10.20): a scene put into the level the command runs in, as {@code /place template} puts a
 * structure — the box it fills starting at the position, turned and mirrored — and the scenes put there so far.
 *
 * <pre>{@code
 * /es scene place es:arenas/wither ~ ~ ~ clockwise_90 none
 * /es scene placements
 * }</pre>
 */
public final class SceneCommands {

    private SceneCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("scene")
                .then(Commands.literal("place")
                        .then(Commands.argument("scene", ResourceLocationArgument.id())
                                .suggests(SceneCommands::suggestScenes)
                                .executes(context -> place(
                                        context,
                                        BlockPos.containing(context.getSource().getPosition()),
                                        Rotation.NONE,
                                        Mirror.NONE))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(context -> place(
                                                context,
                                                BlockPosArgument.getBlockPos(context, "pos"),
                                                Rotation.NONE,
                                                Mirror.NONE))
                                        .then(Commands.argument("rotation", TemplateRotationArgument.templateRotation())
                                                .executes(context -> place(
                                                        context,
                                                        BlockPosArgument.getBlockPos(context, "pos"),
                                                        TemplateRotationArgument.getRotation(context, "rotation"),
                                                        Mirror.NONE))
                                                .then(Commands.argument(
                                                                "mirror", TemplateMirrorArgument.templateMirror())
                                                        .executes(context -> place(
                                                                context,
                                                                BlockPosArgument.getBlockPos(context, "pos"),
                                                                TemplateRotationArgument.getRotation(
                                                                        context, "rotation"),
                                                                TemplateMirrorArgument.getMirror(
                                                                        context, "mirror"))))))))
                .then(Commands.literal("placements").executes(SceneCommands::placements));
    }

    private static CompletableFuture<Suggestions> suggestScenes(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggestResource(SceneLoader.list(), builder);
    }

    /** Started at once, told of once it is all in: a large one goes in over several ticks. */
    private static int place(
            CommandContext<CommandSourceStack> context, BlockPos at, Rotation rotation, Mirror mirror) {
        CommandSourceStack source = context.getSource();
        ResourceLocation scene = ResourceLocationArgument.getId(context, "scene");
        ServerLevel level = source.getLevel();
        ScenePlacing.place(level, scene, at, rotation, mirror).whenComplete((placed, failed) -> {
            Throwable why =
                    failed instanceof CompletionException && failed.getCause() != null ? failed.getCause() : failed;
            if (why instanceof ScenePlacing.Refused refused) {
                source.sendFailure(refused.reason());
            } else if (why != null) {
                source.sendFailure(Component.literal("could not place " + scene + ": " + why.getMessage()));
            } else {
                source.sendSuccess(
                        () -> Component.literal(
                                "placed " + placed + ": " + placed.objects().size() + " object(s), "
                                        + placed.anchors().size() + " anchor(s), "
                                        + placed.later().size()
                                        + " kept for later"),
                        true);
            }
        });
        return 1;
    }

    private static int placements(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        Collection<ScenePlacement> all = ScenePlacements.of(source.getLevel()).all();
        if (all.isEmpty()) {
            source.sendSuccess(() -> Component.literal("no scene has been placed in this level"), false);
            return 0;
        }
        for (ScenePlacement placement : all) {
            source.sendSuccess(() -> Component.literal(placement.toString()), false);
        }
        return all.size();
    }
}
