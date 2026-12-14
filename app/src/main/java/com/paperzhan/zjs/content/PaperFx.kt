package com.paperzhan.zjs.content

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/**
 * 反馈层：音效、飘字、选将牌、结算牌。
 *
 * 网页版这些东西一大半是 DOM + CSS 动画做的，Spatial 里没有 DOM，2D 面板在
 * volumetric 容器里又不渲染，所以统一改成"烘焙纹理 + 3D 薄片 + 每帧改位置"。
 * 三块加起来不到 40 个 draw call，且只有短暂存活的对象，稳态不占预算。
 */

/** 音效：SoundPool 直接读 assets，走系统混音，不依赖 spatial 的 3D 音频管线 */
object PaperSfx {

    private const val TAG = "PaperSfx"

    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()

    /** 自制 6 个 wav（挥刀 / 受击 / 格挡 / 破纸 / 胜 / 负），外加原版三个 mp3（出刀 / 折纸 / 铜铃） */
    private val WAV = listOf("swing", "hit", "guard", "break", "win", "lose")
    private val MP3 = listOf("strike", "fold", "chime")

    fun init(context: Context) {
        if (pool != null) return
        val p = try {
            SoundPool.Builder()
                .setMaxStreams(6)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
        } catch (t: Throwable) {
            Log.e(TAG, "SoundPool create failed", t)
            return
        }
        WAV.forEach { name ->
            runCatching {
                context.assets.openFd("audio/$name.wav").use { fd ->
                    ids[name] = p.load(fd, 1)
                }
            }.onFailure { Log.w(TAG, "sfx load fail $name: ${it.message}") }
        }
        MP3.forEach { name ->
            runCatching {
                context.assets.openFd("audio/$name.mp3").use { fd ->
                    ids[name] = p.load(fd, 1)
                }
            }.onFailure { Log.w(TAG, "sfx load fail $name.mp3: ${it.message}") }
        }
        pool = p
        Log.i(TAG, "sound pool ready, loaded=${ids.size}")
    }

    fun play(name: String, volume: Float = 1f, rate: Float = 1f) {
        val p = pool ?: return
        val id = ids[name] ?: return
        runCatching { p.play(id, volume, volume, 1, 0, rate) }
    }
}

/**
 * 飘字：伤害数字 / 连击数。
 *
 * 数字是 0-9 加两个符号的贴图，一个数字一个薄片，往上飘 0.9 秒后自行摘除。
 * 为什么不做成一张动态纹理：6.1.9 没有运行时绘制到纹理的接口（无 RawMesh / 无 shader），
 * 只能把字符预烘，运行时按位拼。
 */
class PaperFloatText(
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
) {

    private class Pop(
        val entities: MutableList<ModelEntity>,
        var life: Float,
        val x: Float,
        val y: Float,
        val z: Float,
    )

    private val live = ArrayList<Pop>()
    private var glyphs: HashMap<Char, Textured>? = null
    private val meshes = HashMap<String, MeshResource>()

    private class Textured(val mesh: MeshResource, val mat: PhysicallyBasedMaterial)

    private fun glyph(c: Char, height: Float): Textured? {
        val key = if (c.isDigit()) c else null
        val asset = when {
            c.isDigit() -> "ui/num_$c.png"
            c == 'x' -> "ui/num_x.png"
            c == '-' -> "ui/num_dash.png"
            else -> return null
        }
        val cacheKey = "$asset@$height"
        if (key == null) { /* 符号也允许，往下走统一缓存 */ }
        val table = glyphs ?: HashMap<Char, Textured>().also { glyphs = it }
        table[c]?.let { return it }
        return try {
            val tex = TextureResource.load(asset.removePrefix("asset://"), LoadType.FROM_ASSETS)
            val mat = PhysicallyBasedMaterial.create(BlendingMode.MASKED).apply {
                setOpacityThreshold(0.5f)
                setBaseColor(Color4(1f, 1f, 1f, 1f))
                setMetallic(0f)
                setRoughness(1f)
                setBaseColorTexture(tex)
            }
            // 注意：实体被 remove 时会顺带释放它接管的 mesh/material，
            // 缓存下来的资源下一次复用就变成 "closed MeshResource"。
            // 解决办法：建完立刻 toGlobal()，让它不随实体销毁而释放。
            val mesh = MeshResource.createPlane(height * 0.8f, height, 0f)
            runCatching { mesh.toGlobal() }
            runCatching { mat.toGlobal() }
            Textured(mesh, mat).also { table[c] = it }
        } catch (t: Throwable) {
            Log.w("PaperFloatText", "glyph $c failed: ${t.message}")
            null
        }
    }

    /**
     * @param text 只支持数字、x、-
     * @param height 单字高度（米），0.026 在沙盘上约等于"看得很清楚"
     */
    fun spawn(text: String, x: Float, y: Float, z: Float, height: Float = 0.026f, seed: Float = 0f) {
        val chars = text.toCharArray().filter { it.isDigit() || it == 'x' || it == '-' }
        if (chars.isEmpty()) return
        val step = height * 0.62f
        val total = (chars.size - 1) * step
        val list = ArrayList<ModelEntity>(chars.size)
        chars.forEachIndexed { i, c ->
            val g = glyph(c, height) ?: return@forEachIndexed
            val e = ModelEntity(mesh = g.mesh, material = g.mat)
            e.components[TransformComponent::class.java]?.setPosition(
                Vector3(x - total / 2f + i * step, y, z)
            )
            add(e)
            list.add(e)
        }
        if (list.isNotEmpty()) live.add(Pop(list, 1f, x, y + seed, z))
    }

    fun update(dt: Float) {
        var i = 0
        while (i < live.size) {
            val p = live[i]
            p.life -= dt
            if (p.life <= 0f) {
                p.entities.forEach { e -> runCatching { remove(e) } }
                live.removeAt(i)
                continue
            }
            // 上飘 + 后段微缩，读起来像"弹出来的纸字"
            val t = 1f - p.life
            val up = t * 0.055f
            val s = 1f + (if (t < 0.18f) t / 0.18f * 0.25f else 0.25f - (t - 0.18f) * 0.3f)
            p.entities.forEachIndexed { idx, e ->
                e.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(p.x, p.y + up, p.z))
                }
            }
            i++
        }
    }

    fun clear() {
        live.forEach { p -> p.entities.forEach { e -> runCatching { remove(e) } } }
        live.clear()
    }
}

