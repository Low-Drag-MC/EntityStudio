package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansion;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.IOptionBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A prefab to spawn, and what to set on it first</b> — Unreal's {@code TSubclassOf<T>} pin with the class's
 * {@code ExposeOnSpawn} pins under it ({@code K2Node_ConstructObjectFromClass.cpp:120}), as one value: the class, and the
 * spawn parameters ({@link SpawnParameters}) to write before its {@code Begin Play}.
 *
 * <p>A script function taking one is drawn as Unreal's spawn nodes are ({@link PinExpansion}): the class is picked on the
 * node, and its parameters are the pins in the parameter's place.
 *
 * @param parameters what to set, by name — a parameter left out keeps the class's value
 * @param <T>        the component its root has — Unreal's class bound: {@code PrefabClass<GameplayAbilityTargetActor>}
 *                   offers only target actor classes, {@code PrefabClass<ESComponent>} every prefab
 */
public record PrefabClass<T extends ESComponent>(ResourceLocation prefab, Map<String, Object> parameters) {

    public PrefabClass {
        // ⚠️ not Map.copyOf: a wired pin that brought nothing is set to nothing, so a null value is kept
        parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    /** {@code prefab}, as its class leaves it. */
    public static <T extends ESComponent> PrefabClass<T> of(ResourceLocation prefab) {
        return new PrefabClass<>(prefab, Map.of());
    }

    /** The same class with {@code parameter} set to {@code value} as well. */
    public PrefabClass<T> with(String parameter, Object value) {
        Map<String, Object> more = new LinkedHashMap<>(parameters);
        more.put(parameter, value);
        return new PrefabClass<>(prefab, more);
    }

    /** The class a node names, or null when it names none. */
    @Nullable
    public static ResourceLocation classOf(@Nullable Object ref) {
        return ref instanceof String text && !text.isEmpty() ? ResourceLocation.tryParse(text) : null;
    }

    /**
     * Whichever library has the class — the client's, else the server's — so a node drawn in an editor and one loaded
     * on a dedicated server read the same parameters. Null for a class neither has loaded.
     */
    @Nullable
    public static ESAssets libraryWith(@Nullable ResourceLocation prefabClass) {
        if (prefabClass == null) {
            return null;
        }
        for (ESAssets assets : List.of(ESAssets.client(), ESAssets.server())) {
            if (SpawnParameters.classTemplate(prefabClass, assets) != null) {
                return assets;
            }
        }
        return null;
    }

    /** What a node's script function takes a {@code PrefabClass} as — from common setup, both sides. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void register() {
        PinExpansions.register((Class) PrefabClass.class, new Expansion());
    }

    /**
     * The class as the node's choice, picked among the prefabs the parameter's bound allows; its parameters as the pins.
     * A class not loaded where the graph is read keeps the pins it was saved with.
     */
    private static final class Expansion implements PinExpansion<PrefabClass<?>> {

        @Override
        public TypeHandle optionType() {
            return TypeHandles.STRING;
        }

        @Override
        public void defineOption(IOptionBuilder<?> option, MemberParam param, Component label) {
            Class<?> bound = param.typeArgument();
            Predicate<ESObject> accepts = bound == null || bound == ESComponent.class
                    ? null
                    : template -> template.getComponent(bound.asSubclass(ESComponent.class)) != null;
            String name = label.getString();
            // the picker carries the label, as Spawn Prefab's class row always has
            option.withDisplayName(Component.empty())
                    .withDefaultValue("")
                    .withConfigurable((value, type) ->
                            IConfigurable.create(group -> group.addConfigurator(InspectorFields.prefabClass(
                                    name,
                                    accepts == null ? template -> true : accepts,
                                    () -> value.getValue() instanceof String ref ? ref : "",
                                    value::setValue))));
        }

        @Override
        @Nullable
        public List<Pin> pins(@Nullable Object choice) {
            ResourceLocation prefabClass = classOf(choice);
            if (prefabClass == null) {
                return List.of();
            }
            ESAssets assets = libraryWith(prefabClass);
            if (assets == null) {
                return null;
            }
            List<Pin> pins = new ArrayList<>();
            for (SpawnParameters.Parameter parameter : SpawnParameters.of(prefabClass, assets)) {
                pins.add(new Pin(
                        parameter.name(),
                        parameter.type(),
                        Component.translatable(parameter.label()),
                        tooltipOf(parameter),
                        parameter.classDefault()));
            }
            return pins;
        }

        /** The Details row's tooltip, line by line — Unreal's spawn pin shows its property's. */
        @Nullable
        private static Component tooltipOf(SpawnParameters.Parameter parameter) {
            MutableComponent text = null;
            for (String key : parameter.tips()) {
                text = text == null
                        ? Component.translatable(key)
                        : text.append("\n").append(Component.translatable(key));
            }
            return text;
        }

        /**
         * Every wired pin, and every unwired one whose value is not the class's — Unreal writes no unwired pin left at
         * the class default ({@code KismetCompilerMisc.cpp:803-830}). A parameter the node has no pin for — the class
         * gained it since the graph was drawn — keeps the class's value.
         */
        @Override
        @Nullable
        public PrefabClass<?> assemble(@Nullable Object choice, Values values) {
            ResourceLocation prefabClass = classOf(choice);
            if (prefabClass == null) {
                return null;
            }
            // the running side's library — the class it spawns from; either, for a pull with no run behind it
            PrefabInstance tree = values.run() == null ? null : values.run().tree();
            ESAssets assets = tree != null ? tree.assets() : libraryWith(prefabClass);
            Map<String, Object> set = new LinkedHashMap<>();
            for (SpawnParameters.Parameter parameter :
                    assets == null ? List.<SpawnParameters.Parameter>of() : SpawnParameters.of(prefabClass, assets)) {
                String name = parameter.name();
                if (!values.has(name)) {
                    continue;
                }
                Object value = values.get(name);
                if (values.isWired(name) || SpawnParameters.differsFromClass(parameter, value)) {
                    set.put(name, value);
                }
            }
            return new PrefabClass<>(prefabClass, set);
        }
    }
}
