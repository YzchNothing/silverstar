#version 150

// 剑外面的柔光：把遮罩横向、纵向各错开几像素采样几次，取"边缘外"的那一圈，
// 再配上几何整体放大一点，就看成一圈往外散的光。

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

void main() {
    vec4 centre = texture(Sampler0, texCoord0);

    float sum = 0.0;
    sum += texture(Sampler0, texCoord0 + vec2( R, 0.0)).a;
    sum += texture(Sampler0, texCoord0 + vec2(-R, 0.0)).a;
    sum += texture(Sampler0, texCoord0 + vec2(0.0,  R)).a;
    sum += texture(Sampler0, texCoord0 + vec2(0.0, -R)).a;
    sum += texture(Sampler0, texCoord0 + vec2( R,  R) * 0.7071).a;
    sum += texture(Sampler0, texCoord0 + vec2( R, -R) * 0.7071).a;
    sum += texture(Sampler0, texCoord0 + vec2(-R,  R) * 0.7071).a;
    sum += texture(Sampler0, texCoord0 + vec2(-R, -R) * 0.7071).a;
    sum *= 0.125;

    // 只保留"外面那一圈"：模糊值减去本体，剩下的就是往外的光
    float halo = clamp(sum - centre.a, 0.0, 1.0);
    halo = pow(halo, 1.4);

    if (halo < 0.004) {
        discard;
    }

    float pulse = 0.82 + 0.18 * sin(time * 1.7);
    fragColor = vec4(tint.rgb, halo * opacity * pulse * vertexColor.a) * ColorModulator;
}
