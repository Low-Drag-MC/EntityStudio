package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * The editor's own shortcuts: registered, unambiguous, and actually wired to something.
 *
 * <p>A binding fails in two silent ways, and this covers both. It can be registered and never
 * dispatch — the settings page lists it, pressing the key does nothing — and it can be registered on
 * a chord another action already answers to, in which case whichever sorts first wins and the other
 * is dead. Neither shows up as an error anywhere.
 */
@LDLRegisterClient(name = "es_editor_keymap", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EditorKeymapScenario implements UIScenario {

    /** Every id this editor adds. Listed rather than reflected: a missing entry should fail, not vanish. */
    private static final List<ResourceLocation> IDS = List.of(
            ESEditorActions.PLAY_PAUSE, ESEditorActions.TO_START, ESEditorActions.TO_END,
            ESEditorActions.STEP_BACK, ESEditorActions.STEP_FORWARD, ESEditorActions.TOGGLE_LOOP,
            ESEditorActions.SLOWER, ESEditorActions.FASTER,
            ESEditorActions.GIZMO_NONE, ESEditorActions.GIZMO_TRANSLATE,
            ESEditorActions.GIZMO_ROTATE, ESEditorActions.GIZMO_SCALE, ESEditorActions.GIZMO_SPACE);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "keymap").guiScale(2).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.group("every shortcut is registered and bound", g -> g
                        .check("all of them are in the keymap", ctx -> {
                            var keymap = EsUiTest.editor(ctx).keymap;
                            for (var id : IDS) {
                                if (keymap.getAction(id).isEmpty()) {
                                    ctx.log("not registered: " + id);
                                    return false;
                                }
                                if (keymap.bindingsOf(id).isUnbound()) {
                                    ctx.log("registered with no chord: " + id);
                                    return false;
                                }
                            }
                            return true;
                        })
                        .check("and no two actions answer to the same chord", ctx -> {
                            var conflicts = EsUiTest.editor(ctx).keymap.conflicts();
                            for (var conflict : conflicts) {
                                ctx.log("conflict on " + conflict.chord().serialize() + ": "
                                        + conflict.actions().stream().map(a -> a.id().toString()).toList());
                            }
                            return conflicts.isEmpty();
                        }))

                // The gizmo keys, because they are the ones that reach a viewport resolved from the
                // focus chain rather than a panel the action was registered against.
                .group("the gizmo tools answer to Q/W/E/R", g -> g
                        .step("press W", ctx -> press(ctx, GLFW.GLFW_KEY_W))
                        .frames(2)
                        .check("the scene's gizmo moves", ctx -> gizmoMode(ctx) == TransformGizmo.Mode.TRANSLATE)
                        .step("press E", ctx -> press(ctx, GLFW.GLFW_KEY_E))
                        .frames(2)
                        .check("and rotates", ctx -> gizmoMode(ctx) == TransformGizmo.Mode.ROTATE)
                        .step("press R", ctx -> press(ctx, GLFW.GLFW_KEY_R))
                        .frames(2)
                        .check("and scales", ctx -> gizmoMode(ctx) == TransformGizmo.Mode.SCALE)
                        .step("press Q", ctx -> press(ctx, GLFW.GLFW_KEY_Q))
                        .frames(2)
                        .check("and goes away again", ctx -> gizmoMode(ctx) == TransformGizmo.Mode.NONE))

                .group("X flips the gizmo's space", g -> g
                        .step("press X", ctx -> {
                            ctx.put("space_before", gizmoSpace(ctx));
                            press(ctx, GLFW.GLFW_KEY_X);
                        })
                        .frames(2)
                        .check("it is the other one now", ctx -> gizmoSpace(ctx) != ctx.get("space_before")))

                .teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static void press(TestContext ctx, int key) {
        ctx.input().keyDown(key, 0);
        ctx.input().keyUp(key, 0);
    }

    private static TransformGizmo.Mode gizmoMode(TestContext ctx) {
        return EsUiTest.editor(ctx).sceneView.sceneEditor.getTransformGizmo().getMode();
    }

    private static TransformGizmo.Space gizmoSpace(TestContext ctx) {
        return EsUiTest.editor(ctx).sceneView.sceneEditor.getTransformGizmo().getSpace();
    }
}
