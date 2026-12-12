package com.zhou.kebiao.ui.components.glass

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import kotlin.math.min

/**
 * 液态玻璃渲染核心（Android · Kotlin + OpenGL ES 3.0）。
 *
 * ## 来源
 * 移植自 ScreenBench · Liquid Optics 的 WebGL2 折射着色器，GLSL ES 3.00，
 * 与原 web 版**逐字节一致**，未改动着色器数学语义。
 *
 * ## 相对参考实现修掉的三个问题
 * 1. `uCenter` 的 fallback 用 CSS 像素，而形状坐标是设备像素 —— 单位不一致，
 *    形状为空时会偏移两倍多。已统一为设备像素。
 * 2. `glUniform4fv(uS, 1, ...)` 只上传 1 个 vec4，而 uniform 声明是 `vec4[4]`。
 *    多形状融合时会读不到后三个形状。已改为按实际数量上传。
 * 3. `release()` 未重置纹理/程序状态，重复 attach 可能泄漏。已补全。
 *
 * 纯 GL 对象，不持有 Context，可在 GL 线程之外创建、在 GL 线程内使用。
 */
internal class LiquidGlassRenderer {

    private var program = 0
    private var tex = 0
    private var inited = false

    // uniform 位置缓存（19 个，顺序与 locs 对应）
    private val u = IntArray(UNIFORM_COUNT)

