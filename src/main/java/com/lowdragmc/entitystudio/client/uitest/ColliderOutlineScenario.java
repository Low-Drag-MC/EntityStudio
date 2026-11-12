package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.AttackRules;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * <b>F3+B draws the colliders too</b>, in the world, on a real body — and they are the shape and in
 * the place they are supposed to be.
 *
 * <h2>⚠️ Why this is not the editor's gizmo</h2>
 *
 * <p>{@code ColliderGizmo} draws in the <b>editor</b>, from the authored offset, in the object's own
 * space. {@code ColliderOutlines} is a different class drawing in <b>level</b> space from where the
 * volume actually is this frame, hooked to vanilla's hitbox switch, in a running game. Everything it
 * can get wrong — the camera offset, the level-space transform, the render stage, the switch — is
 * invisible from the editor, and until this file existed not one line of it was ever executed.
 *
 * <h2>⚠️ Pixels, and a capsule</h2>
 *
 * <p>The assertion reads the frame back rather than asking the model. A wireframe that is queued and
 * never reaches the screen is this project's own worst case — the skeleton editor's bones passed
 * every model-level check while drawing nothing, because a stale vertex-array binding ate them — and
 * "is a line buffer non-empty" would have passed that too.
 *
 * <p>The subject carries a <b>capsule</b> rather than the default box, because the capsule is the
 * shape whose outline is hand-written trigonometry — two rings, four sides and four cap arcs — and a
 * box would have left all of it unrun while looking like coverage.
 */
