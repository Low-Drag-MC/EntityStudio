package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The two input assets on disk.
 *
 * <p>NBT and named, unlike the movement wire formats next door, and for the opposite reason: these
 * are <b>documents</b>. They are written once by an editor and read once at load; nothing sends one
 * per tick, so the bytes are worth nothing and the ability to add a field without invalidating every
 * file anybody has authored is worth a lot.
 *
 * <p><b>A trigger writes its own id and lets LDLib2 write its fields.</b> That is the whole
 * polymorphism story: {@link PersistedParser} walks whatever carries {@code @Configurable} or
 * {@code @Persisted}, so a third-party trigger needs no codec — it needs a registration and
 * annotated fields, which it needs anyway to have an inspector.
 *
 * <p>⚠️ <b>An unknown id is dropped with a warning, not an exception.</b> A context authored against
 * a mod that is no longer installed must still load: the rest of its bindings are still meaningful,
 * and refusing the whole asset would take a character's movement with it. What is <i>not</i>
 * tolerated is silence — a trigger that vanishes changes when an action fires, and that has to be
 * findable in a log.
 */
public final class InputCodecs {

    private static final String ID = "id";
    private static final String TRIGGERS = "triggers";
    private static final String MODIFIERS = "modifiers";
    private static final String VALUE_TYPE = "valueType";
    private static final String ACCUMULATION = "accumulation";
    private static final String BINDINGS = "bindings";
    private static final String PRIORITY = "priority";
    private static final String PERSPECTIVE = "perspective";
    private static final String SUPPRESS = "suppress";
    private static final String KEY_KIND = "keyKind";
    private static final String KEY = "key";
    private static final String ACTION = "action";

    private InputCodecs() {}

    // ---- action ----

    public static CompoundTag writeAction(InputActionDef action) {
        CompoundTag tag = new CompoundTag();
        tag.putString(VALUE_TYPE, action.valueType().name());
        tag.putString(ACCUMULATION, action.accumulation().name());
        tag.put(TRIGGERS, writeTriggers(action.triggers()));
        tag.put(MODIFIERS, writeModifiers(action.modifiers()));
        return tag;
    }

    public static InputActionDef readAction(CompoundTag tag) {
        InputActionDef action = new InputActionDef()
                .valueType(enumOf(InputValueType.class, tag.getString(VALUE_TYPE), InputValueType.BOOL))
                .accumulation(enumOf(
                        ActionAccumulation.class, tag.getString(ACCUMULATION), ActionAccumulation.HIGHEST_ABSOLUTE));
        readTriggers(tag.getList(TRIGGERS, Tag.TAG_COMPOUND), action.triggers());
        readModifiers(tag.getList(MODIFIERS, Tag.TAG_COMPOUND), action.modifiers());
        return action;
    }

    // ---- context ----

