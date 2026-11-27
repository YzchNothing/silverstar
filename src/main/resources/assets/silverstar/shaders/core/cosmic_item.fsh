#version 150

// 剑身里的「星屑」——学着把一层层小星贴在刀面上堆出乱码感。
// 关键点有三个：
//  1) 每层都把 UV 乘一个 scale，再<b>乘 TILES 切小格</b>，一格一颗星——所以看起来是细碎的符号，
//     而不是几块大方块（大方块就是"马赛克"那种难看的做法）。
//  2) 每格用哈希挑一颗星（4 种字形）、随机转 90 度、随机半边翻转、随机亮灭，
//     相邻两层 scale 不同，叠起来才不像规则网格。
//  3) 颜色按层号 + 时间走彩虹色相，最后统一乘遮罩 alpha——形状交给遮罩，颜色交给着色器。

uniform sampler2D Sampler0;   // 遮罩：剑身剪影
uniform sampler2D Sampler1;   // 星点图集：16x64，竖排 4 颗
uniform vec4 ColorModulator;
uniform float time;
uniform float opacity;
uniform vec4 tint;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in vec3 fPos;

out vec4 fragColor;

const int LAYERS = 12;
const float TILES = 16.0;    // 每格再切成 16x16，格子越细越像"屑"
const float GLYPHS = 4.0;    // 星点图集里有几颗

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

vec2 hash22(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

vec3 hsv2rgb(vec3 c) {
    vec3 p = abs(fract(c.xxx + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
    return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
}

void main() {
    vec4 mask = texture(Sampler0, texCoord0);
    vec2 uv = texCoord0;

    vec3 bg = vec3(0.045, 0.055, 0.105);   // 暗底：星屑浮在上面
    vec3 acc = vec3(0.0);
    vec2 dir = normalize(vec2(0.25, 1.0)); // 整体斜着往一个方向流

    for (int i = 0; i < LAYERS; i++) {
        float fi = float(i);
        float seed = fi * 27.0 + 11.0;
        float speed = 0.006 + hash11(seed) * 0.010;
        float scale = 10.0 + fi * 5.0;        // 每层疏密不同
        vec2 off = hash22(vec2(seed, 3.7)) * 10.0;

        vec2 uvL = uv * scale + off + dir * time * speed;
        vec2 sub = floor(uvL * TILES);
        vec2 f = fract(uvL * TILES);

        vec2 cell = sub + vec2(seed, seed * 1.7);
        float r0 = hash22(cell).x;
        float glyph = floor(r0 * GLYPHS);
        float rot = floor(hash22(cell * 1.31).y * 4.0);

        vec2 g = f;
        if (rot > 2.5)      { g = vec2(1.0 - f.y, f.x); }
        else if (rot > 1.5) { g = vec2(1.0 - f.x, 1.0 - f.y); }
        else if (rot > 0.5) { g = vec2(f.y, 1.0 - f.x); }

        float s = texture(Sampler1, vec2(g.x, (glyph + g.y) / GLYPHS)).a;

        float on = step(0.45, hash22(cell * 0.77).y);
        float layerAlpha = (fi + 1.0) / float(LAYERS);
        float hue = fract(fi * 0.145 + time * 0.03 + r0 * 0.85);
        vec3 starCol = hsv2rgb(vec3(hue, 0.80, 1.0));

        acc += starCol * s * on * layerAlpha;
    }

    vec3 col = bg + acc * 1.35 * tint.rgb;
    col = col / (1.0 + max(col - 0.8, 0.0) * 1.2);   // 亮处软收口，别糊成白团

    float a = mask.a * opacity;
    if (a < 0.02) {
        discard;
    }
    fragColor = vec4(col, a) * ColorModulator;
}
