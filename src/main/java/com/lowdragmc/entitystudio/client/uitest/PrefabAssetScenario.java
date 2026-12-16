package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectProxy;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.math.ITransform;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A prefab is the editor's document</b>, and bones are ordinary objects in it (design doc 17).
 *
 * <p>Everything goes through the real paths: the file is written where the loader looks, opened the
 * way {@code File &gt; Open} opens it, and the tree comes back through the same serialization an
 * entity will use. A scenario that wrote the file itself would prove nothing about any of that.
 *
 * <p>It used to open a prefab through the resource panel's {@code onEdit}, because a prefab used to
 * be a browsable resource beside the meshes while the editor's <i>project</i> was a separate
 * {@code .esproj} holding a second copy of the same tree. Saving wrote the copy and the game read
 * the original. There is one thing now, and this scenario is what says so.
 *
 * <p>The assertion this exists for is the wrist-weapon case: parent an object under a bone and it
 * rides that bone. That is the whole reason bones are objects rather than a private array inside the
 * animation.
 */
@LDLRegisterClient(
        name = "es_prefab",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PrefabAssetScenario implements UIScenario {

    /** Where the scenario stashes the id it wrote. */
    private static final String PREFAB = "es.prefab_asset_id";

    private static final String ADDED = "es.prefab_added";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "prefab")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // NOT openEditorWithProject: this scenario opens a prefab as its project, and
        // Editor.loadProject prompts ("open in a new editor window?") when one is already open —
        // so an empty project loaded first would leave the fox prefab sitting behind a dialog, and
        // every check below would read the empty tree. That is exactly what happened the first time.
        EsUiTest.openEditor(s);
        EsUiTest.reimportSources(s);

        s.settleMs(800)
                .step("write a prefab built from the fox", ctx -> ctx.put(PREFAB, EsFixtures.createPrefabFromFox()))
                .check("it landed where the loader looks", ctx -> {
                    var id = ctx.<ResourceLocation>get(PREFAB);
                    var file = PrefabLoader.fileFor(id);
                    ctx.log(id + " -> " + file);
                    return file.isFile();
                })
                // the id is the contract: a mount, a command and a nested reference all name a
                // prefab this way, and every one of them resolves through this list
                .check("and it is listed by id", ctx -> PrefabLoader.list().contains(ctx.get(PREFAB)));

        s.settleMs(1200)
                .step("open it the way File > Open does", ctx -> {
                    var file = PrefabLoader.fileFor(ctx.get(PREFAB));
                    try {
                        EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
                    } catch (Exception e) {
                        ctx.require("the prefab opened: " + e, false);
                    }
                })
                .settleMs(600)
                // NOT "prefabRoot() != null" — an open project always has a root, so that would be
                // true for the empty one too and would wait for nothing
                .waitUntil("the prefab's own tree is in the editor", ctx -> {
                    ESObject root = EsUiTest.editor(ctx).prefabRoot();
                    return root != null && !root.childObjects().isEmpty();
                });

        s.group("what came back out of the file", g -> g.check(
                        "its components came back", ctx -> EsUiTest.countComponents(root(ctx)) > 0)
                .check("it has a renderer to draw", ctx -> EsUiTest.findRenderer(root(ctx)) != null)
                // doc 17 §4: bones ARE the object tree — an import writes one object per joint, and
                // they survive the round trip because they are asset content, not a view of a pose
                .check("the asset holds the skeleton as objects", ctx -> {
                    ctx.log("authored objects = " + EsUiTest.countAuthored(root(ctx)));
                    return EsUiTest.countAuthored(root(ctx)) > 20;
                })
                // resolution hangs off the update, not off the draw: a renderer that only resolves
                // while being drawn never sizes its material rows either
                .check("the renderer resolved its mesh", ctx -> {
                    var renderer = EsUiTest.findRenderer(root(ctx));
                    ctx.log("renderer mesh = " + (renderer == null ? null : renderer.mesh()));
                    return renderer != null && renderer.mesh() != null;
                })
                // Names are not unique across sources — two models with a mesh called Cube, or a
                // clip called Walk, are entirely ordinary — and a name reference resolves to
                // whichever the library lists first. That failure is invisible: the asset resolves
                // and the wrong model renders. So the import writes paths, and this says so.
                .check("every reference the import wrote is a path, not a name", ctx -> {
                    List<String> all = new ArrayList<>();
                    root(ctx).forEachInSubtree(object -> {
                        MeshRendererBase renderer = object.getComponent(MeshRendererBase.class);
                        if (renderer != null) {
                            collect(all, renderer.meshName());
                            for (String material : renderer.materials()) {
                                collect(all, material);
                            }
                        }
                        AnimationComponent animation = object.getComponent(AnimationComponent.class);
                        if (animation != null) {
                            collect(all, animation.clipName());
                            collect(all, animation.skeletonRef());
                        }
                    });
                    List<String> names =
                            all.stream().filter(ref -> !ref.startsWith("file(")).toList();
                    // the count, not just the failures: an empty tree would satisfy "no names left"
                    // while asserting nothing at all
                    ctx.log("references written: " + all.size() + ", still in name form: " + names);
                    return all.size() >= 4 && names.isEmpty();
                }));

        s.group("a bone is an ordinary object", g -> g.check(
                                "every joint has an object in the tree", ctx -> midBone(ctx) != null)
                        // ⚠️⚠️ NOTHING is driving it, and this check used to assert the opposite. A bound
                        // joint reads its matrix out of the live pose and ignores its own TRS — so with an
                        // animation on the rig every transform in the Hierarchy was read-only: the
                        // Inspector's fields did nothing and the gizmo dragged nothing, and the only way to
                        // move a bone was to switch the component off. A document is edited, not played.
                        .check("and nothing is driving it: a document is edited, not played", ctx -> {
                            ESObject bone = midBone(ctx);
                            ctx.log("a mid-rig bone = " + (bone == null ? null : bone.name())
                                    + ", driven = "
                                    + (bone != null && bone.transform().isDrivenByPose())
                                    + ", bound = "
                                    + (bone != null && bone.transform().isBoundToJoint()));
                            return bone != null
                                    && !bone.transform().isDrivenByPose()
                                    && !bone.transform().isBoundToJoint();
                        })
                        // …which is the consequence an author sees: the number they type is where it goes.
                        .check("so moving it moves it", ctx -> {
                            ESObject bone = midBone(ctx);
                            if (bone == null) {
                                return false;
                            }
                            Vector3f before = new Vector3f(bone.transform().worldPosition());
                            Vector3f was = new Vector3f(bone.transform().localPosition());
                            bone.transform().localPosition(was.x, was.y + 0.25f, was.z);
                            Vector3f after = new Vector3f(bone.transform().worldPosition());
                            bone.transform().localPosition(was.x, was.y, was.z);
                            ctx.log("moving the bone up a quarter block moved it " + before.distance(after));
                            return Math.abs(before.distance(after) - 0.25f) < 1e-3f;
                        })
                        // the wrist-weapon case, which is the entire point of the revised D3
                        .check("an object parented under a bone rides it", ctx -> {
                            ESObject bone = midBone(ctx);
                            if (bone == null) {
                                return false;
                            }
                            ESObject probe = new ESObject("Probe");
                            bone.addChild(probe);
                            Vector3f boneWorld = new Vector3f(bone.transform().worldPosition());
                            boolean rides = probe.transform().worldPosition().distance(boneWorld) < 1e-4f;
                            probe.setParent(null, false);
                            return rides && boneWorld.lengthSquared() > 1e-6f;
                        }))
                .screenshot("70_prefab_opened");

        s.group("editing and saving", g -> g.settleMs(600)
                .step("add an object and save", ctx -> {
                    root(ctx).addChild(new ESObject("Marker"));
                    ctx.check("saving wrote the file", EsUiTest.editor(ctx).saveDocument());
                })
                .check("the edit is in the file, not just in memory", ctx -> {
                    var id = ctx.<ResourceLocation>get(PREFAB);
                    ESObject reread = new PrefabFile(PrefabLoader.fileFor(id)).readTree();
                    ctx.log("re-read prefab children = "
                            + (reread == null ? -1 : reread.childObjects().size()));
                    return reread != null
                            && reread.childObjects().stream().anyMatch(child -> "Marker".equals(child.name()));
                }));

        // the scene holds the tree as one object, its root's (doc 79 §6.18.5): an object added while the document is
        // open is in the viewport at once, its gizmo on it when it is selected, with nothing mirrored to catch up
        s.group("the viewport following edits", g -> g.step("add an object and select it", ctx -> {
                    ESObject added = new ESObject("Added");
                    root(ctx).addChild(added);
                    ctx.put(ADDED, added);
                    EsUiTest.prefab(ctx).hierarchyView.select(added);
                })
                .timeoutMs(2_000)
                .waitUntil(
                        "the gizmo moves it",
                        ctx -> gizmoTarget(ctx) == ctx.<ESObject>get(ADDED).transform())
                .check(
                        "in the viewport",
                        ctx -> EsUiTest.prefab(ctx).sceneView.adapter.shows(ctx.get(ADDED)))
                .check("the scene holds the tree as one object", ctx -> onlyTheRootInTheScene(ctx))
                .step("take it away, the root selected", ctx -> {
                    ctx.<ESObject>get(ADDED).setParent(null, false);
                    EsUiTest.prefab(ctx).hierarchyView.select(root(ctx));
                })
                .timeoutMs(2_000)
                .waitUntil(
                        "the gizmo on the root",
                        ctx -> gizmoTarget(ctx) == root(ctx).transform())
                .check(
                        "no longer in the viewport",
                        ctx -> !EsUiTest.prefab(ctx).sceneView.adapter.shows(ctx.get(ADDED)))
                .check("still the tree as one object", ctx -> onlyTheRootInTheScene(ctx)));

        // ---- the Hierarchy's eye is this session's, and the object's switches are the asset's ----
        //
        // These were one flag. Turning an object off in the Hierarchy to look at what was behind it
        // wrote that into the .esprefab AND hid it in the game, for everyone, until somebody worked
        // out why. Three questions — is it running, is it drawn, can I see it while I work — wearing
        // one boolean.
        //
        // ⚠️ Asserted on the SAVED BYTES, never on a screenshot. "Nothing is drawn" is what a
        // correct hide and a broken viewport look like from the outside, and this project has been
        // green over an empty field twice already.
        s.group("hiding something to look behind it is not editing it", g -> g.settleMs(300)
                // the actual button, not the thing it is supposed to call: a rewire back to
                // setVisible would satisfy any test that called EditorVisibility itself
                .click("#es_eye_Marker")
                .check("the eye hid it for this session", ctx -> {
                    ESObject marker = root(ctx).findByName("Marker");
                    return marker != null && EditorVisibility.isHidden(marker);
                })
                .check("without touching the object's own switches", ctx -> {
                    ESObject marker = root(ctx).findByName("Marker");
                    ctx.log("marker visible=" + (marker != null && marker.isVisible()) + " enabled="
                            + (marker != null && marker.isEnabled()));
                    return marker != null && marker.isVisible() && marker.isEnabled();
                })
                .step(
                        "save with it hidden",
                        ctx -> ctx.check(
                                "saving wrote the file", EsUiTest.editor(ctx).saveDocument()))
                .check("and the file says nothing about it — the eye never reached the asset", ctx -> {
                    var id = ctx.<ResourceLocation>get(PREFAB);
                    ESObject reread = new PrefabFile(PrefabLoader.fileFor(id)).readTree();
                    ESObject marker = reread == null ? null : reread.findByName("Marker");
                    ctx.log("on disk: visible=" + (marker != null && marker.isVisible()) + " enabled="
                            + (marker != null && marker.isEnabled()));
                    return marker != null && marker.isVisible() && marker.isEnabled();
                })
                // and the other direction: the asset's own switches DO reach the file, or the split
                // would be "the eye does nothing" rather than "the eye is separate"
                .step("switch the object itself off and save", ctx -> {
                    ESObject marker = root(ctx).findByName("Marker");
                    marker.setVisible(false);
                    marker.setEnabled(false);
                    ctx.check("saving wrote the file", EsUiTest.editor(ctx).saveDocument());
                })
                .check("that IS in the file", ctx -> {
                    var id = ctx.<ResourceLocation>get(PREFAB);
                    ESObject reread = new PrefabFile(PrefabLoader.fileFor(id)).readTree();
                    ESObject marker = reread == null ? null : reread.findByName("Marker");
                    ctx.log("on disk after switching it off: visible="
                            + (marker != null && marker.isVisible())
                            + " enabled=" + (marker != null && marker.isEnabled()));
                    return marker != null && !marker.isVisible() && !marker.isEnabled();
                })
                .step("put it back", ctx -> {
                    ESObject marker = root(ctx).findByName("Marker");
                    marker.setVisible(true);
                    marker.setEnabled(true);
                    EditorVisibility.setHidden(marker, false);
                    EsUiTest.editor(ctx).saveDocument();
                }));

        // ---- editing a prefab and then mounting it, with the editor still open ----
        //
        // The sequence a person actually performs, and the one that crashed the game: open a prefab,
        // select something so the Inspector has a subject, save, and mount it. Instantiating on the
        // client tick deserialised each component, a @ConfigSetter asked the editor to rebuild its
        // panel, and Inspector.clear() ran from inside ClientLevel.tickEntities.
        //
        // Every scenario before this one closes the editor before touching the world, which is why
        // nothing had ever been in this state at all.
        //
        // ⚠️ This is NOT the regression test for that crash, and saying so matters: with the fix
        // reverted, this scenario still passes. The rebuild happens — it simply does not always
        // blow up, because the out-of-bounds is in LDLib2's element registry and depends on state
        // this run does not reach. What pins the fix is InspectorRefreshTest, which asserts the
        // rebuild does not happen at all and IS mutation-verified. This is the smoke test for the
        // state nothing else enters.
        s.group("mounting while the editor is open and something is selected", g -> {
            g.step("select an object, so the Inspector has a subject", ctx -> {
                ESObject bone = root(ctx).childObjects().isEmpty()
                        ? root(ctx)
                        : root(ctx).childObjects().getFirst();
                EsUiTest.prefab(ctx).select(bone);
                ctx.log("selected " + bone.name());
            });
            g.server("mount the prefab we just edited on the player", sc -> sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es mount @s " + MOUNT + " " + sc.get(PREFAB) + " additive"));
            // ⚠️ The wait is what the check is waiting FOR — the mount has to cross to this client
            // and its tick has to build a tree from it — so it hangs off a step of its own.
            // settleMs binds to the NEXT step and waits AFTER that step's body, so as
            // `.settleMs(1500).check(..)` the check ran on the default sixty milliseconds and the
            // second and a half were spent once it had already passed or failed.
            g.settleMs(1500)
                    .step("let the mount reach this client and its tick build a tree", ctx -> {})
                    .check("the client built the tree and the game is still running", ctx -> {
                        var instance = IESEntity.of(ctx.mc().player).esInstance(MOUNT);
                        ctx.log("client instance = " + instance);
                        return instance != null;
                    })
                    .checkServer("and so did the server", sc -> ESEntityRuntime.instance(sc.player(), MOUNT) != null);
        });

        s.teardownServer("unmount", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static final String MOUNT = "edited";

    /** Records a set reference; an empty one is unset, which is neither a path nor a name. */
    private static void collect(List<String> into, String ref) {
        if (!ref.isEmpty()) {
            into.add(ref);
        }
    }

    /** What the viewport's transform gizmo moves. */
    @Nullable
    private static ITransform gizmoTarget(TestContext ctx) {
        return EsUiTest.prefab(ctx).sceneView.sceneEditor.getTransformGizmo().getTargetTransform();
    }

    /** The viewport's scene holds the open tree as one object, its root's proxy, and nothing for the rest. */
    private static boolean onlyTheRootInTheScene(TestContext ctx) {
        var held = EsUiTest.prefab(ctx).sceneView.sceneEditor.getAllSceneObjects();
        ctx.log(held.size() + " scene objects");
        return held.size() == 1 && held.iterator().next() instanceof ESObjectProxy proxy && proxy.data() == root(ctx);
    }

    private static ESObject root(TestContext ctx) {
        ESObject root = EsUiTest.editor(ctx).prefabRoot();
        if (root == null) {
            throw new IllegalStateException("no prefab is open in the editor");
        }
        return root;
    }

    /** An object halfway down the rig — far enough from the root that its world matrix is not identity. */
    @Nullable
    private static ESObject midBone(TestContext ctx) {
        ESObject root = root(ctx);
        IPoseSource poseSource = root.findPoseSource();
        var skeleton = poseSource == null ? null : poseSource.poseSkeleton();
        return skeleton == null
                ? null
                : root.findByName(skeleton.joint(skeleton.jointCount() / 2).name());
    }
}
