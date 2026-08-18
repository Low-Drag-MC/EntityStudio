package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabAttachment;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;

/**
 * The vertical slice's driver (design doc 16 §7): spawn a subject, then write its context by hand.
 *
 * <p>Deliberately a command rather than a hookup to the real player. The slice exists to expose
 * runtime problems — entity transform semantics, tick versus render frame, the server having no
 * assets, replication — and wiring the player in at the same time would add input handling,
 * prediction and camera modes, so that the first failure could not be attributed to either half.
 *
 * <p>{@code attach}/{@code detach} exercise doc 17 §3'.3 tier 2: the server decides this entity now
 * carries a sword, and says so in a handful of bytes. Note that it does this <b>without resolving
 * any asset</b> — it stores three names, one of which happens to be a bone.
 */
public final class ESCommands {

    private ESCommands() {
    }

    private static final com.mojang.brigadier.exceptions.SimpleCommandExceptionType UNKNOWN_POLICY =
            new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(
                    Component.literal("unknown mount policy (expected ADDITIVE, MODIFY or REPLACE_RENDER)"));
    private static final com.mojang.brigadier.exceptions.SimpleCommandExceptionType EMPTY_ID =
            new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(
                    Component.literal("a mount needs a non-empty id — it is how it is removed again"));

    /**
     * Throws on an unrecognised name rather than falling back.
     *
     * <p>{@code ESMount.policyOf} does fall back, and is right to: that is the wire and disk path,
     * where tolerating a name from a newer version beats refusing to load. This is user input, where
     * a silent fallback means a typo answers "mounted (ADDITIVE)" and the author concludes
     * REPLACE_RENDER is broken.
     */
    private static ESMountPolicy policyArg(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String name = StringArgumentType.getString(context, "policy");
        for (ESMountPolicy policy : ESMountPolicy.values()) {
            if (policy.name().equalsIgnoreCase(name)) {
                return policy;
            }
        }
        throw UNKNOWN_POLICY.create();
    }

