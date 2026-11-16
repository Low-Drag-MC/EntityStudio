package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * What the two item renderers share: a display context, and one question about where the stack comes from. None of
 * this mod's mesh pipeline is involved; the drawing is in {@code client/prefab/VanillaDrawing}.
 *
 * <p>What a script sets on a renderer is set on the copy it runs on: nothing here replicates, as Unreal's components
 * do not unless told to, so a change every player should see is made on every copy (a multicast, or the state it
 * follows from).
 */
public abstract class ItemRendererBase extends ESComponent implements BoundedRenderer, PerspectiveRenderer {

    /**
     * Which of the item model's authored transforms to apply first.
     *
     * <p>{@code none} by default, which is the identity — unit size, centred here, the model's own facing — so this
     * object's transform alone decides where the item ends up. Every other value folds in a rotation and a scale
     * Minecraft chose for that context. Held is the one for a renderer on a hand: what a held item looks like in the
     * world, in whichever hand it is in, the left mirrored.
     */
    @Configurable(name = "es.renderer.display_context", tips = "es.renderer.display_context.tips")
    @ScriptProperty(getter = "displayContext", setter = "setDisplayContext", category = "es_rendering")
    private ItemDisplay displayContext = ItemDisplay.NONE;

    /** Shown above the subclasses' own rows: LDLib2 builds a superclass's fields first. */
    @Configurable(name = "es.bounds", tips = "es.bounds.tips", subConfigurable = true)
    private final BoundsSettings bounds = new BoundsSettings();

    @Configurable(name = "es.perspective", tips = "es.perspective.tips", subConfigurable = true)
    private final PerspectiveSettings perspective = new PerspectiveSettings();

    @Override
    public BoundsSettings boundsSettings() {
        return bounds;
    }

    public PerspectiveSettings perspectiveSettings() {
        return perspective;
    }

    @Override
    public ThirdPersonRender thirdPersonRender() {
        return perspective.thirdPerson;
    }

    @Override
    public FirstPersonRender firstPersonRender() {
        return perspective.firstPerson;
    }

    public ItemDisplay displayContext() {
        return displayContext;
    }

    public void setDisplayContext(ItemDisplay display) {
        this.displayContext = display == null ? ItemDisplay.NONE : display;
    }

    /** Minecraft's context to draw this renderer's item in, on {@code host}: {@link ItemDisplay#HELD} resolved. */
    public ItemDisplayContext displayContextOn(@Nullable Entity host) {
        return displayContext.resolve(armOn(host));
    }

    /** Which hand this renderer's item is held in, on {@code host}, or null when it is not reading a hand. */
    @Nullable
    protected HumanoidArm armOn(@Nullable Entity host) {
        return null;
    }

    /**
     * The stack to draw this frame, or {@link ItemStack#EMPTY}.
     *
     * @param host the entity wearing this tree, or null — see {@code VanillaDrawing.hostFor}
     */
    public abstract ItemStack stackFor(@Nullable Entity host);
}
