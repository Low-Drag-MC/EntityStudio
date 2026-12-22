package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.CalculationExecution;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The ability system's cheats — Unreal's {@code UAbilitySystemCheatManagerExtension} and the three
 * {@code AbilitySystem.*} switches, as {@code /es ability …} and {@code /es effect …}: grant, activate, cancel and list
 * abilities; apply, remove and list effects; ignore cooldowns, ignore costs, scale abilities' time. A name is found as
 * Unreal finds a class: the name itself, else the shortest one holding it, case aside.
 *
 * <p>Deviations from Unreal (doc 33 §37.13): they act on whichever bodies the selector names, not the issuing player's
 * own pawn; they run on the server, not in the issuing client's console — an ability a player's client predicts is
 * started there through the server's {@code Client Try Activate Ability}, as Unreal's console would have started it
 * locally; the switches are sent to every client ({@link AbilityCheatsNetwork}), where Unreal's are each process's own.
 * A level left out is 1, where Unreal's is the invalid level.
 */
public final class AbilityCheatCommands {

    private AbilityCheatCommands() {}

    /** Said after every application: a command has nowhere to pass an effect's parameters. */
    private static final String UNSET_PARAMETERS = " — no parameters passed: each it reads is its default, or 0";

    private static final String COMBO_STARTS =
            "a combo ability starts from a press — use its key, or Try Activate Combo At";

    private static final SuggestionProvider<CommandSourceStack> ABILITIES =
            (context, builder) -> SharedSuggestionProvider.suggest(quoted(abilityIds()), builder);
    private static final SuggestionProvider<CommandSourceStack> EFFECTS =
            (context, builder) -> SharedSuggestionProvider.suggest(quoted(effectIds()), builder);

