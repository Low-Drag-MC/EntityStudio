#version 150

// A physics body in the physics asset editor, lit by where the eye is rather than by the scene: facing the eye is bright,
// the silhouette more opaque and a touch lighter, like glass. PhysicsBodyDrawer.fill is the same on the CPU.
uniform vec3 EyePos;
uniform vec4 BodyColor;

in vec3 scenePos;
in vec3 sceneNormal;

out vec4 fragColor;

void main() {
    vec3 n = normalize(sceneNormal);
    float facing = max(0.0, dot(n, normalize(EyePos - scenePos)));
    float light = 0.45 + 0.45 * facing + 0.12 * max(0.0, n.y);
    float rim = (1.0 - facing) * (1.0 - facing);
    fragColor = clamp(vec4(BodyColor.rgb * light + 0.2 * rim, BodyColor.a * (0.6 + 0.4 * rim)), 0.0, 1.0);
}