/**
 * 纸牌：选将（二十将、每页三张、左右箭头）+ 胜败结算牌 + 会武牌。
 *
 * 只做"显示/隐藏/挪位置"，不做淡入淡出——PBR 材质改 alpha 会牵动混合排序，
 * 这里换来的观感提升不值那个风险。
 */
class PaperCards(
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
) {

    private val heroCards = ArrayList<ModelEntity>(3)
    private val heroPos = ArrayList<Vector3>(3)
    private val heroIdx = ArrayList<Int>(3)
    private var page = -1
    private var result: ModelEntity? = null
    private var arrowL: ModelEntity? = null
    private var arrowR: ModelEntity? = null
    private var shown = false
    private var selected = 0
    private var hover = -1

    val pageCount: Int get() = (PaperDuel.HEROES.size + 2) / 3
    val pageIndex: Int get() = page

    /** 选将：index 是全局武将索引（0..Heroes.lastIndex） */
    fun showSelect(index: Int) {
        hideResult()
        selected = index.coerceIn(0, PaperDuel.HEROES.lastIndex)
        hover = -1
        val p = selected / 3
        if (p != page) buildPage(p)
        applySelect()
        shown = true
    }

    /** 只翻页不动选中（摇杆左右翻页用） */
    fun showPage(p: Int) {
        val pageIdx = p.coerceIn(0, pageCount - 1)
        if (pageIdx == page) return
        buildPage(pageIdx)
        selected = pageIdx * 3
        applySelect()
        shown = true
    }

    /** 箭头翻页，返回是否有页可翻 */
    fun turnPage(delta: Int): Boolean {
        if (!shown) return false
        val next = (page + delta).coerceIn(0, pageCount - 1)
        if (next == page) return false
        showPage(next)
        return true
    }

    private fun buildPage(p: Int) {
        heroCards.forEach { c -> runCatching { remove(c) } }
        heroCards.clear()
        heroPos.clear()
        heroIdx.clear()
        page = p
        repeat(3) { slot ->
            val gi = p * 3 + slot
            if (gi <= PaperDuel.HEROES.lastIndex) {
                try {
                    val card = PaperLabel.create(
                        asset = "asset://ui/card_hero_%02d.png".format(gi),
                        width = HERO_W,
                        height = HERO_H,
                        position = Vector3(0f, 0f, 0f),
                    )
                    add(card)
                    heroCards.add(card)
                    heroPos.add(Vector3(0f, 0f, 0f))
                    heroIdx.add(gi)
                } catch (t: Throwable) {
                    android.util.Log.w("PaperCards", "hero card $gi failed: ${t.message}")
                }
            }
        }
        if (arrowL == null) {
            arrowL = try {
                PaperLabel.create(
                    asset = "asset://ui/arrow_l.png",
                    width = ARROW, height = ARROW,
                    position = Vector3(-ARROW_X, SELECT_Y, SELECT_Z),
                    masked = true,
                ).also { add(it) }
            } catch (t: Throwable) {
                null
            }
        }
        if (arrowR == null) {
            arrowR = try {
                PaperLabel.create(
                    asset = "asset://ui/arrow_r.png",
                    width = ARROW, height = ARROW,
                    position = Vector3(ARROW_X, SELECT_Y, SELECT_Z),
                    masked = true,
                ).also { add(it) }
            } catch (t: Throwable) {
                null
            }
        }
    }

    /** 手柄射线命中哪张（-1 = 没指到）。只改位置，不换材质 */
    fun setHover(gidx: Int) {
        if (gidx == hover) return
        hover = gidx
        if (shown && heroCards.isNotEmpty()) applySelect()
    }

    private fun applySelect() {
        heroCards.forEachIndexed { slot, card ->
            val gi = heroIdx[slot]
            val lift = when {
                gi == hover -> 0.036f
                gi == selected -> 0.022f
                else -> -0.012f
            }
            val z = when {
                gi == hover -> SELECT_Z + 0.052f
                gi == selected -> SELECT_Z + 0.030f
                else -> SELECT_Z
            }
            val p = Vector3(SELECT_XS[slot], SELECT_Y + lift, z)
            heroPos[slot] = p
            card.components[TransformComponent::class.java]?.setPosition(p)
        }
    }

    /** 射线可点区域：三张将牌 + 两枚箭头 */
    fun targets(): List<PaperRay.Target> {
        if (!shown) return emptyList()
        val list = ArrayList<PaperRay.Target>(5)
        (0 until heroCards.size).forEach { slot ->
            list.add(PaperRay.Target("hero${heroIdx[slot]}", heroPos[slot], HERO_W / 2f, HERO_H / 2f))
        }
        if (arrowL != null) list.add(PaperRay.Target("pageL", Vector3(-ARROW_X, SELECT_Y, SELECT_Z), ARROW, ARROW))
        if (arrowR != null) list.add(PaperRay.Target("pageR", Vector3(ARROW_X, SELECT_Y, SELECT_Z), ARROW, ARROW))
        return list
    }

    /** 当前页三张牌上对应的全局索引，给"选中哪张"用 */
    fun heroAt(id: String): Int =
        if (id.startsWith("hero")) id.removePrefix("hero").toIntOrNull() ?: -1 else -1

    fun hideSelect() {
        heroCards.forEach { c -> runCatching { remove(c) } }
        heroCards.clear()
        heroPos.clear()
        heroIdx.clear()
        listOfNotNull(arrowL, arrowR).forEach { e -> runCatching { remove(e) } }
        arrowL = null
        arrowR = null
        page = -1
        shown = false
        hover = -1
    }

    fun showResult(win: Boolean) {
        hideSelect()
        hideResult()
        result = PaperLabel.create(
            asset = if (win) "asset://ui/card_win.png" else "asset://ui/card_lose.png",
            width = RESULT_W,
            height = RESULT_W / 2f,
            position = Vector3(0f, RESULT_Y, RESULT_Z),
        ).also { add(it) }
    }

    /** 会武牌：一张 720x480 的场次牌 */
    fun showDuels(index: Int, done: Boolean = false) {
        hideSelect()
        hideResult()
        val asset = if (done) "asset://ui/plate_duel_done.png"
        else "asset://ui/card_duel_%02d.png".format(index.coerceIn(0, 12))
        result = try {
            PaperLabel.create(
                asset = asset,
                width = DUEL_W,
                height = DUEL_W * 480f / 720f,
                position = Vector3(0f, DUEL_Y, DUEL_Z),
            ).also { add(it) }
        } catch (t: Throwable) {
            android.util.Log.w("PaperCards", "duel card $index failed: ${t.message}")
            null
        }
    }

    /** 暂停牌 */
    fun showPause() {
        hideSelect()
        hideResult()
        result = try {
            PaperLabel.create(
                asset = "asset://ui/plate_pause.png",
                width = PAUSE_W,
                height = PAUSE_W / 2f,
                position = Vector3(0f, DUEL_Y, DUEL_Z),
            ).also { add(it) }
        } catch (t: Throwable) {
            null
        }
    }

    /** 结算牌的射线区域 */
    fun resultTarget(): PaperRay.Target? =
        if (result == null) null
        else PaperRay.Target(
            if (duelMode) "duelCard" else "result",
            Vector3(0f, DUEL_Y, DUEL_Z),
            DUEL_W / 2f,
            DUEL_W / 4f,
        )

    var duelMode: Boolean = false

    fun hideResult() {
        result?.let { r -> runCatching { remove(r) } }
        result = null
    }

    fun hideAll() {
        hideSelect()
        hideResult()
    }

    val isShowing: Boolean get() = shown || result != null

    companion object {
        const val HERO_W = 0.190f
        const val HERO_H = 0.2850f

        /** UI 贴着窗口面放：0.40m 已经超出 Spatial 窗口的幻灯范围，里面的东西会整块不显示 */
        const val SELECT_Y = -0.065f
        const val SELECT_Z = 0.235f
        val SELECT_XS = floatArrayOf(-0.225f, 0f, 0.225f)
        const val ARROW = 0.038f
        const val ARROW_X = 0.345f

        const val RESULT_W = 0.30f
        const val RESULT_Y = 0.020f
        const val RESULT_Z = 0.235f

        const val DUEL_W = 0.36f
        const val DUEL_Y = 0.020f
        const val DUEL_Z = 0.235f
        const val PAUSE_W = 0.36f
    }
}
