#version 330

uniform sampler2D InSampler;
layout(std140) uniform CameraScale {
    vec4 Scale;
};

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec2 uv = (texCoord - 0.5) * Scale.xy + 0.5;
    if (any(lessThan(uv, vec2(0))) || any(greaterThan(uv, vec2(1)))) {
        fragColor = vec4(0, 0, 0, 1);
    } else {
        fragColor = texture(InSampler, uv);
    }
}
