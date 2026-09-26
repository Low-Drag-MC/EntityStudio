package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.kilagraph.graph.exec.ExecContext;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * <b>A node that spawns a prefab</b>: its class, and the class's {@code ExposeOnSpawn} parameters as pins under
 * it — Unreal's class pin, and what {@code CreatePinsForClass} puts beneath it ({@link SpawnParameters}).
 *
 * <p>⚠️ With a hidden copy of the pins, as {@code Queue Layered Move} carries one: a prefab asset is another
 * file, and a graph loaded where that file has not been — a dedicated server before its library loads — would
 * come back with the pins gone and their wires with them.
 */
public final class SpawnClassPins {

    /** The prefab to spawn — Unreal's {@code Class} pin. */
    public static final String CLASS_OPTION = "class";
    /** Hidden: the parameters the node was last drawn against, packed. */
    public static final String MIRROR_OPTION = "mirror";

    /** A spawning node — what {@link #mirror} finds to write the copy onto. */
    public interface Spawner {
        String classRef();

        String mirror();
    }

    private SpawnClassPins() {
    }

    /**
     * The class picker and the hidden copy. {@code accepts} narrows the picker to the prefabs whose template
     * it takes — Unreal's {@code TSubclassOf}.
     */
    public static void defineOptions(IOptionDefinitionContext ctx, String label, @Nullable Predicate<ESObject> accepts) {
        ctx.addOption(CLASS_OPTION, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group ->
                        group.addConfigurator(InspectorFields.prefabClass(label,
                                accepts == null ? template -> true : accepts,
                                () -> value.getValue() instanceof String ref ? ref : "", value::setValue))))
                .build();
        ctx.addOption(MIRROR_OPTION, TypeHandles.STRING)
                .withDefaultValue("")
                .withoutConfigurator()
                .build();
    }

    /** The class, when the node names one. */
    @Nullable
    public static ResourceLocation classOf(String ref) {
        return ref == null || ref.isEmpty() ? null : ResourceLocation.tryParse(ref);
    }

    /** Whichever library has the class — the client's, else the server's — as the move graph's pins are read. */
    @Nullable
    private static ESAssets libraryWith(@Nullable ResourceLocation prefabClass) {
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

    /** The class's parameters: read off it where it resolves, else the node's copy — named, typed, no defaults. */
    public static List<SpawnParameters.Parameter> parameters(String classRef, String mirror) {
        ResourceLocation prefabClass = classOf(classRef);
        ESAssets assets = libraryWith(prefabClass);
        if (assets != null) {
            return SpawnParameters.of(prefabClass, assets);
        }
        List<SpawnParameters.Parameter> copied = new ArrayList<>();
        for (EventParams.Param param : EventParams.parse(mirror)) {
            copied.add(new SpawnParameters.Parameter(param.name(), param.type(), null, param.name()));
        }
        return copied;
    }

    /**
     * One input pin per parameter, with the class's value on it. A name the node already has a pin of is left
     * out, as Unreal's {@code CreatePinsForClass} skips a property whose name is taken.
     */
    public static void definePins(IPortDefinitionContext ctx, List<SpawnParameters.Parameter> parameters,
                                  Set<String> taken) {
        for (SpawnParameters.Parameter parameter : parameters) {
            if (taken.contains(parameter.name())) {
                continue;
            }
            var port = ctx.addInputPort(parameter.name(), parameter.type())
                    .withDisplayName(Component.translatable(parameter.label()));
            if (parameter.classDefault() != null) {
                port.withDefaultValue(parameter.classDefault());
            }
            port.build();
        }
    }

    /**
     * What to set on the spawned tree: every wired pin, and every unwired one whose value is not the class's —
     * Unreal writes no unwired pin left at the class default ({@code KismetCompilerMisc.cpp:803-830}). A
     * parameter the node has no pin for — the class gained one since the graph was drawn — is left at the
     * class's value.
     */
    public static Map<String, Object> read(ExecContext ctx, List<SpawnParameters.Parameter> parameters, Set<String> taken) {
        Map<String, Object> values = new LinkedHashMap<>();
        NodeModel node = ctx.getNode();
        for (SpawnParameters.Parameter parameter : parameters) {
            if (taken.contains(parameter.name()) || node == null
                    || !node.getInputsById().containsKey(parameter.name())) {
                continue;
            }
            Object value = ctx.getInputRaw(parameter.name());
            boolean wired = !ctx.connectedSourceNodes(parameter.name()).isEmpty();
            if (wired || SpawnParameters.differsFromClass(parameter, value)) {
                values.put(parameter.name(), value);
            }
        }
        return values;
    }

    /**
     * Before a graph is written out, every spawning node writes down the pins it is drawn against — see
     * {@code EventParams.mirrorCallers} for why a node whose pins come from another file must.
     */
    public static void mirror(@Nullable GraphModel model) {
        if (model == null) {
            return;
        }
        // a plain copy, not List.copyOf: the node list keeps a null hole where a deleted node was
        for (var node : new ArrayList<>(model.getNodeModels())) {
            if (!(node instanceof ICustomNodeModel custom && custom.getNode() instanceof Spawner spawner
                    && node instanceof NodeModel nodeModel)) {
                continue;
            }
            ResourceLocation prefabClass = classOf(spawner.classRef());
            ESAssets assets = libraryWith(prefabClass);
            if (assets == null) {
                continue;   // nothing resolves it here; keep whatever copy it already carries
            }
            List<EventParams.Param> declared = new ArrayList<>();
            for (SpawnParameters.Parameter parameter : SpawnParameters.of(prefabClass, assets)) {
                declared.add(parameter.toParam());
            }
            String packed = EventParams.write(declared);
            if (!packed.equals(spawner.mirror())) {
                GraphAuthoring.setOption(nodeModel, MIRROR_OPTION, packed);
            }
        }
    }
}
