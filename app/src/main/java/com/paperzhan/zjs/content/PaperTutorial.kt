package com.paperzhan.zjs.content

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.math.Vector3

/**
 * 首次进入的教学：三张纸牌讲清扳机 / 握把 / 射线 / 视角。
 *
 * 为什么要它：评审第一次戴上头显，没有任何"这游戏怎么玩"的线索，只会看到一座纸城站着。
 * 教学放在选将之前，翻完三页才进选将；之后从「教学」牌随时可以重看。
 */
class PaperTutorial(
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
    private val digits: PaperDigits,
) {

    private var plate: ModelEntity? = null

    var page: Int = 0
        private set
    var isOpen: Boolean = false
        private set

    private var pages: Int = 5

    fun open(start: Int = 0) {
        close()
        isOpen = true
        page = start.coerceIn(0, pages - 1)
        build()
    }

    private fun build() {
        plate?.let { p -> runCatching { remove(p) } }
        plate = try {
            PaperLabel.create(
                asset = "asset://ui/plate_tut_$page.png",
                width = W, height = W * 700f / 1000f,
                position = Vector3(0f, Y, Z),
            ).also { add(it) }
        } catch (t: Throwable) {
            Log.w("PaperTutorial", "page $page failed: ${t.message}")
            null
        }
        digits.show("${page + 1}/$pages", 0f, PROGRESS_Y, Z, PROGRESS_SCALE)
    }

    /** 翻下一页；已经最后一页就返回 true 表示该退出了 */
    fun next(): Boolean {
        if (!isOpen) return true
        if (page >= pages - 1) return true
        page++
        build()
        return false
    }

    fun targets(): List<PaperRay.Target> {
        if (!isOpen) return emptyList()
        return listOf(PaperRay.Target("tut", Vector3(0f, Y, Z), W / 2f, W * 700f / 1000f / 2f))
    }

    fun close() {
        plate?.let { p -> runCatching { remove(p) } }
        plate = null
        isOpen = false
        digits.clear()
    }

    companion object {
        const val W = 0.760f
        const val Y = 0.020f
        const val Z = 0.235f
        const val PROGRESS_Y = -0.330f
        const val PROGRESS_SCALE = 0.070f
    }
}