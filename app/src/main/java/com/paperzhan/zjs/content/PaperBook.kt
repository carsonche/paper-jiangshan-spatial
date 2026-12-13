package com.paperzhan.zjs.content

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.math.Vector3

/**
 * 册页：一叠烘好的纸页，一页一张大纸牌，左右两枚朱红箭头翻页。
 *
 * 纸将册（4 页）/ 兵器谱（3 页）都用它。页是"烘成 PNG 的整页"而不是十几个小实体，
 * 这样一页只花 1 个 draw call，也不必为每个字单独建材质。
 */
class PaperBook(
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
) {

    private var plate: ModelEntity? = null
    private var left: ModelEntity? = null
    private var right: ModelEntity? = null
    private var prefix = ""
    private var pages = 0

    var index = 0
        private set

    var isOpen = false
        private set

    /** 当前页左右箭头的可点区域（没打开就是空） */
    fun targets(): List<PaperRay.Target> {
        if (!isOpen) return emptyList()
        return listOf(
            PaperRay.Target("bookL", Vector3(-ARROW_X, Y, Z), ARROW / 2f, ARROW / 2f),
            PaperRay.Target("bookR", Vector3(ARROW_X, Y, Z), ARROW / 2f, ARROW / 2f),
        )
    }

    fun open(pagePrefix: String, pageCount: Int, startIndex: Int = 0) {
        close()
        prefix = pagePrefix
        pages = pageCount.coerceAtLeast(1)
        index = startIndex.coerceIn(0, pages - 1)
        isOpen = true
        try {
            plate = PaperLabel.create(
                asset = "asset://ui/$prefix$index.png",
                width = W,
                height = W * PAGE_ASPECT,
                position = Vector3(0f, Y, Z),
            ).also { add(it) }
            left = PaperLabel.create(
                asset = "asset://ui/arrow_l.png",
                width = ARROW,
                height = ARROW,
                position = Vector3(-ARROW_X, Y, Z),
                masked = true,
            ).also { add(it) }
            right = PaperLabel.create(
                asset = "asset://ui/arrow_r.png",
                width = ARROW,
                height = ARROW,
                position = Vector3(ARROW_X, Y, Z),
                masked = true,
            ).also { add(it) }
        } catch (t: Throwable) {
            Log.e("PaperBook", "open $pagePrefix failed", t)
        }
    }

    /** 翻页：到头顶就停住（不循环），没翻动返回 false */
    fun turn(delta: Int): Boolean {
        if (!isOpen) return false
        val next = (index + delta).coerceIn(0, pages - 1)
        if (next == index) return false
        index = next
        val p = plate ?: return false
        runCatching { remove(p) }
        plate = try {
            PaperLabel.create(
                asset = "asset://ui/$prefix$index.png",
                width = W,
                height = W * PAGE_ASPECT,
                position = Vector3(0f, Y, Z),
            ).also { add(it) }
        } catch (t: Throwable) {
            Log.w("PaperBook", "turn failed: ${t.message}")
            null
        }
        return true
    }

    fun close() {
        listOfNotNull(plate, left, right).forEach { e -> runCatching { remove(e) } }
        plate = null
        left = null
        right = null
        isOpen = false
        pages = 0
        index = 0
    }

    companion object {
        /** 页面宽度：46 厘米，比章卡大一点，字才读得清 */
        const val W = 0.36f
        const val PAGE_ASPECT = 680f / 1024f
        const val Y = 0.0f
        const val Z = 0.235f
        const val ARROW = 0.045f
        const val ARROW_X = 0.225f
    }
}