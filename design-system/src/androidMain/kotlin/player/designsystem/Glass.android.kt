package player.designsystem

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import android.graphics.RenderEffect as AndroidEffect

internal actual fun liquidEffect(size: Size, radius: Float, density: Float): RenderEffect? {
    if (Build.VERSION.SDK_INT < 31 || size.minDimension < 1) return null
    val blur = AndroidEffect.createBlurEffect(7 * density, 7 * density, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT < 33) return blur.asComposeRenderEffect()
    val lens = RuntimeShader(LENS).apply {
        setFloatUniform("box", size.width, size.height)
        setFloatUniform("radius", radius)
        setFloatUniform("scale", density)
    }
    return AndroidEffect.createChainEffect(AndroidEffect.createRuntimeShaderEffect(lens, "back"), blur).asComposeRenderEffect()
}

/** O vidro do app de vídeo Voltz, do mesmo autor, adaptado para a AGSL do Android. */
private const val LENS = """
uniform shader back;
uniform float2 box;
uniform float radius;
uniform float scale;

float edge(float2 p, float2 h, float r) {
    float2 q = abs(p) - h + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 at) {
    float2 h = box * 0.5;
    float2 p = at - h;
    float depth = -edge(p, h, radius);
    float2 e = float2(1.0, 0.0);
    float2 n = float2(edge(p + e.xy, h, radius) - edge(p - e.xy, h, radius), edge(p + e.yx, h, radius) - edge(p - e.yx, h, radius));
    n /= max(length(n), 0.0001);

    float bezel = min(20.0 * scale, min(h.x, h.y) * 0.85);
    float t = clamp(depth / bezel, 0.0, 1.0);
    float bend = 1.0 - sqrt(max(0.0, 1.0 - (1.0 - t) * (1.0 - t)));
    float2 shift = -n * bend * bezel * 1.5;
    float2 split = n * bend * 2.5 * scale;
    float2 low = float2(1.0);
    float2 high = box - 1.0;

    half4 c = back.eval(clamp(at + shift, low, high));
    half fringe = half(bend * 0.7);
    c.r = mix(c.r, back.eval(clamp(at + shift + split, low, high)).r, fringe);
    c.b = mix(c.b, back.eval(clamp(at + shift - split, low, high)).b, fringe);
    half grey = dot(c.rgb, half3(0.299, 0.587, 0.114));
    c.rgb = clamp(mix(half3(grey), c.rgb, 1.25), 0.0, 1.0);

    float facing = dot(n, normalize(float2(-0.5, -0.85)));
    float glow = 1.0 - smoothstep(0.0, 9.0 * scale, depth);
    float light = pow(max(facing, 0.0), 1.5) + 0.45 * pow(max(-facing, 0.0), 2.0);
    c.rgb = clamp(c.rgb + half3(half(glow * 0.22 * light)), 0.0, 1.0);
    return half4(c.rgb, 1.0);
}
"""
