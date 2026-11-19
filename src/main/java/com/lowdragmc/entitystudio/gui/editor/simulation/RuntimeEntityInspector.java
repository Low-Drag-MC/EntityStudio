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
                    dataEditor.setValue(now, false);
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
            editHereIfFrozen(edits, EntityData.moves(was, sent) ? EntityData.place(sent) : null);
            data = sent;
            readData();
        });
    }

    /**
     * This client's copy given the same edits, while it is frozen ({@link EntityData#editCopy}); put where they put the
     * body as the gizmo puts it, too, by its mover when one drives it, and with nothing left to ease it back.
     */
    private void editHereIfFrozen(List<EntityData.Edit> edits, @Nullable EntityData.Place moved) {
        Entity here = copy == RuntimeCopy.CLIENT ? entity : row.resolveEntity();
        if (here == null || !here.level().tickRateManager().isEntityFrozen(here)) {
            return;
        }
        EntityData.editCopy(here, edits);
        if (moved != null) {
            Simulations.moveTo(here, moved.at(), moved.yaw(), moved.pitch());
        }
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
