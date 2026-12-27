package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.*;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.runtime.audio.SoundPickers;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredInstantNotify;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Play Sound — Unreal's {@code UAnimNotify_PlaySound}: a registered sound, played once when the playhead crosses the
 * notify, at a bone or at the body, optionally following it.
 *
 * <p>A client class, registered by the client alone ({@link ClientNotifyTypes}; doc 27 §6-5): a dedicated server
 * never learns the id {@value #ID}, and a clip carrying one loads there as an {@code UnknownNotify}. A single-player
 * world's integrated server shares the JVM and the registry and dispatches notifies of its own, which is why
 * {@link #notify} also asks the {@link NotifyEnvironment} which side it is on: the sound must play once.
 *
 * <p>In the editor's preview it plays flat, wherever the camera is, while {@code previewIgnoreAttenuation} is on
 * (Unreal's {@code bPreviewIgnoreAttenuation}, which is off by default there) — and only while the preview is
 * playing: a scrub crosses nothing, by the dispatcher's own rule.
 *
 * <p>The sound is chosen from the game's registry ({@link SoundPickers}): a search box over registered ids and a Play
 * button rather than a text field.
 */
public final class PlaySoundNotify extends ConfiguredInstantNotify implements AttachedNotify {

    public static final String ID = "es:play_sound";
    public static final NotifyType<PlaySoundNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.INSTANT, PlaySoundNotify::new)
                    .color(0xFF7FBFFF)
                    .build());

    /** The sound a fresh notify plays: short, always present. Photon's audio clip starts on it too. */
    public static final String DEFAULT_SOUND = "minecraft:ui.button.click";

    /** The registry id as text — drawn by {@link #buildConfigurator} as a registry search, not as a text field. */
    @Persisted
    private String sound = DEFAULT_SOUND;

    @Configurable(name = "es.notify.volume")
    @ConfigNumber(range = {0, 4})
    private float volume = 1f;

    @Configurable(name = "es.notify.pitch")
    @ConfigNumber(range = {0.5, 2})
    private float pitch = 1f;

    @Configurable(name = "es.notify.category", tips = "es.notify.category.tips")
    private SoundSource category = SoundSource.NEUTRAL;

    @Configurable(name = "es.notify.follow", tips = "es.notify.follow.tips")
    private boolean follow = false;

    @Configurable(name = "es.notify.bone", tips = "es.notify.bone.tips")
    private BoneName bone = BoneName.EMPTY;

    // On where Unreal's is off (UAnimNotify_PlaySound's constructor). The game's camera stays the sound listener
    // while the editor is open (Minecraft.runTick), not the preview's, so with this off a preview sound plays around
    // the preview scene's origin, out of earshot of a player standing anywhere else.
    @Configurable(name = "es.notify.preview_2d", tips = "es.notify.preview_2d.tips")
    private boolean previewIgnoreAttenuation = true;

    public PlaySoundNotify() {}

    public PlaySoundNotify(String sound) {
        setSound(sound);
    }

    public void setSound(String sound) {
        this.sound = sound == null ? "" : sound;
    }

    public void setPitch(float pitch) {
        this.pitch = pitch;
    }

    public void setFollow(boolean follow) {
        this.follow = follow;
    }

    @Override
    public String bone() {
        return bone.name();
    }

    @Override
    public void setBone(String bone) {
        this.bone = BoneName.of(bone);
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /** {@code UAnimNotify_PlaySound::GetNotifyName}: the sound's own name — its path, without the namespace. */
    @Override
    public String label() {
        ResourceLocation id = ResourceLocation.tryParse(sound);
        return id == null ? sound : id.getPath();
    }

    // ---- the rows ---------------------------------------------------------------------------------

    /** The sound as a registry search plus a Play button, then the plain fields. */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // the Play button: once, flat, at the camera — hearing what was picked, not where it will play
        SoundPickers.addSoundPicker(
                father,
                "es.notify.sound",
                "es.notify.sound.tips",
                () -> sound,
                this::setSound,
                event -> Minecraft.getInstance().getSoundManager().play(flat(event)));
        ConfiguratorParser.createConfigurators(father, this);
    }

    // ---- firing ------------------------------------------------------------------------------------

    @Override
    public void notify(NotifyContext ctx) {
        NotifyEnvironment env = ctx.env();
        if (!ClientNotifies.deliversHere(env)) {
            return; // the integrated server's dispatcher: same JVM, same registry, not the side that listens
        }
        SoundEvent event = SoundPickers.registered(sound);
        if (event == null) {
            return; // an id this game does not have: nothing to play, and not worth a stack trace per crossing
        }
        SoundManager sounds = Minecraft.getInstance().getSoundManager();
        if (env.editorPreview()) {
            sounds.play(previewIgnoreAttenuation ? flat(event) : at(event, previewAnchor(ctx)));
            return;
        }
        Entity host = hostOf(ctx);
        if (ClientSoundPlayback.isOutOfEarshot(host, event, volume)) {
            return;
        }
        ESObject body = bodyOf(ctx);
        if (follow && (host != null || body != null)) {
            sounds.play(new Following(event, category, volume, pitch, host, body, ctx.bones(), bone.name()));
            return;
        }
        Vector3f at = new Vector3f();
        sounds.play(locate(ctx.bones(), bone.name(), host, body, at) ? at(event, at) : flat(event));
    }

    private SimpleSoundInstance flat(SoundEvent event) {
        return new SimpleSoundInstance(
                event.getLocation(),
                category,
                volume,
                pitch,
                SoundInstance.createUnseededRandom(),
                false,
                0,
                SoundInstance.Attenuation.NONE,
                0,
                0,
                0,
                true);
    }

    private SimpleSoundInstance at(SoundEvent event, Vector3f at) {
        return new SimpleSoundInstance(
                event.getLocation(),
                category,
                volume,
                pitch,
                SoundInstance.createUnseededRandom(),
                false,
                0,
                SoundInstance.Attenuation.LINEAR,
                at.x,
                at.y,
                at.z,
                false);
    }

    /** A preview that wants attenuation plays at the bone if the preview knows it, else at the origin it stands on. */
    private Vector3f previewAnchor(NotifyContext ctx) {
        Vector3f at = new Vector3f();
        locate(ctx.bones(), bone.name(), null, null, at);
        return at;
    }

    /** The entity the animated object rides on, or null in a preview or a hand-driven test. */
    @Nullable
    private static Entity hostOf(NotifyContext ctx) {
        if (ctx.host() instanceof ESObject object) {
            PrefabInstance tree = object.tree();
            return tree == null ? null : tree.host();
        }
        return null;
    }

    /** The animated object, when it is in a level — on an entity, or in a tree put there by itself. */
    @Nullable
    private static ESObject bodyOf(NotifyContext ctx) {
        return ctx.host() instanceof ESObject object
                        && object.tree() != null
                        && object.tree().level() != null
                ? object
                : null;
    }

    /**
     * Where the sound is: the named bone when the pose knows it, else the entity's centre (Unreal falls back to the
     * component when the socket is missing), else, for a body with no entity under it, where its animated object
     * stands. False when there is nowhere at all.
     */
    static boolean locate(
            BoneLocator bones, String bone, @Nullable Entity host, @Nullable ESObject body, Vector3f out) {
        if (!bone.isEmpty()) {
            Matrix4f world = new Matrix4f();
            if (bones.boneWorld(bone, world)) {
                world.getTranslation(out);
                return true;
            }
        }
        if (host != null) {
            Vec3 centre = host.getBoundingBox().getCenter();
            out.set((float) centre.x, (float) centre.y, (float) centre.z);
            return true;
        }
        if (body != null && body.tree() != null) {
            Vec3 at = body.levelPosition();
            out.set((float) at.x, (float) at.y, (float) at.z);
            return true;
        }
        return false;
    }

    /** {@code bFollow}: re-placed every tick at the bone (or the body) until it ends or the body is gone. */
    static final class Following extends AbstractTickableSoundInstance {
        @Nullable
        private final Entity host;

        @Nullable
        private final ESObject body;

        private final BoneLocator bones;
        private final String bone;
        private final Vector3f at = new Vector3f();

        Following(
                SoundEvent event,
                SoundSource source,
                float volume,
                float pitch,
                @Nullable Entity host,
                @Nullable ESObject body,
                BoneLocator bones,
                String bone) {
            super(event, source, SoundInstance.createUnseededRandom());
            this.volume = volume;
            this.pitch = pitch;
            this.host = host;
            this.body = body;
            this.bones = bones;
            this.bone = bone;
            place();
        }

        @Override
        public void tick() {
            // gone with its entity, or — with none — with its tree
            if (host != null ? host.isRemoved() : body == null || body.tree() == null) {
                stop();
            } else {
                place();
            }
        }

        private void place() {
            if (locate(bones, bone, host, body, at)) {
                x = at.x;
                y = at.y;
                z = at.z;
            }
        }
    }
}
