package com.lowdragmc.entitystudio.dev;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.dev.navbench.NavBench;
import com.lowdragmc.entitystudio.dev.navbench.NavBenchCommands;
import com.lowdragmc.entitystudio.dev.navbench.NavBenchHooks;
import com.lowdragmc.entitystudio.dev.navbench.NavBenchWalker;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESCommands;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * The {@code /es} commands only a development run has: what drives the tests and the examples, added to the
 * production tree ({@code ESCommands}) under the same operator level.
 *
 * <p>This package, like the examples ({@code gui/editor/example}) and the tests, is left out of the jar (build.gradle),
 * so a game as it ships has neither the commands nor the code behind them. The check on {@code production} is for a
 * build that forgot to.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class DevCommands {

    private DevCommands() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        if (FMLEnvironment.production) {
            return;
        }
        event.getDispatcher().register(create());
    }

    /** The navigation bench's walker and hooks, where common setup registered them before they moved here. */
    @EventBusSubscriber(modid = EntityStudio.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {

        private Setup() {}

        @SubscribeEvent
        public static void onCommonSetup(FMLCommonSetupEvent event) {
            if (!NavBench.enabled()) {
                return;
            }
            event.enqueueWork(() -> {
                NavBenchWalker.register();
                NavBenchHooks.register();
            });
        }
    }

    /** Merged into the production {@code /es}: brigadier joins two registrations of one literal. */
    private static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("es")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("nav").then(NavBenchCommands.create()))
                .then(LooksCommand.create())
                .then(Commands.literal("bench")
                        .then(Commands.argument("prefab", ResourceLocationArgument.id())
                                .suggests((context, builder) ->
                                        SharedSuggestionProvider.suggestResource(PrefabLoader.list(), builder))
                                .then(Commands.argument("blueprint", StringArgumentType.string())
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 4096))
                                                .executes(DevCommands::bench)))))
                .then(Commands.literal("jump").executes(DevCommands::jump))
                .then(Commands.literal("walk")
                        .then(Commands.argument("speed", FloatArgumentType.floatArg(0f, 20f))
                                .executes(DevCommands::walk)))
                .then(Commands.literal("hold")
                        .then(Commands.argument("flag", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        List.of("jump", "sneak", "sprint", "descend"), b))
                                .then(Commands.argument("down", BoolArgumentType.bool())
                                        .executes(DevCommands::hold))))
                .then(Commands.literal("sequence")
                        .then(Commands.literal("demo")
                                .executes(context -> demo(context, List.of(), "", ""))
                                .then(Commands.argument("targets", EntityArgument.entities())
                                        .executes(context -> demo(context, targets(context), "", ""))
                                        .then(Commands.argument("attackerAnimation", StringArgumentType.string())
                                                .executes(context -> demo(
                                                        context,
                                                        targets(context),
                                                        StringArgumentType.getString(context, "attackerAnimation"),
                                                        ""))
                                                .then(Commands.argument("victimAnimation", StringArgumentType.string())
                                                        .executes(context -> demo(
                                                                context,
                                                                targets(context),
                                                                StringArgumentType.getString(
                                                                        context, "attackerAnimation"),
                                                                StringArgumentType.getString(
                                                                        context, "victimAnimation")))))))
                        .then(Commands.literal("clip").executes(context -> {
                            ServerPlayer player = context.getSource().getPlayerOrException();
                            if (SequenceDemo.playClip(player) == null) {
                                context.getSource().sendFailure(Component.literal("the clip could not be played here"));
                                return 0;
                            }
                            return 1;
                        })));
    }

    /**
     * Spawns a grid of subjects for the performance bench (doc 08 §6.1). A grid, not a pile: overlapping entities let
     * culling or the depth buffer hide the cost, and the number wanted is what N visible animated characters cost.
     */
    private static int bench(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        int count = IntegerArgumentType.getInteger(context, "count");
        ResourceLocation prefabRef = ResourceLocationArgument.getId(context, "prefab");
        String blueprintRef = StringArgumentType.getString(context, "blueprint");
        var at = source.getPosition();
        var facing = Vec3.directionFromRotation(0f, source.getRotation().y);
        int side = (int) Math.ceil(Math.sqrt(count));
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            StudioEntity entity = ESEntities.STUDIO_ENTITY.get().create(source.getLevel());
            if (entity == null) {
                continue;
            }
            // laid out in front of the viewer so they are all on screen at once
            double offsetX = (i % side - side / 2.0) * 1.5;
            double offsetZ = (i / side) * 1.5 + 4.0;
            entity.moveTo(
                    at.x + facing.x * offsetZ - facing.z * offsetX,
                    at.y,
                    at.z + facing.z * offsetZ + facing.x * offsetX,
                    source.getRotation().y,
                    0f);
            entity.setPrefabRef(prefabRef);
            entity.setBlueprintOverride(blueprintRef);
            // held in place: subjects falling into whatever terrain is there are culled differently every run, which
            // reads as a performance change
            entity.setNoGravity(true);
            source.getLevel().addFreshEntity(entity);
            spawned++;
        }
        int total = spawned;
        source.sendSuccess(() -> Component.literal("bench: spawned " + total), false);
        return spawned;
    }

    /** One jump. Edge-triggered by the solver, so this is a press and a release. */
    private static int jump(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = ESCommands.nearest(context.getSource());
        var movement = entity == null ? null : entity.movement();
        if (movement == null) {
            context.getSource()
                    .sendFailure(Component.literal("no movement component — attach a prefab "
                            + "that has one: /es mount @e[type=es:studio_entity,limit=1] body <prefab> replace"));
            return 0;
        }
        movement.pulseIntentFlag(MoveFlags.JUMP);
        context.getSource().sendSuccess(() -> Component.literal("jump"), true);
        return 1;
    }

    /**
     * Walks the nearest subject forward at a fixed speed, through the {@code walk_forward} component on its prefab:
     * a component is the only way anything drives a mover.
     */
    private static int walk(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = ESCommands.nearest(context.getSource());
        var walker = entity == null ? null : ESEntityRuntime.find(entity, WalkForwardComponent.class);
        if (walker == null) {
            context.getSource()
                    .sendFailure(Component.literal(
                            "nothing nearby carries a walk_forward component — it goes on the prefab"));
            return 0;
        }
        float speed = FloatArgumentType.getFloat(context, "speed");
        walker.setSpeed(speed);
        context.getSource()
                .sendSuccess(() -> Component.literal("walking at " + speed + " on #" + entity.getId()), false);
        return 1;
    }

    /**
     * Holds a movement flag down on the nearest subject, over whatever is steering it. Not {@code /es flag}, which sets
     * an animation variable: this is an input to the mover, whose modes react to it.
     *
     * <p>Through {@code commandIntentFlag}, not {@code setIntentFlag}: the per-tick gather overwrites the ordinary
     * intent, so on a mover with a producer (most of them) the flag would vanish the next tick.
     */
    private static int hold(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = ESCommands.nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio_entity nearby"));
            return 0;
        }
        var mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            context.getSource()
                    .sendFailure(Component.literal("no movement component — attach a prefab that carries one"));
            return 0;
        }
        String name = StringArgumentType.getString(context, "flag");
        int flag =
                switch (name.toLowerCase(Locale.ROOT)) {
                    case "jump" -> MoveFlags.JUMP;
                    case "sneak" -> MoveFlags.SNEAK;
                    case "sprint" -> MoveFlags.SPRINT;
                    case "descend" -> MoveFlags.DESCEND;
                    default -> 0;
                };
        if (flag == 0) {
            context.getSource()
                    .sendFailure(Component.literal("unknown flag '" + name + "' (jump, sneak, sprint, descend)"));
            return 0;
        }
        boolean down = BoolArgumentType.getBool(context, "down");
        mover.commandIntentFlag(flag, down);
        context.getSource()
                .sendSuccess(
                        () -> Component.literal(name + (down ? " held" : " released") + " on #" + entity.getId()),
                        true);
        return 1;
    }

    private static List<Entity> targets(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return new ArrayList<>(EntityArgument.getEntities(context, "targets"));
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
}
