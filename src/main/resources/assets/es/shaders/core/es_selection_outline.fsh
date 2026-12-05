#version 150

// Unreal's selection outline (PostProcessSelectionOutline.usf): a pixel is on the border when its four diagonal
// neighbours do not all agree on being the selected object's; solid where one of them is in view, a dim checker where
// all are behind something else.

uniform sampler2D SelectionDepth;
uniform sampler2D SceneDepth;
uniform mat4 SceneProj;
uniform vec2 TexelSize;
uniform vec3 OutlineColor;
uniform float HasSceneDepth;

in vec2 texCoord;
out vec4 fragColor;

// how far from the eye a window depth is, so the bias below is in blocks at any depth
float eyeDistance(float depth) {
    float ndc = depth * 2.0 - 1.0;
    if (SceneProj[3][3] == 0.0) {
        return SceneProj[3][2] / (ndc + SceneProj[2][2]);
    }
    return -(ndc - SceneProj[3][2]) / SceneProj[2][2];
}

bool inView(float selection, vec2 uv) {
    if (HasSceneDepth < 0.5) {
        return true;
    }
    float scene = eyeDistance(texture(SceneDepth, uv).r);
    // abs: an orthographic eye sits in the middle of what it sees, and what is in front of it is at a negative distance
    return eyeDistance(selection) <= scene + 0.02 + abs(scene) * 0.005;
}

void main() {
    vec2 around[4] = vec2[](vec2(1.0, 1.0), vec2(-1.0, -1.0), vec2(1.0, -1.0), vec2(-1.0, 1.0));
    int covered = 0;
    bool seen = false;
    for (int i = 0; i < 4; i++) {
        vec2 uv = texCoord + around[i] * TexelSize;
        float selection = texture(SelectionDepth, uv).r;
        if (selection < 1.0) {
            covered++;
            seen = seen || inView(selection, uv);
        }
    }
    if (covered == 0 || covered == 4) {
        discard;
    }
    if (seen) {
        fragColor = vec4(OutlineColor, 1.0);
        return;
    }
    ivec2 cell = ivec2(gl_FragCoord.xy) / 2;
    float pattern = float((cell.x + cell.y) % 2) * 0.6;
    fragColor = vec4(OutlineColor, mix(0.2, 1.0, pattern));
}
