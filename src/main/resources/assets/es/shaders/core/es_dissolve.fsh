#version 150

// Sixteenths of the pixels, in a pattern of four by four (Dissolve): those of Part, from the first up to the second,
// are shut to all that is drawn with a depth test, or have the depth again they had Before.
uniform sampler2D Before;
uniform vec2 Part;
uniform float Shut;

in vec2 texCoord;
out vec4 fragColor;

const int ORDER[16] = int[16](0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5);

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    float order = float(ORDER[(texel.y & 3) * 4 + (texel.x & 3)]);
    if (order < Part.x || order >= Part.y) discard;
    gl_FragDepth = Shut > 0.5 ? 0.0 : texelFetch(Before, texel, 0).r;
    fragColor = vec4(0.0);
}
