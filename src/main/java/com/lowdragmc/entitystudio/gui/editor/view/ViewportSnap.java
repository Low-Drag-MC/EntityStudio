package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.math.BigDecimal;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Tuple;
import org.joml.Vector2f;

/**
 * How far a gizmo drag with Ctrl held steps: Unreal's snapping drop-downs, one setting for every viewport and the Game
 * view, kept with the editor's other settings ({@link EditorPrefs}).
 */
public final class ViewportSnap {

    /** Every snap button's class, for a test. */
    public static final String BUTTON_CLASS = "es-viewport-snap";

    static final String MOVE = "viewport.snap.move";
    static final String ROTATE = "viewport.snap.rotate";
    static final String SCALE = "viewport.snap.scale";

    /** In blocks: a pixel of a 16-pixel texture up to a whole block. */
    static final float[] MOVES = {1 / 16f, 1 / 8f, 1 / 4f, 1 / 2f, 1f};
    /** In degrees. */
    static final float[] ANGLES = {5f, 10f, 15f, 22.5f, 30f, 45f, 90f};

    static final float[] SCALES = {1 / 16f, 1 / 8f, 1 / 4f, 1 / 2f, 1f};

    private static final float DEFAULT_MOVE = 1 / 4f;
    private static final float DEFAULT_ANGLE = 15f;
    private static final float DEFAULT_SCALE = 1 / 4f;

    private ViewportSnap() {}

    public static float move() {
        return EditorPrefs.number(MOVE, DEFAULT_MOVE);
    }

    /** In degrees. */
    public static float angle() {
        return EditorPrefs.number(ROTATE, DEFAULT_ANGLE);
    }

    public static float scale() {
        return EditorPrefs.number(SCALE, DEFAULT_SCALE);
    }

    /** Gives {@code gizmo} the steps chosen now. */
    public static void applyTo(TransformGizmo gizmo) {
        gizmo.setSnapTranslate(move());
        gizmo.setSnapRotate((float) Math.toRadians(angle()));
        gizmo.setSnapScale(scale());
    }

    /**
     * The header button that opens the menu.
     *
     * @param id the button's id, for a test; its menu is {@code <id>_menu}
     */
    public static UIElement button(String id) {
        Button button = new Button();
        button.setText("es.viewport.snap", true)
                .setId(id)
                .addClass(BUTTON_CLASS)
                .layout(l -> l.height(14));
        button.style(style -> style.tooltips(Component.translatable("es.viewport.snap.tips")));
        button.setOnClick(event -> open(button, id + "_menu"));
        return button;
    }

    /** The menu: a submenu for each of moving, turning and scaling, the step in use ticked. */
    static TreeBuilder.Menu menu() {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.branch(Component.translatable("es.viewport.snap.move"), sub -> {
            for (float step : MOVES) {
                sub.leaf(
                        tick(step == move()),
                        Component.translatable("es.viewport.snap.blocks", number(step)),
                        () -> EditorPrefs.setNumber(MOVE, step));
            }
        });
        menu.branch(Component.translatable("es.viewport.snap.rotate"), sub -> {
            for (float step : ANGLES) {
                sub.leaf(
                        tick(step == angle()),
                        Component.translatable("es.viewport.snap.degrees", number(step)),
                        () -> EditorPrefs.setNumber(ROTATE, step));
            }
        });
        menu.branch(Component.translatable("es.viewport.snap.scale"), sub -> {
            for (float step : SCALES) {
                sub.leaf(
                        tick(step == scale()),
                        Component.literal(number(step)),
                        () -> EditorPrefs.setNumber(SCALE, step));
            }
        });
        return menu;
    }

    private static IGuiTexture tick(boolean on) {
        return on ? Icons.CHECK_SPRITE : IGuiTexture.EMPTY;
    }

    /** {@code 0.0625}, {@code 22.5}, {@code 1}: as written, no trailing zeros. */
    static String number(float value) {
        return new BigDecimal(Float.toString(value)).stripTrailingZeros().toPlainString();
    }

    private static void open(UIElement button, String menuId) {
        var ui = button.getModularUI();
        if (ui == null) {
            return;
        }
        var root = ui.ui.rootElement;
        // under the button, as the view options open: a menu over the header hides the button it is about
        var at = root.worldToLocalLayoutOffset(
                new Vector2f(button.getPositionX(), button.getPositionY() + button.getSizeHeight()));
        Menu<Tuple<IGuiTexture, Component>, Runnable> opened = new Menu<>(menu().build(), TreeBuilder.Menu::uiProvider);
        opened.setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle)
                .setId(menuId)
                .layout(layout -> {
                    layout.left(at.x);
                    layout.top(at.y);
                });
        root.addChild(opened);
    }
}
