#version 150

// Bends a finished picture by what the surfaces that refract left in Offsets (Refraction): xy how far to read the
// picture from, in heights of it, added up; z their depth biases, added up; w the eye depth of the nearest, its bias
// on it, or farther than anything where there is none. Depth is the scene's, texel for texel with Offsets; Waited the
// same with what was drawn into the picture since (LateUnderPack), and without what the scene has gained since.
uniform sampler2D Picture;
uniform sampler2D Offsets;
uniform sampler2D Depth;
uniform sampler2D Waited;

uniform mat4 InverseProjection;
// a corner and a size: of the picture in its pixels, and of the same in the texels of Offsets
uniform vec4 Region;
uniform vec4 Drawn;
// whether the surfaces that refract wrote their own depth
uniform int SurfacesInDepth;
// texels a colour may be off its depth
uniform int Spread;

in vec2 texCoord;
out vec4 fragColor;

ivec2 texelAt(vec2 at) {
    return ivec2(Drawn.xy + clamp(at * Drawn.zw, vec2(0.0), Drawn.zw - 0.5));
}

float eyeDepth(ivec2 texel) {
    float depth = min(texelFetch(Depth, texel, 0).r, texelFetch(Waited, texel, 0).r);
    vec4 view = InverseProjection * vec4(0.0, 0.0, depth * 2.0 - 1.0, 1.0);
    return -(view.z / view.w);
}

vec2 inside(vec2 at) {
    vec2 halfPixel = 0.5 / Region.zw;
    return clamp(at, halfPixel, 1.0 - halfPixel);
}

// How much of a bend is left where the picture is read from: none of it where that is in front of the surface, which is
// not seen through it. A refracting surface's own depth there has to pass for what is behind it.
float keptAt(ivec2 there, vec4 bend, float band) {
    vec4 other = texelFetch(Offsets, there, 0);
    float surface = SurfacesInDepth != 0 ? other.w - other.z - 2.0 * band : other.w - band;
    return clamp((eyeDepth(there) - min(bend.w, surface)) / band, 0.0, 1.0);
}

void main() {
    ivec2 here = texelAt(texCoord);
    vec4 bend = texelFetch(Offsets, here, 0);
    if (length(bend.xy) * Region.w < 0.5) discard; // under half a pixel, which would only blur

    // the blocks over which the bend fades out: more of them far away, where one depth is farther from the next
    float band = max(0.25, 0.004 * bend.w);
    if (eyeDepth(here) < bend.w - bend.z - band) discard; // drawn in front of it since

    // all four texels the filter mixes, and Spread around them, or what is in front leaves a line where it is not
    vec2 push = bend.xy * Region.w / Region.zw;
    vec2 at = inside(texCoord + push);
    float kept = 1.0;
    for (int ring = 0; ring <= Spread; ring++) {
        vec2 reach = (float(ring) + 0.5) / Drawn.zw;
        ivec2 low = texelAt(at - reach);
        ivec2 high = texelAt(at + reach);
        kept = min(kept, min(keptAt(low, bend, band), keptAt(high, bend, band)));
        kept = min(kept, min(keptAt(ivec2(low.x, high.y), bend, band), keptAt(ivec2(high.x, low.y), bend, band)));
    }

    vec2 from = Region.xy + inside(texCoord + kept * push) * Region.zw;
    fragColor = vec4(textureLod(Picture, from / vec2(textureSize(Picture, 0)), 0.0).rgb, 1.0);
}