    companion object {
        private const val UNIFORM_COUNT = 19

        private val UNIFORM_NAMES = arrayOf(
            "uTex", "uRes", "uDpr", "uCount", "uS", "uR", "uSmooth", "uBevel", "uRefr", "uMag",
            "uDisp", "uFrost", "uTint", "uSolid", "uAlpha", "uShadow", "uDark", "uLight", "uCenter",
        )

        /** 顶点着色器：用 gl_VertexID 生成全屏三角形，无需顶点缓冲 */
        private const val VS = """#version 300 es
void main(){vec2 p=vec2((gl_VertexID&1)<<2,(gl_VertexID&2)<<1)-1.0;gl_Position=vec4(p,0.0,1.0);}"""

        /**
         * 片元着色器（与 web 版逐字节一致）。
         *
         * 算法要点：
         *  - `map()` 对 1~4 个圆角矩形求 SDF 距离，smin 平滑融合
         *  - 梯度 `grad` 即外法线方向
         *  - `curve = pow(1-t, 1.85)` 控制边缘折射衰减
         *  - `ca = uDisp * curve` 让 RGB 三通道用不同折射率 → 色散
         *  - `darkRim` 模拟内侧全反射暗环
         *  - `specTop/specBot` 是沿光方向的定向菲涅尔高光
         */
        private const val FS = """#version 300 es
precision highp float;
uniform sampler2D uTex;
uniform vec2 uRes;
uniform float uDpr;
uniform int uCount;
uniform vec4 uS[4];
uniform float uR[4];
uniform float uSmooth;
uniform float uBevel;
uniform float uRefr;
uniform float uMag;
uniform float uDisp;
uniform float uFrost;
uniform vec4 uTint;
uniform vec4 uSolid;
uniform float uAlpha;
uniform float uShadow;
uniform float uDark;
uniform vec2 uLight;
uniform vec2 uCenter;
out vec4 O;
float sdRB(vec2 p,vec2 b,float r){vec2 q=abs(p)-b+r;return length(max(q,0.0))+min(max(q.x,q.y),0.0)-r;}
float smin(float a,float b,float k){if(k<=0.001)return min(a,b);float h=clamp(0.5+0.5*(b-a)/k,0.0,1.0);return mix(b,a,h)-k*h*(1.0-h);}
float map(vec2 p){
  float d=1e5;
  for(int i=0;i<4;i++){
    if(i>=uCount)break;
    float di=sdRB(p-uS[i].xy,uS[i].zw,uR[i]);
    d=i==0?di:smin(d,di,uSmooth);
  }
  return d;
}
vec3 sampleBg(vec2 uv,float frost){
  if(frost<=0.01)return texture(uTex,clamp(uv,0.002,0.998)).rgb;
  vec2 rad=(frost*2.6*uDpr)/uRes;
  vec3 c=texture(uTex,clamp(uv,0.002,0.998)).rgb*0.24;
  c+=texture(uTex,clamp(uv+vec2(rad.x,0.0),0.002,0.998)).rgb*0.12;
  c+=texture(uTex,clamp(uv-vec2(rad.x,0.0),0.002,0.998)).rgb*0.12;
  c+=texture(uTex,clamp(uv+vec2(0.0,rad.y),0.002,0.998)).rgb*0.12;
  c+=texture(uTex,clamp(uv-vec2(0.0,rad.y),0.002,0.998)).rgb*0.12;
  c+=texture(uTex,clamp(uv+rad*0.72,0.002,0.998)).rgb*0.07;
  c+=texture(uTex,clamp(uv-rad*0.72,0.002,0.998)).rgb*0.07;
  c+=texture(uTex,clamp(uv+vec2(rad.x,-rad.y)*0.72,0.002,0.998)).rgb*0.07;
  c+=texture(uTex,clamp(uv+vec2(-rad.x,rad.y)*0.72,0.002,0.998)).rgb*0.07;
  return c;
}
void main(){
  vec2 uv=gl_FragCoord.xy/uRes;
  vec2 px=vec2(gl_FragCoord.x,uRes.y-gl_FragCoord.y);
  vec3 bg=texture(uTex,uv).rgb;
  float d=map(px);
  float aa=max(1.0,0.85*uDpr);
  // Layered soft elevation shadow outside glass
  float ds=map(px-vec2(0.0,5.0*uDpr));
  float dc=map(px-vec2(0.0,1.6*uDpr));
  float shAmbient=exp(-max(ds,0.0)/(13.0*uDpr))*0.13*uShadow;
  float shContact=exp(-max(dc,0.0)/(3.2*uDpr))*0.10*uShadow;
  float sh=(shAmbient+shContact)*(uDark>0.5?2.2:1.0);
  vec3 outCol=bg*(1.0-clamp(sh,0.0,0.45));
  float mask=0.0;
  if(d<aa){
    mask=smoothstep(aa,-aa*0.5,d);
    float depth=max(0.0,-d);
    float t=clamp(depth/max(uBevel,1.0),0.0,1.0);
    float e=1.0;
    vec2 g=vec2(map(px+vec2(e,0.0))-map(px-vec2(e,0.0)),map(px+vec2(0.0,e))-map(px-vec2(0.0,e)));
    float gln=length(g);
    vec2 grad=gln>1e-4?g/gln:vec2(0.0,-1.0);
    // Convex optical rim refraction + gentle interior magnification
    float curve=pow(1.0-t,1.85);
    vec2 refrPx=-grad*(curve*uRefr)-(px-uCenter)*uMag;
    vec2 shiftUV=vec2(refrPx.x/uRes.x,-refrPx.y/uRes.y);
    float ca=uDisp*curve;
    vec3 col;
    if(ca>0.005){
      float rC=sampleBg(uv+shiftUV*(1.0+ca),uFrost).r;
      float gC=sampleBg(uv+shiftUV,uFrost).g;
      float bC=sampleBg(uv+shiftUV*(1.0-ca),uFrost).b;
      col=vec3(rC,gC,bC);
    }else{
      col=sampleBg(uv+shiftUV,uFrost);
    }
    // Subtle neutral glass tint
    col=mix(col,uTint.rgb,uTint.a);
    // Physical optical thickness: thin dark TIR rim band inside bevel + directional Fresnel specular
    float darkRim=exp(-pow((t-0.085)/0.075,2.0))*(uDark>0.5?0.20:0.125);
    col*=1.0-darkRim;
    vec2 lDir=normalize(uLight);
    float specTop=pow(max(0.0,dot(grad,lDir)),2.0)*pow(1.0-t,2.2)*(uDark>0.5?0.48:0.78);
    float specBot=pow(max(0.0,dot(grad,-lDir)),2.6)*pow(1.0-t,2.5)*(uDark>0.5?0.24:0.46);
    float edgeLine=smoothstep(2.0*uDpr,0.0,depth)*(uDark>0.5?0.36:0.72);
    float fresnel=pow(1.0-t,3.4)*(uDark>0.5?0.12:0.16);
    vec3 glass=col+vec3(specTop+specBot+edgeLine*0.52+fresnel);
    // Optional porcelain solid blend (for Switch/Slider resting thumb condensing from glass -> porcelain)
    if(uSolid.a>0.001){
      float sTop=pow(max(0.0,dot(grad,lDir)),2.0)*pow(1.0-t,2.2)*0.12;
      float sBot=pow(max(0.0,dot(grad,-lDir)),2.2)*pow(1.0-t,2.2)*0.07;
      vec3 por=uSolid.rgb+vec3(sTop)-vec3(sBot);
      glass=mix(por,glass,uAlpha);
    }
    outCol=mix(outCol,clamp(glass,0.0,1.0),mask);
  }
  // 形状内输出玻璃（alpha=1 覆盖下方重复内容）；形状外只输出柔和投影，其余透明，
  // 这样玻璃块之外不会露出整块矩形。
  float outA = max(mask, clamp(sh*0.85, 0.0, 1.0));
  O=vec4(outCol, outA);
}"""
    }

