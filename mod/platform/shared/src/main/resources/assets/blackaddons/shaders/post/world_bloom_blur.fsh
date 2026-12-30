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
    // 9-tap isotropic 2D Kawase/tent kernel (offset kept <= 1.35 texels per mip -> zero line ghosting/striping).
    vec2 d = TexelDir * Radius;
    vec4 acc = texture(InSampler, texCoord) * 0.25;
    acc += (texture(InSampler, texCoord + vec2( d.x,  d.y))
          + texture(InSampler, texCoord + vec2(-d.x,  d.y))
          + texture(InSampler, texCoord + vec2( d.x, -d.y))
          + texture(InSampler, texCoord + vec2(-d.x, -d.y))) * 0.125;
    acc += (texture(InSampler, texCoord + vec2( d.x * 1.4, 0.0))
          + texture(InSampler, texCoord + vec2(-d.x * 1.4, 0.0))
          + texture(InSampler, texCoord + vec2(0.0,  d.y * 1.4))
          + texture(InSampler, texCoord + vec2(0.0, -d.y * 1.4))) * 0.0625;
    fragColor = vec4(acc.rgb * Intensity, clamp(acc.a * Intensity, 0.0, 1.0));
}
