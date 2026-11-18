package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.runtime.simulation.EntityData;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory;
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
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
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

    /** The data as last read or changed here: what the editor shows, and what a change in it is told from. */
    private CompoundTag data = new CompoundTag();

    @Nullable
    private StructuredTagEditor dataEditor;
    /** What was typed into one of its fields and not yet sent; null for nothing. */
    @Nullable
    private CompoundTag typed;
    /** Changes sent so far: a read sent before the last of them shows the body as it was before it. */
    private int changesSent;

    private boolean reading;
    private int sinceRead;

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

    public Entity entity() {
        return entity;
    }

    /** Still the body: a dying one is, till it is taken out of its level. */
    public boolean isCurrent() {
        return !entity.isRemoved() && (copy == RuntimeCopy.SERVER || row.resolveEntity() == entity);
    }

    @Override
    public String getConfigurableName() {
        return DebugNames.entity(entity);
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        String key = copy == RuntimeCopy.SERVER
                ? "es.simulation.inspector.server_copy"
                : "es.simulation.inspector.client_copy";
        var whereRow = new Configurator();
        whereRow.setLabel(Component.translatable(key, DebugNames.entity(entity) + "  #" + entity.getId()));
        whereRow.inlineContainer.setDisplay(false);
        whereRow.setTips(Component.translatable("es.simulation.inspector.entity.tips"));
        whereRow.setId("es_runtime_entity_where");
        father.addConfigurators(
                whereRow,
                number("x", entity::getX, x -> move(x, entity.getY(), entity.getZ(), yaw(), pitch())),
                number("y", entity::getY, y -> move(entity.getX(), y, entity.getZ(), yaw(), pitch())),
                number("z", entity::getZ, z -> move(entity.getX(), entity.getY(), z, yaw(), pitch())),
                number(
                        "yaw",
                        this::yaw,
                        yaw -> move(entity.getX(), entity.getY(), entity.getZ(), (float) yaw, pitch())),
                number(
                                "pitch",
                                this::pitch,
                                pitch -> move(entity.getX(), entity.getY(), entity.getZ(), yaw(), (float) pitch))
                        .setRange(-90, 90));
        // a player's is not changed, as /data does not change it
        if (!(entity instanceof Player) && ClientSimulation.editsWorld()) {
            father.addConfigurators(dataRows());
        }
    }

    /**
     * The body's data in LDLib2's tag editor, read again every second unless it is being typed into; what is changed in
     * it sent as the parts changed, and in a scene a step of its History.
     */
    private ConfiguratorGroup dataRows() {
        var group = new ConfiguratorGroup("es.simulation.inspector.data", false);
        group.setTips("es.simulation.inspector.data.tips");
        group.setId("es_runtime_entity_data");
        var buttons = new Configurator();
        buttons.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        Button paste = button(
                "es.simulation.inspector.data.paste",
                "paste",
                () -> pasteSnbt(Minecraft.getInstance().keyboardHandler.getClipboard()));
        paste.style(style -> style.tooltips("es.simulation.inspector.data.paste.tips"));
        buttons.inlineContainer.addChildren(
                button("es.simulation.inspector.data.refresh", "refresh", this::readData),
                button("es.simulation.inspector.data.copy", "copy", () -> Minecraft.getInstance()
                        .keyboardHandler
                        .setClipboard(data.toString())),
                paste);
        var editor = new StructuredTagEditor().setCompoundTagOnly();
        editor.setId("es_runtime_entity_data_editor");
        editor.layout(l -> l.height(220));
        // a field reports every key typed: each value on the way — an item id's first letter, a health passing through
        // nothing — would be the body's, so what is typed waits for Enter, or for the field to be left
        editor.setTagResponder(tag -> {
            if (tag instanceof CompoundTag changed) {
                if (typing(editor)) {
                    typed = changed;
                } else {
                    typed = null;
                    send(changed);
                }
            }
        });
        editor.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                        sendTyped();
                    }
                },
                true);
        editor.addEventListener(UIEvents.BLUR, e -> sendTyped(), true);
        editor.addEventListener(UIEvents.TICK, e -> {
            if (typed != null && !typing(editor)) {
                sendTyped();
            }
            if (++sinceRead >= READ_TICKS && !editor.isFocused() && !editor.isChildFocused()) {
                readData();
            }
        });
        dataEditor = editor;
        var holder = new Configurator();
        holder.inlineContainer.addChild(editor);
        group.addConfigurators(buttons, holder);
        readData();
        return group;
    }

    private static Button button(String text, String name, Runnable click) {
        var button = new Button();
        button.setText(Component.translatable(text));
        button.setId("es_runtime_entity_data_" + name);
        button.setOnClick(e -> click.run());
        button.layout(l -> l.flexGrow(1).flexShrink(1).minWidth(0));
        return button;
    }

    private void readData() {
        sinceRead = 0;
        if (reading) {
            return;
        }
        reading = true;
        int sent = changesSent;
        ServerSide.readData(entity.getId(), read -> {
            reading = false;
            if (sent == changesSent && dataEditor != null) {
                read.ifPresent(now -> {
                    data = now;
                    dataEditor.setValue(now, false);
                });
            }
        });
    }

    /** One of the editor's fields being typed into. */
    private static boolean typing(StructuredTagEditor editor) {
        var ui = editor.getModularUI();
        return ui != null && ui.getFocusedElement() instanceof TextField field && editor.isAncestorOf(field);
    }

    private void sendTyped() {
        CompoundTag changed = typed;
        typed = null;
        if (changed != null) {
            send(changed);
        }
    }

    private void send(CompoundTag changed) {
        List<EntityData.Edit> edits = EntityData.diff(data, changed);
        data = changed.copy();
        if (edits.isEmpty()) {
            return;
        }
        changesSent++;
        ServerSide.editData(
                entity.getId(),
                edits,
                refused -> refused.ifPresent(why -> {
                    tell(why);
                    readData();
                }));
    }

    /** The SNBT compound {@code text} merged into the body's data, as {@code /data merge} does; why not told otherwise. */
    public void pasteSnbt(String text) {
        CompoundTag pasted;
        try {
            pasted = TagParser.parseTag(text);
        } catch (CommandSyntaxException e) {
            tell(Component.translatable("es.simulation.inspector.data.unreadable", e.getMessage()));
            return;
        }
        pasted.remove(Entity.UUID_TAG);
        CompoundTag merged = data.copy().merge(pasted);
        if (dataEditor != null) {
            // as a change made in the editor: told to send it
            dataEditor.setValue(merged, true);
        } else {
            send(merged);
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
        return Simulations.yawOf(entity);
    }

    private float pitch() {
        return Simulations.pitchOf(entity);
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
        Entity here = copy == RuntimeCopy.CLIENT ? entity : row.resolveEntity();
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
