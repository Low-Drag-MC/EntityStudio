package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.client.scene.ClientSceneEditing;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.simulation.EntityData;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.StructuredTagEditor;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The Inspector on a body of the running world (doc 63 §11.19): where it is, its yaw and its pitch, read off the side the
 * switch shows. Written to the server whichever it is, at once, and this client's copy placed too: a row reads its
 * value back every tick, and one a tick behind what was typed would type over it. Below them its data, its NBT, as the
 * server has it whichever side is shown — this client's copy has only what is sent to it (doc 65 §10.12).
 */
public final class RuntimeEntityInspector implements IConfigurable {

    /** How often the data shown is read again: a simulation's bodies change by themselves, a scene's by undoing. */
    private static final int READ_TICKS = 20;

    private final DebugHierarchyNode row;
    private final RuntimeCopy copy;
    private final Entity entity;

    /** The data as the server last had it: what the draft in the editor is told from. */
    private CompoundTag data = new CompoundTag();

    @Nullable
    private StructuredTagEditor dataEditor;

    @Nullable
    private Button apply;

    @Nullable
    private Button revert;
    /** Applies sent so far: a read sent before the last of them shows the body as it was before it. */
    private int appliesSent;

    private boolean reading;
    private int sinceRead;

    /** The scene group's tags and name as sent, shown till they are read back. */
    @Nullable
    private List<String> tagsSent;

    @Nullable
    private String nameSent;

    /**
     * Its own name as the server's data last read had it. Not the data an Apply sent, which stands in for the server's
     * till read back: a name there may be no JSON, which the server would not have taken.
     */
    private String nameRead = "";

    public RuntimeEntityInspector(DebugHierarchyNode row, RuntimeCopy copy, Entity entity) {
        this.row = row;
        this.copy = copy;
        this.entity = entity;
    }

    public DebugHierarchyNode row() {
        return row;
    }

    public RuntimeCopy copy() {
        return copy;
    }

    /**
     * The body now. This client's copy is followed by its id rather than held: the server sends it afresh — once its
     * data is changed (doc 65 §10.16), or as it comes back into view — the same body, a copy made again.
     */
    public Entity entity() {
        if (copy == RuntimeCopy.CLIENT) {
            Entity now = row.resolveEntity();
            if (now != null && now.getUUID().equals(entity.getUUID())) {
                return now;
            }
        }
        return entity;
    }

    /** Still the body: a dying one is, till it is taken out of its level. */
    public boolean isCurrent() {
        Entity now = entity();
        return !now.isRemoved() && (copy == RuntimeCopy.SERVER || row.resolveEntity() == now);
    }

    @Override
    public String getConfigurableName() {
        return DebugNames.entity(entity());
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        String key = copy == RuntimeCopy.SERVER
                ? "es.simulation.inspector.server_copy"
                : "es.simulation.inspector.client_copy";
        var whereRow = new Configurator();
        whereRow.setLabel(Component.translatable(key, DebugNames.entity(entity()) + "  #" + entity.getId()));
        whereRow.inlineContainer.setDisplay(false);
        whereRow.setTips(Component.translatable("es.simulation.inspector.entity.tips"));
        whereRow.setId("es_runtime_entity_where");
        father.addConfigurators(
                whereRow,
                number("x", () -> entity().getX(), x -> move(x, entity().getY(), entity().getZ(), yaw(), pitch())),
                number("y", () -> entity().getY(), y -> move(entity().getX(), y, entity().getZ(), yaw(), pitch())),
                number("z", () -> entity().getZ(), z -> move(entity().getX(), entity().getY(), z, yaw(), pitch())),
                number(
                        "yaw",
                        this::yaw,
                        yaw -> move(entity().getX(), entity().getY(), entity().getZ(), (float) yaw, pitch())),
                number(
                                "pitch",
                                this::pitch,
                                pitch -> move(entity().getX(), entity().getY(), entity().getZ(), yaw(), (float) pitch))
                        .setRange(-90, 90));
        // a player's is not changed, as /data does not change it; read and written on a server in this process alone
        if (!(entity instanceof Player)
                && ClientSimulation.editsWorld()
                && Minecraft.getInstance().getSingleplayerServer() != null) {
            SceneSession scene = ClientSceneEditing.editing();
            if (scene != null && !SimulationState.active()) {
                father.addConfigurators(sceneRows(scene));
            }
            father.addConfigurators(dataRows());
        }
    }

