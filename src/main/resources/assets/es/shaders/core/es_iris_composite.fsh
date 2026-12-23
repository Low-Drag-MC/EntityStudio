#version 150

uniform sampler2D DiffuseSampler;
uniform vec2 UvScale;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    // its alpha is how much of the frame is seen past it (IrisLateTarget)
    vec4 layer = texture(DiffuseSampler, texCoord * UvScale);
    fragColor = vec4(layer.rgb, 1.0 - layer.a);
}
