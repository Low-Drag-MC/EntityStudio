package com.lowdragmc.entitystudio.client.combat;

import com.lowdragmc.entitystudio.runtime.combat.DamageNumbersComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.utils.TextUtilities;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * The number or the words of a damage number, as an element of its interface ({@link DamageNumbersComponent#ui}): put
 * one in a UI of your own and each number shown is written into it. Text as any text element is — its colour, size and
 * font from the UI's stylesheet, by the class names a number is given ({@code fire}, {@code crit}, {@code heal},
 * {@code taken}…) — in Minecraft's own font, so a pixel font such as the bars' digits ({@code es:bar_digits}) stays
 * sharp, with an outline round it. It fades with the number, which the interface's other elements do not.
 *
 * <p>Here rather than beside the component: it is drawing code, which {@code runtime} may not name. Registered on both
 * sides, as LDLib2's own text element is; the drawing is the client's alone.
 */
@LDLRegister(name = DamageNumberElement.NAME, group = "EntityStudio", registry = "ldlib2:ui_element")
public class DamageNumberElement extends TextElement {

    /** Hyphenated as LDLib2's own: a dot would read as a class in a stylesheet's selector. */
    public static final String NAME = "es-damage-number";

    /** GUI pixels of outline round each letter; 0 for none, and the text shadow the style asks for instead. */
    @Configurable(name = "es.damage_number.outline", tips = "es.damage_number.outline.tips")
    @ConfigNumber(range = {0, 4})
    private float outline = 1f;

    @Configurable(name = "es.damage_number.outline_color", tips = "es.damage_number.outline_color.tips")
    @ConfigColor
    private int outlineColor = 0xFF000000;

    // runtime

    private float fade = 1f;

    /** What was last drawn, and its letters laid out: a number keeps its text for its whole life. */
    @Nullable
    private Component laidOut;

    @Nullable
    private ResourceLocation laidOutIn;

    @Nullable
    private FormattedCharSequence letters;

    private int lettersWidth;

    public DamageNumberElement() {
        textStyle(style -> style.adaptiveWidth(true).adaptiveHeight(true).textWrap(TextWrap.NONE));
    }

    @Override
    public void initEditorTemplate() {
        setText(Component.literal("12"));
    }

    /** Measured and drawn in Minecraft's own font: a bitmap font is drawn as its pixels. */
    @Override
    @OnlyIn(Dist.CLIENT)
    public Font getFont() {
        return Minecraft.getInstance().font;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void drawBackgroundAdditional(GUIContext context) {
        Component text = getText();
        if (fade <= 0f || text.getString().isEmpty()) {
            return;
        }
        int textColor = getTextStyle().textColor();
        int alpha = Math.round(fade * alphaOf(textColor) * 255f);
        // Minecraft draws a nearly clear colour as opaque
        if (alpha < 4) {
            return;
        }
        Font font = getFont();
        ResourceLocation fontId = getTextStyle().font();
        if (laidOut != text || !fontId.equals(laidOutIn) || letters == null) {
            letters = TextUtilities.withFont(text, fontId).getVisualOrderText();
            lettersWidth = font.width(letters);
            laidOut = text;
            laidOutIn = fontId;
        }
        // drawn and flushed on its own, as a text element is, so a parent's clipping in a project's interface holds
        context.graphics.drawManaged(() -> draw(context, font, textColor, alpha));
    }

    @OnlyIn(Dist.CLIENT)
    private void draw(GUIContext context, Font font, int textColor, int alpha) {
        float size = getTextStyle().fontSize();
        float scale = size / font.lineHeight;
        float x = getContentX() + (getContentWidth() - lettersWidth * scale) / 2f;
        float y = getContentY() + (getContentHeight() - size) / 2f;
        var pose = context.graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0f);
        pose.scale(scale, scale, 1f);
        Matrix4f matrix = pose.last().pose();
        var buffers = context.graphics.bufferSource();
        int edgeAlpha = Math.round(fade * alphaOf(outlineColor) * 255f);
        boolean outlined = outline > 0f && edgeAlpha >= 4;
        if (outlined) {
            int edge = edgeAlpha << 24 | outlineColor & 0xFFFFFF;
            float step = outline / scale;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx != 0 || dy != 0) {
                        font.drawInBatch(
                                letters,
                                dx * step,
                                dy * step,
                                edge,
                                false,
                                matrix,
                                buffers,
                                Font.DisplayMode.NORMAL,
                                0,
                                LightTexture.FULL_BRIGHT);
                    }
                }
            }
        }
        font.drawInBatch(
                letters,
                0f,
                0f,
                alpha << 24 | textColor & 0xFFFFFF,
                !outlined && getTextStyle().textShadow(),
                matrix,
                buffers,
                Font.DisplayMode.NORMAL,
                0,
                LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    /** A colour's alpha, {@code 0..1}; none written is whole, as Minecraft takes it. */
    private static float alphaOf(int argb) {
        int alpha = argb >>> 24;
        return alpha == 0 ? 1f : alpha / 255f;
    }

    public float outline() {
        return outline;
    }

    public DamageNumberElement setOutline(float outline) {
        this.outline = Math.max(0f, outline);
        return this;
    }

    public int outlineColor() {
        return outlineColor;
    }

    public DamageNumberElement setOutlineColor(int argb) {
        this.outlineColor = argb;
        return this;
    }

    /** How visible it is drawn, {@code 0..1}: a number fades out at the end of its life. */
    public float fade() {
        return fade;
    }

    public void setFade(float fade) {
        this.fade = Math.max(0f, Math.min(1f, fade));
    }
}
