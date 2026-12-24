package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.warp.MotionWarping;
import com.lowdragmc.entitystudio.core.warp.WarpListing;
import com.lowdragmc.entitystudio.runtime.ability.AbilityCheatCommands;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.camera.CameraShakes;
import com.lowdragmc.entitystudio.runtime.collision.CollisionDebugCommands;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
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
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The {@code /es} commands the server answers: spawn and mount prefabs, poke a subject's variables, and read back
 * what EntityStudio built. All of them at operator level 2, as vanilla's {@code /summon} and {@code /effect}.
 *
 * <p>The ones that only drive tests and examples ({@code bench}, {@code jump}, {@code walk}, {@code hold},
 * {@code sequence demo}) are a development run's own, added by {@code dev.DevCommands}.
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

    /** {@code <prefab> [flags]}, worn under the id {@code id} reads. */
    private static ArgumentBuilder<CommandSourceStack, ?> mountPrefab(
            Function<CommandContext<CommandSourceStack>, String> id) {
        return Commands.argument("prefab", ResourceLocationArgument.id())
                .suggests(ESCommands::suggestPrefabs)
                .executes(context -> mount(context, id.apply(context), ESObject.WORN_AS_AUTO))
                .then(Commands.argument("flags", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(ESMountFlags.names(), b))
                        .executes(context -> mount(context, id.apply(context), flagsArg(context))));
    }

    /**
     * Hangs an EntityStudio prefab on any entity (a pig, a boat, a player): an entity selector rather than the nearest
     * {@code StudioEntity}, because through {@link IESEntity} the host need not be ours. The server resolves no asset
     * here; it stores an id, a prefab name and flags.
     *
     * @param asked the flags given, or {@link ESObject#WORN_AS_AUTO}: as Play as Player wears it
     *              ({@link ESMountFlags#unasked})
     */
    private static int mount(CommandContext<CommandSourceStack> context, String id, int asked)
            throws CommandSyntaxException {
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
            flags = ESMountFlags.unasked(root);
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
                line.append("  ").append(DebugText.shortId(spec.def().id()));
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
                line.append("  ").append(DebugText.shortId(effect.def().id()));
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

    /**
     * Every entity drops the trees it built and builds them again — the authoring loop's reload, for "I changed the
     * prefab in the editor, show me".
     *
     * <p>Both sides, because each builds its own tree: the server does its levels here and tells every client to do
     * the same ({@link ESReloadPrefabsPayload}). A server-only reload would leave the client, the end an author looks
     * at, drawing the old prefab.
     *
     * <p>It asks the library again, which reads a prefab whose file has changed, whoever changed it.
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
                                        .then(mountPrefab(context -> StringArgumentType.getString(context, "id"))))
                                // with no id, on the body: told apart by the prefab's namespace, a colon an unquoted
                                // id cannot have — `/es mount @s es:player` reads as the prefab, `/es mount @s body
                                // es:player` as the id and the prefab, and a bare `player` as an id with no prefab
                                .then(mountPrefab(context -> ESMount.BODY))))
                .then(Commands.literal("unmount")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ESCommands::unmount))))
                .then(Commands.literal("tags")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(ESCommands::tags)))
                .then(Commands.literal("attr")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(ESCommands::attributes)))
                .then(Commands.literal("warp")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(ESCommands::warp)))
                // `/es param <name> <value> [targets]`: the targets trailing, as brigadier cannot make a middle
                // argument optional; with none, the nearest body playing a blueprint
                .then(Commands.literal("param")
                        .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("value", FloatArgumentType.floatArg())
                                        .executes(context -> setFloat(context, null))
                                        .then(Commands.argument("targets", EntityArgument.entities())
                                                .executes(context -> setFloat(
                                                        context, EntityArgument.getEntities(context, "targets")))))))
                .then(Commands.literal("flag")
                        .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("value", BoolArgumentType.bool())
                                        .executes(context -> setFlag(context, null))
                                        .then(Commands.argument("targets", EntityArgument.entities())
                                                .executes(context -> setFlag(
                                                        context, EntityArgument.getEntities(context, "targets")))))))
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
        ResourceLocation prefab = ResourceLocationArgument.getId(context, "prefab");
        // refused, where mount only warns: a mount's prefab may come later, a body with none is nothing to see or hit
        if (!Prefabs.has(prefab) && ESAssets.server().get(ESAssetKinds.PREFAB, prefab.toString()) == null) {
            source.sendFailure(Component.literal(
                    "no prefab '" + prefab + "' on the server; it looked in " + PrefabLoader.fileFor(prefab)));
            return 0;
        }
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
        // turned round to face the caller, who would otherwise be looking at its back
        float facingCaller = Mth.wrapDegrees(source.getRotation().y + 180f);
        self.moveTo(at.x + forward.x * 3, at.y, at.z + forward.z * 3, facingCaller, 0f);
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
        entity.setPrefabRef(prefab);
        source.sendSuccess(() -> Component.literal("spawned " + what + " #" + self.getId()), false);
        return 1;
    }

    private static int setFloat(
            CommandContext<CommandSourceStack> context, @Nullable Collection<? extends Entity> targets) {
        String name = StringArgumentType.getString(context, "name");
        float value = FloatArgumentType.getFloat(context, "value");
        return setAnimVar(context, targets, name, String.valueOf(value), vars -> vars.setFloat(name, value));
    }

    private static int setFlag(
            CommandContext<CommandSourceStack> context, @Nullable Collection<? extends Entity> targets) {
        String name = StringArgumentType.getString(context, "name");
        boolean value = BoolArgumentType.getBool(context, "value");
        return setAnimVar(context, targets, name, String.valueOf(value), vars -> vars.setBool(name, value));
    }

    /**
     * Sets an Animation Blueprint variable on each target with an Animation Blueprint component on any of its mounts —
     * a studio body, a living one, a player wearing a prefab — or, with no targets, on the nearest such entity other
     * than the caller. Written on the server: a variable not ticked Replicate stays there, and the reply says so, since
     * the clients that draw the body (and run its Event Graph) never see it.
     */
    private static int setAnimVar(
            CommandContext<CommandSourceStack> context,
            @Nullable Collection<? extends Entity> targets,
            String name,
            String shown,
            Consumer<AnimContext> edit) {
        CommandSourceStack source = context.getSource();
        Collection<? extends Entity> subjects = targets;
        if (subjects == null) {
            Entity nearest = nearestWithBlueprint(source);
            if (nearest == null) {
                source.sendFailure(Component.literal("no entity playing an animation blueprint nearby"));
                return 0;
            }
            subjects = List.of(nearest);
        }
        int set = 0;
        for (Entity subject : subjects) {
            AnimationBlueprintComponent blueprint = ESEntityRuntime.find(subject, AnimationBlueprintComponent.class);
            if (blueprint == null) {
                source.sendFailure(Component.literal(
                        "#" + subject.getId() + " is not playing an animation blueprint, so it has no variables"));
                continue;
            }
            edit.accept(blueprint.animContext());
            blueprint.exposedVariables(); // which variables replicate is read off the blueprint's projection
            String line = name + " = " + shown + " on #" + subject.getId()
                    + (blueprint.animContext().replicates(name)
                            ? ""
                            : " (not replicated: only the server changed; tick Replicate on the variable for"
                                    + " clients to see it)");
            source.sendSuccess(() -> Component.literal(line), false);
            set++;
        }
        return set;
    }

    /** The nearest entity playing an animation blueprint, the caller left out, searched as generously as {@link #nearest}. */
    @Nullable
    private static Entity nearestWithBlueprint(CommandSourceStack source) {
        var at = source.getPosition();
        Entity self = source.getEntity();
        double radius = 256;
        return source
                .getLevel()
                .getEntities(
                        (Entity) null,
                        new AABB(
                                at.x - radius,
                                at.y - radius,
                                at.z - radius,
                                at.x + radius,
                                at.y + radius,
                                at.z + radius),
                        entity -> entity != self
                                && ESEntityRuntime.find(entity, AnimationBlueprintComponent.class) != null)
                .stream()
                .min(Comparator.comparingDouble(entity -> entity.distanceToSqr(at)))
                .orElse(null);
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
        if (!(entity instanceof IESEntity)) {
            source.sendFailure(Component.literal("that is not an entity EntityStudio can reach"));
            return 0;
        }
        ESMounts worn = ESMounts.of(entity);
        var mounts = worn.mounts();
        source.sendSuccess(
                () -> Component.literal("#" + entity.getId() + " "
                        + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())
                        + " — " + mounts.size() + " mount(s)"),
                false);
        if (mounts.isEmpty()) {
            source.sendSuccess(
                    () -> Component.literal("  nothing mounted. /es mount <targets> [id, body if none] <prefab> ["
                            + String.join("|", ESMountFlags.names()) + "]"),
                    false);
            return 1;
        }
        for (ESMount mount : mounts) {
            var instance = ESEntityRuntime.instance(entity, mount.id());
            StringBuilder line = new StringBuilder(
                    "  '" + mount.id() + "' " + ESMountFlags.describe(mount.flags()) + " -> " + mount.prefab());
            boolean drives = worn.drives(mount);
            if (worn.isReplaced(mount)) {
                line.append("\n      not drawn, not driving: gives way to another mount worn as the body");
            }
            if (instance == null) {
                line.append("\n      NO TREE — the server could not read that prefab, or it has " + "not ticked yet");
            } else {
                line.append("\n      tree: ")
                        .append(countObjects(instance.root()))
                        .append(" objects, ")
                        .append(countComponents(instance.root()))
                        .append(" components");
                var mover = instance.root().getComponentInChildren(MovementComponent.class);
                line.append("\n      mover: ")
                        .append(
                                mover == null
                                        ? "none"
                                        : mover.type() + " (" + mover.modeId() + ", "
                                                + String.format("%.2f", mover.horizontalSpeed()) + " b/s)");
                if (mover != null && !drives && !worn.isReplaced(mount)) {
                    // worn as a skin: the mover runs but vanilla still moves the body, so its facing is not the body's
                    line.append(" (not driving: worn without control)");
                }
                var input = instance.root().getComponentInChildren(InputProducerComponent.class);
                line.append(", producer: ").append(input == null ? "none" : input.type());
                if (mover != null && drives) {
                    // side by side, so they come from one tick: where the body points, where the steering looks, and
                    // which of the two the body follows
                    line.append("\n      facing: ")
                            .append(String.format(
                                    "body %.1f, look %.1f, facing %s",
                                    mover.yaw(), mover.controlYaw(), facingRule(input)));
                }
                if (drives && mover != null) {
                    line.append("\n      driving this entity: ").append(DrivenEntities.isDriven(entity));
                }
            }
            String text = line.toString();
            source.sendSuccess(() -> Component.literal(text), false);
        }
        return mounts.size();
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
    public static StudioEntity nearest(CommandSourceStack source) {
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
