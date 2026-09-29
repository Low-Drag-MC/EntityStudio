package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.notify.ConfiguredInstantNotify;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.RegistrySearchComponent;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Play Sound</b> — Unreal's {@code UAnimNotify_PlaySound} ({@code AnimNotify_PlaySound.cpp}):
 * a registered sound, played once when the playhead crosses the notify, at a bone or at the body,
 * optionally following it.
 *
 * <p><b>A client class, registered by the client alone</b> ({@link ClientNotifyTypes}; doc 27
 * §6-5). A dedicated server never learns the id {@value #ID}; a clip that carries one loads there
 * as an {@code UnknownNotify} and nothing on that side ever looks for a sound engine. The one place
 * both sides share a JVM — a single-player world, whose integrated server dispatches notifies of
 * its own — is why {@link #notify} also asks the {@link NotifyEnvironment} which side it is on:
 * the registry is process-wide, the sound must play once.
 *
 * <p><b>In the editor's preview</b> it plays flat, at full volume, wherever the camera is — Persona
 * previews with {@code bPreviewIgnoreAttenuation} ({@code AnimNotify_PlaySound.cpp:45-53}) — and
 * only when the preview is <i>playing</i>: a scrub crosses nothing, by the dispatcher's own rule.
 *
 * <p>The sound is chosen from the game's registry ({@code BuiltInRegistries.SOUND_EVENT}), the way
 * Photon's audio track chooses its ({@code AudioTrackEditor.java:104-120}), so the row is a search
 * box over registered ids and a Play button rather than a text field.
 */
public final class PlaySoundNotify extends ConfiguredInstantNotify
        implements com.lowdragmc.entitystudio.core.notify.AttachedNotify {

    public static final String ID = "es:play_sound";
    public static final NotifyType<PlaySoundNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.INSTANT, PlaySoundNotify::new).color(0xFF7FBFFF).build());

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
    private com.lowdragmc.entitystudio.core.skeleton.BoneName bone = com.lowdragmc.entitystudio.core.skeleton.BoneName.EMPTY;

    @Configurable(name = "es.notify.preview_2d", tips = "es.notify.preview_2d.tips")
    private boolean previewIgnoreAttenuation = true;

    public PlaySoundNotify() {
    }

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
        this.bone = com.lowdragmc.entitystudio.core.skeleton.BoneName.of(bone);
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
        var picker = new RegistrySearchComponent<>("es.notify.sound", this::resolved, chosen -> {
            ResourceLocation key = BuiltInRegistries.SOUND_EVENT.getKey(chosen);
            if (key != null) {
                sound = key.toString();
            }
        }, resolved(), true, BuiltInRegistries.SOUND_EVENT, UIElementProvider.text(PlaySoundNotify::nameOf));
        picker.setTips(Component.translatable("es.notify.sound.tips"));
        father.addConfigurator(picker);
        father.addConfigurator(new Configurator("es.notify.sound.preview").addInlineChild(
                new Button().setText("es.notify.sound.play", true)
                        .setOnClick(e -> playPreview())
                        .layout(l -> l.flex(1).height(14))));
        ConfiguratorParser.createConfigurators(father, this);
    }

    private static Component nameOf(SoundEvent event) {
        ResourceLocation key = BuiltInRegistries.SOUND_EVENT.getKey(event);
        return Component.literal(key == null ? "?" : key.toString());
    }

    /** The registered event behind {@link #sound}, or null when no such sound is registered. */
    @Nullable
    private SoundEvent registered() {
        ResourceLocation id = ResourceLocation.tryParse(sound);
        return id == null ? null : BuiltInRegistries.SOUND_EVENT.get(id);
    }

    /** What the picker shows: the sound, or the default when the text names nothing. */
    private SoundEvent resolved() {
        SoundEvent found = registered();
        return found != null ? found : SoundEvents.UI_BUTTON_CLICK.value();
    }

    /** The Play button: once, flat, at the camera — hearing what was picked, not where it will play. */
    private void playPreview() {
        SoundEvent event = registered();
        if (event != null) {
            Minecraft.getInstance().getSoundManager().play(flat(event));
        }
    }

    // ---- firing ------------------------------------------------------------------------------------

    @Override
    public void notify(NotifyContext ctx) {
        NotifyEnvironment env = ctx.env();
        if (!ClientNotifies.deliversHere(env)) {
            return;   // the integrated server's dispatcher: same JVM, same registry, not the side that listens
        }
        SoundEvent event = registered();
        if (event == null) {
            return;   // an id this game does not have: nothing to play, and not worth a stack trace per crossing
        }
        SoundManager sounds = Minecraft.getInstance().getSoundManager();
        if (env.editorPreview()) {
            sounds.play(previewIgnoreAttenuation ? flat(event) : at(event, previewAnchor(ctx)));
            return;
        }
        Entity host = hostOf(ctx);
        ESObject body = bodyOf(ctx);
        if (follow && (host != null || body != null)) {
            sounds.play(new Following(event, category, volume, pitch, host, body, ctx.bones(), bone.name()));
            return;
        }
        Vector3f at = new Vector3f();
        sounds.play(locate(ctx.bones(), bone.name(), host, body, at) ? at(event, at) : flat(event));
    }

    private SimpleSoundInstance flat(SoundEvent event) {
        return new SimpleSoundInstance(event.getLocation(), category, volume, pitch,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
    }

    private SimpleSoundInstance at(SoundEvent event, Vector3f at) {
        return new SimpleSoundInstance(event.getLocation(), category, volume, pitch,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.LINEAR, at.x, at.y, at.z, false);
    }

    /** A preview that wants attenuation plays at the bone if the preview knows it, else at the origin the model stands on. */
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
        return ctx.host() instanceof ESObject object && object.tree() != null && object.tree().level() != null
                ? object : null;
    }

    /**
     * Where the sound is: the named bone when the pose knows it, else the body's centre — Unreal
     * falls back to the component when the socket is missing; a body with no entity under it, where its
     * animated object stands. False when there is nowhere at all.
     */
    static boolean locate(BoneLocator bones, String bone, @Nullable Entity host, @Nullable ESObject body,
                          Vector3f out) {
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

        Following(SoundEvent event, SoundSource source, float volume, float pitch, @Nullable Entity host,
                  @Nullable ESObject body, BoneLocator bones, String bone) {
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
