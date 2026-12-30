#version 330

uniform sampler2D InSampler;

layout(std140) uniform BloomParams {
    vec2 TexelDir;
    float Radius;
    float Intensity;
};

in vec2 texCoord;

out vec4 fragColor;

vec4 sampleSeed(vec2 uv) {
    vec4 c = texture(InSampler, uv);
    // Straight-alpha targets (vanilla entity_outline: solid interior RGB with a=0) must be premultiplied.
    vec3 rgb = mix(c.rgb, c.rgb * c.a, Radius);
    return vec4(rgb, c.a);
}

void main() {
    // 4-tap bilinear box downsample prevents 1px line shimmering and preserves thin edges evenly.
    vec2 h = TexelDir * 0.5;
    vec4 acc = (sampleSeed(texCoord + vec2(-h.x, -h.y))
              + sampleSeed(texCoord + vec2( h.x, -h.y))
              + sampleSeed(texCoord + vec2(-h.x,  h.y))
              + sampleSeed(texCoord + vec2( h.x,  h.y))) * 0.25;
    fragColor = vec4(acc.rgb * Intensity, clamp(acc.a * Intensity, 0.0, 1.0));
}
