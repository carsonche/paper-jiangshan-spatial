package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 两面纸墙 + 地基 + 纸屑。
 *
 * 6.1.9 没有 RawMesh（6.3 才开放），但仍然有 GPU 实例化：
 * `ModelComponent.meshInstances` + `MeshInstancesResource`。
 * 所以这里把 50 个纸片压成 3 个绘制批次：
 *
 *   · 纸折 24 片 → 1 个实体 1 个 DC（同一份单位盒 + 同一材质，24 个 instance）
 *   · 地基 2 块   → 1 个实体 1 个 DC（2 个 instance）
 *   · 纸屑 24 片 → 1 个实体 1 个 DC（24 个 instance）
 *
 * 每帧只更新 instance 的 Transform（CPU 侧 50 次小数运算），不再有 50 个 ModelEntity。
 * 若运行时实例化不可用（老镜像），自动回退成"每片一个实体"的老写法，效果不掉。
 */
class PaperWalls private constructor(
    private val pieces: List<Piece>,
    private val groundY: Float,
) {

    private var brokenA = false
    private var brokenB = false

    fun update(hpA: Float, isBrokenA: Boolean, hpB: Float, isBrokenB: Boolean, dt: Float) {
        if (!brokenA && isBrokenA) {
            brokenA = true
            launch(wall = 0)
        }
        if (!brokenB && isBrokenB) {
            brokenB = true
            launch(wall = 1)
        }

        for (p in pieces) {
            when (p.role) {
                ROLE_PLANK -> {
                    val broken = if (p.wall == 0) brokenA else brokenB
                    if (broken) {
                        p.integrate(dt, groundY)
                    } else {
                        // 未破：按掉血比例逐片翻开，正负交替，像翻纸页
                        val hp = if (p.wall == 0) hpA else hpB
                        val open = (1f - hp.coerceIn(0f, 1f)) * 0.55f
                        val dir = if (p.seed > 0.5f) 1f else -1f
                        p.rx = 0f
                        p.ry = open * dir
                        p.rz = open * 0.25f * dir
                    }
                }

                ROLE_BASE -> {
                    val broken = if (p.wall == 0) brokenA else brokenB
                    // 地基塌缩：0.55 秒压到 6%
                    if (broken) {
                        p.age += dt
                        p.baseSquash = max(0.06f, p.baseSquash - dt / 0.55f * 0.94f)
                    }
                }

                ROLE_SCRAP -> if (p.scale > 0f) p.integrate(dt, groundY)
            }

            // 2.8 秒起整体收缩，4.1 秒收场
            if (p.age > 2.8f) p.scale *= max(0f, 1f - dt * 0.8f)
            if (p.age > 4.1f) p.scale = 0f

            p.apply()
        }
    }

    fun reset() {
        brokenA = false
        brokenB = false
        for (p in pieces) {
            p.pos = p.home
            p.vel = Vector3(0f, 0f, 0f)
            p.spin = Vector3(0f, 0f, 0f)
            p.rx = 0f
            p.ry = 0f
            p.rz = 0f
            p.age = 0f
            p.baseSquash = 1f
            p.scale = if (p.role == ROLE_SCRAP) 0f else 1f
            p.apply()
        }
    }

    /** 打穿瞬间：纸折获得向外/向上的初速与自旋，纸屑同时炸开 */
    private fun launch(wall: Int) {
        for (p in pieces) {
            if (p.wall != wall) continue
            when (p.role) {
                ROLE_PLANK -> {
                    p.vel = Vector3(
                        p.outX * (0.05f + p.seed * 0.05f),
                        0.08f + p.seed * 0.10f,
                        (p.seed - 0.5f) * 0.09f,
                    )
                    p.spin = Vector3((p.seed - 0.5f) * 8f, p.seed * 6f, (0.5f - p.seed) * 6f)
                    p.age = 0f
                }

                ROLE_SCRAP -> {
                    val a = p.seed * 6.2832f
                    p.pos = Vector3(
                        p.home.x - p.outX * 0.004f,
                        p.home.y,
                        p.home.z + (p.seed - 0.5f) * 0.02f,
                    )
                    p.vel = Vector3(
                        p.outX * (0.04f + p.seed * 0.06f) + cos(a) * 0.02f,
                        0.10f + p.seed * 0.12f,
                        sin(a) * 0.04f,
                    )
                    p.spin = Vector3(p.seed * 10f, (p.seed - 0.5f) * 12f, p.seed * 8f)
                    p.scale = 0.8f + p.seed * 0.5f
                    p.age = 0f
                }
            }
        }
    }

    /** 一个绘制批次：共享网格 + 材质，内部 N 个 instance */
    private class Batch(val res: MeshInstancesResource?) {
        private var broken = false

        fun add(id: String, t: Transform) {
            val r = res ?: return
            if (broken) return
            try {
                r.add(MeshInstancesResource.Instance(id, t))
            } catch (t2: Throwable) {
                broken = true
                android.util.Log.e("PaperWalls", "instance add failed, keep static", t2)
            }
        }

        fun set(id: String, t: Transform) {
            val r = res ?: return
            if (broken) return
            try {
                r.update(id, t)
            } catch (t2: Throwable) {
                broken = true
                android.util.Log.e("PaperWalls", "instance update failed, freeze batch", t2)
            }
        }
    }

    private class Piece(
        val role: Int,
        val wall: Int,
        val home: Vector3,
        val half: Vector3,
        val seed: Float,
        val outX: Float,
        private val entity: ModelEntity?,
        private val batch: Batch?,
        private val id: String,
    ) {
        private val transform: TransformComponent? =
            entity?.components?.get(TransformComponent::class.java)

        var pos = home
        var vel = Vector3(0f, 0f, 0f)
        var spin = Vector3(0f, 0f, 0f)
        var rx = 0f
        var ry = 0f
        var rz = 0f
        var scale = if (role == ROLE_SCRAP) 0f else 1f
        var baseSquash = 1f
        var age = 0f
        private var registered = false

        /** 把 CPU 上解算出来的状态写回：实例化走 instance transform，回退走实体 transform */
        fun apply() {
            val s = if (scale < 0.001f) 0.001f else scale
            val sx = half.x * 2f * s
            val sy = half.y * 2f * baseSquash * s
            val sz = half.z * 2f * s

            if (batch != null) {
                val t = Transform(pos, EulerAngles(rx, ry, rz), Vector3(sx, sy, sz))
                if (!registered) {
                    registered = true
                    batch.add(id, t)
                } else {
                    batch.set(id, t)
                }
                return
            }

            val t = transform ?: return
            t.setPosition(pos)
            t.setEulerAngles(EulerAngles(rx, ry, rz))
            t.setScaleVector(Vector3(sx, sy, sz))
        }

        fun integrate(dt: Float, groundY: Float) {
            age += dt
            vel = Vector3(vel.x, vel.y - 0.5f * dt, vel.z)

            var vx = vel.x
            var vy = vel.y
            var vz = vel.z
            var y = pos.y + vy * dt
            if (y < groundY + 0.0012f) {
                y = groundY + 0.0012f
                vy = -vy * 0.8f
                vx *= 0.85f
                vz *= 0.85f
            }
            vel = Vector3(vx, vy, vz)
            pos = Vector3(pos.x + vx * dt, y, pos.z + vz * dt)

            rx += spin.x * dt
            ry += spin.y * dt
            rz += spin.z * dt
        }
    }

    companion object {
        private const val ROLE_PLANK = 0
        private const val ROLE_BASE = 1
        private const val ROLE_SCRAP = 2

        private const val THICKNESS = 0.0028f
        private const val WALL_H = 0.020f
        private const val WALL_W = 0.052f
        private const val COLS = 4
        private const val ROWS = 3
        private const val SCRAPS_PER_WALL = 12

        /** 关掉就退回"每片一个实体"的老写法（50 个 DC），用于排查实例化兼容性 */
        private const val USE_INSTANCING = true

        /**
         * @param addEntity 往场景挂实体的回调（content.addEntity）
         */
        fun create(
            addEntity: (ModelEntity) -> Unit,
            groundY: Float,
            xA: Float,
            xB: Float,
            z: Float = 0f,
        ): PaperWalls {
            val plankH = WALL_H / ROWS
            val plankW = WALL_W / COLS

            // 一份单位盒 + 两种材质，所有纸片共用，避免逐个建网格
            val unitBox = MeshResource.createBox(size = Vector3(1f, 1f, 1f), cornerRadius = 0f)
            val paperMaterial = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.86f, 0.82f, 0.72f, 1f))
                setMetallic(0f)
                setRoughness(0.95f)
            }
            val darkMaterial = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.32f, 0.32f, 0.30f, 1f))
                setMetallic(0f)
                setRoughness(0.9f)
            }

            /** 建一个带实例化能力的空批次实体；失败返回 null，调用方退回逐实体模式 */
            fun newBatch(name: String, material: PhysicallyBasedMaterial): Batch {
                if (!USE_INSTANCING) {
                    android.util.Log.i("PaperWalls", "instancing disabled by flag, per-entity mode")
                    return Batch(null)
                }
                return try {
                    val e = ModelEntity(mesh = unitBox, material = material)
                    val mc = e.components[ModelComponent::class.java]
                        ?: return Batch(null)
                    val res = MeshInstancesResource.create(name)
                    mc.meshInstances = res
                    e.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0f))
                    addEntity(e)
                    android.util.Log.i("PaperWalls", "instancing on for $name")
                    Batch(res)
                } catch (t: Throwable) {
                    android.util.Log.e("PaperWalls", "instancing unavailable, fallback", t)
                    Batch(null)
                }
            }

            // 纸折 / 地基 共用米白纸材质 → 其实可以并成一批，但地基要单独压扁，
            // 混在一起会互相干扰，保持两个批次更直观。
            val plankBatch = newBatch("paper_planks", paperMaterial)
            val baseBatch = newBatch("paper_bases", paperMaterial)
            val scrapBatch = newBatch("paper_scraps", darkMaterial)

            val useInstancing = plankBatch.res != null

            /** 建一片纸：实例化模式下复用批次，否则建独立实体 */
            fun spawn(half: Vector3, dark: Boolean, batch: Batch): Pair<ModelEntity?, Batch?> {
                if (useInstancing) return Pair(null, batch)
                val e = ModelEntity(
                    mesh = unitBox,
                    material = if (dark) darkMaterial else paperMaterial,
                )
                e.components[TransformComponent::class.java]
                    ?.setScaleVector(Vector3(half.x * 2f, half.y * 2f, half.z * 2f))
                addEntity(e)
                return Pair(e, null)
            }

            val pieces = ArrayList<Piece>(2 * (COLS * ROWS + 1 + SCRAPS_PER_WALL))
            var index = 0

            for (wall in 0..1) {
                val x = if (wall == 0) xA else xB
                val outX = if (x < 0f) -1f else 1f

                for (row in 0 until ROWS) {
                    for (col in 0 until COLS) {
                        val half = Vector3(THICKNESS * 0.5f, plankH * 0.47f, plankW * 0.47f)
                        val slot = spawn(half, dark = false, batch = plankBatch)
                        pieces += Piece(
                            role = ROLE_PLANK,
                            wall = wall,
                            home = Vector3(
                                x,
                                groundY + plankH * (row + 0.5f),
                                z + plankW * (col - (COLS - 1) * 0.5f),
                            ),
                            half = half,
                            seed = ((row * COLS + col) * 37 % 100) / 100f,
                            outX = outX,
                            entity = slot.first,
                            batch = slot.second,
                            id = "p" + (index++),
                        )
                    }
                }

                // 地基：一块压扁的纸垫，破时整体塌下去
                run {
                    val half = Vector3(THICKNESS * 1.8f, 0.0022f, WALL_W * 0.55f)
                    val slot = spawn(half, dark = false, batch = baseBatch)
                    pieces += Piece(
                        role = ROLE_BASE,
                        wall = wall,
                        home = Vector3(x, groundY + 0.0011f, z),
                        half = half,
                        seed = 0.5f,
                        outX = outX,
                        entity = slot.first,
                        batch = slot.second,
                        id = "p" + (index++),
                    )
                }

                // 纸屑：默认 scale 0，打穿时炸开
                for (i in 0 until SCRAPS_PER_WALL) {
                    val seed = ((i * 53 % 97) / 97f)
                    val half = Vector3(
                        0.0012f + seed * 0.0006f,
                        0.0016f + seed * 0.0008f,
                        0.0010f + seed * 0.0009f,
                    )
                    val slot = spawn(half, dark = true, batch = scrapBatch)
                    pieces += Piece(
                        role = ROLE_SCRAP,
                        wall = wall,
                        home = Vector3(
                            x + outX * 0.001f,
                            groundY + 0.003f + seed * (WALL_H - 0.004f),
                            z + (seed - 0.5f) * WALL_W * 0.9f,
                        ),
                        half = half,
                        seed = seed,
                        outX = outX,
                        entity = slot.first,
                        batch = slot.second,
                        id = "p" + (index++),
                    )
                }
            }

            val walls = PaperWalls(pieces, groundY)
            walls.reset()
            android.util.Log.i(
                "PaperWalls",
                "walls built, instancing=" + useInstancing + ", batches=" + (if (useInstancing) 3 else pieces.size),
            )
            return walls
        }
    }
}