    /**
     * Hangs an EntityStudio prefab on <b>any</b> entity — a pig, a boat, a player.
     *
     * <p>Takes an entity selector rather than finding the nearest {@code StudioEntity}, because the
     * whole point of {@link IESEntity} is that the host does not have to be one of ours. The server
     * resolves no asset here: it stores two strings and a policy name.
     */
    private static int mount(CommandContext<CommandSourceStack> context, ESMountPolicy policy)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        String prefab = StringArgumentType.getString(context, "prefab");
        // validated before the loop: ESMount's constructor throws on an empty id, and doing that
        // halfway through a multi-target selector would leave some entities mutated and replicated
        // and report only "an unexpected error occurred"
        if (id.isEmpty()) {
            throw EMPTY_ID.create();
        }
        int count = 0;
        for (var entity : net.minecraft.commands.arguments.EntityArgument.getEntities(context, "targets")) {
            IESEntity.of(entity).addESMount(new ESMount(id, prefab, policy, ""));
            count++;
        }
        final int mounted = count;
        context.getSource().sendSuccess(() -> Component.literal(
                "mounted '" + prefab + "' as '" + id + "' (" + policy + ") on " + mounted + " entities"), true);
        return count;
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
        context.getSource().sendSuccess(() -> Component.literal(
                "removed '" + id + "' from " + removed + " entities"), true);
        return count;
    }

    /** Gives the nearest subject a mover of the named kind — the whole of "make it move properly". */
    private static int movement(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio entity nearby"));
            return 0;
        }
        String profile = StringArgumentType.getString(context, "profile");
        entity.setMovementProfile(profile);
        context.getSource().sendSuccess(() -> Component.literal("movement profile: " + profile), true);
        return 1;
    }

    /** One jump. Edge-triggered by the solver, so this is a press and a release. */
    private static int jump(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        var movement = entity == null ? null : entity.movement();
        if (movement == null) {
            context.getSource().sendFailure(Component.literal("no movement component — /es movement first"));
            return 0;
        }
        movement.setJumpHeld(true);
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
    private static int possess(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer driver = source.getPlayerOrException();
        var target = net.minecraft.commands.arguments.EntityArgument.getEntity(context, "target");
        if (!com.lowdragmc.entitystudio.runtime.control.ESPossession.possess(driver, target)) {
            source.sendFailure(Component.literal(
                    "cannot drive that — it needs a movement component (/es movement first)"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
                "driving " + target.getName().getString() + " — /es release to stop"), true);
        return 1;
    }

    private static int release(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer driver = source.getPlayerOrException();
        if (!com.lowdragmc.entitystudio.runtime.control.ESPossession.release(driver)) {
            source.sendFailure(Component.literal("not driving anything"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("released"), true);
        return 1;
    }

    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("es").requires(source -> source.hasPermission(2))
                .then(Commands.literal("possess")
                        .then(Commands.argument("target", net.minecraft.commands.arguments.EntityArgument.entity())
                                .executes(ESCommands::possess)))
                .then(Commands.literal("release")
                        .executes(ESCommands::release))
                .then(Commands.literal("spawn")
                        .then(Commands.argument("prefab", StringArgumentType.string())
                                .executes(context -> spawn(context, ""))
                                .then(Commands.argument("blueprint", StringArgumentType.string())
                                        .executes(context -> spawn(context,
                                                StringArgumentType.getString(context, "blueprint"))))))
                .then(Commands.literal("attach")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .then(Commands.argument("parent", StringArgumentType.string())
                                        .then(Commands.argument("prefab", StringArgumentType.string())
                                                .executes(ESCommands::attach)))))
                .then(Commands.literal("mount")
                        .then(Commands.argument("targets", net.minecraft.commands.arguments.EntityArgument.entities())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .then(Commands.argument("prefab", StringArgumentType.string())
                                                .executes(context -> mount(context, ESMountPolicy.ADDITIVE))
                                                .then(Commands.argument("policy", StringArgumentType.word())
                                                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                                                java.util.Arrays.stream(ESMountPolicy.values()).map(Enum::name), b))
                                                        .executes(context -> mount(context, policyArg(context))))))))
                .then(Commands.literal("unmount")
                        .then(Commands.argument("targets", net.minecraft.commands.arguments.EntityArgument.entities())
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .executes(ESCommands::unmount))))
                .then(Commands.literal("detach")
                        .then(Commands.argument("id", StringArgumentType.string())
                                .executes(ESCommands::detach)))
                .then(Commands.literal("movement")
                        // greedy, not word(): Brigadier's unquoted-string set is
                        // [0-9A-Za-z_.+-] and does NOT include a colon, so `word()` parsed
                        // "es:humanoid" as "es" and then failed on the rest — a command whose own
                        // suggestion list offered a value it could not accept. Profile ids are
                        // namespaced by design (they cross to the server as strings), so the
                        // argument has to be one that can hold one.
                        .then(Commands.argument("profile", StringArgumentType.greedyString())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        com.lowdragmc.entitystudio.runtime.movement.MovementProfiles.ids(), b))
                                .executes(ESCommands::movement)))
                .then(Commands.literal("jump")
                        .executes(ESCommands::jump))
                .then(Commands.literal("walk")
                        .then(Commands.argument("speed", FloatArgumentType.floatArg(0f, 20f))
                                .executes(context -> setFloat(context, StudioEntity.WALK_SPEED,
                                        FloatArgumentType.getFloat(context, "speed")))))
                .then(Commands.literal("param")
                        .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("value", FloatArgumentType.floatArg())
                                        .executes(context -> setFloat(context,
                                                StringArgumentType.getString(context, "name"),
                                                FloatArgumentType.getFloat(context, "value"))))))
                .then(Commands.literal("flag")
                        .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("value", BoolArgumentType.bool())
                                        .executes(ESCommands::setFlag))))
                .then(Commands.literal("bench")
                        .then(Commands.argument("prefab", StringArgumentType.string())
                                .then(Commands.argument("blueprint", StringArgumentType.string())
                                        .then(Commands.argument("count",
                                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 4096))
                                                .executes(ESCommands::bench)))))
                .then(Commands.literal("gravity")
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(ESCommands::setGravity)))
                .then(Commands.literal("clear").executes(ESCommands::clear));
    }

    private static int spawn(CommandContext<CommandSourceStack> context, String blueprintRef) {
        CommandSourceStack source = context.getSource();
        StudioEntity entity = ESEntities.STUDIO_ENTITY.get().create(source.getLevel());
        if (entity == null) {
            source.sendFailure(Component.literal("could not create studio_entity"));
            return 0;
        }
        // a few blocks in front, not on top of the caller: spawned at the exact source position the
        // camera sits inside the model, which renders as nothing at all
        var at = source.getPosition();
        var forward = net.minecraft.world.phys.Vec3.directionFromRotation(0f, source.getRotation().y);
        entity.moveTo(at.x + forward.x * 3, at.y, at.z + forward.z * 3, source.getRotation().y, 0f);
        entity.setPrefabRef(StringArgumentType.getString(context, "prefab"));
        entity.setBlueprintOverride(blueprintRef);
        source.getLevel().addFreshEntity(entity);
        source.sendSuccess(() -> Component.literal("spawned studio_entity #" + entity.getId()), false);
        return 1;
    }

    private static int attach(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio_entity nearby"));
            return 0;
        }
        String id = StringArgumentType.getString(context, "id");
        String parent = StringArgumentType.getString(context, "parent");
        String prefab = StringArgumentType.getString(context, "prefab");
        entity.attach(PrefabAttachment.of(id, prefab, parent));
        context.getSource().sendSuccess(
                () -> Component.literal("attached " + prefab + " as '" + id + "' under " + parent), false);
        return 1;
    }

    private static int detach(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio_entity nearby"));
            return 0;
        }
        String id = StringArgumentType.getString(context, "id");
        if (!entity.detach(id)) {
            context.getSource().sendFailure(Component.literal("no attachment '" + id + "'"));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("detached '" + id + "'"), false);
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
        String prefabRef = StringArgumentType.getString(context, "prefab");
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
            entity.moveTo(at.x + facing.x * offsetZ - facing.z * offsetX, at.y,
                    at.z + facing.z * offsetZ + facing.x * offsetX, source.getRotation().y, 0f);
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
        entity.setAuthoredFloat(name, value);
        context.getSource().sendSuccess(
                () -> Component.literal(name + " = " + value + " on #" + entity.getId()), false);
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
        entity.setAuthoredBool(name, value);
        context.getSource().sendSuccess(
                () -> Component.literal(name + " = " + value + " on #" + entity.getId()), false);
        return 1;
    }

    private static int setGravity(CommandContext<CommandSourceStack> context) {
        StudioEntity entity = nearest(context.getSource());
        if (entity == null) {
            context.getSource().sendFailure(Component.literal("no studio_entity nearby"));
            return 0;
        }
        boolean enabled = BoolArgumentType.getBool(context, "enabled");
        entity.setNoGravity(!enabled);
        context.getSource().sendSuccess(
                () -> Component.literal("gravity " + enabled + " on #" + entity.getId()), false);
        return 1;
    }

    private static int clear(CommandContext<CommandSourceStack> context) {
        int removed = 0;
        for (StudioEntity entity : allNearby(context.getSource(), 128)) {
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
        return source.getLevel().getEntitiesOfClass(StudioEntity.class,
                new AABB(at.x - radius, at.y - radius, at.z - radius,
                        at.x + radius, at.y + radius, at.z + radius));
    }
}
