#version 330

uniform sampler2D InSampler;

layout(std140) uniform BloomParams {
    vec2 TexelDir;
    float Radius;
    float Intensity;
};

in vec2 texCoord;

out vec4 fragColor;

void main() {
    // Final gentle 5-tap bilinear reconstruction at full-res eliminates any half-res blockiness.
    vec2 d = TexelDir * 0.65;
    vec4 c = texture(InSampler, texCoord) * 0.4;
    c += (texture(InSampler, texCoord + vec2( d.x,  d.y))
        + texture(InSampler, texCoord + vec2(-d.x,  d.y))
        + texture(InSampler, texCoord + vec2( d.x, -d.y))
        + texture(InSampler, texCoord + vec2(-d.x, -d.y))) * 0.15;
    vec3 rgb = c.rgb * Intensity;
    rgb = rgb / (vec3(1.0) + rgb * 0.35);
    fragColor = vec4(rgb, clamp(c.a * Intensity, 0.0, 1.0));
}
