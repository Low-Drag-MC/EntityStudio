package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.Comparator;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * The vertical slice's driver (design doc 16 §7): spawn a subject, then write its context by hand.
 *
 * <p>Deliberately a command rather than a hookup to the real player. The slice exists to expose
 * runtime problems — entity transform semantics, tick versus render frame, the server having no
 * assets, replication — and wiring the player in at the same time would add input handling,
 * prediction and camera modes, so that the first failure could not be attributed to either half.
 *
 */
public final class ESCommands {

    private ESCommands() {}

    private static final com.mojang.brigadier.exceptions.SimpleCommandExceptionType UNKNOWN_POLICY =
            new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(
                    Component.literal("unknown mount flags — expected one of "
                            + String.join(", ", ESMountFlags.names())
                            + ", or several joined with '+' (control+hide_self_render)"));
    private static final com.mojang.brigadier.exceptions.SimpleCommandExceptionType EMPTY_ID =
            new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(
                    Component.literal("a mount needs a non-empty id — it is how it is removed again"));

    /**
     * Throws on an unrecognised name rather than falling back.
     *
     * <p>{@code ESMountFlags.fromNames} does tolerate unknown names, and is right to: that is the
     * wire and disk path, where a bit from a newer version beats refusing to load the mount at all.
     * This is user input, where a silent fallback means a typo answers "mounted (additive)" and the
     * author concludes the flag is broken.
     */
    private static int flagsArg(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        int flags = ESMountFlags.parse(StringArgumentType.getString(context, "flags"));
        if (flags < 0) {
            throw UNKNOWN_POLICY.create();
        }
        return flags;
    }

