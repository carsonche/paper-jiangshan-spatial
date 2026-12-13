package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/**
 * 自创武将（"捏将"）：原版是 2D 画布捏人 + 拼音取名，Spatial 里没有画布也没有字体，
 * 所以这里用"纸偶可选配色 + 体量"表达同一件事：
 *
 * - 甲色：五色纸袍（朱红 / 靛青 / 竹青 / 墨黑 / 鎏金），落到纸将背后的靠旗纸片上，
 *   战斗中一眼能认出是自己捏的人；
 * - 体量：轻捷 / 标准 / 厚重，改血量、伤害与出手间隔，同时改纸将整体缩放；
 * - 兵器沿用兵器谱那三十件，捏完之后照样能换。
 *
 * 交互全部是 3D 纸片：五块色片 + 三块体量片 + 一块"上阵"，手柄射线直接点。
 */
class PaperForge(
    private val add: (Entity) -> Unit,
) {

    /** 一色纸袍：robe 给靠旗，accent 给旗杆包边 */
    class Robe(val name: String, val r: Float, val g: Float, val b: Float, val ar: Float, val ag: Float, val ab: Float)

    /** 一体量：血量 / 伤害 / 出手间隔倍率 + 纸将缩放 */
    class Bulk(val name: String, val hp: Float, val dmg: Float, val period: Float, val scale: Float)

    var robeIndex = 0
        private set
    var bulkIndex = 1
        private set

    val robe: Robe get() = ROBES[robeIndex]
    val bulk: Bulk get() = BULKS[bulkIndex]

    private var title: ModelEntity? = null
    private var goPlate: ModelEntity? = null
    private val robeChips = ArrayList<ModelEntity>(ROBES.size)
    private val bulkChips = ArrayList<ModelEntity>(BULKS.size)
    private var built = false
    private var shown = false
    /** 隐藏用"整体下移三米"，不靠 isVisible：纸牌实体上的可见标记对 PaperLabel 不一定生效 */
    private var hidden = true

    fun show() {
        build()
        hidden = false
        applyChips()
        shown = true
    }

    fun hide() {
        if (!built) return
        hidden = true
        applyChips()
        shown = false
    }

    private fun place(e: ModelEntity?, x: Float, y: Float, z: Float) {
        e?.components[TransformComponent::class.java]?.setPosition(
            Vector3(x, y + if (hidden) -3f else 0f, z)
        )
    }

    /** 点中哪块；返回 true 表示这次按键被捏将界面吃掉 */
    fun click(id: String): Boolean {
        if (!shown) return false
        if (id.startsWith("chipR")) {
            val i = id.removePrefix("chipR").toIntOrNull() ?: return false
            if (i !in ROBES.indices) return false
            robeIndex = i
            applyChips()
            PaperSfx.play("chime", 0.45f, 1.05f + i * 0.03f)
            return true
        }
        if (id.startsWith("chipB")) {
            val i = id.removePrefix("chipB").toIntOrNull() ?: return false
            if (i !in BULKS.indices) return false
            bulkIndex = i
            applyChips()
            PaperSfx.play("fold", 0.6f, 0.9f + i * 0.08f)
            return true
        }
        return false
    }

    fun goHovered(id: String?): Boolean = id == "forgeGo"

    fun targets(): List<PaperRay.Target> {
        if (!shown) return emptyList()
        val list = ArrayList<PaperRay.Target>(ROBES.size + BULKS.size + 1)
        robeChips.forEachIndexed { i, e ->
            list.add(PaperRay.Target("chipR$i", Vector3(ROBE_X0 + i * CHIP_GAP, ROBE_Y, UI_Z), CHIP / 2f, CHIP / 2f))
        }
        bulkChips.forEachIndexed { i, _ ->
            list.add(PaperRay.Target("chipB$i", Vector3(BULK_X0 + i * BULK_GAP, BULK_Y, UI_Z), BULK_CHIP / 2f, BULK_CHIP / 2f))
        }
        goPlate?.let {
            list.add(PaperRay.Target("forgeGo", Vector3(GO_X, GO_Y, UI_Z + 0.004f), GO_W / 2f, GO_W * 140f / 300f / 2f))
        }
        return list
    }

    /** 当前配色对应的靠旗颜色（给战斗里的纸将挂旗用） */
    fun pennantColor(): Color4 = Color4(robe.r, robe.g, robe.b, 1f)
    fun poleColor(): Color4 = Color4(robe.ar, robe.ag, robe.ab, 1f)

    private fun applyChips() {
        val off = if (hidden) -3f else 0f
        robeChips.forEachIndexed { i, e ->
            val z = if (i == robeIndex) UI_Z + 0.016f else UI_Z
            e.components[TransformComponent::class.java]?.setPosition(
                Vector3(ROBE_X0 + i * CHIP_GAP, ROBE_Y + off, z)
            )
        }
        bulkChips.forEachIndexed { i, e ->
            val z = if (i == bulkIndex) UI_Z + 0.016f else UI_Z
            e.components[TransformComponent::class.java]?.setPosition(
                Vector3(BULK_X0 + i * BULK_GAP, BULK_Y + off, z)
            )
        }
        place(title, 0f, TITLE_Y, UI_Z)
        place(goPlate, GO_X, GO_Y, UI_Z + 0.004f)
    }

    private fun build() {
        if (built) return
        built = true
        try {
            title = PaperLabel.create(
                asset = "asset://ui/plate_forge_title.png",
                width = TITLE_W,
                height = TITLE_W * 190f / 720f,
                position = Vector3(0f, TITLE_Y, UI_Z),
            ).also { add(it) }
        } catch (t: Throwable) {
            android.util.Log.w("PaperForge", "title failed: ${t.message}")
        }
        ROBES.forEachIndexed { i, r ->
            val e = chip(CHIP, CHIP, r.r, r.g, r.b, Vector3(ROBE_X0 + i * CHIP_GAP, ROBE_Y, UI_Z))
            e?.let { robeChips.add(it) }
        }
        BULKS.forEachIndexed { i, _ ->
            val s = BULK_SIZES[i]
            val e = chip(s, s, 0.34f, 0.30f, 0.26f, Vector3(BULK_X0 + i * BULK_GAP, BULK_Y, UI_Z))
            e?.let { bulkChips.add(it) }
        }
        try {
            goPlate = PaperLabel.create(
                asset = "asset://ui/plate_forge_go.png",
                width = GO_W,
                height = GO_W * 140f / 300f,
                position = Vector3(GO_X, GO_Y, UI_Z + 0.004f),
            ).also { add(it) }
        } catch (t: Throwable) {
            android.util.Log.w("PaperForge", "go plate failed: ${t.message}")
        }
        android.util.Log.i("PaperForge", "built robes=${robeChips.size} bulks=${bulkChips.size}")
    }

    private fun chip(w: Float, h: Float, r: Float, g: Float, b: Float, pos: Vector3): ModelEntity? = try {
        val mesh = MeshResource.createBox(size = Vector3(w, h, 0.0035f), cornerRadius = 0.0012f)
        runCatching { mesh.toGlobal() }
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(r, g, b, 1f))
            setMetallic(0f)
            setRoughness(0.95f)
            runCatching { toGlobal() }
        }
        ModelEntity(mesh = mesh, material = mat).also { e ->
            e.components[TransformComponent::class.java]?.setPosition(pos)
            add(e)
        }
    } catch (t: Throwable) {
        android.util.Log.w("PaperForge", "chip failed: ${t.message}")
        null
    }

    companion object {
        val ROBES = listOf(
            Robe("朱红", 0.70f, 0.22f, 0.17f, 0.85f, 0.64f, 0.25f),
            Robe("靛青", 0.18f, 0.26f, 0.40f, 0.72f, 0.74f, 0.78f),
            Robe("竹青", 0.26f, 0.44f, 0.33f, 0.80f, 0.84f, 0.66f),
            Robe("墨黑", 0.17f, 0.15f, 0.14f, 0.86f, 0.72f, 0.42f),
            Robe("鎏金", 0.74f, 0.56f, 0.22f, 0.96f, 0.90f, 0.74f),
        )

        val BULKS = listOf(
            Bulk("轻捷", 0.90f, 0.95f, 0.90f, 0.94f),
            Bulk("标准", 1.00f, 1.00f, 1.00f, 1.00f),
            Bulk("厚重", 1.15f, 1.10f, 1.12f, 1.07f),
        )

        private val BULK_SIZES = floatArrayOf(0.030f, 0.038f, 0.046f)

        const val UI_Z = 0.268f
        private const val TITLE_W = 0.30f
        private const val TITLE_Y = 0.152f
        private const val CHIP = 0.034f
        private const val CHIP_GAP = 0.074f
        private const val ROBE_X0 = -2 * CHIP_GAP
        private const val ROBE_Y = 0.096f
        private const val BULK_CHIP = 0.038f
        private const val BULK_GAP = 0.084f
        private const val BULK_X0 = -BULK_GAP
        private const val BULK_Y = 0.050f
        private const val GO_W = 0.115f
        private const val GO_X = 0.258f
        private const val GO_Y = -0.232f

        /** 靠旗：挂在我方纸将背后的纸片，颜色就是捏出来的甲色 */
        fun attachPennant(general: PaperGeneral, robe: Color4, pole: Color4): List<ModelEntity> = try {
            val flagMesh = MeshResource.createPlane(0.026f, 0.018f, 0f)
            runCatching { flagMesh.toGlobal() }
            val flagMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(robe)
                setMetallic(0f)
                setRoughness(0.95f)
                runCatching { toGlobal() }
            }
            val flag = ModelEntity(mesh = flagMesh, material = flagMat)
            flag.components[TransformComponent::class.java]?.setPosition(Vector3(0.016f, 0.058f, -0.012f))

            val poleMesh = MeshResource.createPlane(0.0035f, 0.046f, 0f)
            runCatching { poleMesh.toGlobal() }
            val poleMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(pole)
                setMetallic(0f)
                setRoughness(0.95f)
                runCatching { toGlobal() }
            }
            val stick = ModelEntity(mesh = poleMesh, material = poleMat)
            stick.components[TransformComponent::class.java]?.setPosition(Vector3(0.004f, 0.070f, -0.013f))
            general.root.addChild(stick)
            general.root.addChild(flag)
            listOf(flag, stick)
        } catch (t: Throwable) {
            android.util.Log.w("PaperForge", "pennant failed: ${t.message}")
            emptyList()
        }
    }
}