    /** {@code /es ability …}. */
    public static LiteralArgumentBuilder<CommandSourceStack> ability() {
        return Commands.literal("ability")
                .then(Commands.literal("list")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(AbilityCheatCommands::abilityList)))
                .then(Commands.literal("grant")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("ability", StringArgumentType.string())
                                        .suggests(ABILITIES)
                                        .executes(AbilityCheatCommands::abilityGrant))))
                .then(Commands.literal("activate")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("ability", StringArgumentType.string())
                                        .suggests(ABILITIES)
                                        .executes(AbilityCheatCommands::abilityActivate))))
                .then(Commands.literal("cancel")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("ability", StringArgumentType.string())
                                        .suggests(ABILITIES)
                                        .executes(AbilityCheatCommands::abilityCancel))))
                .then(Commands.literal("ignorecooldowns")
                        .executes(context -> saySwitches(context.getSource()))
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(context -> {
                                    AbilitySystemCheats.ignoreCooldowns = BoolArgumentType.getBool(context, "enabled");
                                    return switched(context.getSource());
                                })))
                .then(Commands.literal("ignorecosts")
                        .executes(context -> saySwitches(context.getSource()))
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(context -> {
                                    AbilitySystemCheats.ignoreCosts = BoolArgumentType.getBool(context, "enabled");
                                    return switched(context.getSource());
                                })))
                .then(Commands.literal("globalscale")
                        .executes(context -> saySwitches(context.getSource()))
                        .then(Commands.argument("scale", FloatArgumentType.floatArg(0f, 100f))
                                .executes(context -> {
                                    AbilitySystemCheats.globalAbilityScale =
                                            FloatArgumentType.getFloat(context, "scale");
                                    return switched(context.getSource());
                                })));
    }

    /** {@code /es effect …}. */
    public static LiteralArgumentBuilder<CommandSourceStack> effect() {
        return Commands.literal("effect")
                .then(Commands.literal("list")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .executes(AbilityCheatCommands::effectList)))
                .then(Commands.literal("apply")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("effect", StringArgumentType.string())
                                        .suggests(EFFECTS)
                                        .executes(context -> effectApply(context, 1))
                                        .then(Commands.argument("level", IntegerArgumentType.integer(1))
                                                .executes(context -> effectApply(
                                                        context, IntegerArgumentType.getInteger(context, "level")))))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("effect", StringArgumentType.string())
                                        .suggests(EFFECTS)
                                        .executes(AbilityCheatCommands::effectRemove))));
    }

    // ---- the switches ----

    /** Says them, and tells every client — the three switches are one message. */
    private static int switched(CommandSourceStack source) {
        AbilityCheatsNetwork.tellEveryone(source.getServer());
        source.sendSuccess(() -> Component.literal(switches()), true);
        return 1;
    }

    private static int saySwitches(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(switches()), false);
        return 1;
    }

    private static String switches() {
        return "ability cheats: ignore cooldowns " + AbilitySystemCheats.ignoreCooldowns + ", ignore costs "
                + AbilitySystemCheats.ignoreCosts + ", global ability scale " + AbilitySystemCheats.globalAbilityScale;
    }

    // ---- abilities ----

    /** Unreal's {@code AbilityListGranted}. */
    private static int abilityList(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        int listed = 0;
        for (Entity entity : EntityArgument.getEntities(context, "targets")) {
            AbilitySystemComponent system = systemOf(context.getSource(), entity);
            if (system == null) {
                continue;
            }
            List<String> lines = new ArrayList<>();
            lines.add("granted abilities of " + entity.getName().getString() + ":");
            for (AbilitySpec spec : system.abilities()) {
                lines.add("   " + DebugText.shortId(spec.def().id()) + " ("
                        + spec.def().settings().net().executionPolicy() + " - "
                        + spec.def().settings().net().securityPolicy() + ")" + (spec.isActive() ? " **ACTIVE**" : ""));
                listed++;
            }
            context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        }
        return listed;
    }

    /** Unreal's {@code AbilityGrant}: not again when it is granted already. */
    private static int abilityGrant(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String search = StringArgumentType.getString(context, "ability");
        String id = fuzzyFind(search, abilityIds());
        CommandSourceStack source = context.getSource();
        if (id == null) {
            source.sendFailure(Component.literal("could not find a gameplay ability by '" + search + "'"));
            return 0;
        }
        int granted = 0;
        for (Entity entity : EntityArgument.getEntities(context, "targets")) {
            AbilitySystemComponent system = systemOf(source, entity);
            AbilityDef def = system == null ? null : system.resolveAbility(id);
            if (system == null) {
                continue;
            }
            String who = entity.getName().getString();
            if (def == null) {
                source.sendFailure(Component.literal("'" + id + "' is no ability " + who + " can be given"));
            } else if (system.abilityNamed(def.id()) != null) {
                source.sendSuccess(() -> Component.literal("'" + def.id() + "' is already granted to " + who), false);
            } else if (system.grantAbility(def, 1) != 0) {
                granted++;
                source.sendSuccess(() -> Component.literal("granted '" + def.id() + "' to " + who), true);
            } else {
                source.sendFailure(Component.literal("failed to grant '" + def.id() + "' to " + who));
            }
        }
        return granted;
    }

    /**
     * Unreal's {@code AbilityActivate}: a tag something has named starts what carries it — the ones that carry it
     * listed whatever their tag requirements, started only where those hold; else a name, started when it is granted
     * and granted for one run when it is not.
     */
    private static int abilityActivate(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String search = StringArgumentType.getString(context, "ability");
        CommandSourceStack source = context.getSource();
        GameplayTag tag = registeredTag(search);
        int started = 0;
        for (Entity entity : EntityArgument.getEntities(context, "targets")) {
            AbilitySystemComponent system = systemOf(source, entity);
            if (system == null) {
                continue;
            }
            String who = entity.getName().getString();
            if (tag != null) {
                GameplayTagContainer tags = GameplayTagContainer.of(tag);
                List<AbilitySpec> carrying = system.activatableAbilitiesWithAllTags(tags, false);
                if (carrying.isEmpty()) {
                    source.sendFailure(
                            Component.literal("the tag '" + tag.name() + "' matched no ability granted to " + who));
                    continue;
                }
                if (carrying.stream().allMatch(spec -> spec.def().settings().hasComboGraph())) {
                    source.sendFailure(Component.literal("the tag '" + tag.name() + "' matched only combo abilities on "
                            + who + ": " + COMBO_STARTS));
                    continue;
                }
                String names = String.join(
                        ", ",
                        carrying.stream()
                                .filter(spec -> !spec.def().settings().hasComboGraph())
                                .map(spec -> DebugText.shortId(spec.def().id()))
                                .toList());
                if (system.tryActivateAbilitiesByTag(tags, true)) {
                    started++;
                    source.sendSuccess(
                            () -> Component.literal(
                                    "the tag '" + tag.name() + "' started one of " + names + " on " + who),
                            true);
                } else {
                    source.sendFailure(Component.literal("the tag '" + tag.name() + "' was to start one of " + names
                            + " on " + who + ", but their tag requirements are not met"));
                }
                continue;
            }
            String id = fuzzyFind(search, abilityIds());
            AbilityDef def = id == null ? null : system.resolveAbility(id);
            if (def == null) {
                // per body, as the grant's: what resolves is each body's library
                source.sendFailure(
                        Component.literal("could not find a gameplay ability by '" + search + "' for " + who));
                continue;
            }
            if (def.settings().hasComboGraph()) {
                // it would start and cancel itself at once, with nothing to begin from, and read as "started"
                source.sendFailure(Component.literal(
                        "'" + def.id() + "' is a combo ability and was not started on " + who + ": " + COMBO_STARTS));
                continue;
            }
            AbilitySpec granted = system.abilityNamed(def.id());
            if (granted != null) {
                if (system.tryActivateAbility(granted.handle(), true)) {
                    started++;
                    source.sendSuccess(() -> Component.literal("started '" + def.id() + "' on " + who), true);
                } else {
                    String why = system.whyNotActivate(granted.handle());
                    source.sendFailure(Component.literal(
                            "failed to start '" + def.id() + "' on " + who + (why == null ? "" : ": " + why)));
                }
            } else if (system.grantAbilityAndActivateOnce(def, 1, AbilitySpec.NO_INPUT, null) != 0) {
                // on no input, as Unreal's grant here is a bare spec of the class (INDEX_NONE)
                started++;
                source.sendSuccess(() -> Component.literal("granted, then started '" + def.id() + "' on " + who), true);
            } else {
                source.sendFailure(Component.literal("failed to grant and start '" + def.id() + "' on " + who));
            }
        }
        return started;
    }

    /** Unreal's {@code AbilityCancel}: every running instance whose name holds the text, cancelled. */
    private static int abilityCancel(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String search = StringArgumentType.getString(context, "ability").toLowerCase(Locale.ROOT);
        CommandSourceStack source = context.getSource();
        int cancelled = 0;
        for (Entity entity : EntityArgument.getEntities(context, "targets")) {
            AbilitySystemComponent system = systemOf(source, entity);
            if (system == null) {
                continue;
            }
            for (AbilitySpec spec : system.abilities()) {
                if (!spec.isActive()
                        || !spec.def().id().toLowerCase(Locale.ROOT).contains(search)) {
                    continue;
                }
                for (AbilityActivation run : system.activations(spec.handle())) {
                    // Unreal's CancelAbility, which one Set Can Be Canceled made uncancellable refuses
                    run.cancelAbility();
                    if (run.hasEnded()) {
                        cancelled++;
                        source.sendSuccess(
                                () -> Component.literal("cancelled '"
                                        + DebugText.shortId(spec.def().id()) + "' on "
                                        + entity.getName().getString()),
                                true);
                    }
                }
            }
        }
        if (cancelled == 0) {
            source.sendFailure(Component.literal("found no running ability holding '" + search + "'"));
        }
        return cancelled;
    }

    // ---- effects ----

    /** Unreal's {@code EffectListActive}. */
    private static int effectList(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        int listed = 0;
        for (Entity entity : EntityArgument.getEntities(context, "targets")) {
            List<String> lines = new ArrayList<>();
            lines.add("active gameplay effects on " + entity.getName().getString() + ":");
            for (ActiveEffect effect : effectsOn(entity)) {
                lines.add(" [" + effect.handle() + "] "
                        + DebugText.shortId(effect.def().id()) + ": "
                        + (effect.isInhibited() ? "Inhibited" : "Active (Stack: " + effect.stacks() + ")"));
                listed++;
            }
            context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        }
        return listed;
    }

    /**
     * Unreal's {@code EffectApply}: from the body itself — its instigator and causer, from where it stands — at
     * {@code level}.
     */
    private static int effectApply(CommandContext<CommandSourceStack> context, int level)
            throws CommandSyntaxException {
        String search = StringArgumentType.getString(context, "effect");
        CommandSourceStack source = context.getSource();
        String id = fuzzyFind(search, effectIds());
        if (id == null) {
            source.sendFailure(Component.literal("could not find a gameplay effect by '" + search + "'"));
            return 0;
        }
        int applied = 0;
        for (Entity entity : EntityArgument.getEntities(context, "targets")) {
            AbilitySystemComponent system = AbilitySystems.of(entity);
            EffectDef def;
            if (system == null) {
                def = ESAssets.server().get(ESAssetKinds.EFFECT, id);
            } else if (system.owner() == null || system.owner().tree() == null) {
                def = null;
            } else {
                def = system.owner().tree().assets().get(ESAssetKinds.EFFECT, id);
            }
            String who = entity.getName().getString();
            if (def == null) {
                source.sendFailure(Component.literal("'" + id + "' is no effect " + who + " can be given"));
                continue;
            }
            EffectContext from = EffectContext.from(entity, entity).withOrigin(entity.position());
            int handle = system == null
                    ? PlainBodyTarget.landOn(entity, entity, plainSpec(entity, def, level, from), entity.getId())
                    : system.applyEffect(system.makeOutgoingSpec(def, level, from), entity.getId());
            // the command passes no parameters (es-builtin-res sheet): each one the effect reads is unset — its
            // default, or 0
            if (handle > 0) {
                applied++;
                source.sendSuccess(
                        () -> Component.literal(
                                "applied '" + def.id() + "' to " + who + " [" + handle + "]" + UNSET_PARAMETERS),
                        true);
            } else if (handle == 0) {
                applied++;
                source.sendSuccess(
                        () -> Component.literal("executed (instant) '" + def.id() + "' on " + who + UNSET_PARAMETERS),
                        true);
            } else {
                source.sendFailure(Component.literal("failed to apply '" + def.id() + "' to " + who));
            }
        }
        return applied;
    }

    /** {@link AbilitySystemComponent#makeOutgoingSpec} for a body with no ability system: its numbers, the server's library. */
    private static EffectSpec plainSpec(Entity entity, EffectDef def, int level, EffectContext context) {
        // a lasting one goes on reading the numbers of the target that keeps it
        PlainBodyTarget self =
                def.duration().lasts() ? PlainBodyEffects.park(entity) : PlainBodyTarget.of(entity, entity);
        return new EffectSpec(def, level, context, self == null ? null : self.attributes())
                .fromLibrary(
                        ref -> ESAssets.server().get(ESAssetKinds.EFFECT, ref),
                        CalculationExecution.in(ESAssets::server))
                .captureSourceTags(self == null ? null : self.ownedTags());
    }

    /**
     * Unreal's {@code EffectRemove}: a number is a handle; anything else the text an effect's name holds — every match,
     * every stack of it.
     */
    private static int effectRemove(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String search = StringArgumentType.getString(context, "effect");
        CommandSourceStack source = context.getSource();
        int handleWanted = 0;
        try {
            handleWanted = Integer.parseInt(search.trim());
        } catch (NumberFormatException ignored) {
            // a name
        }
        String text = search.toLowerCase(Locale.ROOT);
        int removed = 0;
        for (Entity entity : EntityArgument.getEntities(context, "targets")) {
            // off a copy: each removal takes from the list, and what it sets off may take more
            for (ActiveEffect effect : List.copyOf(effectsOn(entity))) {
                if (effect.isRemoved()) {
                    continue;
                }
                boolean match = handleWanted > 0
                        ? effect.handle() == handleWanted
                        : effect.def().id().toLowerCase(Locale.ROOT).contains(text);
                if (match && takeOff(entity, effect.handle())) {
                    removed++;
                    source.sendSuccess(
                            () -> Component.literal("removed [" + effect.handle() + "] "
                                    + DebugText.shortId(effect.def().id()) + " from "
                                    + entity.getName().getString()),
                            true);
                }
            }
        }
        if (removed == 0) {
            source.sendFailure(Component.literal("found no active gameplay effect by '" + search + "'"));
        }
        return removed;
    }

    /** The lasting effects on {@code entity}: its ability system's, or those kept for a body with none. */
    private static List<ActiveEffect> effectsOn(Entity entity) {
        AbilitySystemComponent system = AbilitySystems.of(entity);
        if (system != null) {
            return system.effects().list();
        }
        PlainBodyTarget plain = PlainBodyEffects.of(entity);
        return plain == null ? List.of() : plain.active();
    }

    private static boolean takeOff(Entity entity, int handle) {
        AbilitySystemComponent system = AbilitySystems.of(entity);
        if (system != null) {
            return system.removeActiveGameplayEffect(handle);
        }
        PlainBodyTarget plain = PlainBodyEffects.of(entity);
        return plain != null && plain.remove(handle);
    }

    // ---- finding things ----

    /** The ability system on {@code entity}, or null, said. */
    @Nullable
    private static AbilitySystemComponent systemOf(CommandSourceStack source, Entity entity) {
        AbilitySystemComponent system = AbilitySystems.of(entity);
        if (system == null) {
            source.sendFailure(Component.literal(entity.getName().getString() + " has no ability system"));
        }
        return system;
    }

    /** A tag something has named already — Unreal's {@code RequestGameplayTag(name, false)}. */
    @Nullable
    private static GameplayTag registeredTag(String name) {
        try {
            return GameplayTags.lookup(name);
        } catch (IllegalArgumentException notATag) {
            return null;
        }
    }

    /**
     * Unreal's {@code FuzzyFindClass}: the name itself when there is one; else the shortest of them that holds it, case
     * aside — the first in order among equals, where Unreal's is whichever it met first.
     */
    @Nullable
    static String fuzzyFind(String search, Collection<String> names) {
        if (names.contains(search)) {
            return search;
        }
        String wanted = search.toLowerCase(Locale.ROOT);
        String best = null;
        for (String name : names) {
            if (name.toLowerCase(Locale.ROOT).contains(wanted)
                    && (best == null
                            || name.length() < best.length()
                            || (name.length() == best.length() && name.compareTo(best) < 0))) {
                best = name;
            }
        }
        return best;
    }

    /** Every ability this side can name: registered in code, or in the server's library. */
    private static Collection<String> abilityIds() {
        TreeSet<String> ids = new TreeSet<>(ESAssets.server().refs(ESAssetKinds.ABILITY));
        ids.addAll(GameplayAbilities.all());
        return ids;
    }

    /** Every effect this side can name. */
    private static Collection<String> effectIds() {
        TreeSet<String> ids = new TreeSet<>(ESAssets.server().refs(ESAssetKinds.EFFECT));
        ids.addAll(GameplayEffects.all());
        return ids;
    }

    private static List<String> quoted(Collection<String> names) {
        return names.stream().map(StringArgumentType::escapeIfRequired).toList();
    }
}
