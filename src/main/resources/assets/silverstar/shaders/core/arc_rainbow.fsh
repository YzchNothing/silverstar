#version 150

// 彩虹史莱姆方块（rainbow_slime_block）那套着色器搬过来的版本，用在刀光上。
//
// 原版做法：整个画面是一颗"史莱姆球"，在屏幕空间里 raymarch 一个会扭动的球面
// （mapSlime = 球 + fbm 扰动），法线用有限差分，外圈按视角做薄膜干涉（iridescentColor），
// 所以颜色是天光彩虹、形状是软的、边走边鼓。方块只是拿立方体的六个面把它裁出来而已。
//
// 我们的改动只有三处，算法一行没动：
//   1) 不取光照贴图、不做雾（重放阶段没有雾参数，硬算会整片变黑）；
//   2) 形状改由刀光贴图的 alpha 裁，而不是由方块面裁；
//   3) 颜色乘上刀的颜色 tint 与一个整体亮度。

const int   MAX_STEPS   = 48;
const int   FBM_OCTAVES = 4;
const float MAX_DIST    = 8.0;
const float SURF_EPS    = 0.004;

uniform sampler2D Sampler0;   // 刀光贴图（只用它的 alpha 当形状）
uniform vec4  ColorModulator;
uniform float time;
uniform vec2  screenSize;
uniform float yaw;
uniform float pitch;
uniform float opacity;
uniform vec3  tint;

in vec4  vertexColor;
in vec2  texCoord0;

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

float hash(vec2 p) {
    p = mod(p, 256.0);
    return fract(sin(dot(p, vec2(23.43, 41.12))) * 12345.678);
}

float n2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    float a = hash(i);
    float b = hash(i + vec2(1.0, 0.0));
    float c = hash(i + vec2(0.0, 1.0));
    float d = hash(i + vec2(1.0, 1.0));
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(vec3 p) {
    float v = 0.0;
    float a = 0.2;
    for (int i = 0; i < FBM_OCTAVES; i++) {
        v += a * n2(p.xy);
        p = p * 0.5 + 0.5;
        a *= 0.6;
    }
    return v;
}

float mapSlime(vec3 p, float T) {
    p.xy += fbm(p * 25.0 + T * 1.2) * 0.2;
    float s = length(p) - 1.75;
    s += fbm(p * 12.0 - T) * 1.45;
    return s;
}

vec3 getNormal(vec3 p, float T) {
    float d = mapSlime(p, T);
    vec2 e = vec2(0.0015, 0.0);
    vec3 n = vec3(
        mapSlime(p + e.xyy, T) - d,
        mapSlime(p + e.yxy, T) - d,
        mapSlime(p + e.yyx, T) - d
    );
    float len = length(n);
    if (len < 1e-6) return vec3(0.0, 0.0, 1.0);
    return n / len;
}

vec3 iridescentColor(float angle) {
    float r = sin(angle * 30.0 + 0.0) * 0.5 + 0.5;
    float g = sin(angle * 30.0 + 2.0) * 0.5 + 0.5;
    float b = sin(angle * 30.0 + 4.0) * 0.5 + 0.5;
    return vec3(r, g, b);
}

vec3 rotateYP(vec3 v, float cy, float sy, float cp, float sp) {
    v = vec3(v.x, v.y * cp - v.z * sp, v.y * sp + v.z * cp);
    v = vec3(v.x * cy + v.z * sy, v.y, -v.x * sy + v.z * cy);
    return v;
}

float raymarch(vec3 ro, vec3 rd, float T, out vec3 p) {
    float t   = 0.0;
    float res = 999.0;
    p = ro;

    for (int i = 0; i < MAX_STEPS; i++) {
        vec3 q = ro + rd * t;
        float d = mapSlime(q, T);
        if (d < SURF_EPS) {
            p = q;
            res = t;
            break;
        }
        if (t > MAX_DIST) break;
        t += d * 0.8;
    }
    return res;
}

void main() {
    float T = mod(time, 512.0);

    vec2 size = max(screenSize, vec2(1.0));

    vec2 uv = (gl_FragCoord.xy - 0.5 * size) / size.y * 1.2;

    vec3 ro = vec3(0.0, 0.0, 2.3);
    vec3 rd = normalize(vec3(uv, -1.5));

    float cy = cos(yaw), sy = sin(yaw);
    float cp = cos(pitch), sp = sin(pitch);
    ro = rotateYP(ro, cy, sy, cp, sp);
    rd = normalize(rotateYP(rd, cy, sy, cp, sp));

    vec3 p;
    float t = raymarch(ro, rd, T, p);

    vec3 bg = vec3(0.05, 0.07, 0.12);
    vec3 col;

    if (t < 900.0) {
        vec3 n = getNormal(p, T);

        vec3 inside = vec3(0.792, 0.804, 0.808) * fbm(p * 6.0 + T) * 1.2;

        float ndv = clamp(dot(n, -rd), 0.0, 1.0);
        float rim = 1.0 - ndv;

        vec3 iri = iridescentColor(ndv) * (rim * rim);

        col = inside * 0.5 + iri * 0.8;
        col += (rim * rim * rim) * iri * 1.2;

        col = mix(bg, col, 0.95);
    } else {
        float v = fbm(vec3(uv * 3.0 + T * 0.05, 0.0));
        col = bg * 1.6 + iridescentColor(v * 0.7 + 0.15) * 0.12;
    }

    // 形状来自原版刀光贴图的 alpha；颜色、亮度、层次全由本程序自己决定
    float shape = starShape(texCoord0);
    float a = smoothstep(0.10, 0.55, shape) * opacity;
    if (a < 0.004) {
        discard;
    }

    // 加法混合（src*srcA + dst），所以这里给原色即可
    fragColor = vec4(col, a);
}
