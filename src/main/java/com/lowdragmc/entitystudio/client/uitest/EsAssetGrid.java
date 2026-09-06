package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The asset grid and the asset editor tab, as scenarios drive them: find a tile by name, double-click
 * it, find the tab it opened, find rows in it. Shared by the input-asset and material scenarios,
 * which open assets the same way because the containers are built the same way.
 */
public final class EsAssetGrid {

    private EsAssetGrid() {
    }

    /**
     * The cell whose name label reads exactly this.
     *
     * <p>The label is the cell's last child — {@code ResourceProviderContainer.createResourceCell}
     * puts it there and {@code renameResource} relies on the same fact.
     */
    @Nullable
    public static UIElement cellNamed(@Nullable UIElement grid, String name) {
        if (grid == null) {
            return null;
        }
        for (UIElement cell : grid.getChildren()) {
            Label label = firstOfType(cell, Label.class);
            if (label != null && name.equals(label.getText().getString())) {
                return cell;
            }
        }
        return null;
    }

    public static boolean hasCell(TestContext ctx, Resource<?> resource, String name) {
        UIElement grid = EsUiTest.resourceGrid(ctx, resource);
        boolean found = cellNamed(grid, name) != null;
        if (!found && grid != null) {
            ctx.log("cells on screen: " + grid.getChildren().size() + ", none called " + name);
        }
        return found;
    }

    /**
     * Two clicks on a tile, well inside ModularUI's double-click threshold.
     *
     * <p>⚠️ Scrolled into view first: a library that has been run against many times is several
     * panels tall and the tile being aimed at may be off the bottom. See {@code EsUiTest#clickPointInside}.
     */
    public static void doubleClickCell(ScenarioBuilder s, String label, Resource<?> resource, String name) {
        float[] at = new float[2];
        s.step(label + " :scroll into view", ctx -> {
            var scroller = EsUiTest.resourceScroller(ctx, resource);
            ctx.require("the panel for " + resource.getName() + " is on screen", scroller != null);
            UIElement cell = cellNamed(scroller.viewContainer, name);
            ctx.require("the panel has a cell called '" + name + "'", cell != null);
            scroller.scrollToChild(cell);
        });
        s.settleMs(150).step(label + " :aim", ctx -> {
            var scroller = EsUiTest.resourceScroller(ctx, resource);
            UIElement cell = cellNamed(scroller.viewContainer, name);
            ctx.require("the panel still has a cell called '" + name + "'", cell != null);
            float[] point = EsUiTest.clickPointInside(ctx, "cell '" + name + "'", cell, scroller);
            at[0] = point[0];
            at[1] = point[1];
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :click 1", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
        s.settleMs(30).step(label + " :click 2", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    /** The open asset editor tab, or null. Scenarios keep at most one open. */
    @Nullable
    public static InputAssetEditorView<?> assetEditorView(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> view) {
                return view;
            }
        }
        return null;
    }

    @Nullable
    public static <T> T firstOfType(@Nullable UIElement root, Class<T> type) {
        List<T> found = allOfType(root, type);
        return found.isEmpty() ? null : found.get(0);
    }

    /** Every descendant of the type, in tree order. */
    public static <T> List<T> allOfType(@Nullable UIElement root, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (root != null) {
            collect(root, type, found);
        }
        return found;
    }

    @SuppressWarnings("unchecked")
    private static <T> void collect(UIElement element, Class<?> type, List<T> into) {
        for (UIElement child : element.getChildren()) {
            if (type.isInstance(child)) {
                into.add((T) child);
            }
            collect(child, type, into);
        }
    }

    /** The read-only provider holding the built-ins of a resource type, or null when it has none. */
    @Nullable
    @SuppressWarnings("unchecked")
    public static <T> IResourceProvider<T> builtinProvider(Resource<T> resource) {
        for (var providers : resource.getResourceInstance().getBuiltinProviders().values()) {
            for (var candidate : providers) {
                if (candidate instanceof BuiltinResourceProvider<?>) {
                    return (IResourceProvider<T>) candidate;
                }
            }
        }
        return null;
    }
}