    /**
     * Hangs an EntityStudio prefab on <b>any</b> entity — a pig, a boat, a player.
     *
     * <p>Takes an entity selector rather than finding the nearest {@code StudioEntity}, because the
     * whole point of {@link IESEntity} is that the host does not have to be one of ours. The server
     * resolves no asset here: it stores an id, a prefab name and a set of flags.
     */
    private static int mount(CommandContext<CommandSourceStack> context, int flags)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        ResourceLocation prefab = net.minecraft.commands.arguments.ResourceLocationArgument.getId(context, "prefab");
        // validated before the loop: ESMount's constructor throws on an empty id, and doing that
        // halfway through a multi-target selector would leave some entities mutated and replicated
        // and report only "an unexpected error occurred"
        if (id.isEmpty()) {
            throw EMPTY_ID.create();
        }
        int count = 0;
        for (var entity : net.minecraft.commands.arguments.EntityArgument.getEntities(context, "targets")) {
            IESEntity.of(entity).addESMount(new ESMount(id, prefab, flags));
            count++;
        }
        final int mounted = count;
        context.getSource()
                .sendSuccess(
                        () -> Component.literal("mounted '" + prefab + "' as '" + id + "' ("
                                + ESMountFlags.describe(flags) + ") on " + mounted + " entities"),
                        true);
        // Said here rather than left to be discovered: a mount is a name on an attachment, so it
        // is accepted whatever the id says, and a prefab the server cannot open produces
        // an entity that looks mounted and shows nothing. That is indistinguishable from the model
        // being invisible for some other reason, which is a long afternoon.
        if (!BuiltInPrefabs.has(prefab) && ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString()) == null) {
            context.getSource()
                    .sendFailure(Component.literal("...but the server cannot read that prefab. It looked in "
                            + PrefabLoader.fileFor(prefab)
                            + ". Run '/es status' once it is mounted to see what built."));
        }
        return count;
    }

    /**
     * Every prefab installed on this side, offered as you type.
     *
     * <p>Worth the ten lines: the whole reason a prefab is named by a {@link
     * ResourceLocation} is that it is a name rather than a path, and a name
     * you have to remember exactly is barely better than a path. Brigadier gives this away once the
     * argument type is right.
     */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestPrefabs(
            CommandContext<CommandSourceStack> context, com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        return net.minecraft.commands.SharedSuggestionProvider.suggestResource(PrefabLoader.list(), builder);
    }

    private static int unmount(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        int count = 0;
        for (var entity : net.minecraft.commands.arguments.EntityArgument.getEntities(context, "targets")) {
            if (IESEntity.of(entity).removeESMount(id)) {
                count++;
            }
        }
        final int removed = count;
        context.getSource()
                .sendSuccess(() -> Component.literal("removed '" + id + "' from " + removed + " entities"), true);
        return count;
    }

    /**
     * Walks the nearest subject forward at a fixed speed — the stand-in for an AI until there is one.
     *
     * <p>Writes a component on the entity's prefab, which is the only way anything drives a mover.
     * It used to write a replicated tag on {@code StudioEntity} that the entity itself turned into
     * intent, with a second, cruder implementation beside it for entities that had no mover at all.
     */
    private static int walk(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        var walker = entity == null
                ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.find(
                        entity, com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent.class);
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
     * <b>What tags a body holds</b> — Unreal's {@code showdebug abilitysystem}, the half of it that
     * exists so far. Both layers, with counts, so "why is this ability blocked" can be answered at
     * the console rather than in a debugger: a window that is open shows up here as a local tag, a
     * decision the server made as a replicated one.
     */
    private static int tags(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        int shown = 0;
        for (net.minecraft.world.entity.Entity target :
                net.minecraft.commands.arguments.EntityArgument.getEntities(context, "targets")) {
            var system = com.lowdragmc.entitystudio.runtime.ability.AbilitySystems.of(target);
            if (system == null) {
                context.getSource()
                        .sendSuccess(
                                () -> Component.literal("#" + target.getId() + " "
                                        + target.getName().getString() + ": no ability system"),
                                false);
                continue;
            }
            String line = "#" + target.getId() + " " + target.getName().getString() + " local " + system.localTags()
                    + " replicated " + system.replicatedTags();
            context.getSource().sendSuccess(() -> Component.literal(line), false);
            shown++;
        }
        return shown;
    }

    /**
     * <b>What a body's numbers are</b> — Unreal's {@code showdebug abilitysystem} as a listing, and
     * the answer to "did that press do anything".
     *
     * <p>Both values per attribute, because the pair is the whole design: the base is what a
     * permanent change left it at, the current is that seen through every modifier on it, and their
     * difference <i>is</i> the buffs. A readout of one number could not tell a body that has been
     * hurt from one that is debuffed.
     */
    private static int attributes(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        int shown = 0;
        for (net.minecraft.world.entity.Entity target :
                net.minecraft.commands.arguments.EntityArgument.getEntities(context, "targets")) {
            var system = com.lowdragmc.entitystudio.runtime.ability.AbilitySystems.of(target);
            if (system == null) {
                context.getSource()
                        .sendSuccess(
                                () -> Component.literal("#" + target.getId() + " "
                                        + target.getName().getString() + ": no ability system"),
                                false);
                continue;
            }
            var attributes = system.attributes();
            java.util.List<String> ids = new java.util.ArrayList<>(attributes.ids());
            java.util.Collections.sort(ids);
            StringBuilder line = new StringBuilder(
                    "#" + target.getId() + " " + target.getName().getString());
            for (String id : ids) {
                float base = attributes.base(id);
                float current = attributes.current(id);
                line.append("  ").append(id).append('=').append(current);
                if (base != current) {
                    // only when they differ: printing "20/20" for every attribute on every body
                    // buries the one line that matters
                    line.append(" (base ").append(base).append(')');
                }
            }
            for (var spec : system.abilities()) {
                line.append("  ").append(spec.def().id());
                // ⚠️ Three states, not two. "Active" alone cannot tell a wind-up from an ability
                // whose graph reached a dead end and will never end itself — and those are opposite
                // bugs with the same symptom, which is that the key stops working. Waiting only when every run of it
                // is: one run winding up must not hide another that reached a dead end beside it.
                boolean waiting = system.activations(spec.handle()).stream().allMatch(run -> run.isWaiting());
                line.append(!spec.isActive() ? "[ready]" : waiting ? "[waiting]" : "[active]");
                if (spec.activeCount() > 1) {
                    // a Per Execution ability running more than once at a time
                    line.append('x').append(spec.activeCount());
                }
            }
            // ⚠️ Effects and tags after the numbers, because "why is it going down" is the question
            // an attribute listing raises and cannot answer: a damage-over-time is three seconds of
            // an attribute moving on its own, and without its line the reading looks like a bug.
            for (var effect : system.active()) {
                line.append("  ").append(effect.def().id());
                if (effect.stacks() > 1) {
                    line.append(" x").append(effect.stacks());
                }
                if (effect.def().duration() == com.lowdragmc.entitystudio.core.effects.EffectDuration.HAS_DURATION) {
                    line.append(String.format(" %.1fs", effect.remainingSeconds()));
                }
                if (effect.isInhibited()) {
                    line.append("[dormant]");
                }
            }
            var owned = system.ownedTags();
            if (!owned.isEmpty()) {
                line.append("  tags ").append(owned);
            }
            String text = line.toString();
            context.getSource().sendSuccess(() -> Component.literal(text), false);
            shown++;
        }
        return shown;
    }

    /**
     * <b>Where a body is being warped to</b> — Unreal's {@code a.MotionWarping.Debug} as a listing:
     * the warp targets it carries, the conditions on them, and the windows its montage move has
     * open right now, so "why did the lunge stop short" can be read off rather than guessed.
     *
     * <p>Written by {@code WarpListing}, which the debugger's Motion Warping section reads its text from
     * too ({@code MotionWarpingReading}) — the two say the same thing the same way.
     */
    private static int warp(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        int shown = 0;
        for (net.minecraft.world.entity.Entity target :
                net.minecraft.commands.arguments.EntityArgument.getEntities(context, "targets")) {
            String head = "#" + target.getId() + " " + target.getName().getString();
            var warping = com.lowdragmc.entitystudio.runtime.warp.MotionWarpings.of(target);
            if (warping == null) {
                context.getSource().sendSuccess(() -> Component.literal(head + ": no motion warping component"), false);
                continue;
            }
            java.util.List<com.lowdragmc.entitystudio.core.warp.MotionWarping> plays = new java.util.ArrayList<>();
            for (var move : com.lowdragmc.entitystudio.runtime.warp.MotionWarpings.montageMoves(
                    ESEntityRuntime.drivingMover(target))) {
                plays.add(move.warping());
            }
            String text = head + " "
                    + com.lowdragmc.entitystudio.core.warp.WarpListing.line(
                            warping.warpTargets(), warping.switchOffConditions(), plays);
            context.getSource().sendSuccess(() -> Component.literal(text), false);
            shown++;
        }
        return shown;
    }

    /** One jump. Edge-triggered by the solver, so this is a press and a release. */
    private static int jump(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        var movement = entity == null ? null : entity.movement();
        if (movement == null) {
            context.getSource()
                    .sendFailure(
                            Component.literal(
                                    "no movement component — attach a prefab "
                                            + "that has one: /es mount @e[type=entitystudio:studio_entity,limit=1] body <prefab> replace"));
            return 0;
        }
        movement.pulseIntentFlag(com.lowdragmc.entitystudio.core.movement.MoveFlags.JUMP);
        context.getSource().sendSuccess(() -> Component.literal("jump"), true);
        return 1;
    }

    /**
     * Hands the caller the controls of something.
     *
     * <p>Permission is checked once, here, at the moment the relationship is made — after which the
     * driver may steer that entity from anywhere, with no distance check. That is deliberate:
     * possession is remote control, and a range limit would forbid the case it exists for.
     */

    /**
     * <b>Every entity throws away the trees it built and builds them again</b> — the authoring loop's
     * reload, for "I changed the prefab in the editor, show me".
     *
     * <p>Both sides, because both sides build their own tree: the server does its levels here and
     * every client is told to do the same ({@link ESReloadPrefabsPayload}). A reload that ran on one
     * end only would leave the other drawing the old prefab, and on a single-player world the end an
     * author is looking at is the client's.
     *
     * <p>⚠️ <b>What it does not do is re-read the file.</b> It drops what was built from the library
     * and asks the library again, so what an author sees is whatever the library holds now — which
     * after a save in the editor is the new asset. An asset edited on disk behind the editor's back
     * is a different question and this is not it.
     *
     * <p>⚠️ The mounts are entity data and are untouched, so nothing has to be worn again; a tree's
     * own live state (a montage half played, a layered move) does go, because it belonged to the tree
     * that was thrown away.
     *
     * <p>And what was derived from more than its own asset is derived again ({@code ESAssets.reloaded}): a state tree
     * keeps the node graphs it was compiled with until this, so a graph saved in the editor runs from here on.
     */
    private static int reload(CommandContext<CommandSourceStack> context) {
        MinecraftServer server = context.getSource().getServer();
        ESAssets.reloaded();
        int reloaded = 0;
        for (ServerLevel level : server.getAllLevels()) {
            reloaded += ESLevelRuntime.reloadPrefabs(level);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ESPackets.sendTo(player, ESReloadPrefabsPayload.INSTANCE);
        }
        int count = reloaded;
        context.getSource()
                .sendSuccess(
                        () -> Component.literal(
                                "reloaded the prefabs on " + count + " entit" + (count == 1 ? "y" : "ies")
                                        + " and told "
                                        + server.getPlayerList().getPlayers().size()
                                        + " client(s) to do the same"),
                        true);
        return 1;
    }

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("es")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("reload").executes(ESCommands::reload))
                .then(Commands.literal("spawn")
                        // ⚠️ `alive` first, as a branch rather than a trailing flag: brigadier
                        // cannot make an argument in the middle optional, and "spawn <prefab> true"
                        // would make the blueprint and the aliveness swap places depending on how
                        // many words were typed.
                        .then(Commands.literal("alive")
                                .then(Commands.argument(
                                                "prefab",
                                                net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                        .suggests(ESCommands::suggestPrefabs)
                                        .executes(context -> spawn(context, "", true))
                                        .then(Commands.argument("blueprint", StringArgumentType.string())
                                                .executes(context -> spawn(
                                                        context,
                                                        StringArgumentType.getString(context, "blueprint"),
                                                        true)))))
                        .then(Commands.argument(
                                        "prefab", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .suggests(ESCommands::suggestPrefabs)
                                .executes(context -> spawn(context, "", false))
                                .then(Commands.argument("blueprint", StringArgumentType.string())
                                        .executes(context -> spawn(
                                                context, StringArgumentType.getString(context, "blueprint"), false)))))
                .then(Commands.literal("mount")
                        .then(Commands.argument("targets", net.minecraft.commands.arguments.EntityArgument.entities())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .then(Commands.argument(
                                                        "prefab",
                                                        net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                                .suggests(ESCommands::suggestPrefabs)
                                                .executes(context -> mount(context, ESMountFlags.ADDITIVE))
                                                .then(Commands.argument("flags", StringArgumentType.word())
                                                        .suggests((c, b) ->
                                                                net.minecraft.commands.SharedSuggestionProvider.suggest(
                                                                        ESMountFlags.names(), b))
                                                        .executes(context -> mount(context, flagsArg(context))))))))
                .then(Commands.literal("unmount")
                        .then(Commands.argument("targets", net.minecraft.commands.arguments.EntityArgument.entities())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ESCommands::unmount))))
                .then(Commands.literal("jump").executes(ESCommands::jump))
                .then(Commands.literal("tags")
                        .then(Commands.argument("targets", net.minecraft.commands.arguments.EntityArgument.entities())
                                .executes(ESCommands::tags)))
                .then(Commands.literal("attr")
                        .then(Commands.argument("targets", net.minecraft.commands.arguments.EntityArgument.entities())
                                .executes(ESCommands::attributes)))
                .then(Commands.literal("warp")
                        .then(Commands.argument("targets", net.minecraft.commands.arguments.EntityArgument.entities())
                                .executes(ESCommands::warp)))
                .then(Commands.literal("walk")
                        .then(Commands.argument("speed", FloatArgumentType.floatArg(0f, 20f))
                                .executes(ESCommands::walk)))
                .then(Commands.literal("param")
                        .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("value", FloatArgumentType.floatArg())
                                        .executes(context -> setFloat(
                                                context,
                                                StringArgumentType.getString(context, "name"),
                                                FloatArgumentType.getFloat(context, "value"))))))
                .then(Commands.literal("flag")
                        .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("value", BoolArgumentType.bool())
                                        .executes(ESCommands::setFlag))))
                .then(Commands.literal("bench")
                        .then(Commands.argument(
                                        "prefab", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .suggests(ESCommands::suggestPrefabs)
                                .then(Commands.argument("blueprint", StringArgumentType.string())
                                        .then(Commands.argument(
                                                        "count",
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(
                                                                1, 4096))
                                                .executes(ESCommands::bench)))))
                .then(Commands.literal("hold")
                        .then(Commands.argument("flag", StringArgumentType.word())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        java.util.List.of("jump", "sneak", "sprint", "descend"), b))
                                .then(Commands.argument("down", BoolArgumentType.bool())
                                        .executes(ESCommands::hold))))
                .then(Commands.literal("status")
                        .executes(context -> status(context, context.getSource().getEntity()))
                        .then(Commands.argument("target", net.minecraft.commands.arguments.EntityArgument.entity())
                                .executes(context -> status(
                                        context,
                                        net.minecraft.commands.arguments.EntityArgument.getEntity(context, "target")))))
                .then(Commands.literal("gravity")
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(ESCommands::setGravity)))
                .then(Commands.literal("lock")
                        .then(Commands.literal("look")
                                .then(Commands.argument("locked", BoolArgumentType.bool())
                                        .executes(context -> setLock(context, true))))
                        .then(Commands.literal("move")
                                .then(Commands.argument("locked", BoolArgumentType.bool())
                                        .executes(context -> setLock(context, false))))
                        .then(Commands.literal("reset").executes(ESCommands::resetLocks)))
                .then(Commands.literal("movelog")
                        .executes(ESCommands::moveLogReport)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(ESCommands::setMoveLog)))
                .then(com.lowdragmc.entitystudio.runtime.collision.CollisionDebugCommands.create())
                .then(com.lowdragmc.entitystudio.runtime.ability.AbilityCheatCommands.ability())
                .then(com.lowdragmc.entitystudio.runtime.ability.AbilityCheatCommands.effect())
                .then(com.lowdragmc.entitystudio.runtime.navigation.NavDebugCommands.create())
                .then(com.lowdragmc.entitystudio.runtime.simulation.SimulationCommands.create())
                .then(Commands.literal("clear").executes(ESCommands::clear));
    }

    /**
     * Puts a prefab in the world as an entity of its own.
     *
     * @param alive spawn the {@link StudioLivingEntity} instead — a body with health, an attribute
     *              map and a {@code hurt()} that means something (doc 33 §22). It costs more per
     *              tick, so it is asked for rather than assumed: a prop, a platform or a decoration
     *              wants the other one.
     */
    private static int spawn(CommandContext<CommandSourceStack> context, String blueprintRef, boolean alive) {
        CommandSourceStack source = context.getSource();
        String what = alive ? "studio_living" : "studio_entity";
        StudioBodied entity = alive
                ? ESEntities.STUDIO_LIVING.get().create(source.getLevel())
                : ESEntities.STUDIO_ENTITY.get().create(source.getLevel());
        if (entity == null) {
            source.sendFailure(Component.literal("could not create " + what));
            return 0;
        }
        net.minecraft.world.entity.Entity self = entity.esSelf();
        // a few blocks in front, not on top of the caller: spawned at the exact source position the
        // camera sits inside the model, which renders as nothing at all
        var at = source.getPosition();
        var forward = net.minecraft.world.phys.Vec3.directionFromRotation(0f, source.getRotation().y);
        self.moveTo(at.x + forward.x * 3, at.y, at.z + forward.z * 3, source.getRotation().y, 0f);
        if (self instanceof net.minecraft.world.entity.LivingEntity living) {
            // its body and head that way too, as vanilla's own spawning does (EntityType.create): a mover starts from
            // the body's facing, and a body left as constructed is pulled by vanilla to fifty degrees off the look
            living.setYBodyRot(self.getYRot());
            living.setYHeadRot(self.getYRot());
        }
        entity.setBlueprintOverride(blueprintRef);
        source.getLevel().addFreshEntity(self);
        // AFTER it is in the world. The prefab is a mount now, and a mount is a synced data
        // attachment — set on an entity that is not in a level yet there is nothing to sync it to,
        // so the client never hears about it and the server never builds the tree.
        entity.setPrefabRef(net.minecraft.commands.arguments.ResourceLocationArgument.getId(context, "prefab"));
        source.sendSuccess(() -> Component.literal("spawned " + what + " #" + self.getId()), false);
        return 1;
    }

    /**
     * Spawns a grid of subjects for the performance bench (doc 08 §6.1).
     *
     * <p>A grid rather than a pile: overlapping entities would let the renderer's own culling or
     * the depth buffer hide most of the cost, and the number wanted here is what N visible
     * animated characters actually cost.
     */
    private static int bench(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        int count = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "count");
        ResourceLocation prefabRef = net.minecraft.commands.arguments.ResourceLocationArgument.getId(context, "prefab");
        String blueprintRef = StringArgumentType.getString(context, "blueprint");
        var at = source.getPosition();
        var facing = net.minecraft.world.phys.Vec3.directionFromRotation(0f, source.getRotation().y);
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
            // held in place: subjects that fall into whatever terrain happens to be there scatter
            // and get culled differently every run, which reads as a performance change
            entity.setNoGravity(true);
            source.getLevel().addFreshEntity(entity);
            spawned++;
        }
        int total = spawned;
        source.sendSuccess(() -> Component.literal("bench: spawned " + total), false);
        return spawned;
    }

    private static int setFloat(CommandContext<CommandSourceStack> context, String name, float value) {
        StudioEntity entity = nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio_entity nearby"));
            return 0;
        }
        if (!entity.setAnimVar(ctx -> ctx.setFloat(name, value))) {
            context.getSource()
                    .sendFailure(Component.literal(
                            "that subject is not playing an animation blueprint, so it has no variables"));
            return 0;
        }
        context.getSource()
                .sendSuccess(() -> Component.literal(name + " = " + value + " on #" + entity.getId()), false);
        return 1;
    }

    /**
     * <b>{@code /es movelog <true|false>}</b> — write a line for every server correction, from both
     * sides, so a snap can be read back instead of described. {@code /es movelog} on its own reports
     * how many each side has seen since it was turned on.
     *
     * <p>See {@link com.lowdragmc.entitystudio.runtime.movement.MoveDebug} for what the lines mean
     * and which fields to compare between them.
     */
    private static int setMoveLog(CommandContext<CommandSourceStack> context) {
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        com.lowdragmc.entitystudio.runtime.movement.MoveDebug.logCorrections = enabled;
        if (enabled) {
            com.lowdragmc.entitystudio.runtime.movement.MoveDebug.reset();
        }
        context.getSource()
                .sendSuccess(
                        () -> Component.literal(
                                enabled
                                        ? "[es] logging every movement correction — play, then run /es movelog to count them"
                                        : "[es] movement correction logging off"),
                        false);
        return 1;
    }

    private static int moveLogReport(CommandContext<CommandSourceStack> context) {
        int server = com.lowdragmc.entitystudio.runtime.movement.MoveDebug.serverCorrections();
        int client = com.lowdragmc.entitystudio.runtime.movement.MoveDebug.clientCorrections();
        context.getSource()
                .sendSuccess(
                        () -> Component.literal(
                                "[es] the server issued " + server + " correction(s); this client applied " + client
                                        + (com.lowdragmc.entitystudio.runtime.movement.MoveDebug.logCorrections
                                                ? " (logging is on)"
                                                : " (logging is OFF — /es movelog true)")),
                        false);
        return 1;
    }

    private static int setFlag(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio_entity nearby"));
            return 0;
        }
        String name = StringArgumentType.getString(context, "name");
        boolean value = BoolArgumentType.getBool(context, "value");
        if (!entity.setAnimVar(ctx -> ctx.setBool(name, value))) {
            context.getSource()
                    .sendFailure(Component.literal(
                            "that subject is not playing an animation blueprint, so it has no variables"));
            return 0;
        }
        context.getSource()
                .sendSuccess(() -> Component.literal(name + " = " + value + " on #" + entity.getId()), false);
        return 1;
    }

    /**
     * Holds a movement flag down on the nearest subject, over whatever is steering it.
     *
     * <p>Distinct from {@code /es flag}, which sets an <b>animation variable</b> — a number the
     * graph reads. This is an <b>input</b>: it goes to the mover, the mover's modes react to it, and
     * a state like crouching comes back out the other side as something the graph can then ask
     * about. Two things called "flag" is confusing enough to be worth the second verb.
     *
     * <p>Goes through {@code commandIntentFlag} rather than {@code setIntentFlag}, and that is the
     * whole reason this could not simply be the latter: the per-tick gather overwrites the ordinary
     * intent, so a flag set here would survive until the next tick and then vanish — on movers with
     * a producer only, which is the majority and not the ones you would test first.
     */
    private static int hold(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio_entity nearby"));
            return 0;
        }
        var mover = ESEntityRuntime.mover(entity);
        if (mover == null) {
            context.getSource()
                    .sendFailure(Component.literal("no movement component — attach a " + "prefab that carries one"));
            return 0;
        }
        String name = StringArgumentType.getString(context, "flag");
        int flag =
                switch (name.toLowerCase(java.util.Locale.ROOT)) {
                    case "jump" -> com.lowdragmc.entitystudio.core.movement.MoveFlags.JUMP;
                    case "sneak" -> com.lowdragmc.entitystudio.core.movement.MoveFlags.SNEAK;
                    case "sprint" -> com.lowdragmc.entitystudio.core.movement.MoveFlags.SPRINT;
                    case "descend" -> com.lowdragmc.entitystudio.core.movement.MoveFlags.DESCEND;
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

    /**
     * <b>What EntityStudio thinks is attached to an entity, and which parts of it actually built.</b>
     *
     * <p>The command that was missing. Everything about a mount is quiet when it goes wrong: the
     * attachment is a name and takes whatever it is given, an unresolvable prefab produces no
     * tree, a tree with no renderer draws nothing, and a first-person camera draws no player model
     * at all. Every one of those looks the same from in front of the screen — nothing happened —
     * and the only way to tell them apart was to read the log.
     *
     * <p>Runs on the server and reports the <b>server's</b> answer, which is the half a player
     * cannot see. A tree here and nothing on screen means the client's side of it: no project
     * loaded, or a renderer the server does not evaluate.
     */
    private static int status(
            CommandContext<CommandSourceStack> context,
            @org.jetbrains.annotations.Nullable net.minecraft.world.entity.Entity entity) {
        CommandSourceStack source = context.getSource();
        if (entity == null) {
            source.sendFailure(Component.literal("no entity to report on"));
            return 0;
        }
        if (!(entity instanceof IESEntity studio)) {
            source.sendFailure(Component.literal("that is not an entity EntityStudio can reach"));
            return 0;
        }
        var mounts = studio.esMounts();
        source.sendSuccess(
                () -> Component.literal("#" + entity.getId() + " "
                        + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())
                        + " — " + mounts.size() + " mount(s)"),
                false);
        if (mounts.isEmpty()) {
            source.sendSuccess(
                    () -> Component.literal("  nothing mounted. /es mount <targets> <id> " + "<prefab> ["
                            + String.join("|", ESMountFlags.names()) + "]"),
                    false);
            return 1;
        }
        for (ESMount mount : mounts) {
            var instance = ESEntityRuntime.instance(entity, mount.id());
            StringBuilder line = new StringBuilder(
                    "  '" + mount.id() + "' " + ESMountFlags.describe(mount.flags()) + " -> " + mount.prefab());
            if (instance == null) {
                line.append("\n      NO TREE — the server could not read that prefab, or it has " + "not ticked yet");
            } else {
                line.append("\n      tree: ")
                        .append(countObjects(instance.root()))
                        .append(" objects, ")
                        .append(countComponents(instance.root()))
                        .append(" components");
                var mover = instance.root()
                        .getComponentInChildren(com.lowdragmc.entitystudio.runtime.movement.MovementComponent.class);
                line.append("\n      mover: ")
                        .append(
                                mover == null
                                        ? "none"
                                        : mover.type() + " (" + mover.modeId() + ", "
                                                + String.format("%.2f", mover.horizontalSpeed()) + " b/s)");
                var input = instance.root()
                        .getComponentInChildren(
                                com.lowdragmc.entitystudio.runtime.control.InputProducerComponent.class);
                line.append(", producer: ").append(input == null ? "none" : input.type());
                if (mover != null) {
                    // the three numbers this whole area is about, side by side: where the body
                    // points, where whatever is steering is looking, and how far apart they are
                    // allowed to be. Reading them one at a time from three places is how somebody
                    // ends up comparing two different ticks.
                    line.append("\n      facing: ")
                            .append(String.format(
                                    "body %.1f, look %.1f, facing %s",
                                    mover.yaw(),
                                    mover.controlYaw(),
                                    !(input
                                                    instanceof
                                                    com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent
                                                            player)
                                            ? "whatever its producer asks for"
                                            : player.orientRotationToMovement() ? "the travel" : "the camera"));
                }
                if (mount.controls() && mover != null) {
                    line.append("\n      driving this entity: ")
                            .append(com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.isDriven(entity));
                }
            }
            String text = line.toString();
            source.sendSuccess(() -> Component.literal(text), false);
        }
        return mounts.size();
    }

    private static int countObjects(com.lowdragmc.entitystudio.runtime.prefab.ESObject root) {
        int[] count = {0};
        root.forEachInSubtree(object -> count[0]++);
        return count[0];
    }

    private static int countComponents(com.lowdragmc.entitystudio.runtime.prefab.ESObject root) {
        int[] count = {0};
        root.forEachInSubtree(object -> count[0] += object.components().size());
        return count[0];
    }

    private static int setGravity(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio_entity nearby"));
            return 0;
        }
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        entity.setNoGravity(!enabled);
        context.getSource()
                .sendSuccess(() -> Component.literal("gravity " + enabled + " on #" + entity.getId()), false);
        return 1;
    }

    /**
     * <b>Holds the camera still, or takes the walk away</b> — {@code ControllerComponent}'s look and
     * move locks, on the <b>player running the command</b>.
     *
     * <p>⚠️ On the player and not on the nearest subject, unlike every other command here. These
     * are Unreal's {@code AController} flags, and a controller is the thing steering a body: a
     * camera lock on a mob nobody is looking through has nothing to lock. The move lock would work
     * on a subject, but splitting the two across different targets would be a command whose two
     * halves mean different things.
     *
     * <p>⚠️⚠️⚠️ <b>Sent to the player's own client, not set here.</b> A command runs on the server;
     * a player's request is built on their machine and sent upstream, and the server replays what
     * arrived rather than reading a keyboard. So the first version of this set a counter on the
     * server's copy, reported success, and changed <b>nothing</b> — the camera still turned, the
     * body still walked. This is the same hop Unreal makes, {@code ClientIgnoreLookInput}, and it is
     * why the controller has client calls at all.
     *
     * <p>⚠️⚠️ <b>They stack</b>, so two {@code true}s need two {@code false}s —
     * {@code /es lock reset} is the way out of a camera you have locked twice and cannot turn. That
     * is the behaviour, not a wrinkle; see {@code ControllerComponent.setIgnoreLookInput}.
     */
    private static int setLock(CommandContext<CommandSourceStack> context, boolean look) {
        var source = context.getSource();
        var controller = yourController(source);
        if (controller == null) {
            return 0;
        }
        boolean locked = BoolArgumentType.getBool(context, "locked");
        boolean sent = look ? controller.clientIgnoreLookInput(locked) : controller.clientIgnoreMoveInput(locked);
        source.sendSuccess(
                () -> Component.literal(
                        sent
                                ? (look ? "look" : "move") + " input ignored: " + locked + " (sent to your client)"
                                : "the lock could not be sent to your client"),
                false);
        return sent ? 1 : 0;
    }

    /**
     * The controller steering whoever typed the command, or null after saying why.
     *
     * <p>Shared because both commands ask the same question and failed with the same sentence;
     * two copies of a message is two things to keep in step for no gain.
     */
    @Nullable
    private static com.lowdragmc.entitystudio.runtime.control.ControllerComponent yourController(
            CommandSourceStack source) {
        net.minecraft.world.entity.player.Player player = source.getPlayer();
        var controller = player == null ? null : ESEntityRuntime.drivingController(player);
        if (controller == null) {
            source.sendFailure(
                    Component.literal("no controller is steering you — mount a prefab with a controller component"));
        }
        return controller;
    }

    /** Releases every lock at once, however many times they were taken. */
    private static int resetLocks(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        var controller = yourController(source);
        if (controller == null) {
            return 0;
        }
        boolean sent = controller.clientResetIgnoreInputFlags();
        source.sendSuccess(
                () -> Component.literal(
                        sent ? "look and move locks released" : "the release could not be sent to your client"),
                false);
        return sent ? 1 : 0;
    }

    /**
     * Discards <b>every</b> subject in the level, not the ones near the caller.
     *
     * <p>⚠️ It used to clear within 128 blocks, and that radius was the cause of a test suite that
     * had been quietly measuring the wrong entity. A subject left behind further away than that
     * survived the clear with its mount stripped; the scenario that ran next confirmed the world was
     * empty by asking the CLIENT — where an entity nobody is watching does not appear at all — and
     * then spawned its own. Later the player walked into the leftover's tracking range, it arrived
     * on the client, and "the first StudioEntity on the client" was the corpse rather than the
     * subject. Every reading after that was of a body with no blueprint, for ever.
     *
     * <p>"Clear" means clear. A scenario that wants a clean world cannot be asked to also stand in
     * the right place.
     */
    private static int clear(CommandContext<CommandSourceStack> context) {
        int removed = 0;
        // ⚠️ Both kinds. This swept only the non-living one for as long as it was the only one there
        // was, and a leftover that a "clear everything" command does not clear is the worst kind:
        // the next scenario finds a subject it did not spawn and measures it.
        for (StudioEntity entity :
                context.getSource().getLevel().getEntities(ESEntities.STUDIO_ENTITY.get(), entity -> true)) {
            entity.discard();
            removed++;
        }
        for (StudioLivingEntity entity :
                context.getSource().getLevel().getEntities(ESEntities.STUDIO_LIVING.get(), entity -> true)) {
            entity.discard();
            removed++;
        }
        int count = removed;
        context.getSource().sendSuccess(() -> Component.literal("removed " + count), false);
        return count;
    }

    /**
     * The nearest subject, searched generously.
     *
     * <p>A tight radius makes these commands fail in ways that read as "the entity is broken": a
     * subject held in the air while the caller drifts away simply stops being found. This is a
     * debug command — a wide search costs nothing and removes a whole class of confusion.
     */
    @Nullable
    private static StudioEntity nearest(CommandSourceStack source) {
        var at = source.getPosition();
        return allNearby(source, 256).stream()
                .min(Comparator.comparingDouble(entity -> entity.distanceToSqr(at)))
                .orElse(null);
    }

    private static java.util.List<StudioEntity> allNearby(CommandSourceStack source, double radius) {
        var at = source.getPosition();
        return source.getLevel()
                .getEntitiesOfClass(
                        StudioEntity.class,
                        new AABB(
                                at.x - radius,
                                at.y - radius,
                                at.z - radius,
                                at.x + radius,
                                at.y + radius,
                                at.z + radius));
    }
}
