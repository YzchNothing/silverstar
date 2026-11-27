#version 150

// 剑身里的星云。
// 形状由遮罩贴图（Sampler0 的 a 通道）决定，颜色由 fPos 现场算——不采任何星云贴图。

uniform sampler2D Sampler0;

uniform vec4  ColorModulator;
uniform float time;
uniform float opacity;
uniform vec4  tint;

in vec4 vertexColor;
in vec2 texCoord0;
in vec3 fPos;

out vec4 fragColor;

float hash31(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.1, 0.2, 0.3));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise3(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(mix(hash31(i + vec3(0.0, 0.0, 0.0)), hash31(i + vec3(1.0, 0.0, 0.0)), f.x),
            mix(hash31(i + vec3(0.0, 1.0, 0.0)), hash31(i + vec3(1.0, 1.0, 0.0)), f.x), f.y),
        mix(mix(hash31(i + vec3(0.0, 0.0, 1.0)), hash31(i + vec3(1.0, 0.0, 1.0)), f.x),
            mix(hash31(i + vec3(0.0, 1.0, 1.0)), hash31(i + vec3(1.0, 1.0, 1.0)), f.x), f.y),
        f.z);
}

float fbm(vec3 p) {
    float sum = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += amp * noise3(p);
        p *= 2.03;
        amp *= 0.5;
    }
    return sum;
}

void main() {
    vec4 mask = texture(Sampler0, texCoord0);
    if (mask.a < 0.02) {
        discard;
    }

    // 相机空间里慢慢流；0.055 是把"格"缩放成合适的星云颗粒
    vec3 p = fPos * 0.055;
    p.z += time * 0.02;

    float n = fbm(p);
    float neb = smoothstep(0.32, 0.86, n);

    vec3 col = mix(vec3(0.02, 0.03, 0.10), tint.rgb, neb);

    // 稀疏的亮星：同一格里只留极少数方向
    vec3 cell = floor(p * 9.0);
    float star = pow(hash31(cell), 42.0);
    col += vec3(0.85, 0.95, 1.0) * star * 2.2;

    // 星云脊线再提亮一点
    col += tint.rgb * pow(neb, 3.0) * 0.9;

    float alpha = mask.a * opacity * vertexColor.a;
    fragColor = vec4(col * 1.15, alpha) * ColorModulator;
}
