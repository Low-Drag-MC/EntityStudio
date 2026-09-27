package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.input.ClientKeys;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenInput;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * <b>The Wither Queen, worn and played</b> — every row of the combo table pressed through the real
 * keyboard path, and what each press started read off both the player's client and the server.
 *
 * <p>⚠️ <b>What is asserted is the order moves started in and where each one took over</b>, on both
 * sides. "A montage played" is true of a press that cut the swing before it as well as of one that
 * waited for its blow, so the chain is checked by where the stage before was when the next began —
 * the committed windows end at measured frames ({@link AresMoves}), and a stage that took over
 * anywhere else would say so here. The server's list being the same as the client's is what says the
 * predictions were accepted rather than played and taken back.
 */
@LDLRegisterClient(name = "es_ares_wither_queen", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AresWitherQueenScenario implements UIScenario {

    private static final String MOUNT = "body";
    private static final String BUILT = "es.ares.built";
    private static final String STATES = "es.ares.states";
    private static final String CLIENT_STARTS = "es.ares.client_starts";
    private static final String SERVER_STARTS = "es.ares.server_starts";
    private static final String HANDOVER = "es.ares.handover";
    private static final String SEEN = "es.ares.seen";
    private static final String FROM_XZ = "es.ares.from_xz";
    private static final String STOPPED_AT = "es.ares.stopped_at";

    private static final KeySpec ATTACK = KeySpec.raw(AresWitherQueenInput.ATTACK_KEY);
    private static final KeySpec SKILL = KeySpec.raw(AresWitherQueenInput.SKILL_KEY);
    private static final KeySpec DODGE = KeySpec.raw(AresWitherQueenInput.DODGE_KEY);
    private static final KeySpec BLOCK = KeySpec.raw(AresWitherQueenInput.BLOCK_KEY);
    private static final KeySpec SPRINT = KeySpec.vanilla("key.sprint");
    private static final KeySpec SNEAK = KeySpec.vanilla("key.sneak");

    private static final String LAST_POSITION = "es.ares.last_position";
    private static final String LATEST = "es.ares.latest";
    private static final String DODGE_SECTION = "es.ares.dodge_section";
    private static final String PRESSED_AT = "es.ares.pressed_at";
    private static final String PRESSED_FRAMES = "es.ares.pressed_frames";
    /** Well past the hold's threshold. */
    private static final int HOLD_MS = (int) (AresWitherQueenInput.HOLD_SECONDS * 1000f) + 250;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "abilities")
                .guiScale(2).scenarioTimeoutMs(600_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);

        s.settleMs(1500).step("build the Wither Queen", ctx -> {
            AresWitherQueenExample.Installed built = AresWitherQueenExample.install();
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", set " + built.abilitySetRef());
        });

        s.group("it built what the table says", g -> g
                .check("a montage and an ability for every move, the dodge and the block", ctx -> {
                    int wanted = AresMoves.MOVES.size() + 2;
                    ctx.log(built(ctx).montages().size() + " montages, " + built(ctx).abilities().size()
                            + " abilities, wanted " + wanted);
                    return built(ctx).montages().size() == wanted && built(ctx).abilities().size() == wanted;
                })
                // ⚠️ The rule the whole character is built under: two windows that overlap are on two tracks
                .check("no track of any montage holds two notify states that overlap", ctx -> {
                    List<String> clashes = new ArrayList<>();
                    for (var entry : built(ctx).montages().entrySet()) {
                        Montage montage = AssetLookup.findByRef(MontageResource.INSTANCE, entry.getValue());
                        if (montage == null) {
                            clashes.add(entry.getKey() + ": not in the library");
                            continue;
                        }
                        clashes.addAll(overlaps(entry.getKey(), montage));
                    }
                    ctx.log("clashes: " + clashes);
                    return clashes.isEmpty();
                })
                .check("each stage of the chain is committed until the frame the next one starts from", ctx -> {
                    Map<String, Float> ends = new HashMap<>();
                    for (String stage : List.of("Light1", "Light2", "Light3")) {
                        Montage montage = AssetLookup.findByRef(MontageResource.INSTANCE, built(ctx).montages().get(stage));
                        ends.put(stage, montage == null ? -1f : committedEnd(montage));
                    }
                    ctx.log("committed until " + ends);
                    return near(ends.get("Light1"), 1.05f, 0.01f) && near(ends.get("Light2"), 0.80f, 0.01f)
                            && near(ends.get("Light3"), 0.75f, 0.01f);
                })
                .check("the set grants every one, and only the block from a key", ctx -> {
                    AbilitySetDef set = AssetPickers.find(ESAssetKinds.ABILITY_SET, built(ctx).abilitySetRef());
                    if (set == null) {
                        return false;
                    }
                    long keyed = set.abilities().stream().filter(e -> e.inputId() != AbilitySpec.NO_INPUT).count();
                    AbilitySetDef.Entry last = set.abilities().getLast();
                    ctx.log(set.abilities().size() + " rows, " + keyed + " on an input, the last on " + last.inputId());
                    return set.abilities().size() == AresMoves.MOVES.size() + 2 && keyed == 1
                            && last.inputId() == AresMoves.BLOCK_INPUT;
                }));

        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);

        s.setGameMode(GameType.SURVIVAL)
                .server("walk out to open ground, facing +Z", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 200, z = player.getZ() + 200;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    // ⚠️ the chunk first: an unloaded chunk's heightmap answers the world's floor
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear her", sc -> sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s " + MOUNT + " " + ((AresWitherQueenExample.Installed) sc.get(BUILT)).prefabRef()
                                + " replace"));
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.group("she is worn and steered", g -> {
            g.timeoutMs(20_000).waitUntil("the client is steering its own body",
                    ctx -> EsUiTest.playerMover(ctx) != null
                            && EsUiTest.playerMover(ctx).role() == MovementRole.AUTONOMOUS);
            g.timeoutMs(20_000).waitUntil("her blueprint resolves", ctx -> {
                var blueprint = blueprint(ctx);
                return blueprint != null && blueprint.instance() != null;
            });
            g.timeoutMs(20_000).waitUntil("the server's grants reach her own client", ctx -> {
                AbilitySystemComponent system = clientSystem(ctx);
                return system != null && system.abilities().size() == AresMoves.MOVES.size() + 2;
            });
            g.check("and the block is the one bound to its input", ctx -> {
                AbilitySystemComponent system = clientSystem(ctx);
                return system != null && system.abilitiesWithInputId(AresMoves.BLOCK_INPUT).size() == 1;
            });
            g.timeoutMs(20_000).waitUntil("standing", ctx -> standing(ctx));
            g.screenshot("70_ares_idle");
        });

        locomotion(s);
        normalA(s);
        normalB(s);
        heavyIntoTheThird(s);
        sprintRows(s);
        crouchRows(s);
        skills(s);
        dodges(s);
        interruptions(s);
        block(s);
        walkOutOfTheRecovery(s);
    }

    // ---- locomotion ----

    private static void locomotion(ScenarioBuilder s) {
        s.group("a forward start, walk and stop play their own clips", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("she starts with walk_start", ctx -> reached(ctx, AresWitherQueenExample.WALK_START));
            g.timeoutMs(10_000).waitUntil("and walks", ctx -> reached(ctx, AresWitherQueenExample.WALK));
            g.screenshot("71_ares_walk");
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("she stops with walk_end", ctx -> reached(ctx, AresWitherQueenExample.WALK_END));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, AresWitherQueenExample.IDLE));
            g.check("in that order", ctx -> moving(ctx).equals(List.of(AresWitherQueenExample.WALK_START,
                    AresWitherQueenExample.WALK, AresWitherQueenExample.WALK_END, AresWitherQueenExample.IDLE)));
        });
        s.group("a sideways start and stop cross-fade instead of playing the forward ones", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            g.step("hold A", ctx -> HeldKeys.left(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("she walks", ctx -> reached(ctx, AresWitherQueenExample.WALK));
            g.settleMs(600).step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, AresWitherQueenExample.IDLE));
            g.check("with no forward start or stop in between", ctx ->
                    moving(ctx).equals(List.of(AresWitherQueenExample.WALK, AresWitherQueenExample.IDLE)));
        });
        s.group("a sprint from standing plays run_start into the run", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            g.step("hold W and sprint", ctx -> {
                HeldKeys.forward(ctx.mc().player);
                ClientKeys.hold(SPRINT, 1f);
            });
            g.timeoutMs(10_000).waitUntil("she starts with run_start", ctx -> reached(ctx, AresWitherQueenExample.RUN_START));
            g.timeoutMs(10_000).waitUntil("and runs", ctx -> reached(ctx, AresWitherQueenExample.RUN));
            g.screenshot("72_ares_run");
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stops with walk_end", ctx -> reached(ctx, AresWitherQueenExample.WALK_END));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, AresWitherQueenExample.IDLE));
        });
        s.group("a sprint from a walk plays walk_run into the run", g -> {
            g.step("clear the record", ctx -> ctx.put(STATES, new ArrayList<String>()));
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("she walks", ctx -> reached(ctx, AresWitherQueenExample.WALK));
            g.step("and sprint", ctx -> ClientKeys.hold(SPRINT, 1f));
            g.timeoutMs(10_000).waitUntil("she changes up with walk_run", ctx -> reached(ctx, AresWitherQueenExample.WALK_TO_RUN));
            g.timeoutMs(10_000).waitUntil("and runs", ctx -> reached(ctx, AresWitherQueenExample.RUN));
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> reached(ctx, AresWitherQueenExample.IDLE));
        });
        s.group("standing long enough plays the long idle once", g -> {
            g.timeoutMs(20_000).waitUntil("idle_special",
                    ctx -> AresWitherQueenExample.IDLE_SPECIAL.equals(activeState(ctx)));
            g.screenshot("73_ares_idle_special");
            g.step("and moving ends it", ctx -> HeldKeys.forward(ctx.mc().player));
            g.timeoutMs(10_000).waitUntil("she walks off", ctx -> {
                String state = activeState(ctx);
                return AresWitherQueenExample.WALK_START.equals(state) || AresWitherQueenExample.WALK.equals(state);
            });
            g.step("let go", ctx -> release(ctx));
            g.timeoutMs(10_000).waitUntil("and stands", ctx -> standing(ctx));
        });
    }

    // ---- the chain ----

    private static void normalA(ScenarioBuilder s) {
        s.group("Normal A: four taps, each stage taking over where the one before was drawn to hand over", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage plays", ctx -> position(ctx, "Light1") > 0.3f);
            tap(g, "tap during its swing", ATTACK);
            // ⚠️ No screenshot until the presses are over: a capture stalls a frame for hundreds of
            // milliseconds, and a key held across that frame reads as held that long — a tap turned
            // into a hold, which is a different move
            watch(g, "the second stage plays", ctx -> position(ctx, "Light2") > 0.2f);
            tap(g, "tap", ATTACK);
            watch(g, "the third", ctx -> position(ctx, "Light3") > 0.2f);
            tap(g, "tap", ATTACK);
            watch(g, "and Normal A's last blow", ctx -> position(ctx, "Light4B") > 0f);
            g.screenshot("74_ares_light4b");
            settle(g);
            g.check("four stages in order, on both sides", ctx ->
                    started(ctx, List.of("Light1", "Light2", "Light3", "Light4B")));
            g.check("each queued to its stage's hand-over frame", ctx -> handedOver(ctx, "Light2", 1.05f)
                    && handedOver(ctx, "Light3", 0.80f) && handedOver(ctx, "Light4B", 0.75f));
        });
    }

    private static void normalB(ScenarioBuilder s) {
        s.group("Normal B: three taps and a hold", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage plays", ctx -> position(ctx, "Light1") > 0.3f);
            tap(g, "tap", ATTACK);
            watch(g, "the second", ctx -> position(ctx, "Light2") > 0.2f);
            tap(g, "tap", ATTACK);
            watch(g, "the third", ctx -> position(ctx, "Light3") > 0.1f);
            hold(g, "hold", ATTACK);
            watch(g, "Normal B's last blow", ctx -> position(ctx, "Light4A") > 0f);
            g.screenshot("75_ares_light4a");
            settle(g, 15_000);
            g.check("the hold took the fourth stage's other ending", ctx ->
                    started(ctx, List.of("Light1", "Light2", "Light3", "Light4A")));
            g.check("from the third stage's hand-over frame", ctx -> handedOver(ctx, "Light4A", 0.75f));
        });
    }

    private static void heavyIntoTheThird(ScenarioBuilder s) {
        s.group("the double slash, and a tap after it is the third attack", g -> {
            startRecording(g);
            hold(g, "hold", ATTACK);
            watch(g, "the double slash plays", ctx -> position(ctx, "Heavy") > 0.5f);
            tap(g, "tap during it", ATTACK);
            watch(g, "the third attack follows", ctx -> position(ctx, "Light3") > 0f);
            settle(g);
            g.check("the double slash, then the third attack", ctx -> started(ctx, List.of("Heavy", "Light3")));
            g.check("which waited for the slash to be over", ctx -> {
                Float at = handover(ctx, "Light3");
                ctx.log("the slash was at " + at + " when the third attack took over");
                return at != null && at >= 2.45f;
            });
        });
    }

    private static void sprintRows(ScenarioBuilder s) {
        s.group("with sprint held a tap dashes", g -> {
            startRecording(g);
            g.step("hold sprint", ctx -> ClientKeys.hold(SPRINT, 1f));
            tap(g, "tap", ATTACK);
            watch(g, "the dash attack plays", ctx -> position(ctx, "Dash") > 0f);
            g.step("let go of sprint", ctx -> ClientKeys.hold(SPRINT, 0f));
            settle(g);
            g.check("the dash, and nothing else", ctx -> started(ctx, List.of("Dash")));
        });
        s.group("with sprint held a hold throws the scythe, and a tap after it is the third attack", g -> {
            startRecording(g);
            g.step("hold sprint", ctx -> ClientKeys.hold(SPRINT, 1f));
            hold(g, "hold", ATTACK);
            watch(g, "the scythe flies", ctx -> position(ctx, "Scythe") > 0.3f);
            g.step("let go of sprint", ctx -> ClientKeys.hold(SPRINT, 0f));
            tap(g, "tap", ATTACK);
            watch(g, "the third attack follows", ctx -> position(ctx, "Light3") > 0f);
            settle(g);
            g.check("the scythe, then the third attack", ctx -> started(ctx, List.of("Scythe", "Light3")));
        });
    }

    private static void crouchRows(ScenarioBuilder s) {
        s.group("with crouch held a tap fires the small laser — and she does not crouch", g -> {
            startRecording(g);
            g.step("hold crouch", ctx -> ClientKeys.hold(SNEAK, 1f));
            tap(g, "tap", ATTACK);
            watch(g, "the small laser plays", ctx -> position(ctx, "SmallLaser") > 0f);
            g.check("standing, not crouched", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && !player.isCrouching();
            });
            g.step("let go of crouch", ctx -> ClientKeys.hold(SNEAK, 0f));
            settle(g);
            g.check("the small laser, and nothing else", ctx -> started(ctx, List.of("SmallLaser")));
        });
        s.group("with crouch held a hold fires the big laser, and a tap after it is the third attack", g -> {
            startRecording(g);
            g.step("hold crouch", ctx -> ClientKeys.hold(SNEAK, 1f));
            hold(g, "hold", ATTACK);
            watch(g, "the big laser plays", ctx -> position(ctx, "BigLaser") > 0.5f);
            g.step("let go of crouch", ctx -> ClientKeys.hold(SNEAK, 0f));
            tap(g, "tap", ATTACK);
            // ⚠️⚠️ A hitch while the third attack waits, on purpose. A frame this long leaves the body
            // "not drawn recently", so its montages change from the frame's clock to the tick's — and
            // that change used to end every open notify window and begin it again: the laser's
            // committed tag went and came back, and the waiting attack took the gap and cut the laser
            // at 0.78 s. A screenshot here did it by accident; this does it every time
            g.step("a hitch while it waits", ctx -> {
                try {
                    Thread.sleep(600);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            g.screenshot("76_ares_big_laser");
            watch(g, "the third attack follows", ctx -> position(ctx, "Light3") > 0f, 12_000);
            settle(g);
            g.check("the big laser, then the third attack", ctx -> started(ctx, List.of("BigLaser", "Light3")));
            g.check("which waited for the laser to be over, hitch and all", ctx -> {
                Float at = handover(ctx, "Light3");
                ctx.log("the laser was at " + at + " when the third attack took over");
                return at != null && at >= 5.6f;
            });
        });
    }

    private static void skills(ScenarioBuilder s) {
        skill(s, "a tap of the skill key is skill A", null, false, "SkillA");
        skill(s, "with sprint held it is skill B", SPRINT, false, "SkillB");
        skill(s, "with crouch held it is skill C", SNEAK, false, "SkillC");
        skill(s, "held, it is the ultimate", null, true, "Ultimate");
    }

    private static void skill(ScenarioBuilder s, String title, @Nullable KeySpec modifier, boolean held, String move) {
        s.group(title, g -> {
            startRecording(g);
            if (modifier != null) {
                g.step("hold the modifier", ctx -> ClientKeys.hold(modifier, 1f));
            }
            if (held) {
                hold(g, "hold G", SKILL);
            } else {
                tap(g, "tap G", SKILL);
            }
            watch(g, move + " plays", ctx -> position(ctx, move) > 0.5f);
            g.screenshot("77_ares_" + move.toLowerCase());
            if (modifier != null) {
                g.step("let go of the modifier", ctx -> ClientKeys.hold(modifier, 0f));
            }
            settle(g, 15_000);
            g.check(move + ", and nothing else", ctx -> started(ctx, List.of(move)));
        });
    }

    // ---- the dodge ----

    private static void dodges(ScenarioBuilder s) {
        dodge(s, "forward", 1f, 0f, "F");
        dodge(s, "back", -1f, 0f, "B");
        dodge(s, "left", 0f, 1f, "L");
        dodge(s, "right", 0f, -1f, "R");
        dodge(s, "with nothing held", 0f, 0f, "B");
    }

    private static void dodge(ScenarioBuilder s, String label, float forward, float strafe, String section) {
        s.group("a dodge " + label + " plays its " + section + " section", g -> {
            startRecording(g);
            if (forward != 0f || strafe != 0f) {
                g.step("hold the direction", ctx -> HeldKeys.hold(ctx.mc().player, forward, strafe, false));
                g.settleMs(200);
            }
            tap(g, "tap alt", DODGE);
            // read on the first frame it is seen: with a direction held, the dodge is walked out of as
            // soon as its travel is spent, so by a later check it may already be over
            watch(g, "the dodge plays", ctx -> {
                String playing = section(ctx, AresWitherQueenExample.DODGE);
                if (!playing.isEmpty() && ctx.<String>get(DODGE_SECTION).isEmpty()) {
                    ctx.put(DODGE_SECTION, playing);
                }
                return !playing.isEmpty();
            });
            g.check("in the " + section + " section", ctx -> {
                String played = ctx.get(DODGE_SECTION);
                ctx.log("section " + played);
                return section.equals(played);
            });
            g.step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    private static void interruptions(ScenarioBuilder s) {
        s.group("a dodge cuts an attack short", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the first stage swings", ctx -> position(ctx, "Light1") > 0.3f);
            tap(g, "tap alt", DODGE);
            watch(g, "the dodge takes over", ctx -> position(ctx, AresWitherQueenExample.DODGE) >= 0f);
            settle(g);
            g.check("before the swing's blow was done", ctx -> {
                Float at = handover(ctx, AresWitherQueenExample.DODGE);
                ctx.log("the swing was at " + at + " when the dodge took over");
                return at != null && at < 0.9f;
            });
        });
        s.group("but waits for a skill", g -> {
            startRecording(g);
            tap(g, "tap G", SKILL);
            watch(g, "skill A plays", ctx -> position(ctx, "SkillA") > 0.5f);
            tap(g, "tap alt", DODGE);
            watch(g, "the dodge follows", ctx -> position(ctx, AresWitherQueenExample.DODGE) >= 0f, 10_000);
            settle(g);
            g.check("only once the skill was over", ctx -> {
                Float at = handover(ctx, AresWitherQueenExample.DODGE);
                ctx.log("skill A was at " + at + " when the dodge took over");
                return at != null && at >= 4.3f;
            });
        });
    }

    // ---- the block ----

    private static void block(ScenarioBuilder s) {
        s.group("the block is up while right click is held, and holds her where she stands", g -> {
            startRecording(g);
            g.step("press right click", ctx -> ClientKeys.hold(BLOCK, 1f));
            watch(g, "the block goes up and holds", ctx -> AresMoves.BLOCK_LOOP.equals(section(ctx, AresWitherQueenExample.BLOCK)));
            g.check("holding the blocking tag", ctx -> hasTag(ctx, AresMoves.BLOCKING));
            g.step("and push forward", ctx -> {
                remember(ctx);
                HeldKeys.forward(ctx.mc().player);
                ClientKeys.hold(BLOCK, 1f);
            });
            g.settleMs(1000);
            g.screenshot("78_ares_block");
            g.check("she stays put", ctx -> {
                double moved = moved(ctx);
                ctx.log("moved " + moved + " blocks while blocking");
                return moved < 0.3;
            });
            g.step("let go of everything", ctx -> release(ctx));
            watch(g, "the block comes down", ctx -> AresMoves.BLOCK_END.equals(section(ctx, AresWitherQueenExample.BLOCK)));
            settle(g);
            g.check("and is over", ctx -> !hasTag(ctx, AresMoves.BLOCKING) && !hasTag(ctx, AresMoves.ACTING));
        });
    }

    private static void walkOutOfTheRecovery(ScenarioBuilder s) {
        s.group("moving walks out of a swing's recovery", g -> {
            startRecording(g);
            tap(g, "tap", ATTACK);
            watch(g, "the swing is past its blow and its chain window", ctx -> position(ctx, "Light1") > 1.35f);
            g.step("push forward", ctx -> {
                ctx.put(STOPPED_AT, -1f);
                HeldKeys.forward(ctx.mc().player);
            });
            watch(g, "the swing lets go", ctx -> {
                // any instance, fading or not: the one being let go is the one no longer active
                MontageInstance swing = null;
                var blueprint = blueprint(ctx);
                for (MontageInstance each : blueprint == null ? List.<MontageInstance>of()
                        : blueprint.montages().instances()) {
                    if ((AresWitherQueenExample.PREFIX + "Light1").equals(each.montage().name())) {
                        swing = each;
                    }
                }
                if (swing != null && !swing.isActive() && ctx.<Float>get(STOPPED_AT) < 0f) {
                    ctx.put(STOPPED_AT, swing.position());
                }
                return swing == null || !swing.isActive();
            });
            g.check("long before its end", ctx -> {
                float at = ctx.get(STOPPED_AT);
                ctx.log("the swing was let go at " + at);
                return at > 0f && at < 3f;
            });
            g.step("let go", ctx -> release(ctx));
            settle(g);
        });
    }

    // ---- the recorder ----

    private static void startRecording(ScenarioBuilder g) {
        g.step("start recording", ctx -> {
            ctx.put(CLIENT_STARTS, new ArrayList<String>());
            ctx.put(SERVER_STARTS, new ArrayList<String>());
            ctx.put(HANDOVER, new HashMap<String, Float>());
            ctx.put(SEEN, new HashSet<String>());
            ctx.put(LAST_POSITION, new HashMap<String, Float>());
            // "" for none: the context holds no nulls
            ctx.put("c" + LATEST, "");
            ctx.put("s" + LATEST, "");
            ctx.put(DODGE_SECTION, "");
        });
    }

    /**
     * Notes every move montage that has started since recording began, on the client and on the
     * server, and for each client start where the one it took over from had got to.
     */
    private static void record(TestContext ctx) {
        recordOn(ctx, blueprint(ctx), CLIENT_STARTS, "c", true);
        recordOn(ctx, EsUiTest.blueprintOf(serverPlayer(ctx)), SERVER_STARTS, "s", false);
        trace(ctx, "client", clientSystem(ctx), blueprint(ctx));
        Entity server = serverPlayer(ctx);
        trace(ctx, "server", server == null ? null : AbilitySystems.of(server), EsUiTest.blueprintOf(server));
    }

    private static final List<String> TRACED = List.of(AresMoves.ACTING, AresMoves.QUEUED, AresMoves.COMMITTED,
            AresMoves.CHAIN_1, AresMoves.CHAIN_2, AresMoves.CHAIN_3, AresMoves.FLYING);

    /**
     * One line per change in what a side holds and runs — the tags the table is made of, the moves
     * running, the montages playing — so a chain that stops says where it stopped and on which side.
     */
    private static void trace(TestContext ctx, String side, @Nullable AbilitySystemComponent system,
                              @Nullable AnimationBlueprintComponent blueprint) {
        if (system == null || blueprint == null) {
            return;
        }
        StringBuilder state = new StringBuilder(side).append(':');
        for (String tag : TRACED) {
            int count = system.tagCount(GameplayTag.of(tag));
            if (count > 0) {
                state.append(' ').append(tag.substring(tag.lastIndexOf('.', tag.length() - 3) + 1)).append('=').append(count);
            }
        }
        for (AresMoves.Move move : AresMoves.MOVES) {
            if (system.tagCount(GameplayTag.of(move.committedTag())) > 0) {
                state.append(" [").append(move.name()).append(" committed]");
            }
        }
        state.append(" | running");
        for (var spec : system.abilities()) {
            if (spec.isActive()) {
                String id = spec.def().id();
                state.append(' ').append(id.substring(Math.max(id.lastIndexOf('/'), id.lastIndexOf(':')) + 1));
            }
        }
        state.append(" | playing");
        StringBuilder positions = new StringBuilder();
        for (MontageInstance instance : blueprint.montages().instances()) {
            state.append(' ').append(instance.montage().name()).append(instance.isActive() ? "" : "(out)");
            positions.append(' ').append(String.format("%.2f", instance.position()));
        }
        String key = "es.ares.trace." + side;
        String line = state.toString();
        if (!line.equals(ctx.get(key))) {
            ctx.put(key, line);
            ctx.log(line + " @" + positions);
        }
    }

    /**
     * ⚠️ The hand-over is the position the move before had reached, read on this frame if it is still
     * in the list and otherwise on the last frame it was: a dodge comes in over 0.05 s, and the swing
     * it cuts can be gone from the list by the first frame the dodge is seen.
     */
    private static void recordOn(TestContext ctx, @Nullable AnimationBlueprintComponent blueprint, String list,
                                 String side, boolean handovers) {
        if (blueprint == null) {
            return;
        }
        List<String> starts = ctx.get(list);
        Set<String> seen = ctx.get(SEEN);
        Map<String, Float> lastPosition = ctx.get(LAST_POSITION);
        String latestKey = side + LATEST;
        for (MontageInstance instance : blueprint.montages().instances()) {
            String name = instance.montage().name();
            if (!name.startsWith(AresWitherQueenExample.PREFIX)) {
                continue;
            }
            String key = side + instance.instanceId();
            if (seen.add(key)) {
                String move = name.substring(AresWitherQueenExample.PREFIX.length());
                starts.add(move);
                String before = ctx.get(latestKey);
                if (handovers && lastPosition.containsKey(before)) {
                    Map<String, Float> at = ctx.get(HANDOVER);
                    at.put(move, lastPosition.get(before));
                }
                ctx.put(latestKey, key);
            }
            // the list runs oldest first, so the move before is brought up to date before a new one reads it
            lastPosition.put(key, instance.position());
        }
    }

    private static void watch(ScenarioBuilder g, String label, Predicate<TestContext> until) {
        watch(g, label, until, 10_000);
    }

    private static void watch(ScenarioBuilder g, String label, Predicate<TestContext> until, int timeoutMs) {
        g.timeoutMs(timeoutMs).waitUntil(label, ctx -> {
            record(ctx);
            return until.test(ctx);
        });
    }

    private static void settle(ScenarioBuilder g) {
        settle(g, 12_000);
    }

    /**
     * Everything played out, nothing held, no move running — on <b>both</b> sides, so the next group
     * starts from rest. ⚠️ The server's copy trails the client's, and a montage still fading out there
     * was counted as the next group's first move.
     */
    private static void settle(ScenarioBuilder g, int timeoutMs) {
        g.step("let go of every key", ctx -> release(ctx));
        watch(g, "and she is at rest", ctx -> nothingPlaying(ctx) && !hasTag(ctx, AresMoves.ACTING)
                && serverAtRest(ctx), timeoutMs);
    }

    private static boolean serverAtRest(TestContext ctx) {
        Entity server = serverPlayer(ctx);
        AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(server);
        AbilitySystemComponent system = server == null ? null : AbilitySystems.of(server);
        return (blueprint == null || blueprint.montages().instances().isEmpty())
                && (system == null || !system.hasTag(GameplayTag.of(AresMoves.ACTING)));
    }

    private static boolean started(TestContext ctx, List<String> wanted) {
        List<String> client = ctx.get(CLIENT_STARTS);
        List<String> server = ctx.get(SERVER_STARTS);
        ctx.log("client " + client + ", server " + server + ", hand-overs " + ctx.get(HANDOVER));
        return client.equals(wanted) && server.equals(wanted);
    }

    /** Whether {@code move} took over from the move before it no earlier than {@code frame}, and not much later. */
    private static boolean handedOver(TestContext ctx, String move, float frame) {
        Float at = handover(ctx, move);
        boolean ok = at != null && at >= frame - 0.02f && at <= frame + 0.15f;
        if (!ok) {
            ctx.log(move + " took over at " + at + ", wanted " + frame);
        }
        return ok;
    }

    @Nullable
    private static Float handover(TestContext ctx, String move) {
        Map<String, Float> at = ctx.get(HANDOVER);
        return at.get(move);
    }

    // ---- keys ----

    /**
     * Down for one frame and up. ⚠️ Counted in frames, not slept for: the triggers time a press in real
     * frame time, and a settle of 100 ms that spans a slow frame or two under load had become a hold
     * of more than {@value AresWitherQueenInput#HOLD_SECONDS} s — a hold event, and the wrong move.
     */
    private static void tap(ScenarioBuilder g, String label, KeySpec key) {
        pressFor(g, label, key, 0);
    }

    private static void hold(ScenarioBuilder g, String label, KeySpec key) {
        pressFor(g, label, key, HOLD_MS);
    }

    /** Pressed, watched every frame until {@code ms} have passed and at least one frame has, released. */
    private static void pressFor(ScenarioBuilder g, String label, KeySpec key, int ms) {
        g.step(label, ctx -> {
            record(ctx);
            ClientKeys.hold(key, 1f);
            ctx.put(PRESSED_AT, System.nanoTime());
            ctx.put(PRESSED_FRAMES, 0);
        });
        g.timeoutMs(ms + 10_000).waitUntil(label + " :held", ctx -> {
            record(ctx);
            int frames = ctx.<Integer>get(PRESSED_FRAMES) + 1;
            ctx.put(PRESSED_FRAMES, frames);
            return frames >= 2 && (System.nanoTime() - ctx.<Long>get(PRESSED_AT)) / 1_000_000L >= ms;
        });
        g.step(label + " :let go", ctx -> {
            ClientKeys.hold(key, 0f);
            record(ctx);
        });
    }

    private static void release(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            HeldKeys.release(player);
        }
    }

    // ---- reading her ----

    private static AresWitherQueenExample.Installed built(TestContext ctx) {
        return ctx.get(BUILT);
    }

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    @Nullable
    private static AbilitySystemComponent clientSystem(TestContext ctx) {
        return ctx.mc().player == null ? null : AbilitySystems.of(ctx.mc().player);
    }

    @Nullable
    private static Entity serverPlayer(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var player = ctx.mc().player;
        return server == null || player == null ? null : server.getPlayerList().getPlayer(player.getUUID());
    }

    private static boolean hasTag(TestContext ctx, String tag) {
        AbilitySystemComponent system = clientSystem(ctx);
        return system != null && system.hasTag(GameplayTag.of(tag));
    }

    @Nullable
    private static MontageInstance instance(TestContext ctx, String move) {
        var blueprint = blueprint(ctx);
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if ((AresWitherQueenExample.PREFIX + move).equals(instance.montage().name()) && instance.isActive()) {
                return instance;
            }
        }
        return null;
    }

    /** How far into its montage {@code move} is, or −1 while it is not playing. */
    private static float position(TestContext ctx, String move) {
        MontageInstance instance = instance(ctx, move);
        return instance == null ? -1f : instance.position();
    }

    private static String section(TestContext ctx, String move) {
        MontageInstance instance = instance(ctx, move);
        return instance == null ? "" : instance.currentSection();
    }

    private static boolean nothingPlaying(TestContext ctx) {
        var blueprint = blueprint(ctx);
        return blueprint == null || blueprint.montages().instances().isEmpty();
    }

    private static String activeState(TestContext ctx) {
        var blueprint = blueprint(ctx);
        var instance = blueprint == null ? null : blueprint.instance();
        return instance == null ? "" : instance.activeStateName();
    }

    private static boolean standing(TestContext ctx) {
        String state = activeState(ctx);
        return AresWitherQueenExample.IDLE.equals(state) || AresWitherQueenExample.IDLE_SPECIAL.equals(state);
    }

    /** Notes the state the machine is in, if it changed, and whether it is {@code wanted}. */
    private static boolean reached(TestContext ctx, String wanted) {
        String state = activeState(ctx);
        List<String> states = states(ctx);
        if (!state.isEmpty() && (states.isEmpty() || !states.getLast().equals(state))) {
            states.add(state);
        }
        return wanted.equals(state);
    }

    private static List<String> states(TestContext ctx) {
        List<String> states = ctx.get(STATES);
        return states;
    }

    /**
     * The states seen, from the first that was not standing — the machine can still be in the idle on
     * the frame a key goes down, and that frame says nothing about what the key started.
     */
    private static List<String> moving(TestContext ctx) {
        List<String> states = states(ctx);
        int first = 0;
        while (first < states.size() && (AresWitherQueenExample.IDLE.equals(states.get(first))
                || AresWitherQueenExample.IDLE_SPECIAL.equals(states.get(first)))) {
            first++;
        }
        List<String> seen = states.subList(first, states.size());
        ctx.log("states " + seen);
        return seen;
    }

    private static void remember(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ctx.put(FROM_XZ, player == null ? new double[]{Double.NaN, Double.NaN}
                : new double[]{player.getX(), player.getZ()});
    }

    private static double moved(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        double[] from = ctx.get(FROM_XZ);
        return player == null ? Double.NaN : Math.hypot(player.getX() - from[0], player.getZ() - from[1]);
    }

    // ---- the montages as built ----

    /** Every pair of state notifies that share a track and overlap in time. */
    private static List<String> overlaps(String name, Montage montage) {
        List<String> clashes = new ArrayList<>();
        for (int i = 0; i < montage.notifyCount(); i++) {
            NotifyEvent a = montage.notify(i);
            if (!a.isState()) {
                continue;
            }
            for (int j = i + 1; j < montage.notifyCount(); j++) {
                NotifyEvent b = montage.notify(j);
                if (b.isState() && a.track() == b.track() && a.time() < b.endTime() && b.time() < a.endTime()) {
                    clashes.add(name + " track " + a.track() + ": [" + a.time() + ", " + a.endTime() + "] and ["
                            + b.time() + ", " + b.endTime() + "]");
                }
            }
        }
        return clashes;
    }

    /** Where the committed window on the committed track closes. */
    private static float committedEnd(Montage montage) {
        for (int i = 0; i < montage.notifyCount(); i++) {
            NotifyEvent event = montage.notify(i);
            if (event.isState() && event.track() == 0) {
                return event.endTime();
            }
        }
        return -1f;
    }

    private static boolean near(float actual, float wanted, float tolerance) {
        return Math.abs(actual - wanted) <= tolerance;
    }
}