    /**
     * What it is to the scene it is an object of (doc 65 §5.3, §10.20): its name and tags — what plays the scene finds
     * it by — whether only the editor has it or a world gets it only once something brings it in, and for an anchor
     * whether the scene's simulation starts the player there. Read off the server's data as the NBT below is; each change
     * a step of the scene's History.
     */
    private ConfiguratorGroup sceneRows(SceneSession scene) {
        var group = new ConfiguratorGroup("es.scene.object", false);
        group.setTips("es.scene.object.tips");
        group.setId("es_runtime_entity_scene");
        group.addConfigurators(
                textRow("es.scene.object.name", "es.scene.object.name.tips", "name", this::shownName, this::rename),
                textRow(
                        "es.scene.object.tags",
                        "es.scene.object.tags.tips",
                        "tags",
                        () -> String.join(", ", ownTags()),
                        this::retag),
                mark(
                        SceneObjects.EDITOR_ONLY,
                        "es.scene.object.editor_only",
                        "es.scene.object.editor_only.tips",
                        "editor_only"),
                mark(
                        SceneObjects.SPAWN_LATER,
                        "es.scene.object.spawn_later",
                        "es.scene.object.spawn_later.tips",
                        "spawn_later"));
        if (entity instanceof SceneAnchor) {
            UUID id = entity.getUUID();
            var spawn = new BooleanConfigurator(
                    "es.scene.object.spawn",
                    () -> scene.spawn().filter(id::equals).isPresent(),
                    value -> scene.setSpawn(value ? Optional.of(id) : Optional.empty()),
                    false,
                    true);
            spawn.setTips("es.scene.object.spawn.tips");
            spawn.setId("es_runtime_entity_scene_spawn");
            group.addConfigurators(spawn);
        }
        return group;
    }