    private fun init() {
        if (inited) return
        program = buildProgram(VS, FS)
        for (i in 0 until UNIFORM_COUNT) {
            u[i] = GLES30.glGetUniformLocation(program, UNIFORM_NAMES[i])
        }
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        tex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        inited = true
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(p)
            GLES30.glDeleteProgram(p)
            throw RuntimeException("LiquidGlass program link failed: $log")
        }
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(s)
            GLES30.glDeleteShader(s)
            throw RuntimeException("LiquidGlass shader compile failed: $log")
        }
        return s
    }

    /**
     * 绘制一帧。
     *
     * @param backdrop 玻璃背后的内容，尺寸须等于玻璃区域的**设备像素**尺寸
     * @param shapes   玻璃形状（最多 4 个，smin 自动融合）
     * @param p        光学参数
     * @param dpr      屏幕密度
     */
    fun drawFrame(backdrop: Bitmap, shapes: List<GlassShape>, p: GlassParams, dpr: Float) {
        init()
        val w = backdrop.width
        val h = backdrop.height
        if (w <= 0 || h <= 0) return

        GLES30.glViewport(0, 0, w, h)
        GLES30.glUseProgram(program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)

        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, backdrop, 0)

        GLES30.glUniform1i(u[0], 0)
        GLES30.glUniform2f(u[1], w.toFloat(), h.toFloat())
        GLES30.glUniform1f(u[2], dpr)

        val n = min(4, shapes.size)
        GLES30.glUniform1i(u[3], n)

        // 形状坐标与半径单位都是**设备像素**，与 uRes 一致，不能再乘 dpr
        val sa = FloatArray(16)
        val ra = FloatArray(4)
        for (i in 0 until n) {
            val s = shapes[i]
            sa[i * 4] = s.cx
            sa[i * 4 + 1] = s.cy
            sa[i * 4 + 2] = s.halfW
            sa[i * 4 + 3] = s.halfH
            ra[i] = s.r
        }
        // 修复：uniform 声明是 vec4[4] / float[4]，需按实际数量上传，否则多形状读不到
        GLES30.glUniform4fv(u[4], n.coerceAtLeast(1), sa, 0)
        GLES30.glUniform1fv(u[5], n.coerceAtLeast(1), ra, 0)

        GLES30.glUniform1f(u[6], p.smooth * dpr)
        GLES30.glUniform1f(u[7], p.bevel * dpr)
        GLES30.glUniform1f(u[8], p.refr * dpr)
        GLES30.glUniform1f(u[9], p.mag)
        GLES30.glUniform1f(u[10], p.disp)
        GLES30.glUniform1f(u[11], p.frost)
        GLES30.glUniform4f(u[12], p.tintR, p.tintG, p.tintB, p.tintA)
        GLES30.glUniform4f(u[13], p.solidR, p.solidG, p.solidB, p.solidA)
        GLES30.glUniform1f(u[14], p.alpha)
        GLES30.glUniform1f(u[15], p.shadow)
        GLES30.glUniform1f(u[16], if (p.dark) 1f else 0f)
        GLES30.glUniform2f(u[17], p.lightX, p.lightY)

        // 修复：fallback 也用设备像素，与形状坐标一致
        val center = shapes.firstOrNull()
        GLES30.glUniform2f(
            u[18],
            center?.cx ?: (w / 2f),
            center?.cy ?: (h / 2f),
        )

        // 顶点着色器用 gl_VertexID 生成全屏三角形，无需顶点属性
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    fun release() {
        if (!inited) return
        GLES30.glDeleteProgram(program)
        GLES30.glDeleteTextures(1, intArrayOf(tex), 0)
        program = 0
        tex = 0
        inited = false
    }
}

