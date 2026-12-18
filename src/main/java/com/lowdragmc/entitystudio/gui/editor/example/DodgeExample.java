package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.entity.ActorLibrary;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.triggers.ChordTrigger;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector3f;

/**
 * Dodges worn beside the built-in player, which has no mover: vanilla's movement carries the body, and a dodge's
 * montage carries it the dodge's way, from where the body looks (doc 80 §11.20). One prefab, an Ability Grant and an
 * Input Context:
 *
 * <ul>
 *   <li>the sneak key pressed with W, A, S or D held: a dodge that way from the view, its turn the mover's setting
 *       ({@link RootMotionTurn#MOVER_SETTING}), which with no mover holds the facing from the start. Forward is a long
 *       dash, the others a short step;
 *   <li>B: the same dash, its play allowing the turn ({@link RootMotionTurn#ALLOWED}): the view steers it as it goes;
 *   <li>Left Alt: the same dash any way the movement keys are held, W and A together included: the body turned that
 *       way ({@link BodyFacing}) while the view, the camera and the head keep looking ahead, and back to the view
 *       after.
 * </ul>
 *
 * <p>The built-in player has no dodge among its takes, so each is its crouch ({@value #POSE}) with a travel put on its
 * root here: the example is about which way a dodge goes, not how it looks. Its Pre-mounts put the built-in player on
 * before it, so Play in the editor tries it, on {@link #MOUNT}.
 */
public final class DodgeExample {

    public static final String NAME = "Dodge";
    public static final String MOUNT = "dodge";
    public static final String POSE = "sneak_idle";
    /** Vanilla's, so the dodge follows it when it is rebound. */
    public static final String DODGE_KEY = "key.sneak";
    /** Not R, which the weapon examples worn beside the same body use. */
    public static final String STEER_KEY = "key.keyboard.b";

    public static final String STEER_ABILITY = "esexample:dodge_steered";
    public static final GameplayTag STEER_INPUT = GameplayTag.of("input.esexample.dodge_steered");
    /** Left Alt, a key vanilla leaves free. */
    public static final String ANY_WAY_KEY = "key.keyboard.left.alt";

    public static final String ANY_WAY_ABILITY = "esexample:dodge_any_way";
    public static final GameplayTag ANY_WAY_INPUT = GameplayTag.of("input.esexample.dodge_any_way");
    /** After the travel, how long the montage goes on, blending out. */
    private static final float RECOVER = 0.2f;

    /**
     * A dodge's way, in the model's space: it faces −z, its right is +x.
     *
     * @param key     the vanilla mapping held for it
     * @param blocks  how far it goes
     * @param seconds how long the going takes
     */
    public enum Way {
        FORWARD("Forward", "key.forward", 0f, -1f, 5f, 0.6f),
        BACK("Back", "key.back", 0f, 1f, 3f, 0.35f),
        LEFT("Left", "key.left", -1f, 0f, 3f, 0.35f),
        RIGHT("Right", "key.right", 1f, 0f, 3f, 0.35f);

        public final String label;
        public final String key;
        final float x;
        final float z;
        public final float blocks;
        final float seconds;

        Way(String label, String key, float x, float z, float blocks, float seconds) {
            this.label = label;
            this.key = key;
            this.x = x;
            this.z = z;
            this.blocks = blocks;
            this.seconds = seconds;
        }

        public String ability() {
            return "esexample:dodge_" + name().toLowerCase(Locale.ROOT);
        }

        public GameplayTag input() {
            return GameplayTag.of("input.esexample.dodge_" + name().toLowerCase(Locale.ROOT));
        }
    }

    /** @param prefab the kit; {@code montages} in {@link Way} order */
    public record Built(ResourceLocation prefab, List<String> montages, String keys) {}

    private DodgeExample() {}

