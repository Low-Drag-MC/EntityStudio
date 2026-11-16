package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.degrees;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.fixed;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;

import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.camera.ViewPoint;
import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.runtime.camera.CameraAnchor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Every camera's section, Unreal's {@code APlayerCameraManager::DisplayDebug}: which camera is in charge and of what
 * view target, then the point of view the frame was drawn from ({@code CamLoc}, {@code CamRot}, {@code FOV}); and what
 * Unreal keeps on the manager and we keep on the camera, its pitch limits, saying so when the view is held at one.
 *
 * <p>Client only, and nothing to ask the server: a camera replicates nothing ({@link CameraComponent}'s class note)
 * and a server has no view. A body this client is not looking through has no view here either: the window says only
 * that ({@link #NOT_LOOKED_THROUGH}, the spring arm's words too), and {@code F3 + E} nothing at all, or a card for
 * every player in sight would carry a line saying it has no view.
 *
 * <p>The camera in charge is the first one made for the current perspective on whatever this client looks through, else
 * the first for any ({@code CameraComponent.inCharge}); a second one for the same perspective is ignored without a word
 * anywhere else, so this is where it is said. One for the other perspective, or one for any while this perspective has
 * its own, is not a mistake (doc 67), and says only that.
 */
public final class CameraDebugger implements ComponentDebugger<CameraComponent> {

    public static final CameraDebugger INSTANCE = new CameraDebugger();

    /** How close to a limit the view counts as held at it — {@code Entity.turn}'s own float error is far below. */
    private static final float AT_LIMIT = 0.05f;

    /**
     * The one line the window gives a camera or an arm on a body this client is not looking through — both say it
     * in these words, and {@code F3 + E} says nothing.
     */
    static final DebugLine NOT_LOOKED_THROUGH =
            new DebugLine("  not looked through here — only the client looking " + "through it has a view", DIM);

    private CameraDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.camera";
    }

    /** Where a camera stands with the frame. */
    public enum Standing {
        /** This client is not looking through the body: only the client looking through it has a view. */
        NOT_LOOKED_THROUGH,
        /** The body is looked through, and another camera on it placed the frame. */
        ANOTHER_CAMERA,
        /**
         * The body is looked through, in the perspective this camera is not for: the one for this perspective is in
         * charge, and this one waits for F5 (doc 67). Not a mistake, unlike {@link #ANOTHER_CAMERA}.
         */
        OTHER_PERSPECTIVE,
        /**
         * A camera for any perspective, while the perspective the body is looked through in has a camera of its own,
         * which comes first. Not a mistake either: this one serves the perspective with none.
         */
        HAS_ITS_OWN,
        /** The body is looked through, and no camera of ours placed the frame — switched off, or no frame yet. */
        NOT_PLACED,
        IN_CHARGE
    }

    /**
     * Where the frame was drawn from — the main camera after its setup, which is what was drawn: with no arm
     * of ours in third person, vanilla's own pull-back is in it.
     */
    public record Pov(double x, double y, double z, float yaw, float pitch, float roll) {}

    /**
     * What {@link #describe} reads off this client, as plain data.
     *
     * @param standing    where the camera stands with the frame; nothing else is read unless {@code IN_CHARGE}
     * @param other       the camera in charge instead, for {@code ANOTHER_CAMERA}
     * @param viewTarget  the body's name
     * @param playersOwn  whether the body is the player — else it was handed the view, or is spectated
     * @param firstPerson the player's pick of perspective …
     * @param mirrored    … and, in third person, whether from the front
     * @param pov         where the frame was drawn from
     * @param fov         the camera's own, 0 for the player's
     * @param playerFov   the player's slider
     * @param roll        the camera's own roll
     * @param viewPitch   where the body's view is aimed, degrees
     * @param arm         the arm the lens hangs off, by where it is; null for none
     * @param armPlaced   whether an arm of ours reached back for the frame — else, in third person, vanilla's
     *                    own pulled the camera back
     */
    public record Seen(
            Standing standing,
            String other,
            String viewTarget,
            boolean playersOwn,
            boolean firstPerson,
            boolean mirrored,
            @Nullable Pov pov,
            float fov,
            int playerFov,
            float roll,
            float viewPitch,
            float pitchMin,
            float pitchMax,
            boolean followView,
            @Nullable String arm,
            boolean armPlaced,
            boolean onItsObject) {

        /** Only where it stands — all a camera that is not in charge says. */
        public static Seen only(Standing standing, String other) {
            return new Seen(
                    standing, other, "", false, false, false, null, 0f, 0, 0f, 0f, -90f, 90f, true, null, false, false);
        }
    }

    @Override
    public void describe(DebugContext<CameraComponent> context, List<DebugLine> into) {
        CameraComponent camera = context.local();
        if (camera == null) {
            return;
        }
        lines(seen(camera, context.entity()), into);
    }

    /** One line on {@code F3 + E}, under "You" in third person beside the arm's — the window has the rest. */
    @Override
    public void describeBrief(DebugContext<CameraComponent> context, List<DebugLine> into) {
        CameraComponent camera = context.local();
        if (camera != null) {
            brief(seen(camera, context.entity()), into);
        }
    }

    private static Seen seen(CameraComponent camera, Entity body) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getCameraEntity() != body) {
            return Seen.only(Standing.NOT_LOOKED_THROUGH, "");
        }
        if (!camera.perspective.matches(ESCameraDriver.perspective())) {
            return Seen.only(
                    Standing.OTHER_PERSPECTIVE,
                    camera.perspective == PerspectiveFilter.FIRST_PERSON ? "first person" : "third person");
        }
        CameraComponent placed = ESCameraDriver.placedCamera();
        if (placed != null && placed != camera) {
            boolean ownFirst =
                    camera.perspective == PerspectiveFilter.ANY && placed.perspective != PerspectiveFilter.ANY;
            return Seen.only(ownFirst ? Standing.HAS_ITS_OWN : Standing.ANOTHER_CAMERA, DebugNames.path(placed));
        }
        Camera main = minecraft.gameRenderer.getMainCamera();
        ViewPoint point = ESCameraDriver.viewPointFor(main);
        if (placed == null || point == null) {
            return Seen.only(Standing.NOT_PLACED, "");
        }
        CameraType type = minecraft.options.getCameraType();
        Vec3 at = main.getPosition();
        SpringArmComponent arm = camera.arm();
        return new Seen(
                Standing.IN_CHARGE,
                "",
                DebugNames.entity(body),
                body == minecraft.player,
                type.isFirstPerson(),
                type.isMirrored(),
                new Pov(at.x, at.y, at.z, main.getYRot(), main.getXRot(), main.getRoll()),
                camera.fov,
                minecraft.options.fov().get(),
                camera.roll,
                body.getXRot(),
                camera.pitchMin,
                camera.pitchMax,
                camera.followViewRotation,
                arm == null ? null : DebugNames.path(arm),
                point.armPlaced(),
                camera.anchor == CameraAnchor.OBJECT);
    }

    /**
     * {@code F3 + E}'s line, from what was seen — what {@link #describeBrief} says: where it stands, and for the one in
     * charge how it looks. Nothing for a body this client is not looking through.
     */
    public static void brief(Seen seen, List<DebugLine> into) {
        switch (seen.standing()) {
            case NOT_LOOKED_THROUGH -> {}
            case ANOTHER_CAMERA, OTHER_PERSPECTIVE, HAS_ITS_OWN, NOT_PLACED -> into.add(standing(seen));
            case IN_CHARGE ->
                into.add(new DebugLine(
                        "  in charge  " + perspective(seen)
                                + (seen.armPlaced() ? " on its arm" : "") + "  fov "
                                + (seen.fov() > 0f ? number(seen.fov()) : "the player's " + seen.playerFov()),
                        seen.fov() > 0f ? MODIFIED : WHITE));
        }
    }

    /** The one line a camera that is not in charge says — why not. */
    private static DebugLine standing(Seen seen) {
        return switch (seen.standing()) {
            case NOT_LOOKED_THROUGH -> NOT_LOOKED_THROUGH;
            // ESCameraDriver takes the first one for the perspective, and nothing else says the second is ignored
            case ANOTHER_CAMERA ->
                new DebugLine("  ignored: another camera on this body is in charge — " + seen.other(), BAD);
            case OTHER_PERSPECTIVE -> new DebugLine("  for " + seen.other() + ": not used in this perspective", DIM);
            case HAS_ITS_OWN ->
                new DebugLine("  for any perspective: this one has its own camera — " + seen.other(), DIM);
            case NOT_PLACED -> new DebugLine("  looked through, but no camera of ours placed this frame", DIM);
            case IN_CHARGE -> throw new IllegalStateException("the camera in charge says more than its standing");
        };
    }

    private static String perspective(Seen seen) {
        return seen.firstPerson() ? "first person" : seen.mirrored() ? "third person, from the front" : "third person";
    }

    /** The window's lines, from what was seen — what {@link #describe} says, callable without a game. */
    public static void lines(Seen seen, List<DebugLine> into) {
        if (seen.standing() != Standing.IN_CHARGE) {
            into.add(standing(seen));
            return;
        }
        into.add(new DebugLine("View", HEADING));
        into.add(new DebugLine(
                "  in charge  view target " + seen.viewTarget()
                        + (seen.playersOwn() ? "" : "  (handed the view, or spectated)"),
                WHITE));
        String perspective = perspective(seen);
        String rig;
        if (seen.armPlaced()) {
            rig = "on the arm " + (seen.arm() == null ? "?" : seen.arm()) + (seen.firstPerson() ? " (folded)" : "");
        } else {
            if (seen.firstPerson()) {
                rig = seen.onItsObject() ? "no arm — on its object" : "no arm — at the eyes";
            } else {
                rig = seen.onItsObject()
                        ? "no arm — on its object, pulled back by vanilla's own third person"
                        : "no arm — vanilla's own third person pulls it back";
            }
        }
        into.add(new DebugLine("  " + perspective + "  " + rig, WHITE));

        Pov pov = seen.pov();
        if (pov != null) {
            into.add(new DebugLine("Point of view", HEADING));
            into.add(new DebugLine("  at " + fixed(pov.x()) + ", " + fixed(pov.y()) + ", " + fixed(pov.z()), WHITE));
            into.add(new DebugLine(
                    "  yaw " + degrees(pov.yaw()) + "  pitch " + degrees(pov.pitch()) + "  roll " + degrees(pov.roll()),
                    WHITE));
        }
        // 0 is "no opinion", not a value: the player's slider, which vanilla still widens and narrows
        into.add(new DebugLine(
                seen.fov() > 0f
                        ? "  fov " + number(seen.fov()) + "  (the camera's)"
                        : "  fov the player's (" + seen.playerFov() + ")",
                seen.fov() > 0f ? MODIFIED : WHITE));

        into.add(new DebugLine("Limits", HEADING));
        float pitch = seen.viewPitch();
        // held at a limit this camera set — at vanilla's own ±90 is just looking straight up or down
        boolean held = (seen.pitchMin() > -90f && pitch <= seen.pitchMin() + AT_LIMIT)
                || (seen.pitchMax() < 90f && pitch >= seen.pitchMax() - AT_LIMIT);
        into.add(new DebugLine(
                "  view pitch " + degrees(pitch) + (held ? " held at " : " within ") + "[" + degrees(seen.pitchMin())
                        + ", " + degrees(seen.pitchMax()) + "]",
                held ? MODIFIED : WHITE));
        if (seen.roll() != 0f) {
            into.add(new DebugLine("  roll " + degrees(seen.roll()) + " on top of the aim", MODIFIED));
        }
        if (!seen.armPlaced()) {
            // on an arm the arm follows the view and this flag is not consulted (CameraComponent.followViewRotation)
            into.add(new DebugLine(
                    seen.followView() ? "  follows the view" : "  a fixed shot — looks down its object's -Z",
                    seen.followView() ? DIM : MODIFIED));
        }
    }
}
