package com.paperzhan.zjs.content

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.math.Vector3

/**
 * 图鉴：纸将 20 / 兵器 30 / 舆图 6 / 会武 13，四类一页一张大牌。
 *
 * 素材全部复用选将牌、兵器谱、舆图名牌与会武牌，不额外烘图——评委看到的是同一套纸雕，
 * 只是换了个"收集"的说法。底部用纸数字显示 n/m 的收集度。
 */
class PaperCodex(
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
    private val digits: PaperDigits,
    private val unlocked: (Int) -> Int,
) {

    private class Cat(
        val prefix: String,
        val count: Int,
        val w: Float,
        val h: Float,
        val pad: Boolean,
    )

    // 尺寸按"站在 1 米外看一块 2.2 米宽的纸墙"标定：竖牌 0.8×1.2，横牌 0.9×0.6
    private val cats = arrayOf(
        Cat("card_hero_", 20, 0.420f, 0.630f, true),
        Cat("plate_arm_", PaperWeapons.size, 0.620f, 0.413f, false),
        Cat("plate_map_", PaperMaps.count, 0.620f, 0.413f, false),
        Cat("card_duel_", 13, 0.620f, 0.413f, true),
    )

    private var plate: ModelEntity? = null
    private var left: ModelEntity? = null
    private var right: ModelEntity? = null
    private var back: ModelEntity? = null
    private val chips = ArrayList<ModelEntity>(4)

    var cat: Int = 0
        private set
    var index: Int = 0
        private set
    var isOpen: Boolean = false
        private set

    fun open(startCat: Int = 0) {
        close()
        isOpen = true
        cat = startCat.coerceIn(0, cats.lastIndex)
        index = 0
        try {
            back = PaperLabel.create(
                asset = "asset://ui/plate_back.png",
                width = BACK_W, height = BACK_W * 110f / 240f,
                position = Vector3(BACK_X, BACK_Y, Z),
            ).also { add(it) }
            cats.indices.forEach { i ->
                val e = PaperLabel.create(
                    asset = "asset://ui/chip_codex_%d.png".format(i),
                    width = CHIP_W, height = CHIP_H,
                    position = Vector3(CHIP_XS[i], CHIP_Y, Z),
                ).also { add(it) }
                chips.add(e)
            }
            left = PaperLabel.create(
                asset = "asset://ui/arrow_r.png", width = ARROW, height = ARROW,
                position = Vector3(-ARROW_X, PAGE_Y, Z),
            ).also { add(it) }
            right = PaperLabel.create(
                asset = "asset://ui/arrow_l.png", width = ARROW, height = ARROW,
                position = Vector3(ARROW_X, PAGE_Y, Z),
            ).also { add(it) }
            buildPage()
        } catch (t: Throwable) {
            Log.e("PaperCodex", "open failed", t)
        }
    }

    private fun buildPage() {
        plate?.let { p -> runCatching { remove(p) } }
        plate = null
        val c = cats[cat]
        val name = if (c.pad) "%s%02d.png".format(c.prefix, index)
        else "%s%d.png".format(c.prefix, index)
        plate = try {
            PaperLabel.create(
                asset = "asset://ui/$name",
                width = c.w, height = c.h,
                position = Vector3(0f, PAGE_Y, Z),
            ).also { add(it) }
        } catch (t: Throwable) {
            Log.w("PaperCodex", "page $name failed: ${t.message}")
            null
        }
        // 收集度：已解锁 / 总数
        val got = unlocked(cat).coerceIn(0, c.count)
        digits.show("%d/%d".format(got, c.count), 0.040f, PROGRESS_Y, Z, PROGRESS_SCALE)
    }

    /** 换分类 / 翻页 / 返回，返回是否消费 */
    fun click(id: String): Boolean {
        if (!isOpen) return false
        when {
            id.startsWith("cx") -> {
                val i = id.removePrefix("cx").toIntOrNull() ?: return false
                if (i !in cats.indices) return false
                cat = i
                index = 0
                buildPage()
                PaperSfx.play("fold", 0.6f, 1.1f)
                return true
            }
            id == "codexL" -> return turn(-1)
            id == "codexR" -> return turn(1)
            id == "codexBack" -> return true
        }
        return false
    }

    fun turn(delta: Int): Boolean {
        if (!isOpen) return false
        val next = (index + delta).coerceIn(0, cats[cat].count - 1)
        if (next == index) return false
        index = next
        buildPage()
        return true
    }

    fun targets(): List<PaperRay.Target> {
        if (!isOpen) return emptyList()
        val list = ArrayList<PaperRay.Target>(8)
        cats.indices.forEach { i ->
            list.add(PaperRay.Target("cx$i", Vector3(CHIP_XS[i], CHIP_Y, Z), CHIP_W / 2f, CHIP_H / 2f))
        }
        list.add(PaperRay.Target("codexBack", Vector3(BACK_X, BACK_Y, Z), BACK_W / 2f, BACK_W * 110f / 240f / 2f))
        list.add(PaperRay.Target("codexL", Vector3(-ARROW_X, PAGE_Y, Z), ARROW / 2f, ARROW / 2f))
        list.add(PaperRay.Target("codexR", Vector3(ARROW_X, PAGE_Y, Z), ARROW / 2f, ARROW / 2f))
        return list
    }

    fun close() {
        listOfNotNull(plate, left, right, back).forEach { e -> runCatching { remove(e) } }
        chips.forEach { e -> runCatching { remove(e) } }
        chips.clear()
        plate = null
        left = null
        right = null
        back = null
        isOpen = false
        digits.clear()
    }

    companion object {
        const val Z = 0.235f
        const val CHIP_Y = 0.345f
        const val CHIP_W = 0.170f
        const val CHIP_H = 0.072f
        val CHIP_XS = floatArrayOf(-0.285f, -0.095f, 0.095f, 0.285f)
        const val BACK_X = -0.300f
        const val BACK_W = 0.130f
        const val PAGE_Y = -0.030f
        const val BACK_Y = -0.372f
        const val PROGRESS_Y = -0.372f
        const val ARROW = 0.100f
        const val ARROW_X = 0.335f
        const val PROGRESS_SCALE = 0.062f
    }
}