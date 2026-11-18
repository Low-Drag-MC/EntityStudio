#version 150

// A lens's depth of field over the finished picture (CameraComponent.aperture, client/camera/DepthOfField).
//
// Every pixel has a circle of confusion from how far it is off the focus; the picture is gathered over a disc, and a
// sample counts where its own circle reaches this pixel. What is behind a sharp thing is held back from smearing over
// it; what is in front of it and blurred does smear over it, as it does through a real lens.

uniform sampler2D DiffuseSampler;
uniform sampler2D DepthSampler;

uniform vec2 OutSize;
uniform float Near;
uniform float Far;
// blocks in front of the lens
uniform float FocusDistance;
// the circle's radius for something infinitely far off the focus, as a fraction of the window's height
uniform float CocScale;
// the largest radius drawn, as a fraction of the window's height
uniform float MaxCoc;

in vec2 texCoord;

out vec4 fragColor;

const int SAMPLES = 72;
const float GOLDEN_ANGLE = 2.39996323;

float distanceOf(vec2 at) {
    float z = texture(DepthSampler, at).r * 2.0 - 1.0;
    return 2.0 * Near * Far / (Far + Near - z * (Far - Near));
}

// in pixels
float circleOf(float dist) {
    return min(MaxCoc, CocScale * abs(dist - FocusDistance) / max(dist, 0.001)) * OutSize.y;
}

void main() {
    vec4 centre = texture(DiffuseSampler, texCoord);
    float centreDistance = distanceOf(texCoord);
    float centreCircle = circleOf(centreDistance);
    float reach = MaxCoc * OutSize.y;
    if (reach < 0.5) {
        fragColor = centre;
        return;
    }
    // how soft the edge of a sample's circle is: about the gap between two samples
    float soft = max(0.5, reach * 0.12);
    vec3 color = centre.rgb;
    float total = 1.0;
    for (int i = 1; i <= SAMPLES; i++) {
        float radius = reach * sqrt(float(i) / float(SAMPLES));
        float angle = float(i) * GOLDEN_ANGLE;
        vec2 at = texCoord + vec2(cos(angle), sin(angle)) * radius / OutSize;
        float sampleDistance = distanceOf(at);
        float sampleCircle = circleOf(sampleDistance);
        if (sampleDistance > centreDistance) {
            sampleCircle = min(sampleCircle, centreCircle * 2.0);
        }
        float counts = smoothstep(radius - soft, radius + soft, sampleCircle);
        color += mix(color / total, texture(DiffuseSampler, at).rgb, counts);
        total += 1.0;
    }
    fragColor = vec4(color / total, centre.a);
}
