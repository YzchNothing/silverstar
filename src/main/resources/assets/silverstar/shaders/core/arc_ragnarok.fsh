#version 150

// 诸神黄昏方块（ragnarok_block）那套着色器搬过来的版本，用在刀光上。
//
// 原版做法：屏幕坐标先垫一点高频抖动（shake），再把它当二维平面，
// 沿 70 次循环累积"余切光带"——每次算一个绕圈的偏移 v，
// 用 exp(sin(i*i+time))/length(v) 做尖峰，配 fbm 的尾迹噪声，
// 最后 tanh(pow(o/1e2,1.5)) 收口，就是那种燃烧的斜向雷纹。
//
// 我们的改动：屏幕坐标直接用 gl_FragCoord（不传 screenPos）、去雾、
// 形状改用刀光贴图的 alpha；原版把贴图当底色混 0.8，我们改成乘刀的颜色。

#define NUM_OCTAVES 5

uniform sampler2D Sampler0;
uniform vec4  ColorModulator;
uniform float time;
uniform vec2  screenSize;
uniform float opacity;
uniform vec3  tint;

in vec4 vertexColor;
in vec2 texCoord0;

out vec4 fragColor;

// 刀光的「形状 + 浓淡」两个采样。这里的 Sampler0 就是原版那次刀光自己要用的一张贴图：
//   alpha = 真正的轮廓（我们的内容因此被裁成同样的月牙 / 剑形 / 环）
//   亮度  = 中芯厚、边缘薄的那层明暗（拿来给内容做浓淡，否则就是一片均匀的白）
float starShape(vec2 uv) {
    return texture(Sampler0, uv).a;
}

float starWeight(vec2 uv) {
    vec4 s = texture(Sampler0, uv);
    return clamp(max(s.r, max(s.g, s.b)), 0.0, 1.0);
}

// 统一收曝光：先乘系数，再用一条软肩把 1.0 附近的死白压回来。
// 刀光走加法混合、没有上限，密集处不加这个必然爬成白块。
vec3 starExpose(vec3 col, float exposure) {
    col *= exposure;
    return col / (1.0 + max(col - 0.70, 0.0) * 1.8);
}

float rand(vec2 n) {
    return fract(sin(dot(n, vec2(12.9898, 4.1414))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 ip = floor(p);
    vec2 u = fract(p);
    u = u * u * (3.0 - 2.0 * u);

    float res = mix(
    mix(rand(ip), rand(ip + vec2(1.0, 0.0)), u.x),
    mix(rand(ip + vec2(0.0, 1.0)), rand(ip + vec2(1.0, 1.0)), u.x), u.y);
    return res * res;
}

float fbm(vec2 x) {
    float v = 0.0;
    float a = 0.5;
    vec2 shift = vec2(100.0);
    mat2 rot = mat2(cos(0.5), sin(0.5), -sin(0.5), cos(0.50));
    for (int i = 0; i < NUM_OCTAVES; ++i) {
        v += a * noise(x);
        x = rot * x * 2.0 + shift;
        a *= 0.5;
    }
    return v;
}

void main() {
    vec2 fragCoord = gl_FragCoord.xy;

    vec2 shake = vec2(sin(time * 1.5) * 0.05, cos(time * 2.7) * 0.05);

    vec2 p = ((fragCoord.xy + shake * screenSize) - screenSize * 0.5) / screenSize.y * mat2(8.0, -6.0, 6.0, 8.0);
    vec2 v;
    vec4 o = vec4(0.0);

    float f = 3.0 + fbm(p + vec2(time * 7.0, 0.0));

    for (float i = 0.0; i++ < 70.0;) {
        v = p + cos(i * i + (time + p.x * 0.1) * 0.03 + i * vec2(11.0, 9.0)) * 6.0
        + vec2(sin(time * 4.0 + i) * 0.005, cos(time * 4.5 - i) * 0.4);

        float tailNoise = fbm(v + vec2(time, i)) * (1.0 - (i / 50.0));
        vec4 currentContribution = (cos(sin(i) * vec4(1.0, 2.0, 3.0, 1.0)) + 1.0)
        * exp(sin(i * i + time)) / length(max(v, vec2(v.x * f * 0.02, v.y)));

        float thinnessFactor = smoothstep(0.0, 1.0, i / 50.0);
        o += currentContribution * (1.0 + tailNoise * 2.0) * thinnessFactor;
    }

    o = tanh(pow(o / 1e2, vec4(1.5)));

    vec4 effectColor = clamp(o * 2.0, 0.0, 3.0);
    vec3 col = effectColor.rgb;

    float shape = starShape(texCoord0);
    float alpha = smoothstep(0.10, 0.55, shape) * opacity;
    if (alpha < 0.004) {
        discard;
    }

    fragColor = vec4(col, alpha);
}
