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
 * The Scene's gizmo bar (move, rotate, scale, world or local axes) for any view of the level with handles in it. It
 * drives the gizmo it is handed, which is the Scene's wherever there is one, so a tool chosen in one view or by the
 * Scene's keys is the tool in every other.
 *
 * <p>Laid over its parent's left side under a header one row high, where the theme puts the Scene's own; a caller
 * adding it where there is no header positions it itself.
 */
public final class GizmoBar extends UIElement {

    private final Supplier<TransformGizmo> tools;
    private final Map<TransformGizmo.Mode, Toggle> modeTools = new EnumMap<>(TransformGizmo.Mode.class);
    private final Toggle spaceTool;

    /**
     * @param id prefix of its elements' ids: the bar is {@code <id>_tools}, a tool {@code <id>_tool_<mode>}, the space
     *           {@code <id>_tool_space}
     */
    public GizmoBar(String id, Supplier<TransformGizmo> tools) {
        this.tools = tools;
        // laid out as the Scene's own bar, and overridable by the theme as that one is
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

    /** For a caller to disable a tool that does nothing to its subject (a body is not scaled). */
    public Toggle tool(TransformGizmo.Mode mode) {
        return modeTools.get(mode);
    }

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
     * Syncs the toggles to the gizmo, which a key or another view's bar may have changed. Called from the owner's tick:
     * a bar with nothing to work on is inactive, and an inactive element is not ticked. Turns off before on, without
     * notifying: turning one on over another makes the group turn that one off with notification, and its listener
     * would set no tool at all.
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
