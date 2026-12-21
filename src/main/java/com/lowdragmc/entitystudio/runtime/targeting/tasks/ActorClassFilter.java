package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.targeting.EntityClasses;
import com.lowdragmc.entitystudio.runtime.targeting.EntityTypeNames;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps bodies of some kinds, drops others — Unreal's {@code UTargetingFilterTask_ActorClass::ShouldFilterTarget}. A
 * kind is a class, as there, each covering every class that extends it ({@code Monster} every monster, the interface
 * {@code Enemy} every hostile), or one of Minecraft's entity types or a tag of them ({@link EntityTypeNames}): a result
 * with no body goes; an ignored kind goes (ignoring wins); a required kind stays; anything else goes only when
 * something is required. Nothing required and nothing ignored keeps every body.
 *
 * <p>Classes are saved by name ({@link Class#getName}), picked in the editor from every entity class the game and its
 * mods have ({@link EntityClasses#all}); one this game does not have matches nothing.
 */
public class ActorClassFilter extends FilterTask {

    /** Entity type ids, {@code minecraft:pig}, and entity type tags, {@code #minecraft:skeletons}. */
    @Configurable(
            name = "es.targeting.actor_class.required",
            tips = "es.targeting.actor_class.required.tips",
            collapse = false)
    @ConfigList(configuratorMethod = "typeRow", addDefaultMethod = "newType")
    public List<String> requiredActorTypes = new ArrayList<>();

    @Configurable(
            name = "es.targeting.actor_class.ignored",
            tips = "es.targeting.actor_class.ignored.tips",
            collapse = false)
    @ConfigList(configuratorMethod = "typeRow", addDefaultMethod = "newType")
    public List<String> ignoredActorTypes = new ArrayList<>();

    /** Class names — {@code net.minecraft.world.entity.LivingEntity}. */
    @Configurable(
            name = "es.targeting.actor_class.required_classes",
            tips = "es.targeting.actor_class.required_classes.tips",
            collapse = false)
    @ConfigList(configuratorMethod = "classRow", addDefaultMethod = "newClass")
    public List<String> requiredClasses = new ArrayList<>();

    @Configurable(
            name = "es.targeting.actor_class.ignored_classes",
            tips = "es.targeting.actor_class.ignored_classes.tips",
            collapse = false)
    @ConfigList(configuratorMethod = "classRow", addDefaultMethod = "newClass")
    public List<String> ignoredClasses = new ArrayList<>();

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.ACTOR_CLASS;
    }

    @Override
    protected boolean shouldRemove(TargetingRequest request, TargetingResult result) {
        Entity actor = result.actor();
        if (actor == null) {
            return true;
        }
        EntityType<?> type = actor.getType();
        String id = ignoredActorTypes.isEmpty() && requiredActorTypes.isEmpty()
                ? ""
                : BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        if (isAnyType(type, id, ignoredActorTypes) || isAny(actor, ignoredClasses)) {
            return true;
        }
        if (isAnyType(type, id, requiredActorTypes) || isAny(actor, requiredClasses)) {
            return false;
        }
        return !requiredActorTypes.isEmpty() || !requiredClasses.isEmpty();
    }

    private static boolean isAnyType(EntityType<?> type, String id, List<String> names) {
        for (String name : names) {
            if (EntityTypeNames.matches(type, id, name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAny(Entity actor, List<String> classes) {
        for (String name : classes) {
            Class<?> type = EntityClasses.resolve(name);
            if (type != null && type.isInstance(actor)) {
                return true;
            }
        }
        return false;
    }

    private Configurator classRow(Supplier<String> getter, Consumer<String> setter) {
        return new SearchComponentConfigurator<>("", getter, setter, new ClassSearch(), true);
    }

    private String newClass() {
        return LivingEntity.class.getName();
    }

    private Configurator typeRow(Supplier<String> getter, Consumer<String> setter) {
        return new SearchComponentConfigurator<>("", getter, setter, new TypeSearch(), true);
    }

    private String newType() {
        return TypeSearch.PIG;
    }

    /**
     * Entity types and tags of them, as {@link EntityTypeNames#search} finds them; each shown by name, the id after. The
     * picker of every list of entity types.
     */
    public static final class TypeSearch implements SearchComponentConfigurator.ISearchConfigurator<String> {

        public static final String PIG = "minecraft:pig";

        @Override
        public String defaultValue() {
            return PIG;
        }

        @Override
        public String resultText(@NotNull String value) {
            return value;
        }

        @Override
        public Component mapping(@NotNull String value) {
            EntityType<?> type = EntityTypeNames.type(value);
            if (type != null) {
                return type.getDescription()
                        .copy()
                        .append(Component.literal("  " + value).withStyle(ChatFormatting.GRAY));
            }
            if (value.startsWith(EntityTypeNames.TAG)) {
                return Component.literal(value)
                        .append(Component.literal("  ")
                                .append(Component.translatable("es.targeting.actor_class.tag"))
                                .withStyle(ChatFormatting.GRAY));
            }
            return Component.literal(value);
        }

        @Override
        public void search(String word, IResultHandler<String> handler) {
            for (String name : EntityTypeNames.search(word)) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                handler.acceptResult(name);
            }
        }
    }

    /** Every entity class, by its own name or its package; shown by its own name, the package after it. */
    private static final class ClassSearch implements SearchComponentConfigurator.ISearchConfigurator<String> {

        @Override
        public String defaultValue() {
            return LivingEntity.class.getName();
        }

        @Override
        public String resultText(@NotNull String value) {
            return EntityClasses.simpleName(value);
        }

        @Override
        public Component mapping(@NotNull String value) {
            return Component.literal(EntityClasses.simpleName(value))
                    .append(Component.literal("  " + EntityClasses.packageName(value))
                            .withStyle(ChatFormatting.GRAY));
        }

        @Override
        public void search(String word, IResultHandler<String> handler) {
            String wanted = word.toLowerCase(Locale.ROOT);
            for (String name : EntityClasses.all()) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (name.toLowerCase(Locale.ROOT).contains(wanted)) {
                    handler.acceptResult(name);
                }
            }
        }
    }
}