@LDLRegisterClient(
        name = "es_collider_outline",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ColliderOutlineScenario implements UIScenario {

    private static final String PREFAB = "es.outline.prefab";
    private static final String OFF = "es.outline.pixels_off";
    private static final String ON = "es.outline.pixels_on";
    private static final String AMBER = "es.outline.pixels_amber";
    private static final String AMBER_OFF = "es.outline.pixels_amber_off";
    private static final String RED = "es.outline.pixels_red";
    private static final String RED_OFF = "es.outline.pixels_red_off";
    private static final String WINDOW = "es.outline.window";
    private static final String WALL = "es.outline.wall";

    /** {@code ColliderOutlines.HURT} — the colour a live hurt volume is drawn in. */
    private static final int LIVE = 0x56C271;
    /** {@code ColliderOutlines.ATTACK} — a volume that can hurt somebody. */
    private static final int ATTACKING = 0xFFA53C;
    /** {@code ColliderOutlines.SWINGING} — a volume an open window is sweeping this instant. */
    private static final int SWINGING = 0xFF3C3C;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "collision")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200)
                .step(
                        "author a body carrying a capsule collider",
                        ctx -> ctx.log("prefab " + ctx.put(PREFAB, EsFixtures.createColliderPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        // ⚠️ Spectator and hitboxes off to begin with: the baseline has to be a frame with no
        // outline in it, or "there are green pixels" would be measuring the fox's own colours
        s.setGameMode(GameType.SPECTATOR).step("hitboxes off to start", ctx -> ctx.mc()
                .getEntityRenderDispatcher()
                .setRenderHitBoxes(false));

        s.server("spawn the subject and hold it still", sc -> {
                    ResourceLocation prefab = sc.get(PREFAB);
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
                    sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
                })
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);

        s.settleMs(400)
                .server("stand the camera in front of it", sc -> {
                    var player = sc.player();
                    Entity subject = null;
                    for (Entity entity : sc.level().getAllEntities()) {
                        if (entity instanceof StudioEntity studio) {
                            subject = studio;
                        }
                    }
                    if (subject != null) {
                        player.connection.teleport(
                                subject.getX(), subject.getY() + 1.0, subject.getZ() + 4.0, 180f, 0f);
                    }
                })
                .settleMs(800);

        s.group("the client's tree really carries all its shapes", g -> {
            g.check("a capsule, a box and two spheres, one of which hurts", ctx -> {
                List<ColliderComponent> found = colliders(ctx);
                ctx.log("colliders on the client = "
                        + found.stream()
                                .map(c -> c.shape().kind.name() + "/" + c.objectType())
                                .toList());
                return found.size() == 4
                        && found.stream().anyMatch(c -> c.shape().kind == EsShape.Kind.CAPSULE)
                        && found.stream().anyMatch(c -> c.shape().kind == EsShape.Kind.BOX)
                        && found.stream().anyMatch(c -> c.shape().kind == EsShape.Kind.SPHERE)
                        && found.stream()
                                        .filter(c -> CollisionChannels.ATTACK_ID.equals(c.objectType()))
                                        .count()
                                == 1;
            });
            // ⚠️ In the world, not merely constructed. A collider whose volume never reached the
            // collision world would draw an outline at the origin and this is what says so.
            g.check("and it is in the collision world, where the body is", ctx -> {
                ColliderComponent collider = capsule(ctx);
                var subject = EsUiTest.studioEntity(ctx);
                // ⚠️ The absolute position. The other one is measured from the collision world's
                // origin and comparing it against a level coordinate would be comparing two frames.
                var at = collider.worldPositionAbsolute();
                ctx.log("volume at " + at + ", body at " + subject.position());
                return collider.isInWorld()
                        && Math.abs(at.x - subject.getX()) < 0.5
                        && Math.abs(at.z - subject.getZ()) < 0.5
                        && at.y > subject.getY() + 0.5;
            });
        });

        s.group("with hitboxes off, nothing of ours is drawn", g -> {
            // ⚠️ A baseline per colour, not just for the green one. "There are amber pixels" is not a
            // measurement of anything on a screen holding a textured model, a sky and a hotbar; only
            // "there are more than there were with the drawing off" is. The red one is measured here for
            // the same reason, since its own check below compares against a count taken while a window
            // was open and would not notice a screen that was already that colour.
            g.settleMs(400).step("count each outline colour on screen", ctx -> {
                ctx.put(OFF, EsUiTest.countPixelsOnScreen(LIVE, 12));
                ctx.put(AMBER_OFF, EsUiTest.countPixelsOnScreen(ATTACKING, 12));
                ctx.put(RED_OFF, EsUiTest.countPixelsOnScreen(SWINGING, 12));
                ctx.log("baseline green = " + ctx.get(OFF) + ", amber = " + ctx.get(AMBER_OFF) + ", swinging = "
                        + ctx.get(RED_OFF));
            });
            g.screenshot("20_hitboxes_off");
        });

        // ⚠️⚠️ THE assertion, and the reason this file is a world scenario: the switch is vanilla's
        // own, and the drawing goes through RenderLevelStageEvent with the camera offset applied.
        // Neither of those exists in the editor's viewport.
        s.group("F3+B draws the capsule", g -> {
            g.step(
                    "turn hitboxes on, as F3+B does",
                    ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(true));
            g.settleMs(800).check("the outline's colour appears on screen", ctx -> {
                int on = EsUiTest.countPixelsOnScreen(LIVE, 12);
                int before = ctx.get(OFF);
                ctx.put(ON, on);
                ctx.log("green pixels: " + before + " -> " + on);
                return on > before + 40;
            });
            g.screenshot("21_hitboxes_on");
        });

        // ⚠️⚠️ THROUGH what stands in front, not hidden behind it: a volume is inside the body it wraps,
        // so a depth-tested outline is invisible in exactly the case somebody turns this on for. It
        // was, for a long time — the depth test was switched off around a flush of RenderType.lines(),
        // whose own depth shard switches it back on as it draws — and nothing here could tell, because
        // this subject has no mesh to stand in the way. A wall between the camera and the subject does.
        s.group("the outlines are drawn through what stands in front of them", g -> {
            g.server("put a wall between the camera and the subject", sc -> {
                Entity subject = null;
                for (Entity entity : sc.level().getAllEntities()) {
                    if (entity instanceof StudioEntity studio) {
                        subject = studio;
                    }
                }
                if (subject == null) {
                    return;
                }
                BlockPos centre = BlockPos.containing(subject.getX(), subject.getY() + 1.5, subject.getZ() + 2.0);
                List<BlockPos> at = new ArrayList<>();
                List<BlockState> was = new ArrayList<>();
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dy = -3; dy <= 3; dy++) {
                        BlockPos pos = centre.offset(dx, dy, 0);
                        at.add(pos);
                        was.add(sc.level().getBlockState(pos));
                        sc.level().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                    }
                }
                sc.put(WALL, new Wall(at, was));
            });
            g.timeoutMs(10_000).waitUntil("the client has the wall", ctx -> {
                Wall wall = ctx.get(WALL);
                return wall != null
                        && wall.at().stream()
                                .allMatch(p -> ctx.mc().level.getBlockState(p).is(Blocks.STONE));
            });
            g.settleMs(400).step("let the wall be drawn", ctx -> {});
            g.check("the outlines are still on screen, through it", ctx -> {
                int through = EsUiTest.countPixelsOnScreen(LIVE, 12);
                ctx.log("green pixels behind the wall: " + through + " (in the open " + ctx.get(ON) + ")");
                return through > ctx.<Integer>get(ON) / 2;
            });
            g.screenshot("21b_through_a_wall");
            g.server("take the wall down", ColliderOutlineScenario::takeDownWall);
            g.timeoutMs(10_000).waitUntil("the client has the wall gone", ctx -> {
                Wall wall = ctx.get(WALL);
                return wall == null
                        || wall.at().stream()
                                .noneMatch(p -> ctx.mc().level.getBlockState(p).is(Blocks.STONE));
            });
        });
        s.teardownServer("take the wall down, whatever happened above", ColliderOutlineScenario::takeDownWall);

        // ⚠️⚠️ The other half of the report this round: <i>"F3+B 应该也显示 damage 的 shape 吧"</i>. Two
        // things are damage: a volume sitting on the attack channel (amber, drawn with the rest) and a
        // window that is OPEN — the volume being swept this instant, which in Shape mode is on no
        // collider at all and is reachable from nothing but OpenAttackWindows.
        s.group("a volume that hurts is drawn as one, and an open window redder still", g -> {
            g.settleMs(400).check("the attack channel's volume is amber, not green", ctx -> {
                int amber = EsUiTest.countPixelsOnScreen(ATTACKING, 12);
                int before = ctx.get(AMBER_OFF);
                ctx.put(AMBER, amber);
                ctx.log("amber pixels: " + before + " -> " + amber);
                return amber > before + 40;
            });
            g.screenshot("23_attack_channel");
            g.step("open a real window over that volume, as a Damage Window does", ctx -> {
                ColliderComponent blade = channelled(ctx, CollisionChannels.ATTACK_ID);
                ctx.require("the client's tree has the attack volume", blade != null);
                var subject = EsUiTest.studioEntity(ctx);
                ctx.require("the subject is on the client", subject != null);
                var tree = blade.owner().tree();
                AttackWindow window = Attacks.by(tree)
                        .named("Damage")
                        .activation(1, 0)
                        .authority(false)
                        .rules(new AttackRules().onlyObjectTypes(CollisionChannels.HURT_ID))
                        .volume(blade)
                        .open();
                ctx.require("the window opened", window != null);
                OpenAttackWindows.opened(window);
                ctx.put(WINDOW, window);
            });
            g.settleMs(600).check("the swinging colour appears while it is open", ctx -> {
                int red = EsUiTest.countPixelsOnScreen(SWINGING, 12);
                int before = ctx.get(RED_OFF);
                ctx.put(RED, red);
                ctx.log("swinging pixels: " + before + " -> " + red);
                return red > before + 40;
            });
            g.screenshot("24_window_open");
            g.step("close it, as the notify's end does", ctx -> {
                AttackWindow window = ctx.get(WINDOW);
                if (window != null) {
                    OpenAttackWindows.closed(window);
                }
            });
            // ⚠️ And they go away again, which is what stops "the model happens to be reddish" from
            // passing the check above
            g.settleMs(600).check("and goes with it", ctx -> {
                int red = EsUiTest.countPixelsOnScreen(SWINGING, 12);
                ctx.log("swinging pixels back to " + red + " (was " + ctx.get(RED) + ")");
                return red < ctx.<Integer>get(RED) - 40;
            });
        });

        // ...and back off, which is what stops "the fox happens to be greenish" from passing the
        // check above — the same pixels have to go away again
        s.group("and stops when it is switched off", g -> {
            // ⚠️ In a later GROUP, and idempotent, because the close above is inside the group that
            // opened the window: a check failing between the two aborts the rest of that group, and the
            // entry would outlive the scenario in a process-wide static list that the next scenario in
            // this shard would then be drawing. `closed` is a list removal, so doing it twice is free.
            g.step("hitboxes off again, and no window left open whatever happened above", ctx -> {
                AttackWindow window = ctx.get(WINDOW);
                if (window != null) {
                    OpenAttackWindows.closed(window);
                }
                ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
            });
            g.settleMs(800).check("the colour goes back to the baseline", ctx -> {
                int off = EsUiTest.countPixelsOnScreen(LIVE, 12);
                ctx.log("green pixels back to " + off + " (was " + ctx.get(ON) + ")");
                return off < ctx.<Integer>get(ON) - 40;
            });
            g.screenshot("22_hitboxes_off_again");
        });
    }

    private record Wall(List<BlockPos> at, List<BlockState> was) {}

    /** Puts back what the wall stood on. Safe twice — the teardown runs it again whatever happened. */
    private static void takeDownWall(com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        Wall wall = sc.get(WALL);
        if (wall == null) {
            return;
        }
        for (int i = 0; i < wall.at().size(); i++) {
            sc.level().setBlockAndUpdate(wall.at().get(i), wall.was().get(i));
        }
    }

    /** The capsule one — the volume this scenario's placement checks are about. */
    private static ColliderComponent capsule(TestContext ctx) {
        return colliders(ctx).stream()
                .filter(c -> c.shape().kind == EsShape.Kind.CAPSULE)
                .findFirst()
                .orElseThrow();
    }

    /** The client's collider on that channel, or null — what the window fixture swings. */
    @Nullable
    private static ColliderComponent channelled(TestContext ctx, String channel) {
        return colliders(ctx).stream()
                .filter(c -> channel.equals(c.objectType()))
                .findFirst()
                .orElse(null);
    }

    private static List<ColliderComponent> colliders(TestContext ctx) {
        List<ColliderComponent> found = new ArrayList<>();
        StudioEntity subject = EsUiTest.studioEntity(ctx);
        ESEntityRuntime runtime = subject == null ? null : ESEntityRuntime.of(subject);
        if (runtime != null) {
            for (PrefabInstance tree : runtime.all()) {
                tree.root().getComponentsInChildren(ColliderComponent.class, found);
            }
        }
        return found;
    }
}