    /** A line of text given to the body once it is left or Enter is pressed — not at every key, each a step. */
    private Configurator textRow(
            String label, String tips, String name, Supplier<String> read, Consumer<String> write) {
        var row = new Configurator(label);
        row.setTips(tips);
        row.setId("es_runtime_entity_scene_" + name);
        var field = new TextField();
        field.setId("es_runtime_entity_scene_" + name + "_field");
        field.layout(l -> l.flexGrow(1).flexShrink(1).minWidth(0));
        field.addEventListener(UIEvents.TICK, e -> {
            if (!field.isFocused() && !field.getValue().equals(read.get())) {
                field.setText(read.get(), false);
            }
        });
        field.addEventListener(UIEvents.FOCUS_OUT, e -> {
            if (!field.getValue().equals(read.get())) {
                write.accept(field.getValue());
            }
        });
        field.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                field.blur();
            }
        });
        row.inlineContainer.addChild(field);
        return row;
    }

    private BooleanConfigurator mark(String mark, String label, String tips, String name) {
        var row = new BooleanConfigurator(
                label,
                () -> shownTags().contains(mark),
                value -> {
                    List<String> tags = new ArrayList<>(shownTags());
                    tags.remove(mark);
                    if (value) {
                        tags.add(mark);
                    }
                    sendTags(tags);
                },
                false,
                true);
        row.setTips(tips);
        row.setId("es_runtime_entity_scene_" + name);
        return row;
    }

    /** Its tags as last read, or as last sent while what was sent is not read back yet. */
    private List<String> shownTags() {
        if (tagsSent != null) {
            return tagsSent;
        }
        List<String> tags = new ArrayList<>();
        ListTag list = data.getList("Tags", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            tags.add(list.getString(i));
        }
        return tags;
    }

    /** Its tags but the scene's own marks, which have their switches. */
    private List<String> ownTags() {
        return shownTags().stream()
                .filter(tag -> !tag.equals(SceneObjects.EDITOR_ONLY) && !tag.equals(SceneObjects.SPAWN_LATER))
                .toList();
    }

    private void retag(String typed) {
        List<String> tags = new ArrayList<>();
        for (String tag : typed.split(",")) {
            String trimmed = tag.trim();
            if (!trimmed.isEmpty() && !tags.contains(trimmed)) {
                tags.add(trimmed);
            }
        }
        shownTags().stream()
                .filter(tag -> tag.equals(SceneObjects.EDITOR_ONLY) || tag.equals(SceneObjects.SPAWN_LATER))
                .forEach(tags::add);
        sendTags(tags);
    }

    private void sendTags(List<String> tags) {
        tagsSent = List.copyOf(tags);
        give(null, tagsSent);
    }

    /** Its own name, as last read or sent; blank for none. */
    private String shownName() {
        return nameSent != null ? nameSent : nameRead;
    }

    /** The name {@code read} gives it: its text as written when that is no component's JSON. */
    private static String nameIn(CompoundTag read) {
        String json = read.getString("CustomName");
        var level = Minecraft.getInstance().level;
        if (json.isEmpty() || level == null) {
            return "";
        }
        try {
            Component name = Component.Serializer.fromJson(json, level.registryAccess());
            return name == null ? "" : name.getString();
        } catch (RuntimeException notJson) {
            return json;
        }
    }

    private void rename(String typed) {
        nameSent = typed.strip();
        give(nameSent, null);
    }

    /**
     * The scene group's name or tags given to the body as a name tag and {@code /tag} give them — data read in would
     * leave a name or tag it does not mention — and read back once they are.
     */
    private void give(@Nullable String name, @Nullable List<String> tags) {
        appliesSent++;
        ServerSide.nameAndTags(entity.getId(), name, tags, refused -> {
            refused.ifPresent(this::tell);
            readData();
        });
    }

    /**
     * The body's data in LDLib2's tag editor, changed there as a draft: an entry is added, named and given its value a
     * step at a time, and no body would take one of those steps alone — an entry it does not know yet is dropped, and
     * reading it back would take the entry out of the editor before it is named. Apply gives it the draft as the parts
     * changed (in a scene one step of its History), then reads it back; Revert throws the draft away. Read again every
     * second while there is no draft and the editor is not being typed in.
     */
    private ConfiguratorGroup dataRows() {
        var group = new ConfiguratorGroup("es.simulation.inspector.data", false);
        group.setTips("es.simulation.inspector.data.tips");
        group.setId("es_runtime_entity_data");
        apply = button("es.simulation.inspector.data.apply", "apply", this::applyDraft);
        revert = button("es.simulation.inspector.data.revert", "revert", this::revertDraft);
        Button paste = button(
                "es.simulation.inspector.data.paste",
                "paste",
                () -> pasteSnbt(Minecraft.getInstance().keyboardHandler.getClipboard()));
        paste.style(style -> style.tooltips("es.simulation.inspector.data.paste.tips"));
        Button copySnbt = button("es.simulation.inspector.data.copy", "copy", () -> Minecraft.getInstance()
                .keyboardHandler
                .setClipboard(draft().toString()));
        var editor = new StructuredTagEditor().setCompoundTagOnly();
        editor.setId("es_runtime_entity_data_editor");
        editor.layout(l -> l.height(220));
        // an entity's keys run long: PersistenceRequired, HurtByTimestamp
        editor.setKeyWidth(110);
        editor.setExpanded(StructuredTagEditor.ROOT_PATH, true);
        editor.addEventListener(UIEvents.TICK, e -> {
            boolean drafted = drafted();
            apply.setActive(drafted);
            revert.setActive(drafted);
            if (++sinceRead >= READ_TICKS && !drafted && !editor.isFocused() && !editor.isChildFocused()) {
                readData();
            }
        });
        dataEditor = editor;
        var holder = new Configurator();
        holder.inlineContainer.addChild(editor);
        group.addConfigurators(buttons(apply, revert), buttons(copySnbt, paste), holder);
        readData();
        return group;
    }

    private static Configurator buttons(Button... buttons) {
        var row = new Configurator();
        row.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        row.inlineContainer.addChildren(buttons);
        return row;
    }

    private static Button button(String text, String name, Runnable click) {
        var button = new Button();
        button.setText(Component.translatable(text));
        button.setId("es_runtime_entity_data_" + name);
        button.setOnClick(e -> click.run());
        button.layout(l -> l.flexGrow(1).flexShrink(1).minWidth(0));
        return button;
    }

    /** What the editor shows: the data, or a draft of it. */
    private CompoundTag draft() {
        return dataEditor != null && dataEditor.getValue() instanceof CompoundTag shown ? shown : data;
    }

    private boolean drafted() {
        return !draft().equals(data);
    }

    private void readData() {
        sinceRead = 0;
        if (reading) {
            return;
        }
        reading = true;
        int sent = appliesSent;
        ServerSide.readData(entity.getId(), read -> {
            reading = false;
            // nothing applied since it was asked, and no draft it would throw away
            if (sent == appliesSent && dataEditor != null && !drafted()) {
                read.ifPresent(now -> {
                    data = now;
                    nameRead = nameIn(now);
                    dataEditor.setValue(now, false);
                    tagsSent = null;
                    nameSent = null;
                });
            }
        });
    }

    /** The draft given to the body; read back once it is, what the body did not take gone from the editor. */
    private void applyDraft() {
        CompoundTag was = data;
        CompoundTag sent = draft().copy();
        List<EntityData.Edit> edits = EntityData.diff(was, sent);
        if (edits.isEmpty()) {
            return;
        }
        appliesSent++;
        ServerSide.editData(entity.getId(), edits, refused -> {
            if (refused.isPresent()) {
                // the draft kept, to be put right
                tell(refused.get());
                return;
            }
            data = sent;
            readData();
        });
    }

    private void revertDraft() {
        if (dataEditor != null) {
            dataEditor.setValue(data, false);
        }
        readData();
    }

    /**
     * The SNBT compound {@code text} merged into the draft, as {@code /data merge} merges it into a body's data; Apply
     * gives it to the body. Why not told when it is no compound.
     */
    public void pasteSnbt(String text) {
        CompoundTag pasted;
        try {
            pasted = TagParser.parseTag(text);
        } catch (CommandSyntaxException e) {
            tell(Component.translatable("es.simulation.inspector.data.unreadable", e.getMessage()));
            return;
        }
        pasted.remove(Entity.UUID_TAG);
        if (dataEditor != null) {
            dataEditor.setValue(draft().copy().merge(pasted), true);
        }
    }

    private void tell(Component why) {
        var ui = dataEditor == null ? null : dataEditor.getModularUI();
        if (ui != null) {
            Dialog.showNotification("es.simulation.inspector.data", why.getString(), null)
                    .show(ui);
        }
    }

    /** The tag editor of its data; null for a body that shows none. */
    @Nullable
    public StructuredTagEditor dataEditorForTests() {
        return dataEditor;
    }

    private float yaw() {
        return Simulations.yawOf(entity());
    }

    private float pitch() {
        return Simulations.pitchOf(entity());
    }

    private static NumberConfigurator number(String name, Supplier<Number> read, DoubleConsumer write) {
        var row = new NumberConfigurator(
                "es.simulation.inspector.entity." + name, read, value -> write.accept(value.doubleValue()), 0.0, true);
        row.setId("es_runtime_entity_" + name);
        return row;
    }

    /** A body this client predicts is placed here whichever side is shown: the server's frames would not bring it. */
    private void move(double x, double y, double z, float yaw, float pitch) {
        Vec3 at = new Vec3(x, y, z);
        ServerSide.moveBody(entity.getId(), at, yaw, pitch);
        Entity here = copy == RuntimeCopy.CLIENT ? entity() : row.resolveEntity();
        if (here != null && (copy == RuntimeCopy.CLIENT || ClientSimulation.drivesItself(here))) {
            Simulations.moveTo(here, at, yaw, pitch);
        }
    }

    @Nullable
    @Override
    public IConfigurableHistory createHistoryRecorder() {
        return null;
    }
}
