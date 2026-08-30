package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeyKind;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import org.jetbrains.annotations.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>Double-clicking an input asset opens it in the Inspector, and editing it there changes it.</b>
 *
 * <h2>⚠️ Why this exists: three attempts shipped, and the third could never have worked</h2>
 *
 * <p>The reported symptom was "no matter how I click, it cannot be edited". The cause was that
 * {@code InputAssetContainer} hooked {@code setOnResourceSelect} in its constructor, and LDLib2's
 * {@code ResourceContainer.selectProvider} <b>calls that same setter on every container it builds,
 * immediately after building it</b>. The hook was overwritten before a single cell existed, so the
 * feature was dead on arrival — with nothing logged and nothing to see.
 *
 * <p><b>The thing that let it ship was testing the wrong object.</b> The obvious test builds a
 * container with {@code resource.createResourceProviderContainer(provider)} and drives it — which is
 * what {@code EsUiTest.addAndOpen} does, and which passes, because a container nobody put in a panel
 * never has its hook overwritten. So every step here goes through
 * {@link EsUiTest#providerContainer} — <b>the container that is on screen</b> — and reaches it with a
 * real double-click at the cell's coordinates, so what is exercised is the path with the panel in it.
 *
 * <h2>What is pinned</h2>
 *
 * <ul>
 *   <li><b>The Inspector shows the asset</b>, asserted by identity against the object the provider
 *       holds — not "something is on screen".</li>
 *   <li><b>A context is where a key is chosen.</b> The key-source row offers the three
 *       {@link KeyKind}s, and the key row underneath offers <i>this machine's real key mappings</i>.
 *       That question — "where do I say which key, and whether it is a vanilla binding or a raw
 *       one" — had no answer for as long as the panel opened nothing.</li>
 *   <li><b>Typing in the Inspector changes the asset.</b> Driven through the text field's own
 *       widget, so a row that draws the right number and writes nowhere fails.</li>
 *   <li><b>A built-in opens read-only</b>, showing a copy rather than the shared constant the
 *       runtime holds by identity — a live handle on that object would let an author edit every
 *       prefab in the game at once.</li>
 * </ul>
 */
@LDLRegisterClient(name = "es_input_editor", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class InputAssetScenario implements UIScenario {

    private static final String ACTION_NAME = "ScenarioProne";
    private static final String CONTEXT_NAME = "ScenarioControls";

    private static final String ACTION_PATH = "es.input.action_path";
    private static final String CONTEXT_PATH = "es.input.context_path";

    /** What the context's one binding starts on — a real mapping, so the key row has it to offer. */
    private static final String BOUND_KEY = "key.jump";

    /** Priority typed into the Inspector. Not 0 and not the value it starts at. */
    private static final int TYPED_PRIORITY = 9;
    private static final int INITIAL_PRIORITY = 5;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "inspector", "input")
                .guiScale(2).scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // the Inspector shares its column with the Hierarchy, and a context's bindings list is tall
        EsUiTest.collapseView(s, "the Hierarchy, so a whole binding row is reachable",
                ctx -> EsUiTest.editor(ctx).hierarchyView, ctx -> EsUiTest.editor(ctx).inspectorView);

        s.settleMs(400).step("write one action and one context into the project", ctx -> {
            IResourceProvider<InputActionDef> actions =
                    EsUiTest.fileProvider(InputActionResource.INSTANCE);
            IResourceProvider<InputContextDef> contexts =
                    EsUiTest.fileProvider(InputContextResource.INSTANCE);
            ctx.require("the project has writable input libraries",
                    actions != null && contexts != null);

            IResourcePath actionPath = actions.createSubPath(ACTION_NAME);
            actions.addResource(actionPath, new InputActionDef().valueType(InputValueType.BOOL));

            InputContextDef context = new InputContextDef().priority(INITIAL_PRIORITY);
            // ⚠️ referenced by its library path, which is what an asset reference is now — an action
            // does not carry its own name, so a binding cannot name one any other way
            context.bind(new InputBinding(KeySpec.vanilla(BOUND_KEY),
                    new InputMappingDef(actionPath.getPathWithType())));
            IResourcePath contextPath = contexts.createSubPath(CONTEXT_NAME);
            contexts.addResource(contextPath, context);

            ctx.put(ACTION_PATH, actionPath);
            ctx.put(CONTEXT_PATH, contextPath);
        });

        // ---- 1. an action opens ----
        s.group("double-clicking an input action puts it in the Inspector", g -> {
            g.step("show the input actions",
                    ctx -> EsUiTest.openResourceType(ctx, InputActionResource.INSTANCE))
                    .settleMs(500)
                    .waitUntil("the action is in the grid", ctx ->
                            hasCell(ctx, InputActionResource.INSTANCE, ACTION_NAME));
            doubleClickCell(g, "double-click the action", InputActionResource.INSTANCE, ACTION_NAME);
            g.settleMs(500)
                    // identity: the panel must be showing the object the library holds, not a
                    // look-alike and not the last thing that happened to be selected
                    .check("the Inspector is showing that very asset", ctx -> {
                        Object shown = inspected(ctx);
                        Object stored = EsUiTest.fileProvider(InputActionResource.INSTANCE)
                                .getResource(ctx.<IResourcePath>get(ACTION_PATH));
                        ctx.log("inspector is showing " + shown);
                        return shown == stored;
                    })
                    .check("with its own fields on screen", ctx ->
                            ctx.count(".__configurator_line__") > 0)
                    .screenshot("95_input_action_inspector");
        });

        // ---- 2. a context is where a key is chosen ----
        s.group("a context's binding row is where a key is chosen", g -> {
            g.step("show the input contexts",
                    ctx -> EsUiTest.openResourceType(ctx, InputContextResource.INSTANCE))
                    .settleMs(500)
                    .waitUntil("the context is in the grid", ctx ->
                            hasCell(ctx, InputContextResource.INSTANCE, CONTEXT_NAME));
            doubleClickCell(g, "double-click the context", InputContextResource.INSTANCE,
                    CONTEXT_NAME);
            g.settleMs(600)
                    .check("the Inspector is showing that very context", ctx ->
                            inspected(ctx) == storedContext(ctx))
                    // ⚠️ THE question the panel could not answer while it opened nothing: which key,
                    // and of which kind. Both rows, with real candidates in both.
                    .check("the key-source row offers all three kinds", ctx -> {
                        List<?> candidates = candidatesOf(ctx, KeyKind.class);
                        ctx.log("key kinds offered: " + candidates);
                        return candidates.size() == KeyKind.values().length;
                    })
                    .check("and the key row offers this machine's own key mappings", ctx -> {
                        List<?> keys = candidatesOf(ctx, String.class);
                        ctx.log("key candidates = " + keys.size()
                                + (keys.isEmpty() ? "" : ", e.g. " + keys.get(0)));
                        // the bound key is a vanilla mapping, so the list under the row must be the
                        // controls screen's — an empty list is a catalogue that was never installed,
                        // which draws an empty dropdown and reads as "you cannot pick a key"
                        return keys.contains(BOUND_KEY);
                    })
                    .screenshot("96_input_context_inspector");
        });

        // ---- 3. typing in the Inspector changes the asset ----
        s.group("editing it in the Inspector writes to the asset", g -> {
            g.check("it starts at the priority it was written with", ctx ->
                    storedContext(ctx).priority() == INITIAL_PRIORITY);
            g.step("type a new priority into the row", ctx -> {
                NumberConfigurator row = firstOfType(inspectorRoot(ctx), NumberConfigurator.class);
                ctx.require("the context has a number row (its priority)", row != null);
                UIElement field = row.textField;
                float x = field.getPositionX() + field.getSizeWidth() / 2f;
                float y = field.getPositionY() + field.getSizeHeight() / 2f;
                ctx.input().moveTo(x, y);
                ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
                ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
                // the same gesture ScenarioBuilder#typeInto makes, at a point rather than a selector
                ctx.input().keyDown(GLFW.GLFW_KEY_A, Keys.MOD_CONTROL);
                ctx.input().keyUp(GLFW.GLFW_KEY_A, Keys.MOD_CONTROL);
                ctx.input().keyDown(GLFW.GLFW_KEY_BACKSPACE, 0);
                ctx.input().keyUp(GLFW.GLFW_KEY_BACKSPACE, 0);
                for (char c : String.valueOf(TYPED_PRIORITY).toCharArray()) {
                    ctx.input().charTyped(c, 0);
                }
                ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
                ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
            });
            g.settleMs(500)
                    // the asset, not the widget: a row that draws the number and writes nowhere is
                    // exactly the failure this whole scenario is about
                    .check("the asset in the library has the typed value", ctx -> {
                        ctx.log("priority is now " + storedContext(ctx).priority());
                        return storedContext(ctx).priority() == TYPED_PRIORITY;
                    })
                    // ⚠️ AND it reached the file. The check above cannot see the difference on its
                    // own: the Inspector edits the very object the provider holds, so a save that
                    // did nothing at all would still leave that object carrying the typed number
                    // and the asset would silently revert on the next load.
                    .check("and the edit reached the file on disk", ctx -> {
                        int onDisk = priorityOnDisk(ctx, ctx.get(CONTEXT_PATH));
                        ctx.log("priority in the file = " + onDisk);
                        return onDisk == TYPED_PRIORITY;
                    });
        });

        // ---- 4. a built-in opens, and opens read-only ----
        s.group("a built-in opens without handing over the shared object", g -> {
            g.step("show the built-in contexts", ctx -> EsUiTest.openResourceType(ctx,
                            InputContextResource.INSTANCE, builtinProvider(InputContextResource.INSTANCE)))
                    .settleMs(500)
                    .waitUntil("the built-in controls are in the grid", ctx ->
                            hasCell(ctx, InputContextResource.INSTANCE,
                                    BuiltinInputs.DEFAULT_CONTROLS));
            doubleClickCell(g, "double-click the built-in controls",
                    InputContextResource.INSTANCE, BuiltinInputs.DEFAULT_CONTROLS);
            g.settleMs(500)
                    .check("it opened", ctx -> inspected(ctx) instanceof InputContextDef)
                    // ⚠️ NOT the shared constant. ESInputRuntime compares built-ins by identity and
                    // every prefab in the game reads the same object; an Inspector bound to it would
                    // let one author edit all of them, permanently, with no file changing.
                    .check("but not the shared built-in itself", ctx -> {
                        Object shown = inspected(ctx);
                        return shown != BuiltinInputs.context(BuiltinInputs.DEFAULT_CONTROLS);
                    })
                    .check("and its rows do not take clicks", ctx -> {
                        UIElement root = inspectorRoot(ctx);
                        Configurator row = root == null ? null
                                : firstOfType(root, Configurator.class);
                        return row != null && !row.isAllowHitTest();
                    })
                    .screenshot("97_input_builtin_readonly");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    // ---- reaching the panel that is actually on screen ----

    /**
     * A real double-click on the cell with this name.
     *
     * <p>⚠️ <b>By name, not by index.</b> The project's library survives between runs — the panel
     * this scenario first failed in held sixteen actions written by earlier builds — so "the only
     * cell" and "the first cell" are both wrong, and the second is wrong <i>silently</i>: it would
     * have opened somebody else's asset and asserted against this one.
     *
     * <p>Aimed once and dispatched twice at that point, like {@code InspectorComponentScenario}:
     * re-resolving between the two presses is what breaks when the first press moves anything.
     */
    private static void doubleClickCell(ScenarioBuilder s, String label, Resource<?> resource,
                                        String name) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            UIElement grid = EsUiTest.resourceGrid(ctx, resource);
            ctx.require("the grid for " + resource.getName() + " is on screen", grid != null);
            UIElement cell = cellNamed(grid, name);
            ctx.require("the grid has a cell called '" + name + "'", cell != null);
            at[0] = cell.getPositionX() + cell.getSizeWidth() / 2f;
            at[1] = cell.getPositionY() + cell.getSizeHeight() / 2f;
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :click 1", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
        // well under ModularUI's 300 ms double-click threshold
        s.settleMs(30).step(label + " :click 2", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    /**
     * The cell whose name label reads exactly this.
     *
     * <p>The label is the cell's last child — {@code ResourceProviderContainer.createResourceCell}
     * puts it there and {@code renameResource} relies on the same fact.
     */
    @Nullable
    private static UIElement cellNamed(@Nullable UIElement grid, String name) {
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

    private static boolean hasCell(TestContext ctx, Resource<?> resource, String name) {
        UIElement grid = EsUiTest.resourceGrid(ctx, resource);
        boolean found = cellNamed(grid, name) != null;
        if (!found && grid != null) {
            ctx.log("cells on screen: " + grid.getChildren().size() + ", none called " + name);
        }
        return found;
    }

    // ---- reading the Inspector ----

    @Nullable
    private static Object inspected(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector.getInspectedConfigurable();
    }

    @Nullable
    private static UIElement inspectorRoot(TestContext ctx) {
        return EsUiTest.editor(ctx).inspectorView.inspector;
    }

    /**
     * The priority in the asset's own file, or -1 when it cannot be read.
     *
     * <p>Read from <b>disk</b> rather than through the provider's cache, because the provider holds
     * the same live object the Inspector is editing and so agrees with it whatever happened — which
     * is exactly the case this check exists to tell apart.
     *
     * <p>⚠️ Decoded with the provider's own reader rather than by hand. A resource file is not the
     * asset's tag: {@code FileResourceProvider} wraps it under {@code data} beside a {@code type}.
     * Reading it directly answered a priority of zero for a file that was perfectly correct, and the
     * first reading of that was "the save is broken".
     */
    private static int priorityOnDisk(TestContext ctx, IResourcePath path) {
        IResourceProvider<InputContextDef> provider =
                EsUiTest.fileProvider(InputContextResource.INSTANCE);
        if (!(path instanceof FilePath filePath) || !filePath.file.isFile()
                || !(provider instanceof FileResourceProvider<InputContextDef> files)) {
            return -1;
        }
        try {
            CompoundTag tag = NbtIo.read(filePath.file.toPath());
            InputContextDef read = tag == null ? null
                    : files.deserializeNBT(tag, Platform.getFrozenRegistry());
            return read == null ? -1 : read.priority();
        } catch (IOException e) {
            ctx.log("could not read " + filePath.file + ": " + e);
            return -1;
        }
    }

    private static InputContextDef storedContext(TestContext ctx) {
        return EsUiTest.fileProvider(InputContextResource.INSTANCE)
                .getResource(ctx.<IResourcePath>get(CONTEXT_PATH));
    }

    /**
     * What the first selector row over {@code candidateType} offers.
     *
     * <p>By the type of its candidates rather than by position, because the binding row holds two
     * selectors — the kind, and the key of that kind — and which comes first is a layout decision
     * this should not be pinned to.
     */
    private static List<?> candidatesOf(TestContext ctx, Class<?> candidateType) {
        UIElement root = inspectorRoot(ctx);
        if (root == null) {
            return List.of();
        }
        List<SelectorConfigurator<?>> found = new ArrayList<>();
        collect(root, SelectorConfigurator.class, found);
        for (SelectorConfigurator<?> selector : found) {
            List<?> candidates = selector.selector.getCandidates();
            if (!candidates.isEmpty() && candidateType.isInstance(candidates.get(0))) {
                return candidates;
            }
        }
        return List.of();
    }

    @Nullable
    private static <T> T firstOfType(@Nullable UIElement root, Class<T> type) {
        if (root == null) {
            return null;
        }
        List<T> found = new ArrayList<>();
        collect(root, type, found);
        return found.isEmpty() ? null : found.get(0);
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

    /** The read-only provider holding the built-ins of a resource type. */
    @Nullable
    @SuppressWarnings("unchecked")
    private static <T> IResourceProvider<T> builtinProvider(Resource<T> resource) {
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