    /**
     * Plays one montage for as long as it plays, its root motion's turn as {@code turn} says. To its end, blend-out
     * included, and told of a cut there: ended at the blend-out instead, the copy that reaches it first would stop the
     * other's montage, and a dodge made during the recovery would set off from the view or from the facing held
     * depending on which copy that was.
     */
    private record Dodges(String montage, RootMotionTurn turn) implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            play(run, montage, turn);
        }
    }

    /**
     * The forward dash, any way: the body turned to the way the movement keys are held from the view, and let follow
     * the view again once the dash is over. The view, and so the camera and the head, stay where the player looks.
     * Turned where the player's own client runs it: the server's half of the prediction turns nothing.
     */
    private record TurnsAndDashes(String montage) implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            if (run.getAvatarActorFromActorInfo() instanceof LivingEntity body) {
                // the keys as they are now, a direction pressed in the same frame as the dash included; none held
                // dashes the way the view looks
                Vector3f way = ActorLibrary.getPendingMovementInputVector(body);
                BodyFacing.setFollowsView(body, false);
                BodyFacing.setActorYaw(
                        body, way.lengthSquared() > 1e-6f ? Orientation.yawOf(way.x, way.z) : body.getYRot());
            }
            play(run, montage, RootMotionTurn.MOVER_SETTING);
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            if (run.getAvatarActorFromActorInfo() != null) {
                BodyFacing.setFollowsView(run.getAvatarActorFromActorInfo(), true);
            }
        }
    }

    private static void play(AbilityActivation run, String montage, RootMotionTurn turn) {
        PlayMontageAndWaitTask task = PlayMontageAndWaitTask.playMontageAndWait(
                run,
                "",
                montage,
                1f,
                "",
                true,
                0f,
                true,
                run.system().owner(),
                true,
                0,
                MoveMixMode.OVERRIDE_ALL,
                turn);
        task.onCompleted.add(event -> run.end(false));
        task.onInterrupted.add(event -> run.end(true));
        task.onCancelled.add(event -> run.end(true));
        run.beginTask(task);
    }

    /**
     * The dodges' abilities, which the prefab grants by id: at client setup, so a library that has the prefab from an
     * earlier session dodges as well (the montages are looked up when a dodge is made).
     */
    public static void register() {
        for (Way way : Way.values()) {
            GameplayAbilities.register(
                    way.ability(),
                    AbilitySettings.NONE,
                    () -> new Dodges(montageRef(way), RootMotionTurn.MOVER_SETTING));
        }
        GameplayAbilities.register(
                STEER_ABILITY, AbilitySettings.NONE, () -> new Dodges(montageRef(Way.FORWARD), RootMotionTurn.ALLOWED));
        GameplayAbilities.register(
                ANY_WAY_ABILITY, AbilitySettings.NONE, () -> new TurnsAndDashes(montageRef(Way.FORWARD)));
    }

    /** Where {@link #install} writes the way's montage. */
    static String montageRef(Way way) {
        var library = ResourceFolders.library(MontageResource.INSTANCE);
        if (library == null) {
            throw new IllegalStateException("no library folder for montages");
        }
        return library.createSubPath(NAME + way.label).getPathWithType();
    }

    public static Built install() {
        Clip pose = PlayerModelAssets.INSTANCE.find(ESAssetKinds.CLIP, PlayerModelAssets.clipRef(POSE));
        if (pose == null) {
            throw new IllegalStateException("the built-in player has no " + POSE + " take");
        }
        register();
        List<String> montages = new ArrayList<>();
        InputContextDef context = new InputContextDef();
        List<AbilitySetDef.Entry> abilities = new ArrayList<>();
        for (Way way : Way.values()) {
            String clip = writeAsset(ClipResource.INSTANCE, NAME + way.label, dodgeClip(pose, way));
            montages.add(writeAsset(MontageResource.INSTANCE, NAME + way.label, montage(NAME + way.label, clip, way)));
            abilities.add(new AbilitySetDef.Entry(way.ability(), way.input()));

            // the way's key held is an action of its own, which the dodge key is chorded on
            String held = writeAsset(
                    InputActionResource.INSTANCE,
                    NAME + "Hold" + way.label,
                    new InputActionDef().valueType(InputValueType.BOOL));
            context.bind(new InputBinding(KeySpec.vanilla(way.key), new InputMappingDef(held)));
            String dodge = writeAsset(
                    InputActionResource.INSTANCE,
                    NAME + way.label,
                    new InputActionDef().valueType(InputValueType.BOOL).inputTags(way.input()));
            ChordTrigger whileHeld = new ChordTrigger();
            whileHeld.chordAction = AssetRef.of(held);
            context.bind(new InputBinding(
                    KeySpec.vanilla(DODGE_KEY),
                    new InputMappingDef(dodge).trigger(new PressedTrigger()).trigger(whileHeld)));
        }
        abilities.add(new AbilitySetDef.Entry(STEER_ABILITY, STEER_INPUT));
        String steer = writeAsset(
                InputActionResource.INSTANCE,
                NAME + "Steered",
                new InputActionDef().valueType(InputValueType.BOOL).inputTags(STEER_INPUT));
        context.bind(
                new InputBinding(KeySpec.raw(STEER_KEY), new InputMappingDef(steer).trigger(new PressedTrigger())));
        abilities.add(new AbilitySetDef.Entry(ANY_WAY_ABILITY, ANY_WAY_INPUT));
        String anyWay = writeAsset(
                InputActionResource.INSTANCE,
                NAME + "AnyWay",
                new InputActionDef().valueType(InputValueType.BOOL).inputTags(ANY_WAY_INPUT));
        context.bind(
                new InputBinding(KeySpec.raw(ANY_WAY_KEY), new InputMappingDef(anyWay).trigger(new PressedTrigger())));
        String keys = writeAsset(InputContextResource.INSTANCE, NAME + "Keys", context);

        ESObject root = new ESObject(NAME);
        root.addComponent(new AbilityGrantComponent()).setAbilityEntries(abilities);
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(keys);
        root.addComponent(controls);
        root.setPreMounts(List.of(new PreMount(ESMount.BODY, PlayerPrefab.ID_STRING, ESMountFlags.SKIN)));
        root.setPreMountedAs(MOUNT);
        return new Built(writePrefab(NAME, root), List.copyOf(montages), keys);
    }

    /** The crouch, its root carried {@link Way#blocks} the way's way, fast at first and easing to a stop. */
    static Clip dodgeClip(Clip pose, Way way) {
        float t = way.seconds;
        float duration = Math.max(pose.duration(), t + RECOVER);
        float[] times = {0f, 0.3f * t, 0.6f * t, t, duration};
        float[] reached = {0f, 0.55f, 0.88f, 1f, 1f};
        float[] values = new float[times.length * 3];
        for (int i = 0; i < times.length; i++) {
            values[i * 3] = way.x * way.blocks * reached[i];
            values[i * 3 + 2] = way.z * way.blocks * reached[i];
        }
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, times, values);
        Track[] tracks = new Track[pose.trackCount()];
        for (int i = 0; i < tracks.length; i++) {
            tracks[i] = pose.track(i);
        }
        return pose.withTracks(tracks, duration, new RootMotionTrack(travel, duration))
                .withRootMotionEnabled(true);
    }

    private static Montage montage(String name, String clipRef, Way way) {
        return new Montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        PlayerAnimLayers.SLOT_FULL_BODY,
                        List.of(new MontageSegment(clipRef, 0f, 0f, way.seconds + RECOVER, 1f, 1)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(0.08f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(RECOVER, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
    }
}
