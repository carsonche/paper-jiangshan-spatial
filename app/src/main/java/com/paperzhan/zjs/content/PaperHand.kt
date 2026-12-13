package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3

/**
 * 手牌：把"四个按键"变成"四张纸牌"。
 *
 * 网页版是一排按钮，VR 里按键既不好找也没有反馈，所以做成一排立在沙盘前沿的纸牌：
 * 出哪张牌，那张牌就往前上方弹一下再落回，等于把"我出了什么"直接画出来。
 *
 * 只做位移与缩放，不动材质（PBR 改 alpha 会牵动混合排序，收益不抵风险）。
 */
class PaperHand(private val add: (Entity) -> Unit) {

    private class Card(
        val entity: ModelEntity,
        val x: Float,
        var t: Float = -1f,
    )

    private val cards = ArrayList<Card>(4)
    private var visible = false

    /** 牌序与 PaperDuel 的动作一一对应：斩 / 御 / 避 / 技 */
    private val assets = arrayOf(
        "asset://ui/card_atk.png",
        "asset://ui/card_guard.png",
        "asset://ui/card_dodge.png",
        "asset://ui/card_skill.png",
    )

    private val xs = floatArrayOf(-0.105f, -0.035f, 0.035f, 0.105f)

    fun create() {
        if (cards.isNotEmpty()) return
        assets.forEachIndexed { i, asset ->
            val e = PaperLabel.create(
                asset = asset,
                width = CARD_W,
                height = CARD_H,
                position = Vector3(xs[i], HIDDEN_Y, HAND_Z),
                euler = FAN[i],
            )
            e.components[TransformComponent::class.java]?.setScaleVector(Vector3(TINY, TINY, TINY))
            add(e)
            cards.add(Card(e, xs[i]))
        }
    }

    /** 选将界面不要手牌，开打才亮出来 */
    fun setVisible(v: Boolean) {
        if (visible == v) return
        visible = v
        cards.forEach { c ->
            c.t = -1f
            c.entity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(c.x, if (v) HAND_Y else HIDDEN_Y, HAND_Z))
                setScaleVector(Vector3(if (v) 1f else TINY, if (v) 1f else TINY, if (v) 1f else TINY))
            }
        }
    }

    /** 出牌：这张牌弹一下。index 0..3 = 斩/御/避/技 */
    fun play(index: Int) {
        cards.getOrNull(index)?.let { it.t = 0f }
    }

    fun update(dt: Float) {
        if (!visible) return
        cards.forEach { c ->
            if (c.t < 0f) return@forEach
            c.t += dt
            val k = c.t / POP_SECONDS
            if (k >= 1f) {
                c.t = -1f
                c.entity.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(c.x, HAND_Y, HAND_Z))
                    setScaleVector(Vector3(1f, 1f, 1f))
                }
                return@forEach
            }
            // 前 40% 弹起，后 60% 落回
            val lift = if (k < 0.4f) k / 0.4f else 1f - (k - 0.4f) / 0.6f
            val s = 1f + 0.28f * lift
            c.entity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(c.x, HAND_Y + 0.042f * lift, HAND_Z + 0.024f * lift))
                setScaleVector(Vector3(s, s, s))
            }
        }
    }

    companion object {
        const val CARD_W = 0.046f
        const val CARD_H = 0.069f
        const val HAND_Y = -0.300f
        const val HAND_Z = 0.26f
        const val HIDDEN_Y = -2f
        private const val TINY = 0.001f
        private const val POP_SECONDS = 0.30f

        /** 四张牌微微扇形外倾，像握在手里 */
        private val FAN = arrayOf(
            com.pico.spatial.core.math.EulerAngles(0f, 7f, 3f),
            com.pico.spatial.core.math.EulerAngles(0f, 2.5f, 1f),
            com.pico.spatial.core.math.EulerAngles(0f, -2.5f, -1f),
            com.pico.spatial.core.math.EulerAngles(0f, -7f, -3f),
        )
    }
}