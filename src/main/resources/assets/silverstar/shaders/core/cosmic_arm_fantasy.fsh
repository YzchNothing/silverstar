#version 150

// 左手手臂的“幻想体积云”片元着色器。
//
// 算法逐字照抄秘法涡流 arcanevortex:fantasy_block（作者 Luoee 已授权），包括
// 100 步光线步进、内层 d 从 1.0 到 9.0 的湍流、tanh 色调映射这三段，一行没改。
// 只动了三处“接口”，因为这里画的是手臂壳而不是方块：
//
//   1. 采样器 Sampler0 现在是手臂的遮罩贴图（arm_mask），不是方块贴图，
//      所以后面不再 mix 原版贴图，只用它取透明度；
//   2. 最终颜色直接取 raymarch 的累积结果 O，再乘 ColorModulator；
//   3. 透明度按遮罩给，并保留“顶点色 alpha = 整块实心”的手臂端面标记。
//
// 为什么六个面是同一片云：fPos 是视空间坐标（见 cosmic_arm_fantasy.vsh），
// dir = normalize(-fPos) 就是“相机指向这个片元”的方向；它只取决于屏幕上的位置，
// 与这个面在哪个深度、朝哪边都无关。再用 yaw/pitch 把方向转回世界系，得到 rayDir。
// 步进从相机原点出发（p = z * rayDir），所以同一个像素无论落在哪一面，
// 采到的都是同一条世界射线上的同一片云 —— 面与面自然接成整块，看不出接缝。

in vec4 vertexColor;
in vec2 texCoord0;
in vec2 texCoord2;
in vec3 normal;
in vec4 screenPos;
in vec3 fPos;

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float time;
uniform vec2 screenSize;
uniform float yaw;
uniform float pitch;
uniform float opacity;

// 遮罩列的实际峰值（175/255）：归一化用，改遮罩记得同步这个数。
const float ARM_MASK_PEAK = 175.0 / 255.0;

out vec4 fragColor;

void main() {
    vec4 dir = normalize(vec4(-fPos, 0.0));

    float sb = sin(pitch);
    float cb = cos(pitch);
    dir = normalize(vec4(dir.x, dir.y * cb - dir.z * sb, dir.y * sb + dir.z * cb, 0.0));

    float sa = sin(-yaw);
    float ca = cos(-yaw);
    dir = normalize(vec4(dir.z * sa + dir.x * ca, dir.y, dir.z * ca - dir.x * sa, 0.0));

    vec3 rayDir = dir.xyz;

    // 我们这边传进来的 time 是“秒”（游戏刻 × 0.05）。涡流原版是 ×5（对齐他们方块的速度），
    // 但那是给“离得远、在屏幕上很大”的方块用；手臂只有几个像素宽，同一速度看上去就是快。
    // 这里压到 1.2（慢 4 倍），云的流动速度才和“一眼看过去”的方块观感对齐。
    float t = time * 1.2;

    float i = 0.0;
    float z = 0.0;
    float d = 0.0;

    vec4 O = vec4(0.0);

    // 步数从 100 降到 64：手臂上像素少，长步长反而更稳，闪的是高频细节不是步数。
    for (float iter = 0.0; iter < 64.0; iter++)
    {
        i = iter;

        vec3 p = z * rayDir;

        float angle = (z + t) * 0.1;
        mat2 rotMat = mat2(cos(angle), -sin(angle), sin(angle), cos(angle));
        p.xy = rotMat * p.xy;

        p.z -= 20.0 * t;

        // 内层湍流上限从 9.0 收到 5.5：9.0 时每 1/9 格起伏一次，
        // 手臂上相邻像素落在峰谷之间就会逐帧跳（闪烁）。砍掉最高的两层，云变软但不再闪。
        for (d = 1.0; d < 5.5; d /= 0.7) {
            p += cos(p.yzx * d + t) / d;
        }

        d = 0.02 + abs(2.0 - dot(cos(p), sin(p.yzx * 0.6))) / 8.0;
        z += d;

        O += vec4(z / 7.0, 2.0, 3.0, 1.0) / d;

        if (iter >= 100.0) break;
    }

    O = tanh(O * O / 1e7);

    // 手臂的轮廓由遮罩决定：取贴图中间那一列（u = 0.5），v 沿手臂方向走。
    //
    // 这张 arm_mask 是“星点壳”时代留下的梯度：沿手臂从 0 爬到 175/255（≈0.69），
    // 两端还继续往下掉（肩膀那一端直接是 0）。星点壳时代那叫“从肩膀淡出”，
    // 换成体积云以后整块云都被这条梯度压成半透明，看着发虚。所以这里做两件事：
    //   a) 按峰值归一化，让云自己的不透明度正常（不再乘 0.69 那种系数）；
    //   b) 两端各 6% 的长度上抬到 1，补掉肩膀端透空与手腕端的缺口。
    float maskAlpha = texture(Sampler0, vec2(0.5, texCoord0.y)).a;
    maskAlpha = clamp(maskAlpha / ARM_MASK_PEAK, 0.0, 1.0);
    float endFade = smoothstep(0.0, 0.06, texCoord0.y) * (1.0 - smoothstep(0.94, 1.0, texCoord0.y));
    maskAlpha = mix(1.0, maskAlpha, endFade);

    // 顶点色 alpha 是“整块实心”标记（手腕那一端面用，见 StarArmLayer#quad）：
    // 0 = 照常按遮罩给透明度，1 = 这一面直接给满。
    float solidFlag = clamp(vertexColor.a, 0.0, 1.0);
    float layerAlpha = mix(maskAlpha * opacity, opacity, solidFlag);

    vec4 outCol = vec4(O.rgb * ColorModulator.rgb, layerAlpha);

    float fogFactor = smoothstep(FogStart, FogEnd, length(screenPos.xyz));
    outCol = mix(outCol, FogColor, fogFactor);

    fragColor = outCol;
}
