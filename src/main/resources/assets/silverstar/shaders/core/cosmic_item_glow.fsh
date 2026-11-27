#version 150

// 剑外面的柔光 + 一点点色散。
//
// 做法：把遮罩横向、纵向各错开几像素采样一圈，取"边缘外"的那一圈，再配几何整体放大，
// 就看成一圈往外散的光。色散是把三个通道分别按不同半径采样，边缘会镶一层彩虹。

uniform sampler2D Sampler0;

uniform vec4  ColorModulator;
uniform float time;
uniform float opacity;
uniform vec4  tint;

in vec4 vertexColor;
in vec2 texCoord0;
in vec3 fPos;

out vec4 fragColor;

// 采样半径（按遮罩贴图的 UV 计）
const float R = 0.045;
// 色散：三个通道各自再往外推一点，红推得最远
const float SPREAD = 0.010;

float ring(vec2 uv, float r) {
    float sum = 0.0;
    sum += texture(Sampler0, uv + vec2( r, 0.0)).a;
    sum += texture(Sampler0, uv + vec2(-r, 0.0)).a;
    sum += texture(Sampler0, uv + vec2(0.0,  r)).a;
    sum += texture(Sampler0, uv + vec2(0.0, -r)).a;
    sum += texture(Sampler0, uv + vec2( r,  r) * 0.7071).a;
    sum += texture(Sampler0, uv + vec2( r, -r) * 0.7071).a;
    sum += texture(Sampler0, uv + vec2(-r,  r) * 0.7071).a;
    sum += texture(Sampler0, uv + vec2(-r, -r) * 0.7071).a;
    return sum * 0.125;
}

// 某一圈半径下的"往外的光"
float halo(vec2 uv, float r) {
    float inner = texture(Sampler0, uv).a;
    float h = clamp(ring(uv, r) - inner, 0.0, 1.0);
    return pow(h, 1.4);
}

void main() {
    float huePhase = fract(time * 0.06);

    // 三个通道用不同的采样半径，边缘就有彩色分层
    float hr = halo(texCoord0, R + SPREAD);
    float hg = halo(texCoord0, R);
    float hb = halo(texCoord0, R - SPREAD);

    vec3 spectrum = vec3(hr, hg, hb);
    if (max(max(hr, hg), hb) < 0.004) {
        discard;
    }

    // 基础色是 tint（冷白蓝），再让色散在边缘偏出一点彩虹
    float hue = fract(fPos.y * 0.35 + huePhase);
    vec3 rainbow = clamp(abs(fract(hue + vec3(0.0, 0.6667, 0.3333)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    rainbow = mix(vec3(1.0), rainbow, 0.75);

    // 只取最亮的那一层的强度当整体亮度，颜色按通道比例分给光谱
    float strength = max(max(hr, hg), hb);
    float pulse = 0.82 + 0.18 * sin(time * 1.7);

    vec3 col = mix(tint.rgb, rainbow * 1.15, 0.45);
    float a = strength * opacity * pulse * vertexColor.a;
    fragColor = vec4(col * spectrum / max(strength, 1.0e-4), a) * ColorModulator;
}
