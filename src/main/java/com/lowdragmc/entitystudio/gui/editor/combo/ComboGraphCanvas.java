package com.lowdragmc.entitystudio.gui.editor.combo;

import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.gui.editor.canvas.BoxElement;
import com.lowdragmc.entitystudio.gui.editor.canvas.BoxGraphCanvas;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A combo graph on the canvas (doc 57 §11.6) — the animation blueprint's state machine canvas
 * ({@link BoxGraphCanvas}) over a {@link ComboGraph}: a box per move, the Entry pill, an arrow per way on — the entry's
 * from the pill — each a marker on its pair's shared line, labelled with the press it takes (and the window it takes it
 * in). A way that takes no press is drawn greyed out: nothing will ever take it.
 *
 * <p>Dragging a montage from the Resources panel onto the canvas makes a move that plays it; dragging from a box's frame to
 * another box makes a way on, from the pill an entry's; right-click adds, renames and deletes. Every edit is one undo step
 * of the tab's ({@link ComboGraphEditorView#commit}).
 */
public class ComboGraphCanvas extends BoxGraphCanvas<UUID, ComboLink> {

    /** The Entry pill's box — no move has this id. */
    public static final UUID ENTRY = new UUID(0L, 0L);

    private final ComboGraphEditorView host;

    public ComboGraphCanvas(ComboGraphEditorView host) {
        this.host = host;
        addClass("es-sm-canvas");
    }

    /** Draws the tab's graph, framed. */
    public void load() {
        reloaded();
    }

    private ComboGraph graph() {
        return host.graph();
    }

    // ---- the graph, as boxes and arrows ----

    @Override
    protected boolean hasGraph() {
        return true;
    }

    @Override
    protected List<UUID> nodes() {
        List<UUID> out = new ArrayList<>();
        out.add(ENTRY);
        for (ComboMove move : graph().moves()) {
            out.add(move.id());
        }
        return out;
    }

    @Override
    protected boolean isEntry(UUID node) {
        return ENTRY.equals(node);
    }

    @Override
    protected UUID idOf(UUID node) {
        return node;
    }

    @Override
    protected Vector2f positionOf(UUID node) {
        if (isEntry(node)) {
            return new Vector2f(graph().entryX(), graph().entryY());
        }
        ComboMove move = graph().move(node);
        return move == null ? new Vector2f() : new Vector2f(move.x(), move.y());
    }

    @Override
    protected void setPositionOf(UUID node, Vector2f position) {
        if (isEntry(node)) {
            graph().setEntryPosition(position.x, position.y);
            return;
        }
        ComboMove move = graph().move(node);
        if (move != null) {
            move.setPosition(position.x, position.y);
        }
    }

    @Override
    protected void positionCommitted(UUID node) {
        host.commit("es.combo.undo.move_box");
    }

    @Override
    protected BoxElement<UUID> createBox(UUID node) {
        BoxElement<UUID> box = new BoxElement<>(this, node, isEntry(node), () -> titleOf(node), Icons.NODE);
        box.setId(isEntry(node) ? "es_combo_entry" : "es_combo_move_" + node);
        return box;
    }

    private Component titleOf(UUID node) {
        if (isEntry(node)) {
            return Component.translatable("es.node.entry");
        }
        ComboMove move = graph().move(node);
        return Component.literal(move == null ? "" : move.name());
    }

    @Override
    protected List<ComboLink> links() {
        List<ComboLink> out = new ArrayList<>();
        ComboGraph graph = graph();
        for (ComboLink link : graph.links()) {
            if (graph.move(link.to()) != null && (link.isEntry() || graph.move(link.from()) != null)) {
                out.add(link);
            }
        }
        return out;
    }

    @Override
    protected UUID idOfLink(ComboLink link) {
        return link.id();
    }

    @Override
    protected UUID fromOf(ComboLink link) {
        return link.isEntry() ? ENTRY : link.from();
    }

    @Override
    protected UUID toOf(ComboLink link) {
        return link.to();
    }

    /** A way that takes no press: nothing will ever go along it. */
    @Override
    public boolean isLinkDisabled(ComboLink link) {
        return link.input().isNone();
    }

    /**
     * The input it takes — the tag's last part, or all of it where that does not tell two apart ({@link #labelOf}) — said
     * with its timing when it is not a press, and its window.
     */
    @Nullable
    @Override
    protected String linkLabel(ComboLink link) {
        String input = link.input().isNone() ? "?" : labelOf(link.input().name());
        String taken =
                switch (link.timing()) {
                    case PRESS -> input;
                    case RELEASE ->
                        link.minHeldSeconds() > 0f
                                ? Component.translatable(
                                                "es.combo.link.label.release_after",
                                                input,
                                                seconds(link.minHeldSeconds()))
                                        .getString()
                                : Component.translatable("es.combo.link.label.release", input)
                                        .getString();
                    case HOLD ->
                        Component.translatable("es.combo.link.label.hold", input)
                                .getString();
                };
        return link.window().isEmpty() ? taken : taken + " [" + link.window() + "]";
    }

    /** {@code 1.5} as "1.5", {@code 2} as "2" — two decimals at most, none trailing; a hold under that, in full. */
    private static String seconds(float value) {
        String written = String.format(Locale.ROOT, "%.2f", value);
        written = written.replaceAll("0+$", "").replaceAll("\\.$", "");
        return value > 0f && "0".equals(written) ? Float.toString(value) : written;
    }

