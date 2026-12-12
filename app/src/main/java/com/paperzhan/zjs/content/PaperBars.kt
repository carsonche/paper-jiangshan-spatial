package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/**
 * 世界空间血条：两块纸牌，直接摆在沙盘正上方。
 *
 * 为什么不用 AttachmentPanel：2D 面板在 volumetric 容器里的落点不可控，实机验证时整块 HUD
 * 打不到也看不见。这里改用 3D 方块拼条，代价 6 个 draw call（两个底条 + 两个血条 + 计时条 + 绝技灯），
 * 换来的是"任何角度都看得见、不依赖 2D 面板"。
 */
class PaperBars private constructor(
    private val playerFill: ModelEntity,
    private val enemyFill: ModelEntity,
    private val timerFill: ModelEntity,
    private val specialDot: ModelEntity,
    private val baseY: Float,
) {

    fun update(
        playerRatio: Float,
        enemyRatio: Float,
        timeRatio: Float,
        specialReady: Boolean,
        hide: Boolean,
    ) {
        val pr = playerRatio.coerceIn(0f, 1f)
        val er = enemyRatio.coerceIn(0f, 1f)
        val tr = timeRatio.coerceIn(0f, 1f)

        // 我方血条靠左收缩，敌方血条靠右收缩，中间留空给计时条
        playerFill.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(LEFT_EDGE + BAR_W * pr * 0.5f, baseY, BAR_Z))
            setScaleVector(Vector3(pr.coerceAtLeast(0.001f), 1f, 1f))
        }
        enemyFill.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(RIGHT_EDGE - BAR_W * er * 0.5f, baseY, BAR_Z))
            setScaleVector(Vector3(er.coerceAtLeast(0.001f), 1f, 1f))
        }
        timerFill.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, baseY + 0.030f, BAR_Z))
            setScaleVector(Vector3(tr.coerceAtLeast(0.001f), 1f, 1f))
        }
        // 绝技灯：就绪时点亮成金，冷却时缩到几乎看不见
        specialDot.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, baseY + 0.056f, BAR_Z))
            val show = if (specialReady) 1f else 0.001f
            setScaleVector(Vector3(show, show, show))
        }
        specialDot.components[ModelComponent::class.java]?.isVisible = !hide
    }

    companion object {
        private const val BAR_W = 0.20f
        private const val LEFT_EDGE = -0.235f
        private const val RIGHT_EDGE = 0.235f

        /** 往玩家方向浮出一点，避免和纸城背景板糊在一起 */
        private const val BAR_Z = 0.075f

        private fun mat(r: Float, g: Float, b: Float): PhysicallyBasedMaterial =
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(r, g, b, 1f))
                setMetallic(0f)
                setRoughness(0.9f)
            }

        fun create(add: (ModelEntity) -> Unit, baseY: Float): PaperBars {
            val cinnabar = mat(0.72f, 0.16f, 0.12f)
            val moss = mat(0.34f, 0.42f, 0.38f)
            val gold = mat(0.90f, 0.70f, 0.26f)
            val ink = mat(0.12f, 0.10f, 0.09f)
            val paperWhite = mat(0.93f, 0.90f, 0.82f)

            val bgMesh = MeshResource.createBox(size = Vector3(BAR_W, 0.014f, 0.004f), cornerRadius = 0.001f)
            val fillMesh = MeshResource.createBox(size = Vector3(BAR_W, 0.009f, 0.006f), cornerRadius = 0.001f)
            val timerMesh = MeshResource.createBox(size = Vector3(0.30f, 0.005f, 0.004f), cornerRadius = 0.001f)
            val dotMesh = MeshResource.createBox(size = Vector3(0.020f, 0.020f, 0.010f), cornerRadius = 0.002f)

            // 底条
            val bgL = ModelEntity(mesh = bgMesh, material = ink)
            bgL.components[TransformComponent::class.java]?.setPosition(
                Vector3(LEFT_EDGE + BAR_W * 0.5f, baseY, BAR_Z)
            )
            add(bgL)
            val bgR = ModelEntity(mesh = bgMesh, material = ink)
            bgR.components[TransformComponent::class.java]?.setPosition(
                Vector3(RIGHT_EDGE - BAR_W * 0.5f, baseY, BAR_Z)
            )
            add(bgR)
            // 计时条底
            val bgT = ModelEntity(mesh = timerMesh, material = paperWhite)
            bgT.components[TransformComponent::class.java]?.setPosition(Vector3(0f, baseY + 0.030f, BAR_Z))
            bgT.components[TransformComponent::class.java]?.setScaleVector(Vector3(1f, 1f, 1f))
            add(bgT)

            val playerFill = ModelEntity(mesh = fillMesh, material = cinnabar)
            add(playerFill)
            val enemyFill = ModelEntity(mesh = fillMesh, material = moss)
            add(enemyFill)

            // 计时条本身就是 fill（底板用浅色，收缩后露出底）
            val timerBase = ModelEntity(mesh = timerMesh, material = gold)
            timerBase.components[TransformComponent::class.java]?.setPosition(Vector3(0f, baseY + 0.030f, BAR_Z + 0.001f))
            add(timerBase)

            val specialDot = ModelEntity(mesh = dotMesh, material = gold)
            add(specialDot)

            return PaperBars(playerFill, enemyFill, timerBase, specialDot, baseY)
        }
    }
}