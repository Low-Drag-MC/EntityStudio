package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.SettingsOptions;
import com.lowdragmc.entitystudio.core.animgraph.control.PinShownByDefault;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.configurator.BlendOptionSelector;
import com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.EnumLabels;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveFieldConfigurator;
import com.lowdragmc.entitystudio.gui.editor.curve.HeldCurve;
import com.lowdragmc.entitystudio.runtime.script.PinnableValue;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import com.mojang.serialization.Codec;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ExtraCodecs;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A settings table, as node options and as Inspector rows</b> — the one machinery behind every
 * node whose properties are a class of {@code @Configurable} fields ({@code AnimDynamicsSettings},
 * {@code SkeletalControlAlpha}).
 *
 * <p>Each public field is one property: its type picks the option's type handle and the row's
 * editor, its {@code @Configurable} the label and the tooltip, its {@code @ConfigNumber} the range
 * and wheel step, its initialiser (on the {@code defaults} instance handed in) the default. The
 * compiler reads the same table back by the same names
 * ({@link SettingsOptions}), so the three — panel, option, solver — cannot drift apart, and a
 * property with no tooltip fails a guard test rather than shipping as a row an author has to guess
 * at.
 *
 * <p>A field whose type is itself such a table is a <b>nested group</b>: its options are
 * {@code parent/child} ({@link SettingsOptions#NESTED}) and its rows sit under a collapsible header
 * of the parent's name — Unreal's struct properties, which is what {@code AlphaScaleBiasClamp} is.
 *
 * <h2>⚠️ How a row is drawn, and why</h2>
 *
 * <p>The toolkit draws <b>one row per option</b> and overwrites that row's label with the option's
 * display name ({@code NodeElement.buildOptionConfigurators}). So a value's option is declared
 * {@code withoutConfigurator()} — a value has one editor, in its category, not a second nameless
 * row of its own — and a category is an option whose display name <b>is</b> the title and whose
 * configurable is the group under it ({@link #category}). Both were reported as bugs before they
 * were understood; see {@link AnimDynamicsEditorNode}'s class note for the history.
 */
final class SettingsRows {

    private final AnimEditorNode node;
    private final Object defaults;
    /** Fields an author may pin ({@link SettingsOptions#isPinnable}), by option id, as defined. */
    private final Map<String, Field> pinnable = new LinkedHashMap<>();
    /** Everything else this table defined — leaves Unreal would never pin, and category headers. */
    private final Set<String> unpinnable = new HashSet<>();

    /**
     * @param node     the node the options live on — read through {@link AnimEditorNode#rawOption},
     *                 written without re-defining the node (a value cannot change the ports, and
     *                 re-defining takes the keyboard away mid-word)
     * @param defaults an instance of the table holding the defaults
     */
    SettingsRows(AnimEditorNode node, Object defaults) {
        this.node = node;
        this.defaults = defaults;
        if (node != null) {
            node.tables.add(this);
        }
    }

    /** See {@link AnimEditorNode#isUnpinnableTableOption}. */
    boolean isUnpinnable(String optionId) {
        return unpinnable.contains(optionId);
    }

    // ---- the ids

    /** Every option id under these fields, nested ones expanded — what {@code exportedOptions()} lists. */
    List<String> optionIds(List<String> fields) {
        List<String> ids = new ArrayList<>();
        for (String name : fields) {
            collectIds("", field(defaults.getClass(), name), ids);
        }
        return ids;
    }

    private static void collectIds(String prefix, Field field, List<String> into) {
        String id = prefix.isEmpty() ? field.getName() : prefix + SettingsOptions.NESTED + field.getName();
        if (SettingsOptions.isNested(field.getType())) {
            for (Field child : tableFields(field.getType())) {
                collectIds(id, child, into);
            }
        } else {
            into.add(id);
        }
    }

    /** The table's own fields, in declaration order. */
    static List<Field> tableFields(Class<?> table) {
        List<Field> fields = new ArrayList<>();
        for (Field field : table.getFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getAnnotation(Configurable.class) != null) {
                fields.add(field);
            }
        }
        return fields;
    }

    // ---- the options

    /**
     * Declares the option(s) a field's value lives in: one per leaf, Inspector-only and without a
     * configurator of its own (the row its category builds is the editor).
     */
    void defineOptions(IOptionDefinitionContext context, String fieldName) {
        define(context, "", field(defaults.getClass(), fieldName), defaults);
    }

    private void define(IOptionDefinitionContext context, String prefix, Field field, Object owner) {
        String id = prefix.isEmpty() ? field.getName() : prefix + SettingsOptions.NESTED + field.getName();
        Class<?> type = field.getType();
        if (SettingsOptions.isNested(type)) {
            Object nested = defaultOf(field, owner);
            for (Field child : tableFields(type)) {
                define(context, id, child, nested);
            }
            return;
        }
        Object fallback = defaultOf(field, owner);
        TypeHandle handle;
        Object initial;
        if (type == BoneName.class) {
            handle = AnimTypeHandles.BONE;
            initial = BoneName.EMPTY;
        } else if (type.isEnum()) {
            // by name: the IR carries strings and the compiler reads the enum back by it
            handle = TypeHandles.STRING;
            initial = ((Enum<?>) fallback).name();
        } else if (type == RichCurve.class) {
            // as its text, as a transition's Custom curve is: a String cannot change type under a saved asset
            handle = TypeHandles.STRING;
            initial = RichCurveCodec.toText((RichCurve) fallback);
        } else if (type == float.class) {
            handle = TypeHandles.FLOAT;
            initial = fallback;
        } else if (type == int.class) {
            handle = TypeHandles.INT;
            initial = fallback;
        } else if (type == boolean.class) {
            handle = TypeHandles.BOOL;
            initial = fallback;
        } else if (type == String.class) {
            handle = TypeHandles.STRING;
            initial = fallback;
        } else if (type == Vector3f.class) {
            handle = AnimTypeHandles.VECTOR;
            initial = new Vector3f((Vector3f) fallback);
        } else {
            throw new IllegalStateException(
                    "no option type for " + owner.getClass().getSimpleName() + "." + field.getName() + ": " + type);
        }
        if (SettingsOptions.isPinnable(field)) {
            // ⚠️ Numbers, flags and vectors at the top of the table only: a pin is an expression, and
            // SettingsPins writes the instance's copy one top-level field at a time
            if (!prefix.isEmpty() || (type != float.class && type != boolean.class && type != Vector3f.class)) {
                throw new IllegalStateException(owner.getClass().getSimpleName() + "." + field.getName()
                        + " is marked pinnable but only a top-level float, boolean or vector can be a pin");
            }
            pinnable.put(id, field);
            context.addOption(id, handle)
                    .withDisplayName(
                            Component.translatable(configurableOf(field).name()))
                    .withCodec(
                            type == float.class
                                    ? PinnableValue.codec(Codec.FLOAT)
                                    : type == boolean.class
                                            ? PinnableValue.codec(Codec.BOOL)
                                            : PinnableValue.codec(ExtraCodecs.VECTOR3F))
                    .withDefaultValue(new PinnableValue<>(field.isAnnotationPresent(PinShownByDefault.class), initial))
                    .showInInspectorOnly()
                    .withoutConfigurator()
                    .build();
            return;
        }
        unpinnable.add(id);
        var builder = context.addOption(id, handle)
                .withDisplayName(Component.translatable(configurableOf(field).name()))
                .withDefaultValue(initial)
                .showInInspectorOnly()
                .withoutConfigurator();
        if (type == BoneName.class) {
            builder.withCodec(BoneName.CODEC);
        }
        builder.build();
    }

    /**
     * A bone option — Unreal's {@code FBoneReference}: typed as a bone
     * ({@link AnimTypeHandles#BONE}), drawn as the bone field (a text box a bone can be dragged onto
     * from the Skeleton panel, red when the previewed rig has no such bone), persisted through
     * {@code BoneName.CODEC} without which the toolkit would drop it on save.
     *
     * <p>A Details row like every other setting (design doc 39 §8); the node says which bone it
     * drives in its title, the way Unreal's does.
     *
     * <p>⚠️ The field carries <b>no label</b>: both places that draw an option write the name beside
     * it, and passing one here is what once printed {@code Bound Bone Bound Bone} on a node.
     */
    void boneOption(IOptionDefinitionContext context, String id, String label, String tips) {
        context.addOption(id, AnimTypeHandles.BONE)
                .withDisplayName(Component.translatable(label))
                .withTooltips(Tooltips.of(tips))
                .withCodec(BoneName.CODEC)
                .withDefaultValue(BoneName.EMPTY)
                .withConfigurable(
                        (value, type) -> IConfigurable.create(group -> group.addConfigurator(new BoneNameConfigurator(
                                        "",
                                        () -> value.getValue() instanceof BoneName bone ? bone.name() : "",
                                        name -> value.setValue(BoneName.of(name)),
                                        true)
                                .checkAgainst(node::previewSkeleton))))
                .showInInspectorOnly()
                .build();
    }

    /**
     * The input ports of the fields the author has pinned, seeded with the value each held — call
     * from {@code onDefinePorts}, after {@link #defineOptions} has run for the table.
     */
    void definePinnedPorts(IPortDefinitionContext context) {
        for (var entry : pinnable.entrySet()) {
            Field field = entry.getValue();
            Object fallback = defaultOf(field, defaults);
            PinnableOptions.definePort(
                    context,
                    node,
                    entry.getKey(),
                    field.getType() == boolean.class
                            ? TypeHandles.BOOL
                            : field.getType() == Vector3f.class ? AnimTypeHandles.VECTOR : TypeHandles.FLOAT,
                    fallback instanceof Vector3f v ? new Vector3f(v) : fallback,
                    Component.translatable(configurableOf(field).name()));
        }
    }

    /**
     * One category of the Inspector: an option that carries no value, whose display name is the
     * group's title and whose configurable is the group itself. The tooltip key is the label's
     * plus {@code .tips}.
     */
    void category(IOptionDefinitionContext context, String optionId, String label, Supplier<Configurator> content) {
        unpinnable.add(optionId);
        context.addOption(optionId, TypeHandles.STRING)
                .withDisplayName(Component.translatable(label))
                .withTooltips(Tooltips.of(label + ".tips"))
                .withDefaultValue("")
                .withoutSerialization()
                .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(content.get())))
                .showInInspectorOnly()
                .build();
    }

    // ---- the rows

    /** A group of rows, one per field, in the order given — a curve under its blend option, not on its own. */
    ConfiguratorGroup group(String label, boolean collapsed, List<String> fields) {
        ConfiguratorGroup group = new ConfiguratorGroup(label, collapsed);
        for (String name : fields) {
            if (!drawnUnderItsOption(field(defaults.getClass(), name), defaults.getClass())) {
                group.addConfigurator(row(name));
            }
        }
        return group;
    }

    /** The row editing one field's option, or the collapsible group of rows for a nested table. */
    Configurator row(String fieldName) {
        return row("", field(defaults.getClass(), fieldName), defaults);
    }

    /**
     * The rows of one nested table under a title of the caller's — for a category that <i>is</i> a
     * struct property (Foot Placement's Plant Settings), so it opens as a category rather than as a
     * closed header inside one.
     */
    ConfiguratorGroup nestedGroup(String label, boolean collapsed, String fieldName) {
        Field field = field(defaults.getClass(), fieldName);
        ConfiguratorGroup group = new ConfiguratorGroup(label, collapsed);
        Object nested = defaultOf(field, defaults);
        for (Field child : tableFields(field.getType())) {
            if (!drawnUnderItsOption(child, field.getType())) {
                group.addConfigurator(row(field.getName(), child, nested));
            }
        }
        return group;
    }

    /**
     * Drawn by the accessor registered for the field's type — a slider with the field's own range
     * for a number, three boxes for a vector, a toggle for a flag, the curve plot for a blend
     * shape — so a property looks the same here as the same property does on a component. The
     * exceptions are ours: a bone gets the field that takes a drag from the Skeleton panel, an enum
     * a dropdown of <i>translated</i> names, and a blend option the dropdown with the thumbnails a
     * transition's has.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Configurator row(String prefix, Field field, Object owner) {
        String id = prefix.isEmpty() ? field.getName() : prefix + SettingsOptions.NESTED + field.getName();
        Configurable configurable = configurableOf(field);
        Class<?> type = field.getType();
        Configurator row;
        if (SettingsOptions.isNested(type)) {
            // Unreal's struct property: a header with the struct's rows under it, closed until wanted
            ConfiguratorGroup group = new ConfiguratorGroup(configurable.name(), true);
            Object nested = defaultOf(field, owner);
            for (Field child : tableFields(type)) {
                if (!drawnUnderItsOption(child, type)) {
                    group.addConfigurator(row(id, child, nested));
                }
            }
            row = group;
        } else if (type == BoneName.class) {
            row = new BoneNameConfigurator(
                            configurable.name(),
                            () -> node.rawOption(id) instanceof BoneName bone ? bone.name() : "",
                            typed -> write(id, BoneName.of(typed)),
                            configurable.forceUpdate())
                    .checkAgainst(node::previewSkeleton);
        } else if (type == AlphaBlendOption.class) {
            // the transition's row: every entry drawn as its shape, and the table's curve under Custom only
            AlphaBlendOption first = (AlphaBlendOption) defaultOf(field, owner);
            Field curve = curveOf(owner.getClass());
            HeldCurve held = curve == null ? null : heldCurve(prefix, curve);
            row = BlendOptionSelector.create(
                    configurable.name(),
                    () -> AlphaBlendOption.parse(node.readStringOption(id, first.name()), first),
                    chosen -> write(id, chosen.name()),
                    first,
                    configurable.forceUpdate(),
                    option -> EnumLabels.key(configurable.name(), option),
                    held,
                    curve == null
                            ? null
                            : () -> {
                                Configurator under = curveRow(curve, held);
                                under.setTips(configurableOf(curve).tips());
                                return under;
                            });
        } else if (type.isEnum()) {
            List<String> names = Arrays.stream(type.getEnumConstants())
                    .map(constant -> ((Enum<?>) constant).name())
                    .toList();
            String first = ((Enum<?>) defaultOf(field, owner)).name();
            row = new SelectorConfigurator<>(
                    configurable.name(),
                    () -> node.rawOption(id) instanceof String saved && names.contains(saved) ? saved : first,
                    chosen -> write(id, chosen),
                    first,
                    configurable.forceUpdate(),
                    names,
                    choice -> EnumLabels.key(configurable.name(), Enum.valueOf((Class<Enum>) type, choice)));
        } else if (type == RichCurve.class) {
            row = curveRow(field, heldCurve(prefix, field));
        } else {
            IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(field.getGenericType());
            row = accessor.create(
                    configurable.name(),
                    () -> current(id, field, owner),
                    value -> write(id, coerce(field, value)),
                    configurable.forceUpdate(),
                    field,
                    owner);
        }
        // ⚠️ Not optional. "Every setting has no tips, so I have no idea what any of them do" is what
        // the first of these panels was reported as, and a property whose @Configurable has none fails
        // the guard test rather than shipping as a row with a number in it.
        row.setTips(configurable.tips());
        if (SettingsOptions.isPinnable(field)) {
            // re-defined, not set: pinning is what grows the port
            PinnableOptions.attachToggle(
                    List.of(row), id, PinnableValue.isPinned(node.rawPinnableOption(id)), pinned -> {
                        if (node.getNodeModel() instanceof NodeModel model
                                && node.rawPinnableOption(id) instanceof PinnableValue<?> held) {
                            AnimEditorNode.writeOption(model, id, held.withPin(pinned));
                        }
                    });
        }
        return row;
    }

    /**
     * The curve a blend option's Custom follows: the table's own {@link RichCurve} field, or null for a table with
     * none — whose Custom {@link AlphaBlendOption#apply(float, RichCurve)} runs straight, and draws so.
     */
    @Nullable
    private static Field curveOf(Class<?> table) {
        for (Field sibling : tableFields(table)) {
            if (sibling.getType() == RichCurve.class) {
                return sibling;
            }
        }
        return null;
    }

    /**
     * Whether a field of {@code table} is the curve its blend option draws under {@code Custom} — and so not a row of
     * its own, which under any other shape would edit something nothing reads. Asked of the same table
     * {@link #curveOf} is, so the two cannot disagree about which curve that is.
     */
    private static boolean drawnUnderItsOption(Field field, Class<?> table) {
        if (!field.equals(curveOf(table))) {
            return false;
        }
        for (Field sibling : tableFields(table)) {
            if (sibling.getType() == AlphaBlendOption.class) {
                return true;
            }
        }
        return false;
    }

    /** The table's curve, kept as its text in the node's option ({@code RichCurveCodec.toText}) — no text, no keys. */
    private HeldCurve heldCurve(String prefix, Field curve) {
        String id = prefix.isEmpty() ? curve.getName() : prefix + SettingsOptions.NESTED + curve.getName();
        return HeldCurve.ofText(() -> node.readStringOption(id, ""), text -> write(id, text));
    }

    /** A curve's row — the one every curve has (doc 53) — over the table's curve. The caller sets the tips. */
    private Configurator curveRow(Field curve, HeldCurve held) {
        return new CurveFieldConfigurator(configurableOf(curve).name(), held::get, held::set);
    }

    /** The option's value, or the field's default when the option has never been written. */
    private Object current(String id, Field field, Object owner) {
        Object raw = node.rawOption(id);
        return raw == null ? defaultOf(field, owner) : raw;
    }

    /**
     * Writes one option's value.
     *
     * <p>setOptions, not writeOptions: nothing here can change the ports, and re-defining the node
     * is what rebuilds its element — which takes the keyboard away from the field being typed in.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void write(String id, Object value) {
        if (node.getNodeModel() instanceof NodeModel model) {
            // a pinnable setting keeps its Pin switch where it was — the row edits the value inside
            Object stored = node.rawPinnableOption(id) instanceof PinnableValue held ? held.withValue(value) : value;
            AnimEditorNode.setOptions(model, Map.of(id, stored));
        }
    }

    /** ⚠️ A FLOAT option will not take a Double: the editors hand back a {@link Number}, the constant wants the field's own type. */
    static Object coerce(Field field, Object value) {
        if (value instanceof Number number) {
            if (field.getType() == float.class) {
                return number.floatValue();
            }
            if (field.getType() == int.class) {
                return number.intValue();
            }
        }
        return value;
    }

    static Field field(Class<?> table, String name) {
        try {
            return table.getField(name);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(table.getSimpleName() + " has no field " + name, e);
        }
    }

    static Configurable configurableOf(Field field) {
        Configurable configurable = field.getAnnotation(Configurable.class);
        if (configurable == null) {
            throw new IllegalStateException(field.getDeclaringClass().getSimpleName() + "." + field.getName()
                    + " has no @Configurable to name it and say what it does");
        }
        return configurable;
    }

    static Object defaultOf(Field field, Object owner) {
        try {
            return field.get(owner);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
