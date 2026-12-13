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

    private val NAMES = listOf("swing", "hit", "guard", "break", "win", "lose")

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
        NAMES.forEach { name ->
            runCatching {
                context.assets.openFd("audio/$name.wav").use { fd ->
                    ids[name] = p.load(fd, 1)
                }
            }.onFailure { Log.w(TAG, "sfx load fail $name: ${it.message}") }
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
 * 纸牌：选将界面三张牌 + 胜败结算牌。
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
    private var result: ModelEntity? = null
    private var shown = false
    private var selected = 0
    private var hover = -1

    /** 三张将牌并排：选中的那张往前推、抬高；射线指到的那张再往前一点 */
    fun showSelect(index: Int) {
        hideResult()
        selected = index
        hover = -1
        if (heroCards.isEmpty()) {
            repeat(3) { i ->
                val card = PaperLabel.create(
                    asset = "asset://ui/card_hero$i.png",
                    width = HERO_W,
                    height = HERO_H,
                    position = Vector3(0f, 0f, 0f),
                )
                add(card)
                heroCards.add(card)
                heroPos.add(Vector3(0f, 0f, 0f))
            }
        }
        applySelect()
        shown = true
    }

    /** 手柄射线命中哪张（-1 = 没指到）。只改位置，不换材质 */
    fun setHover(index: Int) {
        if (index == hover) return
        hover = index
        if (shown && heroCards.isNotEmpty()) applySelect()
    }

    private fun applySelect() {
        heroCards.forEachIndexed { i, card ->
            val lift = when {
                i == hover -> 0.036f
                i == selected -> 0.022f
                else -> -0.012f
            }
            val z = when {
                i == hover -> SELECT_Z + 0.052f
                i == selected -> SELECT_Z + 0.030f
                else -> SELECT_Z
            }
            val p = Vector3(SELECT_XS[i], SELECT_Y + lift, z)
            heroPos[i] = p
            card.components[TransformComponent::class.java]?.setPosition(p)
        }
    }

    /** 射线可点区域：三张将牌。位置取 applySelect 存下来的那份，不回头读 ECS */
    fun targets(): List<PaperRay.Target> {
        if (!shown || heroCards.isEmpty()) return emptyList()
        return (0 until heroCards.size).map { i ->
            PaperRay.Target("hero$i", heroPos[i], HERO_W / 2f, HERO_H / 2f)
        }
    }

    fun hideSelect() {
        heroCards.forEach { c -> runCatching { remove(c) } }
        heroCards.clear()
        heroPos.clear()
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

    /** 结算牌的射线区域 */
    fun resultTarget(): PaperRay.Target? =
        if (result == null) null
        else PaperRay.Target("result", Vector3(0f, RESULT_Y, RESULT_Z), RESULT_W / 2f, RESULT_W / 4f)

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
        const val HERO_W = 0.20f
        const val HERO_H = 0.30f

        /** UI 放在眼前 40cm、比原点略低一点：抬手就够到，低头也压不到沙盘 */
        const val SELECT_Y = 0.03f
        const val SELECT_Z = 0.40f
        val SELECT_XS = floatArrayOf(-0.26f, 0f, 0.26f)

        const val RESULT_W = 0.30f
        const val RESULT_Y = 0.02f
        const val RESULT_Z = 0.40f
    }
}