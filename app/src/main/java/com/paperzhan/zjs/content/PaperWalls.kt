package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 两面纸墙 + 地基 + 纸屑。
 *
 * 6.3 版曾把所有纸片烘进两份动态 RawMesh（每帧重写顶点缓冲），把 24 个 draw call 压到 2 个。
 * 但 RawMesh 是 6.3 才开放的接口，本工程的运行环境（PICO OS 6.1 镜像 / 真机 6.1 运行时）
 * 上不存在，会直接 NoSuchFieldError 崩掉，所以这里退回 6.1 通用写法：
 *
 *   · 一份共享的单位盒网格（MeshResource.createBox 1×1×1）+ 2 种材质
 *   · 每个纸片 = 1 个 ModelEntity，靠 TransformComponent 摆位置/欧拉角/缩放
 *   · 纸片、地基、纸屑共用同一条时间轴，视觉连续感不变
 *
 * 总实体数：纸折 24 + 地基 2 + 纸屑 24 = 50 个，即 50 个 draw call，
 * 仍在 PICO 建议的 150 以内；后续若要回到 2 个，需把编译目标升到 SDK 6.3 并用
 * ModelComponent.meshInstances（实例化）或 RawMesh。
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

    private class Piece(
        val role: Int,
        val wall: Int,
        val home: Vector3,
        val half: Vector3,
        val seed: Float,
        val outX: Float,
        val entity: ModelEntity,
    ) {
        private val transform: TransformComponent? =
            entity.components[TransformComponent::class.java]

        var pos = home
        var vel = Vector3(0f, 0f, 0f)
        var spin = Vector3(0f, 0f, 0f)
        var rx = 0f
        var ry = 0f
        var rz = 0f
        var scale = if (role == ROLE_SCRAP) 0f else 1f
        var baseSquash = 1f
        var age = 0f

        /** 把 CPU 上解算出来的状态写回 ECS 变换 */
        fun apply() {
            val t = transform ?: return
            val s = if (scale < 0.001f) 0.001f else scale
            t.setPosition(pos)
            t.setEulerAngles(EulerAngles(rx, ry, rz))
            t.setScaleVector(
                Vector3(half.x * 2f * s, half.y * 2f * baseSquash * s, half.z * 2f * s),
            )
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

            fun spawn(half: Vector3, dark: Boolean): ModelEntity {
                val e = ModelEntity(
                    mesh = unitBox,
                    material = if (dark) darkMaterial else paperMaterial,
                )
                e.components[TransformComponent::class.java]
                    ?.setScaleVector(Vector3(half.x * 2f, half.y * 2f, half.z * 2f))
                addEntity(e)
                return e
            }

            val pieces = ArrayList<Piece>(2 * (COLS * ROWS + 1 + SCRAPS_PER_WALL))

            for (wall in 0..1) {
                val x = if (wall == 0) xA else xB
                val outX = if (x < 0f) -1f else 1f

                for (row in 0 until ROWS) {
                    for (col in 0 until COLS) {
                        val half = Vector3(THICKNESS * 0.5f, plankH * 0.47f, plankW * 0.47f)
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
                            entity = spawn(half, dark = false),
                        )
                    }
                }

                // 地基：一块压扁的纸垫，破时整体塌下去
                run {
                    val half = Vector3(THICKNESS * 1.8f, 0.0022f, WALL_W * 0.55f)
                    pieces += Piece(
                        role = ROLE_BASE,
                        wall = wall,
                        home = Vector3(x, groundY + 0.0011f, z),
                        half = half,
                        seed = 0.5f,
                        outX = outX,
                        entity = spawn(half, dark = false),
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
                    val piece = Piece(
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
                        entity = spawn(half, dark = true),
                    )
                    pieces += piece
                }
            }

            val walls = PaperWalls(pieces, groundY)
            walls.reset()
            return walls
        }
    }
}