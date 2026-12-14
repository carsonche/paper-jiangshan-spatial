package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3

/**
 * 手把手教学关：不是"看三页纸牌"，而是在真打的时候一步一步等你做出来。
 *
 * 五步，每步只有玩家真的做出那个动作才翻下一张：
 *   ① 握把格挡 → ② 扳机出刀命中 → ③ 摇杆走位 → ④ 左X/左摇杆按下跳上屋脊 → ⑤ 右X 绝技
 *
 * 为什么用"状态判定"而不是按键回调：按键可能被 UI 抢先消费（射线点牌），
 * 直接看 PaperDuel 里的实际状态（guardGlow / combo / laneX / onRoof / specialCd）
 * 才不会出现"我按了但它没认"的情况。
 */
class PaperCoach(
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
    private val width: Float = 0.420f,
    private val y: Float = 0.300f,
    private val z: Float = 0.235f,
) {

    companion object {
        const val STEPS = 5
        /** 换牌后至少留 0.5 秒给人读完，避免"刚抬手就翻页" */
        private const val HOLD = 0.5f
        private const val HIDDEN = -3f
    }

    private val plates = ArrayList<Entity>(STEPS)

    var step: Int = -1
        private set

    /** 全部做完的那一帧为 true，调用方据此落盘 + 收牌 */
    var finished: Boolean = false
        private set

    private var hold = 0f

    fun build() {
        if (plates.isNotEmpty()) return
        val h = width * 190f / 720f
        repeat(STEPS) { i ->
            val e = PaperLabel.create(
                asset = "asset://ui/coach_$i.png",
                width = width,
                height = h,
                position = Vector3(0f, y + HIDDEN, z),
                masked = true,
            )
            add(e)
            plates.add(e)
        }
    }

    fun start() {
        build()
        finished = false
        step = 0
        hold = 0f
        sync()
    }

    fun close() {
        step = -1
        plates.forEach { e -> e.components[TransformComponent::class.java]?.setPosition(Vector3(0f, y + HIDDEN, z)) }
    }

    private fun sync() {
        plates.forEachIndexed { i, e ->
            val ty = if (i == step) y else y + HIDDEN
            e.components[TransformComponent::class.java]?.setPosition(Vector3(0f, ty, z))
        }
    }

    /** 每帧调用；返回这一步是否刚好完成（播放提示音用） */
    fun update(duel: PaperDuel, dt: Float): Boolean {
        if (step < 0) return false
        hold += dt
        if (hold < HOLD) return false
        val done = when (step) {
            0 -> duel.guardGlow > 0.15f
            1 -> duel.combo >= 1
            2 -> kotlin.math.abs(duel.laneX) > 0.020f
            3 -> duel.onRoof
            4 -> !duel.specialReady
            else -> false
        }
        if (!done) return false
        hold = 0f
        step++
        if (step >= STEPS) {
            step = -1
            finished = true
            close()
        } else {
            sync()
        }
        return true
    }
}