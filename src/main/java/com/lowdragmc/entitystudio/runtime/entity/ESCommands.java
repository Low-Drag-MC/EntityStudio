package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.WarpListing;
import com.lowdragmc.entitystudio.runtime.ability.AbilityCheatCommands;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.camera.CameraShakes;
import com.lowdragmc.entitystudio.runtime.collision.CollisionDebugCommands;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MoveDebug;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavDebugCommands;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.scene.SceneCommands;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCommands;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationCommands;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The {@code /es} debug commands: spawn and mount prefabs, poke a subject's mover and variables, and read back what
 * EntityStudio built. Started as the vertical slice's driver (design doc 16 §7), deliberately commands rather than the
 * real player, so a runtime failure was not tangled with input, prediction and camera.
 */
public final class ESCommands {

    private ESCommands() {}

    private static final SimpleCommandExceptionType UNKNOWN_POLICY =
            new SimpleCommandExceptionType(Component.literal("unknown mount flags — expected one of "
                    + String.join(", ", ESMountFlags.names())
                    + ", or several joined with '+' (control+hide_self_render)"));
    private static final SimpleCommandExceptionType EMPTY_ID = new SimpleCommandExceptionType(
            Component.literal("a mount needs a non-empty id — it is how it is removed again"));

    /**
     * Throws on an unrecognised name rather than falling back: this is user input, where a typo answering "mounted
     * (additive)" makes the author conclude the flag is broken. ({@code ESMountFlags.fromNames}, the disk path,
     * tolerates unknown names on purpose.)
     */
    private static int flagsArg(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        int flags = ESMountFlags.parse(StringArgumentType.getString(context, "flags"));
        if (flags < 0) {
            throw UNKNOWN_POLICY.create();
        }
        return flags;
    }

