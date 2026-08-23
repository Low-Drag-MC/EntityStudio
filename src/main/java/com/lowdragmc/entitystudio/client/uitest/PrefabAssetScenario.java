package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.PrefabResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Prefabs as library resources, and bones as ordinary objects in them (design doc 17).
 *
 * <p>Everything goes through the real paths: the provider scans the folder, the create flow writes
 * the file, opening routes through {@code onEdit}, and the tree comes back through the same
 * serialization an entity will use. A scenario that wrote the file itself would prove nothing about
 * any of that.
 *
 * <p>The assertion this exists for is the wrist-weapon case: parent an object under a bone and it
 * rides that bone. That is the whole reason bones are objects rather than a private array inside the
 * animation.
 */
@LDLRegisterClient(name = "es_prefab", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PrefabAssetScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "prefab").guiScale(2).scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(800).step("build a prefab from the fox", ctx -> ctx.log(EsFixtures.createPrefabFromFox().toString()))
                .check("the prefab shows up as a library resource", ctx -> {
                    var refs = AssetLookup.listRefs(PrefabResource.INSTANCE);
                    ctx.log("prefabs in the library = " + refs.size());
                    return !refs.isEmpty();
                })
                .check("and resolves by reference like any other asset", ctx -> {
                    var refs = AssetLookup.listRefs(PrefabResource.INSTANCE);
                    return !refs.isEmpty() && AssetLookup.findByRef(PrefabResource.INSTANCE,
                            refs.getFirst().getKey()) != null;
                });

        s.settleMs(1200).step("open it through the container's edit flow", ctx -> {
            var refs = AssetLookup.listRefs(PrefabResource.INSTANCE);
            ctx.require("there is a prefab to open", !refs.isEmpty());
            var provider = EsUiTest.fileProvider(PrefabResource.INSTANCE);
            ctx.require("there is a prefab provider", provider != null);
            var container = PrefabResource.INSTANCE.createResourceProviderContainer(provider);
            container.setEditor(EsUiTest.editor(ctx));
            container.editResource(IResourcePath.parse(refs.getFirst().getKey()));
        }).waitUntil("the prefab tree is in the editor", ctx -> EsUiTest.editor(ctx).prefabRoot() != null);

        s.group("what came back out of the file", g -> g
                .check("its components came back", ctx -> EsUiTest.countComponents(root(ctx)) > 0)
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
                    List<String> names = all.stream().filter(ref -> !ref.startsWith("file(")).toList();
                    // the count, not just the failures: an empty tree would satisfy "no names left"
                    // while asserting nothing at all
                    ctx.log("references written: " + all.size() + ", still in name form: " + names);
                    return all.size() >= 4 && names.isEmpty();
                }));

        s.group("a bone is an ordinary object", g -> g
                .check("every joint has an object in the tree", ctx -> midBone(ctx) != null)
                .check("and the animation is driving it", ctx -> {
                    ESObject bone = midBone(ctx);
                    ctx.log("a mid-rig bone = " + (bone == null ? null : bone.name())
                            + ", driven = " + (bone != null && bone.isDrivenByPose()));
                    return bone != null && bone.isDrivenByPose();
                })
                // the wrist-weapon case, which is the entire point of the revised D3
                .check("an object parented under a bone rides it", ctx -> {
                    ESObject bone = midBone(ctx);
                    if (bone == null) {
                        return false;
                    }
                    ESObject probe = new ESObject("Probe");
                    bone.addChild(probe);
                    Vector3f boneWorld = new Vector3f(bone.worldPosition());
                    boolean rides = probe.worldPosition().distance(boneWorld) < 1e-4f;
                    probe.setParent(null, false);
                    return rides && boneWorld.lengthSquared() > 1e-6f;
                }))
                .screenshot("70_prefab_opened");

        s.group("editing and saving", g -> g
                .settleMs(600).step("add an object and save", ctx -> {
                    root(ctx).addChild(new ESObject("Marker"));
                    ctx.check("saving wrote the file", EsUiTest.editor(ctx).savePrefab());
                })
                // doc 17 §3'.4: ESObject is not a scene object, so an added object only shows up in
                // the viewport if the adapter is actually reconciling the mirror
                .check("the added object reached the scene graph", ctx -> {
                    ESObject marker = root(ctx).findByName("Marker");
                    return marker != null
                            && EsUiTest.editor(ctx).sceneView.adapter.proxyFor(marker) != null;
                })
                .check("and the edit is in the file, not just in memory", ctx -> {
                    var refs = AssetLookup.listRefs(PrefabResource.INSTANCE);
                    var prefab = refs.isEmpty() ? null
                            : AssetLookup.findByRef(PrefabResource.INSTANCE, refs.getFirst().getKey());
                    ESObject reread = prefab == null ? null : prefab.readTree();
                    ctx.log("re-read prefab children = "
                            + (reread == null ? -1 : reread.childObjects().size()));
                    return reread != null && reread.childObjects().stream()
                            .anyMatch(child -> "Marker".equals(child.name()));
                }));

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    /** Records a set reference; an empty one is unset, which is neither a path nor a name. */
    private static void collect(List<String> into, String ref) {
        if (!ref.isEmpty()) {
            into.add(ref);
        }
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
        return skeleton == null ? null
                : root.findByName(skeleton.joint(skeleton.jointCount() / 2).name());
    }
}
