#version 150

// 剑身「出错」：不是贴一层花，而是让刀自己坏掉。
// 三个手段叠在一起才有那个味道：
//  1) 横向撕裂——按条带把 UV 整段左右推走，连遮罩一起推，于是轮廓本身错位、被切开；
//  2) 整条丢帧——随机让某些条带透明，剑身上出现缺口；
//  3) 块状星屑——星点不在平滑 UV 上采，而是先在粗格子里量化，看起来是碎块不是花纹。
// 颜色走暗底 + 高饱和彩色星屑，alpha 用遮罩（跟着撕裂后的 UV 走）。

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

const int LAYERS = 8;
const float TILES = 10.0;      // 每格再切几刀，越小块越大
const float GLYPHS = 4.0;
const float BANDS = 18.0;      // 沿刀长切成几片（只是候选，实际每拍只有几片会坏）
const float SHIFT_MIN = 0.030; // 每片侧移的下限（贴图宽度比例）
const float SHIFT_MAX = 0.130; // 每片侧移的上限
const float JUMP_HZ = 3.0;     // 每秒跳变次数：慢一点，看得到它"坏"了一下
const int   MAX_TEAR = 5;      // 一拍里最多几处乱码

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
    float tick = floor(time * JUMP_HZ);

    // —— 先转到"刀自己的坐标系"，再切
    // 钻石剑贴图里刀身从左下斜到右上，所以：
    //   along  = (u - v) / 2   沿刀长（剑柄 -> 剑尖）
    //   across = (u + v) / 2   垂直刀身（刀宽方向）
    // 刀长方向切条 = 垂直于刀身的一刀一刀；位移加在 across 上 = 切片整片横向挪开。
    float along  = (texCoord0.x - texCoord0.y) * 0.5;
    float across = (texCoord0.x + texCoord0.y) * 0.5;

    float band = floor((along + 0.5) * BANDS);

    // 每一拍随机挑 2~5 片来撕，其余片保持原样——乱码要"偶尔坏一下"，不是整把刀都在抖
    float activeCount = 2.0 + floor(hash11(tick * 17.3) * 4.0);
    float shift = 0.0;
    float drop = 0.0;
    for (int k = 0; k < MAX_TEAR; k++) {
        float fk = float(k);
        if (fk < activeCount) {
            float pick = floor(hash11(tick * 7.13 + fk * 31.7) * BANDS);
            if (abs(band - pick) < 0.5) {
                float mag = SHIFT_MIN + hash11(tick * 3.11 + fk * 13.7) * (SHIFT_MAX - SHIFT_MIN);
                float dirn = hash11(tick * 5.77 + fk * 9.1) < 0.5 ? -1.0 : 1.0;
                shift = mag * dirn;
                drop = step(0.88, hash11(tick * 2.31 + fk * 4.9));
            }
        }
    }

    float across2 = across + shift;
    // 反算回 UV。不环绕：挪出去的部分就是空的，于是留下缺口。
    vec2 uv = vec2(along + across2, across2 - along);

    // 挪出贴图范围的直接判空（否则会采到边缘像素被拉伸成一丝）
    float inBounds = step(0.0, uv.x) * step(uv.x, 1.0)
                   * step(0.0, uv.y) * step(uv.y, 1.0);

    vec4 mask = texture(Sampler0, uv);

    // —— 3) 块状星屑
    vec3 acc = vec3(0.0);
    vec2 dir = normalize(vec2(0.25, 1.0));
    vec2 coarse = floor(uv * 64.0) / 64.0;   // 先量化，星点才会成块跳

    for (int i = 0; i < LAYERS; i++) {
        float fi = float(i);
        float seed = fi * 27.0 + 11.0;
        float speed = 0.003 + hash11(seed) * 0.005;
        float scale = 8.0 + fi * 4.0;
        vec2 off = hash22(vec2(seed, 3.7)) * 10.0;

        vec2 uvL = coarse * scale + off + dir * time * speed;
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

        float on = step(0.40, hash22(cell * 0.77).y);
        float layerAlpha = (fi + 1.0) / float(LAYERS);
        float hue = fract(fi * 0.145 + time * 0.015 + r0 * 0.85);
        vec3 starCol = hsv2rgb(vec3(hue, 0.95, 1.0));

        acc += starCol * s * on * layerAlpha;
    }

    // 暗底：把底下那把干净的剑盖掉，才像"这把刀坏了"
    vec3 bg = vec3(0.020, 0.028, 0.055);
    vec3 col = bg + acc * 1.7 * tint.rgb;
    col = col / (1.0 + max(col - 0.85, 0.0) * 1.4);

    float a = mask.a * opacity * inBounds * (1.0 - drop * 0.9);
    if (a < 0.02) {
        discard;
    }
    fragColor = vec4(col, a) * ColorModulator;
}
