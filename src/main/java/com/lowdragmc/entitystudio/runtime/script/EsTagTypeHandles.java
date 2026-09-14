package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;

import java.util.List;

/**
 * <b>The three tag types a graph passes around</b>: one tag, a set of them, a query over a set.
 *
 * <p>Each is a {@code String} underneath — a tag's name, a container's comma-separated names, a
 * query's text — exactly as an asset pin is its library path ({@link EsAssetTypeHandles}). What
 * the handle adds is the editor: an unwired tag pin draws the tag picker, a container pin the list,
 * a query pin the validated text row; and the colour, so a tag wire reads as one. A plain
 * {@code String} still wires into any of them (the connection rule is Java assignability), which is
 * what lets a {@code Format String} build a tag name at runtime.
 *
 * <p>⚠️ Everything about a handle is set in the static initialiser that mints it: LDLib2 memoises
 * colour, default and configurable per handle on first use, so a property set later is ignored
 * (see {@code EsTypeHandles}).
 */
public final class EsTagTypeHandles {

    public static final TypeHandle TAG = TypeHandleHelpers.customType(String.class, "ES_GAMEPLAY_TAG", "Gameplay Tag");
    public static final TypeHandle TAG_CONTAINER = TypeHandleHelpers.customType(String.class,
            "ES_GAMEPLAY_TAG_CONTAINER", "Tag Container");
    public static final TypeHandle TAG_QUERY = TypeHandleHelpers.customType(String.class,
            "ES_GAMEPLAY_TAG_QUERY", "Tag Query");

    static {
        TypeHandleHelpers.setCustomColor(TAG, 0xFF7ED6A8);
        TypeHandleHelpers.setCustomColor(TAG_CONTAINER, 0xFF5FB88C);
        TypeHandleHelpers.setCustomColor(TAG_QUERY, 0xFF9BCF7A);
        TypeHandleHelpers.setCustomDefaultValue(TAG, () -> "");
        TypeHandleHelpers.setCustomDefaultValue(TAG_CONTAINER, () -> "");
        TypeHandleHelpers.setCustomDefaultValue(TAG_QUERY, () -> "");
        // Unlabelled, as every inline editor here is: the port draws its own name beside it.
        TypeHandleHelpers.setCustomConfigurable(TAG, (value, type) -> IConfigurable.create(group ->
                group.addConfigurator(InspectorFields.gameplayTag("",
                        () -> value.getValue() instanceof String s ? s : "",
                        value::setValue))));
        TypeHandleHelpers.setCustomConfigurable(TAG_CONTAINER, (value, type) -> IConfigurable.create(group ->
                group.addConfigurator(InspectorFields.tagContainer("",
                        () -> value.getValue() instanceof String s ? s : "",
                        value::setValue))));
        TypeHandleHelpers.setCustomConfigurable(TAG_QUERY, (value, type) -> IConfigurable.create(group ->
                group.addConfigurator(InspectorFields.tagQuery("",
                        () -> value.getValue() instanceof String s ? s : "",
                        value::setValue))));
    }

    private EsTagTypeHandles() {
    }

    /** Forces the class to load, so the properties above are set before the first graph is drawn. */
    public static void init() {
    }

    /** The three, for the blackboard's list of variable types. */
    public static List<TypeHandle> all() {
        return List.of(TAG, TAG_CONTAINER, TAG_QUERY);
    }
}
