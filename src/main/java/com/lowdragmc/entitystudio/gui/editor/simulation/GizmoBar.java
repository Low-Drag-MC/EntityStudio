package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The bar of a picture of the level that has handles in it: the Scene's own gizmo bar — move, turn, scale, and whether
 * the handles lie along the world's axes or the thing's own — down the picture's top left. The tools it sets are
 * handed to it, and are the Scene's gizmo wherever there is one: a tool chosen in one view is the tool in every other,
 * and the keys that choose one in the Scene choose it here.
 *
 * <p>Laid over whatever it is added to, down its left side from under a header a row high, where the theme puts the
 * Scene's own; whoever adds it to something with no header over it says where it goes instead.
 */
public final class GizmoBar extends UIElement {

    private final Supplier<TransformGizmo> tools;
    private final Map<TransformGizmo.Mode, Toggle> modeTools = new EnumMap<>(TransformGizmo.Mode.class);
    private final Toggle spaceTool;

    /**
     * @param id    what its elements' ids begin with: the bar is {@code <id>_tools}, a tool {@code <id>_tool_<mode>},
     *              the space {@code <id>_tool_space}
     * @param tools the gizmo whose tool and space the bar shows and sets
     */
    public GizmoBar(String id, Supplier<TransformGizmo> tools) {
        this.tools = tools;
        // as the Scene's own bar is laid out, and left to the theme as that one is: under a header a row high
        layout(l -> {
                    l.positionType(TaffyPosition.ABSOLUTE);
                    l.top(18);
                    l.width(20);
                    l.paddingAll(3);
                    l.gapAll(1);
                })
                .style(style -> style.backgroundTexture(Sprites.BORDER_RT0))
                .moveInlineAsDefault()
                .addClass("__editor-gizmo-bar__");
        setId(id + "_tools");
        var group = new Toggle.ToggleGroup().setAllowEmpty(true);
        spaceTool = spaceToggle(id);
        addChildren(
                toolToggle(id, group, TransformGizmo.Mode.TRANSLATE, Icons.TRANSFORM_TRANSLATE),
                toolToggle(id, group, TransformGizmo.Mode.ROTATE, Icons.TRANSFORM_ROTATE),
                toolToggle(id, group, TransformGizmo.Mode.SCALE, Icons.TRANSFORM_SCALE),
                spaceTool);
    }

    /** The toggle of one tool: for whoever has nothing a tool can do to say so (a body is not scaled). */
    public Toggle tool(TransformGizmo.Mode mode) {
        return modeTools.get(mode);
    }

    /** The toggle between the world's axes and the thing's own. */
    public Toggle space() {
        return spaceTool;
    }

    private Toggle toolToggle(String id, Toggle.ToggleGroup group, TransformGizmo.Mode mode, IGuiTexture icon) {
        Toggle toggle = (Toggle) new Toggle()
                .setToggleGroup(group)
                .setText("")
                .setOn(tools.get().getMode() == mode, false)
                .toggleButton(button -> button.layout(l -> {
                    l.widthPercent(100);
                    l.heightPercent(100);
                }))
                .setOnToggleChanged(on -> tools.get().setMode(on ? mode : TransformGizmo.Mode.NONE))
                .toggleStyle(style -> {
                    style.baseTexture(IGuiTexture.EMPTY);
                    style.hoverTexture(ColorPattern.T_BLUE.rectTexture());
                    style.unmarkTexture(icon);
                    style.markTexture(new GuiTextureGroup(ColorPattern.T_BLUE.rectTexture(), icon));
                })
                .layout(l -> {
                    l.paddingAll(0);
                    l.widthPercent(100);
                    l.setAspectRatio(1f);
                })
                .addClass("__editor-gizmo-bar-toggle__");
        toggle.setId(id + "_tool_" + mode.name().toLowerCase(Locale.ROOT));
        modeTools.put(mode, toggle);
        return toggle;
    }

    private Toggle spaceToggle(String id) {
        Toggle toggle = (Toggle) new Toggle()
                .setText("")
                .setOn(tools.get().getSpace() == TransformGizmo.Space.GLOBAL, false)
                .toggleButton(button -> button.layout(l -> {
                    l.widthPercent(100);
                    l.heightPercent(100);
                }))
                .setOnToggleChanged(
                        on -> tools.get().setSpace(on ? TransformGizmo.Space.GLOBAL : TransformGizmo.Space.LOCAL))
                .toggleStyle(style -> {
                    style.baseTexture(IGuiTexture.EMPTY);
                    style.hoverTexture(ColorPattern.T_BLUE.rectTexture());
                    style.unmarkTexture(Icons.LOCAL);
                    style.markTexture(new GuiTextureGroup(ColorPattern.T_BLUE.rectTexture(), Icons.GLOBAL));
                })
                .layout(l -> {
                    l.paddingAll(0);
                    l.widthPercent(100);
                    l.setAspectRatio(1f);
                })
                .style(style -> style.tooltips("editor.gizmo.space"))
                .addClass("__editor-gizmo-bar-toggle__");
        toggle.setId(id + "_tool_space");
        return toggle;
    }

    /**
     * Shows the tools as they are, set by a key or by another view's bar. From its owner's tick: a bar with nothing to
     * work on is inactive, and an inactive element is not ticked. Off before on, quietly: turned on over another, the
     * group turns that one off out loud, and its listener sets no tool at all.
     */
    public void mirror() {
        TransformGizmo.Mode mode = tools.get().getMode();
        modeTools.forEach((tool, toggle) -> {
            if (tool != mode) {
                toggle.setValue(false, false);
            }
        });
        Toggle on = modeTools.get(mode);
        if (on != null) {
            on.setValue(true, false);
        }
        spaceTool.setValue(tools.get().getSpace() == TransformGizmo.Space.GLOBAL, false);
    }
}
