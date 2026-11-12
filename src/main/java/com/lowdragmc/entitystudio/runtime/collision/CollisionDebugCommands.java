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
 *       no name, none does. A trace or overlap function is tagged with its name ({@code lineTraceByChannel}).</li>
 *   <li>{@code tracetagall} — {@code TraceTagAll}: every query draws itself, tagged or not; again to stop.</li>
 *   <li>{@code flushpersistentdebuglines} — {@code FlushPersistentDebugLines}.</li>
 *   <li>{@code stats} — which backend answers queries here (or why none does), then every collision world on
 *       this machine: its volumes by state and the last whole
 *       tick's work ({@link CollisionStats}). Both sides in single player; on a dedicated server, the
 *       server's.</li>
 * </ul>
 */
public final class CollisionDebugCommands {

    private CollisionDebugCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("collision")
                .then(Commands.literal("tracetag")
                        .executes(context -> traceTag(context.getSource(), ""))
                        .then(Commands.argument("tag", StringArgumentType.word())
                                .executes(context ->
                                        traceTag(context.getSource(), StringArgumentType.getString(context, "tag")))))
                .then(Commands.literal("tracetagall").executes(context -> {
                    boolean all = !CollisionDebug.traceTagAll();
                    CollisionDebug.setTraceTagAll(all);
                    context.getSource()
                            .sendSuccess(
                                    () -> Component.literal(
                                            all ? "every query draws itself" : "queries draw themselves by tag only"),
                                    false);
                    return 1;
                }))
                .then(Commands.literal("flushpersistentdebuglines").executes(context -> {
                    DebugDraw.flushPersistent();
                    context.getSource().sendSuccess(() -> Component.literal("persistent debug lines flushed"), false);
                    return 1;
                }))
                // Unreal's ts.debug.PrintTargetingDebugToLog: every finished search, task by task, in the log
                .then(Commands.literal("targetinglog").executes(context -> {
                    boolean on = !com.lowdragmc.entitystudio.runtime.targeting.Targeting.logResults;
                    com.lowdragmc.entitystudio.runtime.targeting.Targeting.logResults = on;
                    context.getSource()
                            .sendSuccess(
                                    () -> Component.literal(
                                            on
                                                    ? "every targeting search is written to the log — draw its queries with "
                                                            + "tracetag "
                                                            + com.lowdragmc.entitystudio.runtime.targeting.Targeting
                                                                    .TRACE_TAG
                                                    : "targeting searches are no longer logged"),
                                    false);
                    return 1;
                }))
                .then(Commands.literal("stats").executes(context -> {
                    // first, whether queries can be answered here at all — a server admin's question
                    String backend = CollisionWorld.backend().describe();
                    context.getSource().sendSuccess(() -> Component.literal("backend: " + backend), false);
                    var lines = CollisionStats.report();
                    if (lines.isEmpty()) {
                        context.getSource()
                                .sendSuccess(
                                        () -> Component.literal(
                                                "no collision world on this machine — nothing has placed a volume"),
                                        false);
                    }
                    for (String line : lines) {
                        context.getSource().sendSuccess(() -> Component.literal(line), false);
                    }
                    return lines.size();
                }));
    }

    private static int traceTag(CommandSourceStack source, String tag) {
        CollisionDebug.setTraceTag(tag);
        source.sendSuccess(
                () -> Component.literal(tag.isEmpty() ? "no trace tag is drawn" : "drawing every query tagged " + tag),
                false);
        return 1;
    }
}
