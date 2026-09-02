package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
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
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>An input asset opens in its own editor tab, and nothing reaches the library until Save.</b>
 *
 * <h2>⚠️ What this is guarding, and what it caught before</h2>
 *
 * <p>The container hook was {@code setOnResourceSelect} for one round, and it <b>never ran once</b>:
 * LDLib2's {@code ResourceContainer.selectProvider} calls that same setter on every container it
 * builds, immediately after building it. Double-clicking an input asset did nothing at all, for
 * ever, with no error — and the obvious test would not have noticed, because
 * {@code EsUiTest.addAndOpen} builds its <i>own</i> container, and a container nobody put in a panel
 * never has its hook overwritten. So every step here goes through {@link EsUiTest#providerContainer}
 * — <b>the container that is on screen</b> — and reaches it with a real double-click at the cell.
 *
 * <p>The round after that put the asset in the editor's shared Inspector, which writes on every
 * keystroke. That has no cancel and no dirty state, so the assertions below are mostly about the
 * <i>absence</i> of a write:
 *
 * <ul>
 *   <li>the tab edits a <b>copy</b> — asserted by identity against the library's object;</li>
 *   <li>typing marks it dirty and <b>the library still holds the old value</b>;</li>
 *   <li>Save is what moves it, into the library <i>and</i> onto disk;</li>
 *   <li>closing a dirty tab leaves the saved value standing;</li>
 *   <li>a built-in opens, is not writable, and its shared constant is never handed out.</li>
 * </ul>
 *
 * <p>It also pins the answer to "where do I choose a key at all": the binding row offers the three
 * {@link KeyKind}s and, under them, this machine's real key mappings.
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

    private static final int INITIAL_PRIORITY = 5;
    /** Typed, then saved. */
    private static final int SAVED_PRIORITY = 9;
    /** Typed, then thrown away by closing the tab. */
    private static final int DISCARDED_PRIORITY = 3;
    /** Typed at a built-in, which must not take it. Distinct from every value above. */
    private static final int REFUSED_PRIORITY = 42;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "input").guiScale(2).scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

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

        // ---- 1. it opens a tab, over a copy ----
        s.group("double-clicking an input action opens its own editor", g -> {
            g.step("show the input actions",
                    ctx -> EsUiTest.openResourceType(ctx, InputActionResource.INSTANCE))
                    .settleMs(500)
                    .waitUntil("the action is in the grid", ctx ->
                            hasCell(ctx, InputActionResource.INSTANCE, ACTION_NAME));
            doubleClickCell(g, "double-click the action", InputActionResource.INSTANCE, ACTION_NAME);
            g.settleMs(500)
                    .check("an editor tab opened for it", ctx -> view(ctx) != null)
                    // ⚠️ a COPY. Editing the library's object is what the shared Inspector did, and
                    // it is why closing without saving could not mean anything.
                    .check("editing a copy, not the library's object", ctx -> {
                        var open = view(ctx);
                        Object stored = EsUiTest.fileProvider(InputActionResource.INSTANCE)
                                .getResource(ctx.<IResourcePath>get(ACTION_PATH));
                        return open != null && open.working() != stored;
                    })
                    .check("and it opened writable", ctx -> view(ctx).isWritable())
                    .check("with the asset's fields in it", ctx ->
                            ctx.count(".__configurator_line__") > 0)
                    .check("and a Save that is inactive until something changes", ctx ->
                            !view(ctx).isDirty())
                    // ⚠️ Create Editable Copy is the way OUT of a read-only asset. On one you can
                    // already edit it is a second, worse route to the panel's own Copy.
                    .check("no Create Editable Copy, because this one is editable", ctx ->
                            ctx.count("#es_input_make_copy") == 0)
                    .screenshot("95_input_action_editor")
                    .step("close it", ctx -> view(ctx).removeSelf());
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
                    .check("its editor opened", ctx -> view(ctx) != null)
                    // ⚠️ THE question the panel could not answer while it opened nothing: which key,
                    // and of which kind. Both rows, with real candidates in both.
                    .check("the key-source row offers all three kinds", ctx -> {
                        List<?> candidates = candidatesOf(ctx, KeyKind.class);
                        ctx.log("key kinds offered: " + candidates);
                        return candidates.size() == KeyKind.values().length;
                    })
                    // ⚠️ Driven, not read: the key row is a search box because raw offers several
                    // hundred keys and vanilla offers every mapping every installed mod registered.
                    // Nothing coming back is a catalogue that was never installed, which draws an
                    // empty box and reads as "you cannot pick a key".
                    .check("typing an id into the key row finds it", ctx ->
                            keySearch(ctx, "jump").contains(BOUND_KEY))
                    // and by the name the author actually sees: key.forward is called "Walk
                    // Forwards", so searching the id alone would answer nothing for "walk"
                    .check("and typing the label the controls screen shows finds it too", ctx -> {
                        List<String> hits = keySearch(ctx, "walk");
                        ctx.log("searching 'walk' found " + hits);
                        return hits.contains("key.forward");
                    })
                    .screenshot("96_input_context_editor");
        });

        // ---- 3. nothing reaches the library until Save ----
        s.group("typing marks it dirty and changes nothing yet", g -> {
            typePriority(g, "type a new priority", SAVED_PRIORITY);
            g.settleMs(400)
                    .check("the tab says it has unsaved changes", ctx -> view(ctx).isDirty())
                    // the whole point of the document model
                    .check("and the library still holds the old value", ctx -> {
                        ctx.log("library priority = " + storedContext(ctx).priority()
                                + ", tab = " + workingContext(ctx).priority());
                        return storedContext(ctx).priority() == INITIAL_PRIORITY
                                && workingContext(ctx).priority() == SAVED_PRIORITY;
                    });
        });

        s.group("Save is what moves it", g -> {
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(500)
                    .check("the tab is clean again", ctx -> !view(ctx).isDirty())
                    .check("the library has the typed value", ctx ->
                            storedContext(ctx).priority() == SAVED_PRIORITY)
                    // ⚠️ AND it reached the file. The check above cannot see the difference alone if
                    // a save ever went back to handing over the live object.
                    .check("and so does the file on disk", ctx -> {
                        int onDisk = priorityOnDisk(ctx, ctx.get(CONTEXT_PATH));
                        ctx.log("priority in the file = " + onDisk);
                        return onDisk == SAVED_PRIORITY;
                    })
                    // saving must not hand the library the object the tab is still editing
                    .check("the tab is still editing its own copy", ctx ->
                            view(ctx).working() != storedContext(ctx));
        });

        s.group("closing without saving throws the edit away", g -> {
            typePriority(g, "type another priority", DISCARDED_PRIORITY);
            g.settleMs(400)
                    .check("it is dirty again", ctx -> view(ctx).isDirty())
                    // removeSelf rather than the close button: a dirty tab prompts, and what is
                    // under test is that discarding writes nothing — not the prompt's wording
                    .step("close the tab, discarding", ctx -> view(ctx).removeSelf())
                    .settleMs(400)
                    .check("the tab is gone", ctx -> view(ctx) == null)
                    .check("and the library still has the SAVED value, not the discarded one",
                            ctx -> {
                                ctx.log("library priority = " + storedContext(ctx).priority());
                                return storedContext(ctx).priority() == SAVED_PRIORITY;
                            })
                    .check("nor did the discarded value reach the file", ctx ->
                            priorityOnDisk(ctx, ctx.get(CONTEXT_PATH)) == SAVED_PRIORITY);
        });

        // ---- 4. a built-in opens to be read ----
        s.group("a built-in opens read-only", g -> {
            g.step("show the built-in contexts", ctx -> EsUiTest.openResourceType(ctx,
                            InputContextResource.INSTANCE,
                            builtinProvider(InputContextResource.INSTANCE)))
                    .settleMs(500)
                    .waitUntil("the built-in controls are in the grid", ctx ->
                            hasCell(ctx, InputContextResource.INSTANCE,
                                    BuiltinInputs.DEFAULT_CONTROLS));
            doubleClickCell(g, "double-click the built-in controls",
                    InputContextResource.INSTANCE, BuiltinInputs.DEFAULT_CONTROLS);
            g.settleMs(500)
                    .check("it opened", ctx -> view(ctx) != null)
                    .check("and says it cannot be written", ctx -> !view(ctx).isWritable())
                    // ⚠️ NOT the shared constant. ESInputRuntime compares built-ins by identity and
                    // every prefab in the game reads the same object; a tab bound to it would let one
                    // author edit all of them at once, with no file changing.
                    .check("not over the shared built-in itself", ctx ->
                            view(ctx).working()
                                    != BuiltinInputs.context(BuiltinInputs.DEFAULT_CONTROLS))
                    // ⚠️⚠️ EVERY row, not the first one. This check used to read the first
                    // Configurator in the tree — which is the outermost group, the one element that
                    // WAS switched off — while every field inside it stayed live. UIElement.hitTest
                    // descends into children before it consults isAllowHitTest, so blocking a parent
                    // blocks nothing below it, and the check was green over a built-in you could
                    // type into.
                    .check("and not one of its rows takes a click", ctx -> {
                        List<com.lowdragmc.lowdraglib2.configurator.ui.Configurator> rows =
                                new ArrayList<>();
                        collect(view(ctx),
                                com.lowdragmc.lowdraglib2.configurator.ui.Configurator.class, rows);
                        long live = rows.stream().filter(UIElement::isAllowHitTest).count();
                        ctx.log(rows.size() + " configurator rows, " + live + " still clickable");
                        return rows.size() > 1 && live == 0;
                    })
                    // and the text fields under them, which are what a keystroke actually lands on
                    .check("nor do the fields inside them", ctx -> {
                        List<UIElement> fields = new ArrayList<>();
                        collect(view(ctx),
                                com.lowdragmc.lowdraglib2.gui.ui.elements.TextField.class, fields);
                        return fields.stream().noneMatch(UIElement::isAllowHitTest);
                    })
                    .check("and Save refuses", ctx -> {
                        var open = view(ctx);
                        return !open.save() && !open.isDirty();
                    })
                    .check("while Create Editable Copy is offered", ctx ->
                            ctx.count("#es_input_make_copy") == 1)
                    .screenshot("97_input_builtin_readonly");
            // ⚠️⚠️ The reported action, exactly: type into a built-in. It used to take the
            // keystrokes and then ask, on close, whether to save a document with no Save.
            typePriority(g, "try to type into the built-in", REFUSED_PRIORITY);
            g.settleMs(400)
                    .check("the keystrokes reached nothing", ctx -> {
                        var open = view(ctx);
                        int now = ((InputContextDef) open.working()).priority();
                        ctx.log("priority after typing = " + now + ", dirty = " + open.isDirty());
                        return now != REFUSED_PRIORITY;
                    })
                    // and so there is nothing to ask about on the way out
                    .check("so it never becomes dirty and closing cannot prompt", ctx ->
                            !view(ctx).isDirty());
            // ⚠️ And it has to DO something. It did nothing at all: the copy-to dialog is a LDLib2
            // feature this project's declared version did not have, so `copyResource` fell back to
            // writing beside the original — which for a built-in is a provider that refuses writes.
            // A button that silently does nothing is what a check on its presence cannot see.
            EsUiTest.clickPoint(g, "press Create Editable Copy",
                    EsUiTest.at("#es_input_make_copy"));
            g.settleMs(500)
                    .check("it asks where to put the copy", ctx -> {
                        ctx.log("target selectors = " + ctx.count(".__copy-target-selector__")
                                + ", name fields = " + ctx.count(".__copy-name-field__"));
                        return ctx.count(".__copy-target-selector__") == 1
                                && ctx.count(".__copy-name-field__") == 1;
                    })
                    .screenshot("98_input_copy_dialog");
            // ⚠️⚠️ And CONFIRM it. Stopping at "the dialog appeared" is what let a crash ship: the
            // copy is written on confirm, and the built-in's own name went to File.toPath() —
            //   Illegal char <:> at index 42: …\global\es:move_copy.es_input_action.nbt
            // A name that is legal in a resource location is not automatically legal in a file
            // name, and the panel's field validates with the former.
            EsUiTest.clickPoint(g, "confirm the copy", EsUiTest.at(".__confirm-button__"));
            g.settleMs(600)
                    .check("the copy landed in the writable library", ctx -> {
                        var provider = EsUiTest.fileProvider(InputContextResource.INSTANCE);
                        String wanted = BuiltinInputs.DEFAULT_CONTROLS + "_copy";
                        for (var entry : provider) {
                            if (wanted.equals(provider.getResourceName(entry.getKey()))) {
                                return true;
                            }
                        }
                        ctx.log("no '" + wanted + "' among "
                                + java.util.stream.StreamSupport
                                        .stream(provider.spliterator(), false)
                                        .map(e -> provider.getResourceName(e.getKey())).toList());
                        return false;
                    });
        });

        // ⚠️⚠️ <b>Take the copy back out.</b> The group above writes one into the project's library
        // on purpose, and the library survives between runs — so twenty runs left twenty of them,
        // the contexts list grew to four times the height of its panel, and the cell this scenario
        // double-clicks went off the bottom of the screen. That failed as "its editor opened",
        // several steps from the cause, and only on a machine that had run this often enough.
        //
        // Deleting them is not weakening the check: "the copy landed in the writable library" has
        // already run by the time this does, and it is the copy landing that was worth asserting.
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take back the copies this scenario leaves behind", ctx -> {
            var provider = EsUiTest.fileProvider(InputContextResource.INSTANCE);
            if (provider == null) {
                return;
            }
            String prefix = BuiltinInputs.DEFAULT_CONTROLS + "_copy";
            List<IResourcePath> doomed = new ArrayList<>();
            for (var entry : provider) {
                if (provider.getResourceName(entry.getKey()).startsWith(prefix)) {
                    doomed.add(entry.getKey());
                }
            }
            ctx.log("removing " + doomed.size() + " leftover " + prefix + "* context(s)");
            doomed.forEach(provider::removeResource);
        });
    }

    // ---- driving ----

    /**
     * A real double-click on the cell with this name.
     *
     * <p>⚠️ <b>By name, not by index.</b> The project's library survives between runs — the panel
     * this scenario first failed in held sixteen actions written by earlier builds — so "the only
     * cell" and "the first cell" are both wrong, and the second is wrong <i>silently</i>: it would
     * have opened somebody else's asset and asserted against this one.
     */
    private static void doubleClickCell(ScenarioBuilder s, String label, Resource<?> resource,
                                        String name) {
        float[] at = new float[2];
        // ⚠️⚠️ <b>Scroll it into view first.</b> Being in the tree is not being under the pointer:
        // the panel scrolls, and this scenario's own copy flow adds a context to the library on
        // every run, so after twenty runs the list is four times the height of the panel and the
        // cell this is aiming at is off the bottom of it. The two clicks then land on whatever is
        // drawn there — nothing — and the failure surfaces two steps later as "its editor opened",
        // with the cell lookup and the coordinates both looking perfectly reasonable.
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
            at[0] = cell.getPositionX() + cell.getSizeWidth() / 2f;
            at[1] = cell.getPositionY() + cell.getSizeHeight() / 2f;
            ctx.log(label + ": cell at (" + at[0] + ", " + at[1] + "), visible panel "
                    + scroller.getPositionX() + "," + scroller.getPositionY() + " "
                    + scroller.getSizeWidth() + "x" + scroller.getSizeHeight());
            // ⚠️ Against the SCROLLER, not against `resourceGrid`. That one hands back the scroll
            // content, which is as tall as the whole list, so a cell twenty rows down is "inside"
            // it while being nowhere near the screen — which is how this went unnoticed.
            ctx.require("the cell '" + name + "' is where a click would reach it",
                    at[0] >= scroller.getPositionX()
                            && at[0] <= scroller.getPositionX() + scroller.getSizeWidth()
                            && at[1] >= scroller.getPositionY()
                            && at[1] <= scroller.getPositionY() + scroller.getSizeHeight());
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

    /** Types a number into the tab's only number row — the context's priority. */
    private static void typePriority(ScenarioBuilder s, String label, int value) {
        s.step(label, ctx -> {
            NumberConfigurator row = firstOfType(view(ctx), NumberConfigurator.class);
            ctx.require("the context editor has a number row (its priority)", row != null);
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
            for (char c : String.valueOf(value).toCharArray()) {
                ctx.input().charTyped(c, 0);
            }
            ctx.input().keyDown(GLFW.GLFW_KEY_ENTER, 0);
            ctx.input().keyUp(GLFW.GLFW_KEY_ENTER, 0);
        });
    }

    // ---- reading ----

    /** The open input editor, or null. There is at most one in this scenario. */
    @Nullable
    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> input) {
                return input;
            }
        }
        return null;
    }

    private static InputContextDef workingContext(TestContext ctx) {
        return (InputContextDef) view(ctx).working();
    }

    private static InputContextDef storedContext(TestContext ctx) {
        return EsUiTest.fileProvider(InputContextResource.INSTANCE)
                .getResource(ctx.<IResourcePath>get(CONTEXT_PATH));
    }

    /**
     * The priority in the asset's own file, or -1 when it cannot be read.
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

    /** What the key row's search box answers for a word — see {@code InputBinding.keySearch}. */
    @SuppressWarnings("unchecked")
    private static List<String> keySearch(TestContext ctx, String word) {
        var search = firstOfType(view(ctx),
                com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator.class);
        List<String> hits = new ArrayList<>();
        if (search != null) {
            ((com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator<String>) search)
                    .search(word, hits::add);
        }
        return hits;
    }

    /**
     * What the first selector row over {@code candidateType} offers.
     *
     * <p>By the type of its candidates rather than by position, because the binding row holds two
     * selectors — the kind, and the key of that kind — and which comes first is a layout decision
     * this should not be pinned to.
     */
    private static List<?> candidatesOf(TestContext ctx, Class<?> candidateType) {
        UIElement root = view(ctx);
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
