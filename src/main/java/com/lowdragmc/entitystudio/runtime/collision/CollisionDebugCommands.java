package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/**
 * <b>{@code /es collision ...}</b> — Unreal's collision console commands (doc 41 §13.3):
 * <ul>
 *   <li>{@code tracetag <name>} — {@code TraceTag}: every query tagged {@code name} draws itself; with
 *       no name, none does. A trace or overlap node is tagged with its own id ({@code es_line_trace}).</li>
 *   <li>{@code tracetagall} — {@code TraceTagAll}: every query draws itself, tagged or not; again to stop.</li>
 *   <li>{@code flushpersistentdebuglines} — {@code FlushPersistentDebugLines}.</li>
 * </ul>
 */
public final class CollisionDebugCommands {

    private CollisionDebugCommands() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("collision")
                .then(Commands.literal("tracetag")
                        .executes(context -> traceTag(context.getSource(), ""))
                        .then(Commands.argument("tag", StringArgumentType.word())
                                .executes(context -> traceTag(context.getSource(),
                                        StringArgumentType.getString(context, "tag")))))
                .then(Commands.literal("tracetagall")
                        .executes(context -> {
                            boolean all = !CollisionDebug.traceTagAll();
                            CollisionDebug.setTraceTagAll(all);
                            context.getSource().sendSuccess(() -> Component.literal(all
                                    ? "every query draws itself" : "queries draw themselves by tag only"), false);
                            return 1;
                        }))
                .then(Commands.literal("flushpersistentdebuglines")
                        .executes(context -> {
                            DebugDraw.flushPersistent();
                            context.getSource().sendSuccess(() -> Component.literal("persistent debug lines flushed"),
                                    false);
                            return 1;
                        }));
    }

    private static int traceTag(CommandSourceStack source, String tag) {
        CollisionDebug.setTraceTag(tag);
        source.sendSuccess(() -> Component.literal(tag.isEmpty() ? "no trace tag is drawn"
                : "drawing every query tagged " + tag), false);
        return 1;
    }
}