    /**
     * The tag's last part, or the whole tag when another input of the graph ends the same way: {@code input.attack}
     * and {@code event.my.attack} are a key and an event, and "attack" on both would not say which.
     */
    private String labelOf(String tag) {
        String last = shortName(tag);
        for (ComboLink other : graph().links()) {
            String name = other.input().name();
            if (!other.input().isNone() && !name.equals(tag) && shortName(name).equals(last)) {
                return tag;
            }
        }
        return last;
    }

    private static String shortName(String tag) {
        int dot = tag.lastIndexOf('.');
        return dot < 0 ? tag : tag.substring(dot + 1);
    }

    // ---- selection: the Details pane shows it ----

    @Override
    protected void showNode(UUID node) {
        ComboMove move = graph().move(node);
        host.inspect(move == null ? null : ComboGraphDetails.move(host, move));
    }

    @Override
    protected void showLink(ComboLink link) {
        host.inspect(ComboGraphDetails.link(host, link));
    }

    @Override
    protected void showNothing() {
        host.inspect(null);
    }

    /**
     * After an undo or a redo: the graph is a new one, so what is selected is shown again from it — or the selection
     * dropped, when the undo took it away.
     */
    void refreshSelection() {
        UUID node = selectedNode();
        UUID linkId = selectedLink();
        if (node != null && graph().move(node) != null) {
            selectNode(node);
        } else if (linkId != null && graph().link(linkId) != null) {
            selectLink(graph().link(linkId));
        } else {
            clearSelection();
        }
    }

    /** Selects the move with {@code id} — what a test does; nothing for one the graph has not got. */
    public void selectMove(UUID id) {
        if (graph().move(id) != null) {
            selectNode(id);
        }
    }

    @Override
    public boolean isReadOnly() {
        return !host.writable();
    }

    // ---- edits ----

    @Override
    protected void createLink(UUID from, UUID to) {
        ComboLink link = graph().addLink(new ComboLink(isEntry(from) ? null : from, to));
        host.commit("es.combo.undo.add_link");
        selectLink(link);
    }

    @Override
    protected void fillLinkMenu(TreeBuilder.Menu menu, ComboLink link) {
        if (!isReadOnly()) {
            menu.leaf("es.combo.menu.delete_link", () -> deleteLink(link));
        }
    }

    @Override
    protected void fillCanvasMenu(TreeBuilder.Menu menu, Vector2f world) {
        if (!isReadOnly()) {
            float x = world.x, y = world.y;
            menu.leaf("es.combo.menu.add_move", () -> addMove("", new Vector2f(x, y)));
        }
    }

    @Override
    protected void fillNodeMenu(TreeBuilder.Menu menu, UUID node) {
        if (isReadOnly()) {
            return;
        }
        menu.leaf("es.combo.menu.rename_move", () -> renameMove(node));
        menu.leaf("es.combo.menu.delete_move", () -> deleteMove(node));
    }

    /**
     * Dropping a montage makes a move that plays it, named after it — Combo Graph's own gesture: a node is a montage.
     * Its cancel point is the montage's Combo Cancel Point; a montage that marks none plays out.
     */
    @Override
    protected boolean drop(Object payload, Vector2f world) {
        String ref = montageRefOf(payload);
        if (ref == null) {
            return false;
        }
        addMove(ref, world);
        return true;
    }

    @Nullable
    private static String montageRefOf(@Nullable Object payload) {
        if (payload instanceof DraggedAsset dragged) {
            return dragged.value() instanceof Montage ? dragged.path().getPathWithType() : null;
        }
        if (payload instanceof Montage montage) {
            var path = MontageResource.INSTANCE.getResourceInstance().findResourcePath(montage);
            return path == null ? null : path.getPathWithType();
        }
        return null;
    }

    /** A new move at {@code world} (its box centred there), playing {@code montage} — none for an empty one — selected. */
    public ComboMove addMove(String montage, Vector2f world) {
        String base = montage.isEmpty() ? "Move" : AssetLookup.displayName(montage);
        ComboMove move = new ComboMove()
                .setName(uniqueName(base))
                .setMontage(montage)
                .setPosition(world.x - BoxElement.STATE_W / 2, world.y - BoxElement.STATE_H / 2);
        graph().addMove(move);
        host.commit("es.combo.undo.add_move");
        selectNode(move.id());
        return move;
    }

    /** {@code base}, or {@code base 2}, {@code base 3}… — the first no move has: an AI names a move to start at. */
    private String uniqueName(String base) {
        if (graph().moveNamed(base) == null) {
            return base;
        }
        for (int i = 2; ; i++) {
            String name = base + " " + i;
            if (graph().moveNamed(name) == null) {
                return name;
            }
        }
    }

    private void renameMove(UUID node) {
        ComboMove move = graph().move(node);
        if (move == null) {
            return;
        }
        // a name another move has is refused, as the Details row refuses it: moves are started and told apart by name
        Dialog.stringEditorDialog(
                        "es.combo.menu.rename_move",
                        move.name(),
                        name -> name != null
                                && !name.isBlank()
                                && ComboGraphDetails.nameFree(graph(), move, name.strip()),
                        name -> {
                            ComboMove current = graph().move(node);
                            if (current != null) {
                                current.setName(name.trim());
                                host.commit("es.combo.undo.rename_move");
                                refreshSelection();
                            }
                        })
                .show(this);
    }

    /** Takes the move out, with every way to or from it. */
    public void deleteMove(UUID node) {
        graph().removeMove(node);
        host.commit("es.combo.undo.delete_move");
        refreshSelection();
    }

    public void deleteLink(ComboLink link) {
        graph().removeLink(link.id());
        host.commit("es.combo.undo.delete_link");
        refreshSelection();
    }
}