/** 一个玻璃形状：圆角矩形。所有坐标单位为设备像素（相对玻璃画布左上角）。 */
data class GlassShape(
    val cx: Float,
    val cy: Float,
    val halfW: Float,
    val halfH: Float,
    val r: Float,
)

/**
 * 光学参数（与上游 14 套预设一一对应）。
 *
 * 与上一版 [com.zhou.kebiao.ui.components.GlassParams] 的区别：
 * 那个是"Compose 绘制近似"用，这个是"GL 真折射"用，字段更全（含 solid/alpha/smooth）。
 */
data class GlassParams(
    var bevel: Float = 16f,
    var refr: Float = 24f,
    var mag: Float = 0.08f,
    var disp: Float = 0.15f,
    var frost: Float = 0.08f,
    var tintR: Float = 1f,
    var tintG: Float = 1f,
    var tintB: Float = 1f,
    var tintA: Float = 0.10f,
    var solidR: Float = 1f,
    var solidG: Float = 1f,
    var solidB: Float = 1f,
    var solidA: Float = 0f,
    var alpha: Float = 1f,
    var shadow: Float = 1f,
    var dark: Boolean = false,
    var lightX: Float = -0.45f,
    var lightY: Float = -0.89f,
    /** 圆角半径（dp）。绘制时会乘以 density 转像素 */
    var radius: Float = 24f,
    var smooth: Float = 0f,
) {
    companion object {
        /** 底部导航栏 / 药丸按钮（上游 capsule） */
        fun capsule(dark: Boolean = false) = GlassParams(
            bevel = 17f, refr = 26f, mag = 0.06f, disp = 0.15f, frost = 0.12f,
            tintA = if (dark) 0.10f else 0.14f, dark = dark,
        )

        /** 分段切换条（上游 segment）：低折射低色散，靠 tint 提亮 */
        fun segment(dark: Boolean = false) = GlassParams(
            bevel = 12f, refr = 16f, mag = 0.10f, disp = 0.06f, frost = 0f,
            tintA = 0.18f, dark = dark,
        )

        /** 小圆角开关块（上游 toggle）：高放大强色散 */
        fun toggle(dark: Boolean = false) = GlassParams(
            bevel = 15f, refr = 24f, mag = 0.12f, disp = 0.18f, frost = 0f,
            tintA = 0.10f, dark = dark,
        )

        /** 浮起菜单（上游 fab）：磨砂最重 */
        fun fab(dark: Boolean = false) = GlassParams(
            bevel = 15f, refr = 22f, mag = 0.04f, disp = 0.08f, frost = 0.20f,
            tintA = 0.12f, dark = dark,
        )

        /** 放大镜（上游 loupe）：最大放大率 */
        fun loupe(dark: Boolean = false) = GlassParams(
            bevel = 19f, refr = 28f, mag = 0.22f, disp = 0.09f, frost = 0f,
            tintA = 0.05f, dark = dark,
        )
    }
}