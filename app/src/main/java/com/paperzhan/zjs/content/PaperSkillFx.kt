package com.paperzhan.zjs.content

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3

/**
 * 绝技与兵种弹道的纸片特效层。
 *
 * 原版每种绝技都有自己的弹道 + 脉冲 + 视觉（skillMissile / techVisual / castTechnique），
 * 6.1.9 里没有粒子系统也没有 RawMesh，所以这里用"共享一个纸片网格 + 每个粒子只改变换"的做法：
 *   · 纸片网格与每种颜色的材质各建一次，立刻 toGlobal()，不随实体销毁释放
 *   · 每个粒子就是一个 ModelEntity，只接管变换，寿命到了摘掉
 * 稳态零成本，只有出招那一秒有 8~24 个薄片，和飘字属于同一量级。
 */
class PaperSkillFx(
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
    /** 横幅要挂在用户正前方的 UI 层，不能跟着沙盘一起下沉 */
    private val addOverlay: (Entity) -> Unit = add,
) {

    private class Bit(
        val e: ModelEntity,
        var vx: Float,
        var vy: Float,
        var vz: Float,
        var spin: Float,
        var life: Float,
        val maxLife: Float,
        val scale: Float,
        /** true 表示弹道（无重力直线），false 表示纸片（有重力 + 自转） */
        val linear: Boolean,
    )

    private val live = ArrayList<Bit>()
    private var banner: Entity? = null
    private var bannerT = 0f
    private var glowMesh: MeshResource? = null
    private var glowMat: PhysicallyBasedMaterial? = null
    private var mesh: MeshResource? = null
    private val mats = HashMap<Int, PhysicallyBasedMaterial>()

    private fun plane(): MeshResource? {
        mesh?.let { return it }
        return try {
            MeshResource.createPlane(0.026f, 0.017f, 0f).also {
                runCatching { it.toGlobal() }
                mesh = it
            }
        } catch (t: Throwable) {
            Log.w(TAG, "plane failed: ${t.message}")
            return null
        }
    }

    private fun mat(tone: Tone): PhysicallyBasedMaterial? {
        val key = tone.ordinal
        val c = tone.c
        mats[key]?.let { return it }
        return try {
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(c)
                setMetallic(0f)
                setRoughness(0.92f)
            }.also {
                runCatching { it.toGlobal() }
                mats[key] = it
            }
        } catch (t: Throwable) {
            Log.w(TAG, "mat failed: ${t.message}")
            null
        }
    }

    private fun spawn(
        x: Float, y: Float, z: Float,
        vx: Float, vy: Float, vz: Float,
        color: Tone, life: Float, scale: Float, spin: Float = 7f, linear: Boolean = false,
    ) {
        val m = plane() ?: return
        val p = mat(color) ?: return
        val e = try {
            ModelEntity(mesh = m, material = p)
        } catch (t: Throwable) {
            Log.w(TAG, "entity failed: ${t.message}")
            return
        }
        e.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, y, z))
            setScaleVector(Vector3(scale, scale, scale))
            setEulerAngles(EulerAngles(spin, spin * 0.6f, 0f))
        }
        add(e)
        live.add(Bit(e, vx, vy, vz, spin, life, life, scale, linear))
    }

    /** 刀光：单独一张 ADD 混合的长条，从纸将划向敌将 */
    private fun slash(x: Float, y: Float, z: Float, face: Float, wide: Float, tone: Color4) {
        val m = glowMesh ?: try {
            MeshResource.createPlane(0.30f, 0.030f, 0f).also {
                runCatching { it.toGlobal() }
                glowMesh = it
            }
        } catch (t: Throwable) {
            null
        } ?: return
        val p = glowMat ?: try {
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(tone)
                setMetallic(0f)
                setRoughness(0.35f)
            }.also {
                runCatching { it.toGlobal() }
                glowMat = it
            }
        } catch (t: Throwable) {
            null
        } ?: return
        val e = try {
            ModelEntity(mesh = m, material = p)
        } catch (t: Throwable) {
            return
        }
        e.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x + face * 0.14f, y + 0.004f, z + 0.085f))
            setScaleVector(Vector3(wide, 1f, 1f))
            setEulerAngles(EulerAngles(0f, 0f, if (face > 0f) -12f else 12f))
        }
        add(e)
        live.add(Bit(e, face * 0.85f, 0f, 0f, 0f, 0.55f, 0.55f, 1f, true))
    }

    // ---------- 四种出招原语 ----------

    /** 扇形横扫：从 face 方向散开，用于横斩 / 三连 */
    private fun fan(x: Float, y: Float, z: Float, face: Float, n: Int, color: Tone, speed: Float) {
        for (i in 0 until n) {
            val t = if (n <= 1) 0f else (i / (n - 1f)) * 2f - 1f
            val dir = face * (1f - kotlin.math.abs(t) * 0.35f)
            spawn(
                x, y + 0.01f, z,
                vx = dir * speed, vy = 0.10f + t * 0.05f, vz = t * 0.22f,
                color = color, life = 0.62f + i * 0.015f, scale = 1.5f - kotlin.math.abs(t) * 0.4f,
            )
        }
    }

    /** 直线突进：用于突进 / 反击 / 枪阵 */
    private fun line(x: Float, y: Float, z: Float, face: Float, n: Int, color: Tone, speed: Float) {
        for (i in 0 until n) {
            spawn(
                x + face * i * 0.006f, y + 0.012f, z + (i % 3 - 1) * 0.004f,
                vx = face * speed, vy = 0.02f, vz = 0f,
                color = color, life = 0.46f + i * 0.02f, scale = 1.6f - i * 0.09f,
            )
        }
    }

    /** 绕轴旋卷：用于旋风 / 归墟 / 追魂 */
    private fun vortex(x: Float, y: Float, z: Float, n: Int, color: Tone, radius: Float) {
        for (i in 0 until n) {
            val a = i * 2f * Math.PI.toFloat() / n
            spawn(
                x + kotlin.math.cos(a) * radius, y + 0.006f, z + kotlin.math.sin(a) * radius,
                vx = -kotlin.math.sin(a) * 0.42f, vy = 0.16f, vz = kotlin.math.cos(a) * 0.42f,
                color = color, life = 0.80f, scale = 1.4f, spin = 12f,
            )
        }
    }

    private fun ringAt(x: Float, y: Float, z: Float, n: Int, color: Tone, scale: Float, speed: Float) {
        for (i in 0 until n) {
            val a = i * 2f * Math.PI.toFloat() / n
            spawn(
                x, y + 0.003f, z,
                vx = kotlin.math.cos(a) * 0.40f * speed, vy = 0.06f, vz = kotlin.math.sin(a) * 0.14f * speed,
                color = color, life = 0.62f, scale = scale, spin = 3f,
            )
        }
    }

    /** 上升：用于回气 / 护体 / 军魂 */
    private fun rise(x: Float, y: Float, z: Float, n: Int, color: Tone) {
        for (i in 0 until n) {
            val t = i / n.toFloat() - 0.5f
            spawn(
                x + t * 0.030f, y + 0.004f, z + t * 0.008f,
                vx = t * 0.06f, vy = 0.30f + (i % 3) * 0.05f, vz = 0f,
                color = color, life = 0.86f, scale = 1.3f, spin = 4f,
            )
        }
    }

    /** 陨落：从高处砸向目标，用于陨星 / 裂地 */
    private fun fall(x: Float, y: Float, z: Float, n: Int, color: Tone) {
        for (i in 0 until n) {
            val t = i / n.toFloat() - 0.5f
            spawn(
                x + t * 0.045f, y + 0.16f + i * 0.006f, z + t * 0.02f,
                vx = -t * 0.10f, vy = -0.85f, vz = 0f,
                color = color, life = 0.56f, scale = 1.7f, spin = 9f,
            )
        }
    }

    /** 命中环：在目标脚下炸开一圈，收招用 */
    private fun ring(x: Float, y: Float, z: Float, n: Int, color: Tone) {
        ringAt(x, y, z + 0.085f, n, color, 1.2f, 1f)
    }

    // ---------- 对外 ----------

    /**
     * 按绝技风格放一套纸片。坐标是沙盘局部坐标（和纸将同一套）。
     * @param face 玩家朝向，+1 表示朝 +x（打向敌方）
     */
    fun cast(skill: Arsenal.Skill, x: Float, y: Float, z: Float, face: Float) {
        Log.i(TAG, "cast ${skill.name} / ${skill.style}")
        showBanner(skill)
        val hitX = x + face * 0.34f
        slash(x, y + 0.012f, z, face, 1f, Color4(0.86f, 0.26f, 0.18f, 1f))
        when (skill.style) {
            "横斩" -> {
                fan(x, y, z, face, 12, Tone.RED, 0.55f)
                ring(hitX, y, z, 8, Tone.PAPER)
            }
            "三连" -> {
                repeat(3) { k ->
                    fan(x, y + k * 0.012f, z, face, 7, Tone.RED, 0.52f)
                }
                ring(hitX, y, z, 10, Tone.GOLD)
            }
            "突进" -> {
                line(x, y, z, face, 12, Tone.GOLD, 1.15f)
                ring(hitX, y, z, 8, Tone.PAPER)
            }
            "反击" -> {
                line(x, y, z, face, 6, Tone.GOLD, 0.95f)
                ring(x - face * 0.06f, y, z, 10, Tone.INK)
            }
            "震慑" -> {
                for (k in 0 until 3) ring(x + face * 0.02f * k, y + 0.01f * k, z, 10, Tone.INK)
                ring(hitX, y, z, 8, Tone.GOLD)
            }
            "灼烧" -> {
                fall(hitX, y, z, 10, Tone.FIRE)
                ring(hitX, y, z, 8, Tone.FIRE)
            }
            "冰封" -> {
                fall(hitX, y, z, 8, Tone.ICE)
                ring(hitX, y, z, 10, Tone.ICE)
            }
            "连锁" -> {
                repeat(4) { k ->
                    line(x + face * k * 0.02f, y + k * 0.01f, z, face, 5, Tone.GOLD, 1.25f)
                }
                ring(hitX, y, z, 12, Tone.GOLD)
            }
            "齐射", "枪阵" -> {
                for (k in 0 until 12) {
                    spawn(
                        x + face * 0.01f, y + 0.01f + (k % 4) * 0.008f, z + ((k % 3) - 1) * 0.006f,
                        vx = face * (0.95f + (k % 4) * 0.08f), vy = 0.06f, vz = 0f,
                        color = if (k % 2 == 0) Tone.PAPER else Tone.GOLD,
                        life = 0.50f, scale = 1.5f,
                    )
                }
                ring(hitX, y, z, 8, Tone.PAPER)
            }
            "乱阵" -> {
                for (k in 0 until 8) {
                    val a = k * 0.78f
                    spawn(
                        x + kotlin.math.cos(a) * 0.05f, y + 0.01f, z + kotlin.math.sin(a) * 0.02f,
                        vx = face * 0.35f, vy = 0.10f, vz = kotlin.math.sin(a) * 0.25f,
                        color = Tone.INK, life = 0.62f, scale = 1.4f, spin = 11f,
                    )
                }
            }
            "回气" -> {
                rise(x, y, z, 10, Tone.GOLD)
                ring(x, y, z, 8, Tone.PAPER)
            }
            "护体" -> {
                for (k in 0 until 3) ring(x, y + 0.006f * k, z, 10, Tone.GOLD)
            }
            "回旋" -> {
                vortex(x + face * 0.04f, y, z, 12, Tone.GOLD, 0.035f)
                ring(hitX, y, z, 8, Tone.PAPER)
            }
            "吸卷" -> {
                vortex(hitX - face * 0.05f, y, z, 14, Tone.INK, 0.055f)
                ring(hitX, y, z, 8, Tone.INK)
            }
            "旋风" -> {
                for (k in 0 until 3) {
                    vortex(x + face * 0.05f * k, y + 0.01f * k, z, 8, Tone.PAPER, 0.030f)
                }
            }
            "陨星" -> {
                fall(hitX + 0.02f, y, z, 12, Tone.FIRE)
                fall(hitX - 0.02f, y, z, 8, Tone.GOLD)
                ring(hitX, y, z, 10, Tone.FIRE)
            }
            "追魂" -> {
                vortex(hitX, y, z, 10, Tone.PAPER, 0.030f)
                rise(x, y, z, 5, Tone.PAPER)
            }
            "裂地" -> {
                rise(x - face * 0.02f, y, z, 8, Tone.INK)
                ring(hitX, y, z, 12, Tone.INK)
            }
            "军魂" -> {
                rise(x, y, z, 12, Tone.GOLD)
                ring(x, y, z, 10, Tone.GOLD)
            }
            else -> {
                fan(x, y, z, face, 8, Tone.INK, 0.55f)
                ring(hitX, y, z, 8, Tone.PAPER)
            }
        }
        if (skill.effect == Arsenal.Effect.HEAL || skill.effect == Arsenal.Effect.SHIELD) {
            rise(x, y, z, 8, Tone.GOLD)
        }
    }

    /** 兵种弹道：一枚小纸条从 fromX 直线飞到 toX，命中即消失 */
    fun shot(fromX: Float, toX: Float, y: Float, z: Float, ranged: Boolean) {
        val dist = toX - fromX
        val t = if (ranged) 0.22f else 0.12f
        val color = if (dist >= 0f) Tone.PAPER else Tone.INK
        spawn(
            fromX, y + 0.010f, z,
            vx = dist / t, vy = if (ranged) 0.05f else 0f, vz = 0f,
            color = color, life = t, scale = if (ranged) 1.3f else 1.0f, spin = 2f, linear = true,
        )
    }

    /** 绝技演出：屏幕中上方浮一张书法名牌，1 秒后收回 */
    private fun showBanner(skill: Arsenal.Skill) {
        banner?.let { b -> runCatching { remove(b) } }
        banner = null
        bannerT = 0f
        val e = try {
            PaperLabel.create(
                asset = "asset://ui/skill_${skill.id}.png",
                width = 0.34f,
                height = 0.34f / 4f,
                position = Vector3(0f, 0.095f, 0.060f),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "banner failed: ${t.message}")
            null
        } ?: return
        addOverlay(e)
        banner = e
        bannerT = 1.05f
    }

    fun update(dt: Float) {
        if (bannerT > 0f) {
            bannerT -= dt
            if (bannerT <= 0f) {
                banner?.let { b -> runCatching { remove(b) } }
                banner = null
            }
        }
        var i = 0
        while (i < live.size) {
            val b = live[i]
            b.life -= dt
            if (b.life <= 0f) {
                runCatching { remove(b.e) }
                live.removeAt(i)
                continue
            }
            val tr = b.e.components[TransformComponent::class.java]
            if (tr == null) {
                live.removeAt(i)
                continue
            }
            val pos = tr.position
            val gravity = if (b.linear) 0f else -0.55f
            b.vy += gravity * dt
            val nx = pos.x + b.vx * dt
            val ny = pos.y + b.vy * dt
            val nz = pos.z + b.vz * dt
            tr.setPosition(Vector3(nx, ny, nz))
            val t = 1f - b.life / b.maxLife
            val s = (b.scale * (1f - t * 0.75f)).coerceAtLeast(0.001f)
            tr.setScaleVector(Vector3(s, s, s))
            if (!b.linear) {
                tr.setEulerAngles(EulerAngles(b.spin * t * 6f, b.spin * t * 3.4f, 0f))
            }
            i++
        }
    }

    fun clear() {
        live.forEach { b -> runCatching { remove(b.e) } }
        live.clear()
    }

    /** 纸片用到的几种墨色；枚举序号当材质缓存 key */
    enum class Tone(val c: Color4) {
        INK(Color4(0.22f, 0.18f, 0.15f, 1f)),
        PAPER(Color4(0.94f, 0.91f, 0.84f, 1f)),
        GOLD(Color4(0.88f, 0.68f, 0.28f, 1f)),
        FIRE(Color4(0.86f, 0.34f, 0.16f, 1f)),
        ICE(Color4(0.72f, 0.84f, 0.90f, 1f)),
        RED(Color4(0.78f, 0.20f, 0.14f, 1f)),
    }

    companion object {
        private const val TAG = "PaperSkillFx"

        }
}