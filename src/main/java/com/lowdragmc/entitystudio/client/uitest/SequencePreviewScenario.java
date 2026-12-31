package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.entitystudio.client.sequence.SequenceEye;
import com.lowdragmc.entitystudio.core.montage.DynamicMontage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.dev.SequenceDemo;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.ClipSet;
import com.lowdragmc.entitystudio.gui.editor.example.FirstPersonExample;
import com.lowdragmc.entitystudio.gui.editor.example.SequenceExample;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCodec;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePayloads;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.gameobject.emitter.IParticleEmitter;
import com.lowdragmc.photon.core.mixins.accessor.ParticleEngineAccessor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A sequence's editor preview (doc 69 §6) as each picture has it while its editor drags the playhead or changes the
 * sequence: the editor's own packets, sent without its screen.
 */
@LDLRegisterClient(
        name = "es_sequence_preview",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SequencePreviewScenario implements UIScenario {

    private static final ResourceLocation LOOK = PrefabLoader.defaultId("ui_test_sequence_preview_look");

    /** Not the example's own name: the library's copy of it is left as it is. */
    private static final String WALKER = "ui_test_sequence_preview_walker";

    private static final ResourceLocation WALKER_REF = PrefabLoader.defaultId(WALKER);
    private static final ResourceLocation STANDER_REF = PrefabLoader.defaultId(WALKER + "_stander");

    /** A role with a stand-in, and a body the server spawns. */
    private static final String GATE = "gate";

    private static final String BRAZIER = "brazier";

    /** The effects, each told from the others by how many blocks over the sequence's origin it is put. */
    private static final int GATE_STRETCH = 2;

    private static final int GATE_BURST = 3;
    private static final int BRAZIER_STRETCH = 4;

    /** Of no length: once begun it is there whatever the playhead does, but for going to before it. */
    private static final int BRAZIER_BURST = 5;

    private static final int[] EFFECTS = {GATE_STRETCH, GATE_BURST, BRAZIER_STRETCH, BRAZIER_BURST};

    private static final float DURATION = 30f;
    private static final float BURST_AT = 3f;
    private static final float HELD_AT = 5f;
    private static final float NEXT_SECTION = 8f;
    private static final float SOON = 2f;

    private static final String STANDER = "stander";
    private static final String MOVER = "mover";
    private static final String AT_REST = "es.sequence_preview_at_rest";
    private static final float CLIP_AT = 1f;
    private static final String[] BONES = {"Head", "Hand_R", "Hand_L"};

    private static final String CAMERA = "camera";

    /** What one picture has of the preview. */
    private record Picture(long tick, int playback, boolean hasBrazier, int[] effects, int brazier) {}

    /** What one picture was looked at through, and from where. */
    private record View(Entity through, Vec3 from, float yaw, float pitch) {}

    private final List<Picture> pictures = new ArrayList<>();
    private int requests;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "sequence")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("take the scenario's prefabs back out", ctx -> List.of(LOOK, WALKER_REF, STANDER_REF)
                .forEach(each -> PrefabLoader.fileFor(each).delete()));
        s.teardown("stop whatever plays", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> {
                    server.getPlayerList().getPlayers().forEach(SequencePreviews::close);
                    server.getAllLevels().forEach(Sequences::stopAll);
                });
            }
        });
        EsUiTest.openEditorWithProject(s);
        s.step("a body of two blocks, and a character with a mover and without", ctx -> {
            ctx.require("written", PrefabLoader.write(LOOK, SequenceExample.look(LOOK.getPath())));
            CharacterExample.install(
                    FirstPersonExample.SOURCE,
                    ClipSet.MC_MAN,
                    WALKER,
                    true,
                    root -> {
                        CharacterMovementComponent mover = root.getComponent(CharacterMovementComponent.class);
                        ctx.require("the character has a mover", mover != null);
                        root.removeComponent(mover);
                        ctx.require("written", PrefabLoader.write(STANDER_REF, root));
                        root.addComponent(mover);
                    },
                    null,
                    false);
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.setGameMode(GameType.CREATIVE);
        effects(s);
        throughItsCamera(s);
        poses(s);
        s.step("the preview over", ctx -> PacketDistributor.sendToServer(new SequencePreviews.Close()))
                .timeoutMs(15_000)
                .waitUntil(
                        "nothing of it is left",
                        ctx -> shown(ctx.mc()) == null && drawn(ctx.mc()).isEmpty());
        saved(s);
    }

    // ------------------------------------------------------------------------------------------- effects and bodies

    private void effects(ScenarioBuilder s) {
        s.step("show it held, past the bursts", ctx -> show(changed(0, true), HELD_AT, false));
        s.timeoutMs(30_000)
                .waitUntil("each effect there once, on bodies that are there", ctx -> {
                    Picture picture = look(ctx.mc());
                    return SequencePreviews.answered() == requests && isWhole(picture);
                })
                .waitMs(500)
                .screenshot("10_held");
        Consumer<RenderFrameEvent.Pre> watch = event -> pictures.add(look(Minecraft.getInstance()));
        s.step(
                "look at every picture",
                ctx -> NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderFrameEvent.Pre.class, watch));
        s.teardown("look no more", ctx -> NeoForge.EVENT_BUS.unregister(watch));

        s.group("the playhead dragged", g -> {
            meanwhile(g, "drag it back and forth", 2_000, 40, i -> steer(HELD_AT + 0.4f * (float) Math.sin(i * 0.3)));
            checkWhole(g, "⭐ every picture has each effect once, a burst of no length too");
        });

        s.group("changed as it is held, five times a second", g -> {
            meanwhile(g, "change what the gate does", 2_000, 200, i -> show(changed(i, true), HELD_AT, false));
            checkWhole(g, "⭐ every picture has each effect once, and the body the server spawned");
            g.check("⭐ which is one and the same all along", ctx -> oneBrazier(ctx));
        });

        s.group("changed as it plays", g -> {
            g.step("play it", ctx -> PacketDistributor.sendToServer(new SequencePreviews.Steer(HELD_AT, true, false)))
                    .timeoutMs(10_000)
                    .waitUntil("playing on", ctx -> {
                        SequencePlayer shown = shown(ctx.mc());
                        return shown != null && !shown.isPaused() && shown.time() > HELD_AT + 0.3f;
                    })
                    .waitMs(300);
            meanwhile(g, "change what the gate does", 2_000, 200, i -> {
                SequencePlayer shown = shown(Minecraft.getInstance());
                show(changed(100 + i, true), shown == null ? HELD_AT : shown.time(), true);
            });
            checkWhole(g, "⭐ every picture has each effect once, and the body the server spawned");
            g.check("⭐ which is one and the same all along", ctx -> oneBrazier(ctx));
        });

        s.group("put before the bursts", g -> {
            g.step("there", ctx -> {
                pictures.clear();
                PacketDistributor.sendToServer(new SequencePreviews.Steer(1f, false, true));
            });
            g.timeoutMs(10_000)
                    .waitUntil("held there", ctx -> isHeldAt(ctx, 1f))
                    .waitMs(700)
                    .check("⭐ the bursts are gone, the stretches there all along", ctx -> {
                        Picture last = pictures.getLast();
                        ctx.log(said(last));
                        return last.effects[GATE_BURST] == 0
                                && last.effects[BRAZIER_BURST] == 0
                                && noneOf(
                                        ctx,
                                        picture -> picture.effects[GATE_STRETCH] != 1
                                                || picture.effects[BRAZIER_STRETCH] != 1
                                                || picture.effects[GATE_BURST] > 1
                                                || picture.effects[BRAZIER_BURST] > 1);
                    });
        });

        s.group("the spawned body taken out of the sequence", g -> {
            g.step("back past the bursts", ctx -> steer(HELD_AT))
                    .timeoutMs(10_000)
                    .waitUntil("all there again", ctx -> isHeldAt(ctx, HELD_AT) && isWhole(look(ctx.mc())))
                    .waitMs(300);
            g.step("take it out", ctx -> {
                        pictures.clear();
                        show(changed(0, false), HELD_AT, false);
                    })
                    .timeoutMs(10_000)
                    .waitUntil(
                            "shown without it",
                            ctx -> SequencePreviews.answered() == requests
                                    && !pictures.isEmpty()
                                    && !pictures.getLast().hasBrazier)
                    .waitMs(700)
                    .check("⭐ its effects go with it, by the next tick, and the gate's stay", ctx -> {
                        List<Picture> without = pictures.stream()
                                .filter(picture -> !picture.hasBrazier)
                                .toList();
                        long since = without.getFirst().tick;
                        long lasted = without.stream()
                                .filter(picture ->
                                        picture.effects[BRAZIER_STRETCH] > 0 || picture.effects[BRAZIER_BURST] > 0)
                                .mapToLong(picture -> picture.tick - since)
                                .max()
                                .orElse(-1);
                        ctx.log("last seen in tick " + lasted + " of " + without.size() + " pictures without it");
                        return lasted <= 1
                                && noneOf(
                                        ctx,
                                        picture ->
                                                picture.effects[GATE_STRETCH] != 1 || picture.effects[GATE_BURST] != 1);
                    });
        });

        s.group("the preview over", g -> g.step(
                        "close it", ctx -> PacketDistributor.sendToServer(new SequencePreviews.Close()))
                .timeoutMs(15_000)
                .waitUntil(
                        "⭐ nothing of it is left, once its sparks have died away",
                        ctx -> shown(ctx.mc()) == null && drawn(ctx.mc()).isEmpty()));
    }

    // ------------------------------------------------------------------------------------------- the view

    /** Given back to the player between two playings, even for no picture, the view begins anew: a cut to a shader pack. */
    private void throughItsCamera(ScenarioBuilder s) {
        List<View> views = new ArrayList<>();
        Consumer<RenderFrameEvent.Post> watch = event -> {
            Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            views.add(new View(camera.getEntity(), camera.getPosition(), camera.getYRot(), camera.getXRot()));
        };
        s.group("changed as it is held and looked through its camera", g -> {
            g.step("show it", ctx -> show(filmed(0), HELD_AT, false));
            g.timeoutMs(30_000)
                    .waitUntil(
                            "looked at through it",
                            ctx -> SequencePreviews.answered() == requests
                                    && isHeldAt(ctx, HELD_AT)
                                    && SequenceEye.isHeld())
                    .waitMs(500)
                    .screenshot("15_through_its_camera")
                    .step("look at every view", ctx -> NeoForge.EVENT_BUS.addListener(watch));
            g.teardown("look at them no more", ctx -> NeoForge.EVENT_BUS.unregister(watch));
            meanwhile(g, "change what the gate does", 2_000, 200, i -> show(filmed(i), HELD_AT, false));
            g.check("⭐ every picture is through one and the same eye, from where the camera is", ctx -> {
                long different = views.stream().distinct().count();
                ctx.log(different + " views in " + views.size() + " pictures, the first " + views.getFirst());
                ctx.require("not the player's own", views.stream().noneMatch(view -> view.through == ctx.mc().player));
                return different == 1;
            });
            g.step("close it", ctx -> PacketDistributor.sendToServer(new SequencePreviews.Close()))
                    .timeoutMs(15_000)
                    .waitUntil(
                            "⭐ the view is the player's again",
                            ctx -> !SequenceEye.isHeld() && ctx.mc().getCameraEntity() == ctx.mc().player);
        });
    }

    private static Sequence filmed(int change) {
        return Sequence.builder()
                .duration(DURATION)
                .role(
                        GATE,
                        LOOK.toString(),
                        body -> body.transform(keys -> keys.at(0f, -1.5f, 0f, 3f + 0.02f * (change % 10))))
                .camera(
                        CAMERA,
                        camera -> camera.transform(
                                keys -> keys.at(0f, 2f, 1.6f, 0f).facing(0f, 30f, 5f)))
                .cameraCut(shots -> shots.shot(CAMERA, 0f, DURATION))
                .build();
    }

    // ------------------------------------------------------------------------------------------- what is shown

    /** The sequence after its {@code change}-th change: the gate stands somewhere else. */
    private static Sequence changed(int change, boolean withBrazier) {
        Sequence.Builder builder = Sequence.builder()
                .duration(DURATION)
                .role(GATE, LOOK.toString(), body -> body.transform(
                                keys -> keys.at(0f, -1.5f, 0f, 3f + 0.02f * (change % 10)))
                        .fx(FxTrack.Section.of(0f, DURATION, SequenceDemo.HIT_EFFECT)
                                .offset(0f, GATE_STRETCH, 0f))
                        .fx(FxTrack.Section.of(BURST_AT, DURATION - BURST_AT, SequenceDemo.HIT_EFFECT)
                                .offset(0f, GATE_BURST, 0f)));
        if (withBrazier) {
            builder.spawn(BRAZIER, LOOK.toString(), body -> body.transform(keys -> keys.at(0f, 1.5f, 0f, 3f))
                    .fx(FxTrack.Section.of(0f, DURATION, SequenceDemo.HIT_EFFECT)
                            .offset(0f, BRAZIER_STRETCH, 0f))
                    .fx(FxTrack.Section.burst(BURST_AT, SequenceDemo.HIT_EFFECT).offset(0f, BRAZIER_BURST, 0f)));
        }
        return builder.build();
    }

    private void show(Sequence sequence, float time, boolean playing) {
        PacketDistributor.sendToServer(new SequencePreviews.Show(
                ++requests, SequenceCodec.write(sequence), time, playing, Map.of(), null, null));
    }

    private static void steer(float time) {
        PacketDistributor.sendToServer(new SequencePreviews.Steer(time, false, true));
    }

    /** Does something every {@code eachMs} for {@code ms}, keeping the pictures from its first time on. */
    private void meanwhile(ScenarioBuilder s, String what, long ms, long eachMs, IntConsumer something) {
        int[] done = new int[1];
        s.timeoutMs(ms + 30_000).waitUntil(what, ctx -> {
            if (done[0] == 0) {
                pictures.clear();
            }
            if (ctx.elapsedMs() >= done[0] * eachMs && ctx.elapsedMs() < ms) {
                something.accept(++done[0]);
            }
            // and some pictures after the last
            return ctx.elapsedMs() > ms + 400;
        });
        s.check("there was enough to look at", ctx -> {
            long ticks = pictures.getLast().tick - pictures.getFirst().tick;
            long playbacks =
                    pictures.stream().mapToInt(Picture::playback).distinct().count();
            ctx.log("done " + done[0] + " times: " + pictures.size() + " pictures in " + ticks + " ticks, of "
                    + playbacks + " playbacks");
            // more pictures than ticks, or there are none between a packet and the tick after it
            return done[0] >= 8 && pictures.size() > ticks * 3 / 2;
        });
    }

    private void checkWhole(ScenarioBuilder s, String what) {
        s.check(what, ctx -> noneOf(ctx, picture -> !isWhole(picture)));
    }

    private boolean noneOf(TestContext ctx, Predicate<Picture> wrong) {
        List<Picture> found = pictures.stream().filter(wrong).toList();
        ctx.log(found.size() + " of " + pictures.size() + " pictures are not right"
                + (found.isEmpty() ? "" : ", the first: " + said(found.getFirst())));
        return !pictures.isEmpty() && found.isEmpty();
    }

    private static String said(Picture picture) {
        return "tick " + picture.tick + ", playback " + picture.playback + ", gate " + picture.effects[GATE_STRETCH]
                + " and " + picture.effects[GATE_BURST] + ", brazier " + picture.effects[BRAZIER_STRETCH] + " and "
                + picture.effects[BRAZIER_BURST] + " on body " + picture.brazier;
    }

    private static boolean isWhole(Picture picture) {
        for (int each : EFFECTS) {
            if (picture.effects[each] != 1) {
                return false;
            }
        }
        return picture.brazier >= 0;
    }

    private boolean oneBrazier(TestContext ctx) {
        int[] bodies = pictures.stream().mapToInt(Picture::brazier).distinct().toArray();
        ctx.log(bodies.length + " bodies");
        return bodies.length == 1;
    }

    private static boolean isHeldAt(TestContext ctx, float time) {
        SequencePlayer shown = shown(ctx.mc());
        return shown != null && shown.isPaused() && Math.abs(shown.time() - time) < 1e-3f;
    }

    @Nullable
    private static SequencePlayer shown(Minecraft mc) {
        return mc.level == null
                ? null
                : Sequences.playing(mc.level).stream()
                        .filter(each -> each.id() == SequencePreviews.showing())
                        .findFirst()
                        .orElse(null);
    }

    /** How many of each of {@link #EFFECTS} are drawn, by its number of blocks over {@code ground}. */
    private static int[] counted(Minecraft mc, double ground) {
        int[] effects = new int[BRAZIER_BURST + 1];
        Vector3f at = new Vector3f();
        for (PhotonFxExecutor effect : drawn(mc)) {
            at.set(effect.getRuntime().root.transform().position());
            for (int each : EFFECTS) {
                if (Math.abs(at.y - ground - each) < 0.3) {
                    effects[each]++;
                }
            }
        }
        return effects;
    }

    private static Picture look(Minecraft mc) {
        SequencePlayer shown = shown(mc);
        if (shown == null) {
            return new Picture(-1, -1, true, new int[BRAZIER_BURST + 1], -1);
        }
        int[] effects = counted(mc, shown.origin().position().y);
        Entity brazier = shown.entity(BRAZIER);
        boolean isThere = brazier != null && !brazier.isRemoved() && ESEntityRuntime.bodyTree(brazier) != null;
        return new Picture(
                mc.level.getGameTime(),
                shown.id(),
                shown.sequence().binding(BRAZIER) != null,
                effects,
                isThere ? brazier.getId() : -1);
    }

    /** The effects with a particle in what the particle engine draws: not one it has yet to take in. */
    private static Set<PhotonFxExecutor> drawn(Minecraft mc) {
        Set<PhotonFxExecutor> effects = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Iterable<Particle> queue :
                ((ParticleEngineAccessor) mc.particleEngine).getParticles().values()) {
            for (Particle particle : queue) {
                if (particle instanceof IParticleEmitter emitter
                        && emitter.isAlive()
                        && emitter.getParticleAmount() > 0
                        && emitter.getEffectExecutor() instanceof PhotonFxExecutor effect
                        && effect.getRuntime() != null) {
                    effects.add(effect);
                }
            }
        }
        return effects;
    }

    // ------------------------------------------------------------------------------------------- poses

    private void poses(ScenarioBuilder s) {
        s.group("held, a body is posed by its clip whether it has a mover or not", g -> {
            g.step("two of one character, held before a clip begins", ctx -> {
                String clip = EsUiTest.firstRef(ClipResource.INSTANCE, ClipSet.MC_MAN.attack());
                show(
                        Sequence.builder()
                                .duration(4f)
                                .role(MOVER, WALKER_REF.toString(), body -> clipOn(body, clip, -1f))
                                .role(STANDER, STANDER_REF.toString(), body -> clipOn(body, clip, 1f))
                                .build(),
                        0f,
                        false);
            });
            g.timeoutMs(30_000).waitUntil("both here, posed", ctx -> {
                Vector3f[] mover = bones(ctx, MOVER);
                Vector3f[] stander = bones(ctx, STANDER);
                return SequencePreviews.answered() == requests && mover != null && stander != null;
            });
            g.waitMs(700).step("as they stand", ctx -> ctx.put(AT_REST, bones(ctx, MOVER)));
            for (float into : new float[] {0.3f, 0.5f}) {
                float at = CLIP_AT + into;
                g.step("put at " + at + " s", ctx -> steer(at));
                g.timeoutMs(10_000)
                        .waitUntil("held there", ctx -> isHeldAt(ctx, at))
                        .waitMs(500);
                checkPosed(g);
                g.screenshot("20_posed_at_" + Math.round(at * 10));
            }
            g.step("their trees", ctx -> {
                ctx.put(TREE, tree(shown(ctx.mc()).entity(MOVER)));
                ctx.put(STANDER_TREE, tree(shown(ctx.mc()).entity(STANDER)));
            });
            g.server("their prefabs saved", SequencePreviewScenario::save);
            g.timeoutMs(10_000)
                    .waitUntil("both built anew, posed", ctx -> {
                        PrefabInstance mover = tree(shown(ctx.mc()).entity(MOVER));
                        PrefabInstance stander = tree(shown(ctx.mc()).entity(STANDER));
                        return mover != null
                                && mover != ctx.get(TREE)
                                && stander != null
                                && stander != ctx.get(STANDER_TREE)
                                && bones(ctx, MOVER) != null
                                && bones(ctx, STANDER) != null;
                    })
                    .waitMs(500);
            checkPosed(g);
            g.screenshot("21_posed_once_saved");
        });
    }

    private static void checkPosed(ScenarioBuilder s) {
        s.check("⭐ the one with a mover is in the clip", ctx -> {
            float moved = apart(ctx.get(AT_REST), bones(ctx, MOVER));
            ctx.log("its bones are up to " + moved + " from where they were");
            return moved > 0.15f;
        });
        s.check("⭐ and the one without as well, in the same pose", ctx -> {
            float apart = apart(bones(ctx, MOVER), bones(ctx, STANDER));
            ctx.log("the two are up to " + apart + " apart");
            return apart < 0.02f;
        });
    }

    private static void clipOn(Sequence.BindingBuilder body, String clip, float x) {
        body.standIn(x, 0f, 3f, 180f)
                .animation(MontageSlotTrack.DEFAULT_SLOT, sections -> sections.clip(clip, CLIP_AT, 2f));
    }

    /** Where a role's bones are in its model; null before it is posed here. */
    @Nullable
    private static Vector3f[] bones(TestContext ctx, String role) {
        SequencePlayer shown = shown(ctx.mc());
        AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(shown == null ? null : shown.entity(role));
        if (blueprint == null || blueprint.modelPose() == null || blueprint.poseSkeleton() == null) {
            return null;
        }
        Vector3f[] at = new Vector3f[BONES.length];
        for (int i = 0; i < BONES.length; i++) {
            at[i] = blueprint
                    .modelPose()
                    .matrix(blueprint.poseSkeleton().indexOf(BONES[i]))
                    .getTranslation(new Vector3f());
        }
        return at;
    }

    private static float apart(Vector3f[] a, Vector3f[] b) {
        float most = 0f;
        for (int i = 0; i < a.length; i++) {
            most = Math.max(most, a[i].distance(b[i]));
        }
        return most;
    }

    // ------------------------------------------------------------------------------------------- prefabs saved

    private static final String BODY = "es.sequence_preview_body";
    private static final String TREE = "es.sequence_preview_tree";
    private static final String STANDER_TREE = "es.sequence_preview_stander_tree";
    private static final String KEY = "es.sequence_preview_key";
    private static final String REACHED = "es.sequence_preview_reached";
    private static final String PLAYBACK = "es.sequence_preview_playback";
    private static final String PROP = "prop";

    /**
     * The prefabs saved while a sequence is played, and as one begins: that client is told of the save and of the
     * playing at once, while the trees to be built anew still stand. A playing's effects and animations are on the new
     * ones.
     */
    private void saved(ScenarioBuilder s) {
        s.teardownServer("the body away, and the player's own back", sc -> {
            Integer id = sc.get(BODY);
            Entity body = id == null ? null : sc.level().getEntity(id);
            if (body != null) {
                body.discard();
            }
            IESEntity.of(sc.player()).removeESMount(ESMount.BODY);
        });
        s.group("the prefabs saved while a sequence plays", g -> {
            g.server("a body of one", sc -> {
                StudioEntity body = ESEntities.STUDIO_ENTITY.get().create(sc.level());
                body.setPos(sc.player().position().add(0, 0, 3));
                IESEntity.of(body).addESMount(ESMount.body(LOOK));
                sc.level().addFreshEntity(body);
                sc.put(BODY, body.getId());
            });
            g.timeoutMs(15_000)
                    .waitUntil("it is here", ctx -> tree(body(ctx)) != null)
                    .step("its tree", ctx -> ctx.put(TREE, tree(body(ctx))));
            g.server("saved, and a sequence begun on it", sc -> {
                save(sc);
                Sequences.play(sc.player().serverLevel(), onABody())
                        .bind(GATE, sc.level().getEntity(sc.<Integer>get(BODY)))
                        .origin(sc.player())
                        .start();
            });
            g.timeoutMs(15_000)
                    .waitUntil("⭐ its effects are on the tree built anew", SequencePreviewScenario::onANewTree)
                    .waitMs(300)
                    .check("⭐ and stay", SequencePreviewScenario::hasItsEffects)
                    .step("its tree", ctx -> ctx.put(TREE, tree(body(ctx))));
            g.server("saved as it plays", SequencePreviewScenario::save);
            g.timeoutMs(15_000)
                    .waitUntil("⭐ they are on the next one too", SequencePreviewScenario::onANewTree)
                    .screenshot("30_saved_as_it_plays");
            g.step("a body of this client's own, to be kept", ctx -> {
                PrefabInstance prop = playing(ctx).target(PROP).local();
                ctx.require("it is there", prop != null && !prop.isDestroyed());
                ctx.put(TREE, prop);
            });
            EsUiTest.esCommand(g, "sequence stop");
            g.timeoutMs(15_000)
                    .waitUntil("over here too", ctx -> playing(ctx) == null)
                    .check("⭐ is gone all the same: nobody would take it away", ctx -> ctx.<PrefabInstance>get(TREE)
                            .isDestroyed());
        });

        s.group("a sequence begun on the player before this client moves them", g -> {
            g.server("as their character is put on", sc -> {
                IESEntity.of(sc.player()).addESMount(ESMount.body(WALKER_REF));
                playInTwoSections(sc, SOON);
            });
            nextSectionIsOnTime(g);
            g.server("they ride", sc -> sc.player().startRiding(sc.level().getEntity(sc.<Integer>get(BODY)), true));
            g.timeoutMs(5_000).waitUntil("here too", ctx -> ctx.mc().player.isPassenger());
            g.server("a sequence begun meanwhile", sc -> playInTwoSections(sc, SOON));
            g.timeoutMs(5_000).waitUntil("here too", ctx -> playing(ctx) != null);
            g.server("they get off", sc -> sc.player().stopRiding());
            nextSectionIsOnTime(g);
        });

        s.group("a sequence paused as this client is ahead of it, in a section the server has yet to begin", g -> {
            g.server("begun on the player", sc -> playInTwoSections(sc, SOON));
            g.timeoutMs(15_000)
                    .waitUntil("this client's", ctx -> isPlayedOnceByItsClient(ctx.mc().player))
                    .step("its playback", ctx -> ctx.put(PLAYBACK, playing(ctx)))
                    .waitUntilServer(
                            "near the end of the first section",
                            sc -> Sequences.playing(sc.level()).getFirst().time() > SOON - 0.4f);
            g.server("a tick that takes half a second, and the pause", sc -> {
                SequencePlayer playing = Sequences.playing(sc.level()).getFirst();
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                sc.put(REACHED, sc.<SequencePlayer>get(PLAYBACK).time());
                playing.pause();
            });
            g.timeoutMs(5_000)
                    .check("this client was in the next by then", ctx -> ctx.<Float>get(REACHED) > SOON)
                    .waitUntil(
                            "put back before it",
                            ctx -> playing(ctx).status() == SequencePlayer.Status.PAUSED
                                    && playing(ctx).time() < SOON);
            g.server("on again", sc -> Sequences.playing(sc.level()).getFirst().resume());
            g.timeoutMs(5_000)
                    .waitUntil(
                            "half a second into the next", ctx -> playing(ctx).time() > SOON + 0.5f)
                    .step("this client plays it", ctx -> {
                        MontageInstance played = onlyOneOn(ctx.mc().player);
                        ctx.require("under a key of its own", played != null && played.predictionKey() != 0);
                        ctx.put(KEY, played.predictionKey());
                    })
                    .checkServer(
                            "⭐ and the server, under the same key", sc -> isPlayedOnceUnder(sc.player(), sc.get(KEY)));
            EsUiTest.esCommand(g, "sequence stop");
            g.timeoutMs(15_000).waitUntil("over here too", ctx -> playing(ctx) == null);
        });

        s.group("the prefabs saved as a sequence begins on the player", g -> {
            g.timeoutMs(15_000)
                    .waitUntil("here too, moved by its own client", ctx -> {
                        MovementComponent mover = ESEntityRuntime.drivingMover(ctx.mc().player);
                        return EsUiTest.blueprintOf(ctx.mc().player) != null
                                && mover != null
                                && mover.role() == MovementRole.AUTONOMOUS;
                    })
                    .step("its tree", ctx -> ctx.put(TREE, tree(ctx.mc().player)));
            g.server("saved, and an animation of two sections begun on it", sc -> {
                save(sc);
                playInTwoSections(sc, NEXT_SECTION);
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ played on the tree built anew, by the server, which has not heard this client on it",
                            ctx -> tree(ctx.mc().player) != ctx.get(TREE) && isPlayedOnceUnder(ctx.mc().player, 0))
                    .waitMs(500)
                    .step("claimed all the same", ctx -> {
                        SequencePlayer playing = playing(ctx);
                        PacketDistributor.sendToServer(new SequencePayloads.Claim(
                                playing.id(),
                                playing.sequence().binding(MOVER).id(),
                                0,
                                0,
                                MontagePlayer.nextPredictionKey(),
                                0f));
                    })
                    // on far enough, too, to tell it from one begun anew
                    .waitMs(1_000)
                    .check("⭐ this client leaves it to the server", ctx -> isPlayedOnceUnder(ctx.mc().player, 0))
                    .checkServer("⭐ which goes on with it", sc -> isPlayedOnceUnder(sc.player(), 0));
            savedAsItPlays(g);
            g.timeoutMs(15_000)
                    .waitUntil(
                            "⭐ the next section is this client's own", ctx -> isPlayedOnceByItsClient(ctx.mc().player))
                    .waitMs(1_000);
            savedAsItPlays(g);
            EsUiTest.esCommand(g, "sequence stop");
            g.timeoutMs(15_000).waitUntil("over here too", ctx -> playing(ctx) == null);
        });

        s.group("the prefabs saved as the player looks through a shot", g -> {
            g.server("a sequence with one", sc -> Sequences.play(sc.player().serverLevel(), filmed(0))
                    .origin(sc.player())
                    .viewers(sc.player())
                    .start());
            g.timeoutMs(15_000)
                    .waitUntil(
                            "looked through, their walk and view ignored",
                            ctx -> SequenceEye.isHeld() && isInputIgnored(ctx, 1))
                    .step("their tree", ctx -> ctx.put(TREE, tree(ctx.mc().player)));
            g.server("saved meanwhile", SequencePreviewScenario::save);
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ ignored on the next tree too",
                            ctx -> tree(ctx.mc().player) != ctx.get(TREE) && isInputIgnored(ctx, 1));
            EsUiTest.esCommand(g, "sequence stop");
            g.timeoutMs(15_000)
                    .waitUntil(
                            "⭐ given back with the view",
                            ctx -> playing(ctx) == null && !SequenceEye.isHeld() && isInputIgnored(ctx, 0));
        });
    }

    /**
     * One animation through two sections on the player, the second on from where the first leaves off: the play of the
     * first, ending late here, looks like that of the second.
     */
    private static void playInTwoSections(ServerContext sc, float next) {
        String clip = EsUiTest.firstRef(ClipResource.INSTANCE, ClipSet.MC_MAN.attack());
        String animation = new DynamicMontage(clip, MontageSlotTrack.DEFAULT_SLOT, 0.2f, 0.2f, 60f).ref();
        Sequence sequence = Sequence.builder()
                .duration(DURATION)
                .role(
                        MOVER,
                        body -> body.animation(MontageSlotTrack.DEFAULT_SLOT, sections -> sections.section(
                                        AnimationTrack.Section.montage(animation, 0f, next))
                                .section(AnimationTrack.Section.montage(animation, next, DURATION - next)
                                        .withOffset(next))))
                .build();
        Sequences.play(sc.player().serverLevel(), sequence)
                .bind(MOVER, sc.player())
                .start();
    }

    private static void nextSectionIsOnTime(ScenarioBuilder s) {
        s.timeoutMs(15_000)
                .waitUntil("the first section is the server's", ctx -> isPlayedOnceUnder(ctx.mc().player, 0))
                // the server waits a second for a claim
                .waitUntil(
                        "half a second into the next",
                        ctx -> playing(ctx) != null && playing(ctx).time() > SOON + 0.5f)
                .check("⭐ this client plays it", ctx -> isPlayedOnceByItsClient(ctx.mc().player))
                .checkServer("⭐ and the server with it", sc -> isPlayedOnceByItsClient(sc.player()));
        EsUiTest.esCommand(s, "sequence stop");
        s.timeoutMs(15_000).waitUntil("over here too", ctx -> playing(ctx) == null);
    }

    private static boolean isPlayedOnceByItsClient(Entity body) {
        MontageInstance played = onlyOneOn(body);
        return played != null && played.predictionKey() != 0;
    }

    private static void savedAsItPlays(ScenarioBuilder s) {
        s.step("its key, how far it is, and its tree", ctx -> {
            MontageInstance played = onlyOneOn(ctx.mc().player);
            ctx.require("it plays", played != null && played.position() > 1f);
            ctx.put(KEY, played.predictionKey());
            ctx.put(REACHED, played.position());
            ctx.put(TREE, tree(ctx.mc().player));
        });
        s.server("saved as it plays", SequencePreviewScenario::save);
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ it goes on, on the next tree",
                        ctx -> tree(ctx.mc().player) != ctx.get(TREE)
                                && isPlayedOnceUnder(ctx.mc().player, ctx.get(KEY))
                                && onlyOneOn(ctx.mc().player).position() >= ctx.<Float>get(REACHED))
                .waitMs(500)
                .step("how far it is", ctx -> {
                    ctx.require("⭐ still the one", isPlayedOnceUnder(ctx.mc().player, ctx.get(KEY)));
                    ctx.put(REACHED, onlyOneOn(ctx.mc().player).position());
                })
                .checkServer(
                        "⭐ and on the server's as the same play, as far",
                        sc -> isPlayedOnceUnder(sc.player(), sc.get(KEY))
                                && Math.abs(onlyOneOn(sc.player()).position() - sc.<Float>get(REACHED)) < 0.5f);
    }

    /** @param key 0 for the server's own play */
    private static boolean isPlayedOnceUnder(Entity body, int key) {
        MontageInstance played = onlyOneOn(body);
        return played != null && played.predictionKey() == key;
    }

    private static boolean isInputIgnored(TestContext ctx, int times) {
        ControllerComponent controller = ESEntityRuntime.drivingController(ctx.mc().player);
        return controller != null
                && controller.ignoreMoveInputCount() == times
                && controller.ignoreLookInputCount() == times;
    }

    /** What plays on {@code body}, not on its way out; null for nothing or several. */
    @Nullable
    private static MontageInstance onlyOneOn(Entity body) {
        AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(body);
        List<MontageInstance> playing = blueprint == null
                ? List.of()
                : blueprint.montages().instances().stream()
                        .filter(MontageInstance::isActive)
                        .toList();
        return playing.size() == 1 ? playing.getFirst() : null;
    }

    /** As the editor's save is told: every tree built anew, on both sides. */
    private static void save(ServerContext sc) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), "es reload");
    }

    private static Sequence onABody() {
        Sequence made = Sequence.builder()
                .duration(DURATION)
                .role(GATE, body -> body.fx(FxTrack.Section.of(0f, DURATION, SequenceDemo.HIT_EFFECT)
                                .offset(0f, GATE_STRETCH, 0f))
                        .fx(FxTrack.Section.burst(0f, SequenceDemo.HIT_EFFECT).offset(0f, GATE_BURST, 0f)))
                .spawnOnClient(PROP, LOOK.toString(), tracks -> {})
                .build();
        List<SequenceBinding> kept = made.bindings().stream()
                .map(each -> new SequenceBinding(
                        each.id(),
                        each.name(),
                        each.kind(),
                        each.prefab(),
                        each.clientOnly(),
                        true,
                        each.disabled(),
                        each.settings(),
                        each.tracks()))
                .toList();
        return new Sequence(made.duration(), made.frameRate(), kept, made.tracks(), made.director(), made.preview());
    }

    @Nullable
    private static SequencePlayer playing(TestContext ctx) {
        return Sequences.playing(ctx.mc().level).stream().findFirst().orElse(null);
    }

    @Nullable
    private static Entity body(TestContext ctx) {
        return ctx.mc().level.getEntity(ctx.<Integer>get(BODY));
    }

    @Nullable
    private static PrefabInstance tree(@Nullable Entity body) {
        return ESEntityRuntime.bodyTree(body);
    }

    private static boolean onANewTree(TestContext ctx) {
        PrefabInstance now = tree(body(ctx));
        return now != null && now != ctx.get(TREE) && playing(ctx) != null && hasItsEffects(ctx);
    }

    private static boolean hasItsEffects(TestContext ctx) {
        int[] effects = counted(ctx.mc(), body(ctx).getY());
        return effects[GATE_STRETCH] == 1 && effects[GATE_BURST] == 1;
    }
}
