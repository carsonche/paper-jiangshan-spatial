package com.paperzhan.zjs.content

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType

/**
 * PICO 侧的交互层：视角、定位、震动、数字牌。
 *
 * 这一批不是网页版的复刻，而是"搬到 6DoF 里必须补的东西"：
 *  · 网页是一块铺满屏幕的画，VR 里只有 1.1 米的案头沙盘，得能远观、能拉近；
 *  · 网页点按钮，VR 用手指（射线）点纸牌；
 *  · 网页有鼠标滚轮，VR 用摇杆与双手握把间距缩放。
 */

/** 手柄震动：6.1.9 的 platform 层其实有系统震动接口，三档对应命中 / 破墙 / 精准格挡 */
object PaperHaptics {

    private const val TAG = "PaperHaptics"

    // 实现类是 internal（Kotlin 层不可见），但 JVM 上是 public，反射拿一个实例即可
    private val impl: Any? = runCatching {
        Class.forName("com.pico.spatial.ui.platform.SpatialHandControllerHapticImpl")
            .getDeclaredConstructor().newInstance()
    }.onFailure {
        Log.w(TAG, "haptic impl unavailable: ${it.message}")
    }.getOrNull()

    private val feedback: java.lang.reflect.Method? =
        impl?.javaClass?.methods?.firstOrNull { it.name == "feedback" && it.parameterTypes.size == 2 }

    var enabled: Boolean = true
    private var failed = false

    private fun play(level: Int, freq: Int, duration: Int) {
        if (!enabled || failed) return
        val h = impl ?: return
        val m = feedback ?: return
        val t = runCatching { HandControllerHapticType(level, freq, duration).coerceToValidRange() }
            .getOrNull() ?: return
        runCatching { m.invoke(h, t, HandController.Right) }
            .onFailure {
                failed = true
                Log.w(TAG, "feedback failed: ${it.message}")
            }
    }

    /** 命中：轻、短，一下就走 */
    fun light() = play(2, 70, 16)

    /** 破墙：重、低频、稍长 */
    fun heavy() = play(4, 35, 45)

    /** 精准格挡：两下短促的"叮叮" */
    fun perfect() {
        play(3, 95, 14)
        play(3, 60, 22)
    }
}

/**
 * 视角与定位：只动 world 容器，不动相机（6.1.9 没有相机控制接口）。
 *
 * 视角两档：平视 / 远观。
 *
 * 为什么没有 45° 俯拍：paper_city.glb 是"单面开口的立体书盒"——底板 1.1m×0.85m，
 * 整只盒子在 SDK 里是单个不可拆实体（getChildren() 返回 0），只要把世界绕 X 轴转过约 10°，
 * 镜头看到的就是盒子的暗色外壳或内壁，城市被整块挡住。±22°、±46°、推远再转都试过，
 * 结果一致：这是资产结构决定的，不是参数没调好。所以"远观"用推远 + 缩小表达，
 * 等同把桌子往后推看全貌，录宣传片、看纸墙血条都够用。
 *
 * 定位三档：案头（原位）/ 眼前（抬高一点）/ 近观（再抬近一点），配合摇杆与捏合缩放。
 */
class PaperView(private val baseY: Float) {

    var top: Boolean = false
        private set
    var place: Int = 0
        private set
    var zoom: Float = 1f
        private set

    private var curPitch = 0f
    private var curY = baseY
    private var curZ = 0f
    private var curScale = 1f

    fun toggleTop() {
        top = !top
    }

    fun cyclePlace() {
        place = (place + 1) % 3
    }

    fun zoomBy(delta: Float) {
        zoom = (zoom + delta).coerceIn(0.70f, 1.60f)
    }

    fun reset() {
        top = false
        place = 0
        zoom = 1f
    }

    val zoomLabel: Int get() = (zoom * 100f).toInt()

    fun apply(world: Entity, dt: Float) {
        val tPitch = 0f
        val tY = baseY + if (top) 0.030f else when (place) {
            0 -> 0f
            1 -> 0.055f
            else -> 0.100f
        }
        val tZ = if (top) -0.300f else when (place) {
            0 -> 0f
            1 -> 0.045f
            else -> 0.100f
        }
        val tZoom = zoom * if (top) 0.72f else 1f

        // 7f 阻尼插值：视角切换是"推过去"，不是"跳过去"
        val k = (dt * 7f).coerceIn(0f, 1f)
        curPitch += (tPitch - curPitch) * k
        curY += (tY - curY) * k
        curZ += (tZ - curZ) * k
        curScale += (tZoom - curScale) * k

        val t = world.components[TransformComponent::class.java] ?: return
        t.setPosition(Vector3(0f, curY, curZ))
        t.setEulerAngles(EulerAngles(curPitch, 0f, 0f))
        t.setScaleVector(Vector3(curScale, curScale, curScale))
    }
}

/**
 * 纸数字：把一串数字 / 斜杠 / 减号排成一排纸片，用来显示收集度、连胜、最快通关。
 *
 * 6.1.9 没有文字渲染，只能一张张数字纸片拼；每串数字都压一块墨色小底板，
 * 否则白字压在米白纸城上基本看不见。
 */
class PaperDigits(
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
) {

    private val made = ArrayList<ModelEntity>()
    private var lastKey: String? = null

    fun show(text: String, x: Float, y: Float, z: Float, scale: Float) {
        val key = "$text|$x|$y|$z|$scale"
        if (key == lastKey) return
        lastKey = key
        clear(keepKey = true)

        val chars = text.toCharArray()
        val gw = scale * 0.70f
        val gap = scale * 0.08f
        val totalW = chars.size * (gw + gap) - gap
        if (totalW <= 0f) return

        // 底板先铺：宽一排、高略大于字，压 2.5mm 在后面
        runCatching {
            PaperLabel.create(
                asset = "asset://ui/num_plate.png",
                width = totalW + scale * 0.26f,
                height = scale * 1.20f,
                position = Vector3(x, y, z - 0.0025f),
            )
        }.getOrNull()?.let {
            add(it)
            made.add(it)
        }

        var cx = x - totalW / 2f + gw / 2f
        for (c in chars) {
            val asset = when (c) {
                '/' -> "num_slash"
                '-' -> "num_dash"
                'x', 'X', '×' -> "num_x"
                in '0'..'9' -> "num_$c"
                else -> null
            }
            if (asset != null) {
                runCatching {
                    PaperLabel.create(
                        asset = "asset://ui/$asset.png",
                        width = gw,
                        height = scale,
                        position = Vector3(cx, y, z),
                    )
                }.getOrNull()?.let {
                    add(it)
                    made.add(it)
                }
            }
            cx += gw + gap
        }
    }

    fun clear() = clear(keepKey = false)

    private fun clear(keepKey: Boolean) {
        for (e in made) runCatching { remove(e) }
        made.clear()
        if (!keepKey) lastKey = null
    }
}