    public static CompoundTag writeContext(InputContextDef context) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(PRIORITY, context.priority());
        tag.putString(PERSPECTIVE, context.perspective().name());
        // ⚠️ Written even when empty. A context that suppressed something and then stopped has to be
        // distinguishable from one that never said anything, and the reader below builds from
        // whatever is in the file rather than adding to what the object already holds.
        ListTag suppress = new ListTag();
        for (VanillaInteraction interaction : context.suppressed()) {
            suppress.add(StringTag.valueOf(interaction.name()));
        }
        tag.put(SUPPRESS, suppress);
        ListTag bindings = new ListTag();
        for (InputBinding binding : context.bindings()) {
            CompoundTag entry = new CompoundTag();
            // two fields, because a key is two things. It was one string with the kind glued to the
            // front, which meant the file format had a grammar — and a mapping whose own name
            // contains a colon parsed as a kind nothing samples.
            entry.putString(KEY_KIND, binding.key().kind().name());
            entry.putString(KEY, binding.key().id());
            entry.putString(ACTION, binding.actionId());
            entry.put(TRIGGERS, writeTriggers(binding.mapping().triggers()));
            entry.put(MODIFIERS, writeModifiers(binding.mapping().modifiers()));
            bindings.add(entry);
        }
        tag.put(BINDINGS, bindings);
        return tag;
    }

    public static InputContextDef readContext(CompoundTag tag) {
        InputContextDef context = new InputContextDef()
                .priority(tag.getInt(PRIORITY))
                .perspective(enumOf(PerspectiveFilter.class, tag.getString(PERSPECTIVE), PerspectiveFilter.ANY));
        ListTag suppress = tag.getList(SUPPRESS, Tag.TAG_STRING);
        for (int i = 0; i < suppress.size(); i++) {
            // ⚠️ null rather than a fallback: there is no sensible default interaction to suppress,
            // and guessing one would turn a name this build does not know into vanilla behaviour
            // disappearing somewhere the author never asked for it
            VanillaInteraction interaction = enumOf(VanillaInteraction.class, suppress.getString(i), null);
            if (interaction != null) {
                context.suppress.add(interaction);
            }
        }
        ListTag bindings = tag.getList(BINDINGS, Tag.TAG_COMPOUND);
        for (int i = 0; i < bindings.size(); i++) {
            CompoundTag entry = bindings.getCompound(i);
            InputMappingDef mapping = new InputMappingDef(entry.getString(ACTION));
            readTriggers(entry.getList(TRIGGERS, Tag.TAG_COMPOUND), mapping.triggers());
            readModifiers(entry.getList(MODIFIERS, Tag.TAG_COMPOUND), mapping.modifiers());
            KeyKind kind = enumOf(KeyKind.class, entry.getString(KEY_KIND), KeyKind.VANILLA);
            context.bind(new InputBinding(new KeySpec(kind, entry.getString(KEY)), mapping));
        }
        return context;
    }

    // ---- the two chains ----

    private static ListTag writeTriggers(List<InputTrigger> triggers) {
        ListTag list = new ListTag();
        for (InputTrigger trigger : triggers) {
            CompoundTag tag = PersistedParser.serializeNBT(trigger, ESRegistries.lookup());
            tag.putString(ID, trigger.id());
            list.add(tag);
        }
        return list;
    }

    private static void readTriggers(ListTag list, List<InputTrigger> into) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            String id = tag.getString(ID);
            InputTrigger trigger = InputTriggers.create(id);
            if (trigger == null) {
                EntityStudio.LOGGER.warn(
                        "[es] input asset names a trigger nothing registered: {}"
                                + " — the action it qualifies will fire on different terms",
                        id);
                continue;
            }
            PersistedParser.deserializeNBT(tag, trigger, ESRegistries.lookup());
            into.add(trigger);
        }
    }

    private static ListTag writeModifiers(List<InputModifier> modifiers) {
        ListTag list = new ListTag();
        for (InputModifier modifier : modifiers) {
            CompoundTag tag = PersistedParser.serializeNBT(modifier, ESRegistries.lookup());
            tag.putString(ID, modifier.id());
            list.add(tag);
        }
        return list;
    }

    private static void readModifiers(ListTag list, List<InputModifier> into) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            String id = tag.getString(ID);
            InputModifier modifier = InputModifiers.create(id);
            if (modifier == null) {
                EntityStudio.LOGGER.warn(
                        "[es] input asset names a modifier nothing registered: {}"
                                + " — the value reaching the action will be the unshaped one",
                        id);
                continue;
            }
            PersistedParser.deserializeNBT(tag, modifier, ESRegistries.lookup());
            into.add(modifier);
        }
    }

    /**
     * An enum by name, falling back rather than throwing — an asset may predate a value.
     *
     * <p>A null {@code fallback} means "drop it", which is what a member of a set wants: there is no
     * such thing as a default element.
     */
    private static <E extends Enum<E>> E enumOf(Class<E> type, String name, @Nullable E fallback) {
        if (name == null || name.isEmpty()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            EntityStudio.LOGGER.warn(
                    "[es] input asset names an unknown {}: {} — {}",
                    type.getSimpleName(),
                    name,
                    fallback == null ? "it is dropped" : "using " + fallback);
            return fallback;
        }
    }
}