    /**
     * Hangs an EntityStudio prefab on any entity (a pig, a boat, a player): an entity selector rather than the nearest
     * {@code StudioEntity}, because through {@link IESEntity} the host need not be ours. The server resolves no asset
     * here; it stores an id, a prefab name and flags.
     *
     * @param asked the flags given, or {@link ESObject#WORN_AS_AUTO}: as the prefab says (its Worn As), else Additive
     */
    private static int mount(CommandContext<CommandSourceStack> context, int asked) throws CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        ResourceLocation prefab = ResourceLocationArgument.getId(context, "prefab");
        // before the loop: ESMount's constructor throws on an empty id, and throwing halfway through a selector would
        // leave some entities mutated and report only "an unexpected error occurred"
        if (id.isEmpty()) {
            throw EMPTY_ID.create();
        }
        final int flags;
        if (asked == ESObject.WORN_AS_AUTO) {
            ESObject root = Prefabs.has(prefab)
                    ? Prefabs.instantiate(prefab)
                    : ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString());
            flags = root != null && root.wornAs() != ESObject.WORN_AS_AUTO ? root.wornAs() : ESMountFlags.ADDITIVE;
        } else {
            flags = asked;
        }
        int count = 0;
        for (var entity : EntityArgument.getEntities(context, "targets")) {
            IESEntity.of(entity).addESMount(new ESMount(id, prefab, flags));
            count++;
        }
        final int mounted = count;
        context.getSource()
                .sendSuccess(
                        () -> Component.literal("mounted '" + prefab + "' as '" + id + "' ("
                                + ESMountFlags.describe(flags) + ") on " + mounted + " entities"),
                        true);
        // said here: a mount is a name and is accepted whatever it says, and a prefab the server cannot open gives an
        // entity that looks mounted and shows nothing, indistinguishable from a model invisible for any other reason
        if (!Prefabs.has(prefab) && ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString()) == null) {
            context.getSource()
                    .sendFailure(Component.literal("...but the server cannot read that prefab. It looked in "
                            + PrefabLoader.fileFor(prefab)
                            + ". Run '/es status' once it is mounted to see what built."));
        }
        return count;
    }

    /**
     * Every prefab installed on this side, offered as you type: a prefab is named by a {@link ResourceLocation} so it
     * is a name rather than a path, and a name you must remember exactly is barely better than a path.
     */
    private static CompletableFuture<Suggestions> suggestPrefabs(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggestResource(PrefabLoader.list(), builder);
    }

    private static int unmount(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        int count = 0;
        for (var entity : EntityArgument.getEntities(context, "targets")) {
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
     * Walks the nearest subject forward at a fixed speed, through the {@code walk_forward} component on its prefab:
     * a component is the only way anything drives a mover.
     */
    private static int walk(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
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
     * What tags a body holds — part of Unreal's {@code showdebug abilitysystem}. Both layers, so "why is this ability
     * blocked" can be answered at the console: an open window shows as a local tag, a server decision as a replicated
     * one.
     */
    private static int tags(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        int shown = 0;
        for (Entity target : EntityArgument.getEntities(context, "targets")) {
            var system = AbilitySystems.of(target);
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
     * What a body's numbers are — Unreal's {@code showdebug abilitysystem} as a listing. Base and current per attribute:
     * the base is what permanent changes left, the current is that through every modifier, and their difference is the
     * buffs; one number could not tell a hurt body from a debuffed one.
     */
    private static int attributes(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        int shown = 0;
        for (Entity target : EntityArgument.getEntities(context, "targets")) {
            var system = AbilitySystems.of(target);
            if (system == null) {
                context.getSource()
                        .sendSuccess(
                                () -> Component.literal("#" + target.getId() + " "
                                        + target.getName().getString() + ": no ability system"),
                                false);
                continue;
            }
            var attributes = system.attributes();
            List<String> ids = new ArrayList<>(attributes.ids());
            Collections.sort(ids);
            StringBuilder line = new StringBuilder(
                    "#" + target.getId() + " " + target.getName().getString());
            for (String id : ids) {
                float base = attributes.base(id);
                float current = attributes.current(id);
                line.append("  ").append(id).append('=').append(current);
                if (base != current) {
                    // only when they differ: "20/20" for every attribute buries the one line that matters
                    line.append(" (base ").append(base).append(')');
                }
            }
            for (var spec : system.abilities()) {
                line.append("  ").append(spec.def().id());
                // three states, not two: "active" alone cannot tell a wind-up from a graph at a dead end that will
                // never end itself, opposite bugs with one symptom (the key stops working). Waiting only when every
                // run is, so one run winding up does not hide another stuck beside it
                boolean waiting = system.activations(spec.handle()).stream().allMatch(run -> run.isWaiting());
                line.append(!spec.isActive() ? "[ready]" : waiting ? "[waiting]" : "[active]");
                if (spec.activeCount() > 1) {
                    // a Per Execution ability running more than once at a time
                    line.append('x').append(spec.activeCount());
                }
            }
            // effects and tags after the numbers: they answer "why is it going down", which a damage-over-time moving
            // an attribute on its own raises
            for (var effect : system.active()) {
                line.append("  ").append(effect.def().id());
                if (effect.stacks() > 1) {
                    line.append(" x").append(effect.stacks());
                }
                if (effect.def().duration() == EffectDuration.HAS_DURATION) {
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
     * Where a body is being warped to — Unreal's {@code a.MotionWarping.Debug} as a listing: its warp targets, their
     * conditions, and the windows its montage move has open now. Worded by {@code WarpListing}, as the debugger's
     * Motion Warping section is ({@code MotionWarpingReading}).
     */
    private static int warp(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        int shown = 0;
        for (Entity target : EntityArgument.getEntities(context, "targets")) {
            String head = "#" + target.getId() + " " + target.getName().getString();
            var warping = MotionWarpings.of(target);
            if (warping == null) {
                context.getSource().sendSuccess(() -> Component.literal(head + ": no motion warping component"), false);
                continue;
            }
            List<MotionWarping> plays = new ArrayList<>();
            for (var move : MotionWarpings.montageMoves(ESEntityRuntime.drivingMover(target))) {
                plays.add(move.warping());
            }
            String text = head + " " + WarpListing.line(warping.warpTargets(), warping.switchOffConditions(), plays);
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
                    .sendFailure(Component.literal("no movement component — attach a prefab "
                            + "that has one: /es mount @e[type=es:studio_entity,limit=1] body <prefab> replace"));
            return 0;
        }
        movement.pulseIntentFlag(MoveFlags.JUMP);
        context.getSource().sendSuccess(() -> Component.literal("jump"), true);
        return 1;
    }

    /**
     * Every entity drops the trees it built and builds them again — the authoring loop's reload, for "I changed the
     * prefab in the editor, show me".
     *
     * <p>Both sides, because each builds its own tree: the server does its levels here and tells every client to do
     * the same ({@link ESReloadPrefabsPayload}). A server-only reload would leave the client, the end an author looks
     * at, drawing the old prefab.
     *
     * <p>It does not re-read files: it asks the library again, which after a save in the editor holds the new asset. An
     * asset edited on disk behind the editor's back is not covered.
     *
     * <p>The mounts are entity data and stay, so nothing has to be worn again; a tree's live state (a montage half
     * played, a layered move) goes with the tree. What was derived from more than its own asset is derived again
     * ({@code ESAssets.reloaded}): a state tree keeps the graphs it was compiled with until this.
     */
    private static int reload(CommandContext<CommandSourceStack> context) {
        MinecraftServer server = context.getSource().getServer();
        ESAssets.reloaded();
        ESPreload.reloaded(false);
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

    private static int shake(CommandContext<CommandSourceStack> context, float scale) throws CommandSyntaxException {
        CameraShakes.play(context.getSource().getPlayerOrException(), CameraShake.IMPACT, scale);
        return 1;
    }

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("es")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("reload").executes(ESCommands::reload))
                .then(SequenceCommands.create())
                // a camera shake on whoever asks: `/es shake`, `/es shake 2.5`
                .then(Commands.literal("shake")
                        .executes(context -> shake(context, 1f))
                        .then(Commands.argument("scale", FloatArgumentType.floatArg(0f))
                                .executes(context -> shake(context, FloatArgumentType.getFloat(context, "scale")))))
                .then(Commands.literal("spawn")
                        // `alive` as a leading branch, not a trailing flag: brigadier cannot make a middle argument
                        // optional, so "spawn <prefab> true" would swap blueprint and aliveness by word count
                        .then(Commands.literal("alive")
                                .then(Commands.argument("prefab", ResourceLocationArgument.id())
                                        .suggests(ESCommands::suggestPrefabs)
                                        .executes(context -> spawn(context, "", true))
                                        .then(Commands.argument("blueprint", StringArgumentType.string())
                                                .executes(context -> spawn(
                                                        context,
                                                        StringArgumentType.getString(context, "blueprint"),
                                                        true)))))
                        .then(Commands.argument("prefab", ResourceLocationArgument.id())
                                .suggests(ESCommands::suggestPrefabs)
                                .executes(context -> spawn(context, "", false))
                                .then(Commands.argument("blueprint", StringArgumentType.string())
                                        .executes(context -> spawn(
                                                context, StringArgumentType.getString(context, "blueprint"), false)))))
                .then(Commands.literal("mount")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .then(Commands.argument("prefab", ResourceLocationArgument.id())
                                                .suggests(ESCommands::suggestPrefabs)
                                                .executes(context -> mount(context, ESObject.WORN_AS_AUTO))
                                                .then(Commands.argument("flags", StringArgumentType.word())
                                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                                ESMountFlags.names(), b))
                                                        .executes(context -> mount(context, flagsArg(context))))))))
                .then(Commands.literal("unmount")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ESCommands::unmount))))
                .then(Commands.literal("jump").executes(ESCommands::jump))
                .then(Commands.literal("tags")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(ESCommands::tags)))
                .then(Commands.literal("attr")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(ESCommands::attributes)))
                .then(Commands.literal("warp")
                        .then(Commands.argument("targets", EntityArgument.entities())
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
                        .then(Commands.argument("prefab", ResourceLocationArgument.id())
                                .suggests(ESCommands::suggestPrefabs)
                                .then(Commands.argument("blueprint", StringArgumentType.string())
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 4096))
                                                .executes(ESCommands::bench)))))
                .then(Commands.literal("hold")
                        .then(Commands.argument("flag", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        List.of("jump", "sneak", "sprint", "descend"), b))
                                .then(Commands.argument("down", BoolArgumentType.bool())
                                        .executes(ESCommands::hold))))
                .then(Commands.literal("status")
                        .executes(context -> status(context, context.getSource().getEntity()))
                        .then(Commands.argument("target", EntityArgument.entity())
                                .executes(context -> status(context, EntityArgument.getEntity(context, "target")))))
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
                .then(CollisionDebugCommands.create())
                .then(AbilityCheatCommands.ability())
                .then(AbilityCheatCommands.effect())
                .then(NavDebugCommands.create())
                .then(SimulationCommands.create())
                .then(SceneCommands.create())
                .then(Commands.literal("clear").executes(ESCommands::clear));
    }

    /**
     * Puts a prefab in the world as an entity of its own.
     *
     * @param alive spawn a {@link StudioLivingEntity} instead: health, an attribute map and a {@code hurt()} that means
     *              something (doc 33 §22), at a higher cost per tick, so asked for rather than assumed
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
        Entity self = entity.esSelf();
        // a few blocks in front: at the caller's own position the camera sits inside the model, which draws nothing
        var at = source.getPosition();
        var forward = Vec3.directionFromRotation(0f, source.getRotation().y);
        self.moveTo(at.x + forward.x * 3, at.y, at.z + forward.z * 3, source.getRotation().y, 0f);
        if (self instanceof LivingEntity living) {
            // its body and head that way too, as vanilla's own spawning does (EntityType.create): a mover starts from
            // the body's facing, and a body left as constructed is pulled by vanilla to fifty degrees off the look
            living.setYBodyRot(self.getYRot());
            living.setYHeadRot(self.getYRot());
        }
        entity.setBlueprintOverride(blueprintRef);
        source.getLevel().addFreshEntity(self);
        // after it is in the world: the prefab is a mount, a synced attachment, and one set on an entity in no level
        // reaches no client and the server never builds the tree
        entity.setPrefabRef(ResourceLocationArgument.getId(context, "prefab"));
        source.sendSuccess(() -> Component.literal("spawned " + what + " #" + self.getId()), false);
        return 1;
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
     * {@code /es movelog <true|false>}: logs a line for every server correction, from both sides, so a snap can be read
     * back instead of described. {@code /es movelog} alone reports how many each side has seen since it was turned on.
     * See {@link com.lowdragmc.entitystudio.runtime.movement.MoveDebug} for what the lines mean.
     */
    private static int setMoveLog(CommandContext<CommandSourceStack> context) {
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        MoveDebug.logCorrections = enabled;
        if (enabled) {
            MoveDebug.reset();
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
        int server = MoveDebug.serverCorrections();
        int client = MoveDebug.clientCorrections();
        context.getSource()
                .sendSuccess(
                        () -> Component.literal(
                                "[es] the server issued " + server + " correction(s); this client applied " + client
                                        + (MoveDebug.logCorrections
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
     * Holds a movement flag down on the nearest subject, over whatever is steering it. Not {@code /es flag}, which sets
     * an animation variable: this is an input to the mover, whose modes react to it.
     *
     * <p>Through {@code commandIntentFlag}, not {@code setIntentFlag}: the per-tick gather overwrites the ordinary
     * intent, so on a mover with a producer (most of them) the flag would vanish the next tick.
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

    /**
     * What EntityStudio thinks is attached to an entity, and which parts actually built. Every mount failure looks the
     * same on screen (nothing): a name accepted whatever it says, a prefab that does not resolve, a tree with no
     * renderer, a first-person camera that draws no player model.
     *
     * <p>Reports the server's answer, the half a player cannot see. A tree here and nothing on screen means the client's
     * side: no project loaded, or a renderer the server does not evaluate.
     */
    private static int status(CommandContext<CommandSourceStack> context, @Nullable Entity entity) {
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
                        + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())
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
            MutableComponent line = Component.literal(
                    "  '" + mount.id() + "' " + ESMountFlags.describe(mount.flags()) + " -> " + mount.prefab());
            if (instance == null) {
                line.append("\n      NO TREE — the server could not read that prefab, or it has " + "not ticked yet");
            } else {
                line.append("\n      tree: " + countObjects(instance.root()) + " objects, "
                        + countComponents(instance.root()) + " components");
                var mover = instance.root().getComponentInChildren(MovementComponent.class);
                line.append("\n      mover: ")
                        .append(
                                mover == null
                                        ? Component.literal("none")
                                        : moverLine(mover.type(), mover.modeId(), mover.horizontalSpeed()));
                var input = instance.root().getComponentInChildren(InputProducerComponent.class);
                line.append(", producer: " + (input == null ? "none" : input.type()));
                if (mover != null) {
                    // side by side, so they come from one tick: where the body points, where the steering looks, and
                    // which of the two the body follows
                    line.append("\n      facing: "
                            + String.format(
                                    "body %.1f, look %.1f, facing %s",
                                    mover.yaw(), mover.controlYaw(), facingRule(input)));
                }
                if (mount.controls() && mover != null) {
                    line.append("\n      driving this entity: " + DrivenEntities.isDriven(entity));
                }
            }
            source.sendSuccess(() -> line, false);
        }
        return mounts.size();
    }

    /**
     * The mover, as {@code /es status} says it: its kind, the mode it is in by name and how fast it goes. The name is
     * read on the player's client, in their language; a mode no language names reads as its id.
     */
    static Component moverLine(String type, String modeId, float speed) {
        return Component.literal(type + " (")
                .append(Component.translatableWithFallback(MovementModes.labelKey(modeId), modeId))
                .append(String.format(", %.2f b/s)", speed));
    }

    /**
     * Which of the two the body follows, as {@code /es status} says it. Both rules when they differ: this runs on the
     * server, which never knows the perspective its player looks through — the request carries the facing it chose —
     * so naming one rule was naming third person's, wrong for a player in first.
     */
    static String facingRule(@Nullable InputProducerComponent input) {
        if (!(input instanceof PlayerInputComponent player)) {
            return "whatever its producer asks for";
        }
        String third = player.orientRotationToMovement() ? "the travel" : "the camera";
        String first = player.orientRotationToMovementFirstPerson() ? "the travel" : "the camera";
        return third.equals(first) ? third : third + " in third person, " + first + " in first";
    }

    private static int countObjects(ESObject root) {
        int[] count = {0};
        root.forEachInSubtree(object -> count[0]++);
        return count[0];
    }

    private static int countComponents(ESObject root) {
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
     * Holds the camera still or takes the walk away — {@code ControllerComponent}'s look and move locks, on the player
     * running the command rather than the nearest subject: they are Unreal's {@code AController} flags, and a camera
     * lock on a mob nobody looks through locks nothing. The move lock alone would work on a subject, but one command
     * with two targets would be confusing.
     *
     * <p>Sent to the player's own client, not set here: a player's request is built on their machine, and the server
     * replays what arrived rather than reading a keyboard. Set on the server's copy, it reported success and changed
     * nothing. The same hop as Unreal's {@code ClientIgnoreLookInput}.
     *
     * <p>Locks stack, so two {@code true}s need two {@code false}s; {@code /es lock reset} releases them all.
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

    /** The controller steering whoever typed the command, or null after saying why. */
    @Nullable
    private static ControllerComponent yourController(CommandSourceStack source) {
        Player player = source.getPlayer();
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
     * Discards every subject in the level, not only those near the caller. A radius (it was 128 blocks) left a far
     * subject behind; it later came into tracking range and a test suite measured it instead of its own subject. A
     * scenario wanting a clean world should not also have to stand in the right place.
     */
    private static int clear(CommandContext<CommandSourceStack> context) {
        int removed = 0;
        // both kinds: a leftover a "clear everything" command misses is found and measured by the next scenario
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
     * The nearest subject, searched generously: with a tight radius a subject held in the air while the caller drifts
     * away stops being found, which reads as "the entity is broken".
     */
    @Nullable
    private static StudioEntity nearest(CommandSourceStack source) {
        var at = source.getPosition();
        return allNearby(source, 256).stream()
                .min(Comparator.comparingDouble(entity -> entity.distanceToSqr(at)))
                .orElse(null);
    }

    private static List<StudioEntity> allNearby(CommandSourceStack source, double radius) {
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
