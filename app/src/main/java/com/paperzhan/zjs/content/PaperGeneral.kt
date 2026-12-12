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

/**
 * 用十几个方块拼一个"纸将"。
 *
 * 这和网页版的做法完全一致——原来的美术就是 box() 拼出来的，只是那边靠顶点色上色，
 * 这边每个部件用一块纯色 PBR 材质。好处是：一套方块几何在两个引擎里长得一样，
 * 总面数 12 × 12 = 144 个三角形，两个将不到 300 面，对 VR 的填充率压力可以忽略。
 *
 * 注意：PICO Spatial 的 TransformComponent 只暴露了 scaleBy 这种相对缩放，
 * 所以这里的"出现/消失"全部用 ModelComponent.isVisible 控制，不去改缩放。
 */
class PaperGeneral private constructor(
    val root: ModelEntity,
    private val head: ModelEntity,
    private val cloak: ModelEntity,
    private val blade: ModelEntity,
    val shield: ModelEntity,
    val slash: ModelEntity,
    private val armFront: ModelEntity,
    private val armBack: ModelEntity,
) {

    /** 当前摆位：脚底世界坐标 + 朝向 */
    fun place(x: Float, y: Float, z: Float, faceDeg: Float) {
        root.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, y, z))
            setEulerAngles(EulerAngles(0f, faceDeg, 0f))
        }
    }

    /** 出招前冲：整体往对手方向压一点，同时上身倾 */
    fun poseAttack(lunge: Float, direction: Float) {
        head.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, HEAD_Y, 0f + lunge * 0.004f))
        }
        blade.components[TransformComponent::class.java]?.apply {
            // 刀从斜举劈到前压：z 轴角度从 24° 扫到 -48°
            val swing = 24f - lunge * 72f
            setEulerAngles(EulerAngles(0f, 0f, swing * direction))
        }
        armFront.components[TransformComponent::class.java]?.apply {
            val swing = 18f - lunge * 54f
            setEulerAngles(EulerAngles(0f, 0f, swing * direction))
        }
    }

    /** 受击：上身歪 + 披风后飘 */
    fun poseHit(shake: Float, direction: Float) {
        cloak.components[TransformComponent::class.java]?.apply {
            setEulerAngles(EulerAngles(0f, 0f, -shake * 9f * direction))
        }
        head.components[TransformComponent::class.java]?.apply {
            setEulerAngles(EulerAngles(0f, 0f, shake * 7f * direction))
        }
    }

    fun setGuardVisible(on: Boolean) {
        shield.components[ModelComponent::class.java]?.isVisible = on
    }

    fun setSlashVisible(on: Boolean) {
        slash.components[ModelComponent::class.java]?.isVisible = on
    }

    /** 倒地：绕 Z 轴放平 */
    fun layDown(faceDeg: Float, direction: Float) {
        root.components[TransformComponent::class.java]?.apply {
            setEulerAngles(EulerAngles(0f, faceDeg, -90f * direction))
        }
    }

    fun standUp(faceDeg: Float) {
        root.components[TransformComponent::class.java]?.apply {
            setEulerAngles(EulerAngles(0f, faceDeg, 0f))
        }
    }

    companion object {
        private const val HEAD_Y = 0.074f
        private const val TORSO_Y = 0.050f

        // 一套几何全场景共用：PICO 里 MeshResource / Material 都可以复用，减少 GPU 资源
        private val boxCache = HashMap<String, MeshResource>()
        private val matCache = HashMap<Long, PhysicallyBasedMaterial>()

        private fun box(w: Float, h: Float, d: Float): MeshResource =
            boxCache.getOrPut("$w/$h/$d") {
                MeshResource.createBox(size = Vector3(w, h, d), cornerRadius = 0.0009f)
            }

        private fun paper(r: Float, g: Float, b: Float): PhysicallyBasedMaterial =
            matCache.getOrPut((r * 1000).toLong() * 1_000_000 + (g * 1000).toLong() * 1000 + (b * 1000).toLong()) {
                PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(Color4(r, g, b, 1f))
                    setMetallic(0f)
                    setRoughness(0.94f)   // 纸：全漫反射，几乎没有高光
                }
            }

        /**
         * @param robe 主色（我方朱红 / 敌方墨青）
         * @param accent 腰带、盔缨的强调色
         */
        fun create(robe: Color4, accent: Color4, dark: Color4): PaperGeneral {
            val bodyMat = paper(robe.red, robe.green, robe.blue)
            val accentMat = paper(accent.red, accent.green, accent.blue)
            val darkMat = paper(dark.red, dark.green, dark.blue)

            // 躯干当根节点，其它部件 addChild 挂上去，动根节点就整体动
            val torso = ModelEntity(mesh = box(0.026f, 0.030f, 0.013f), material = bodyMat)
            torso.components[TransformComponent::class.java]?.setPosition(Vector3(0f, TORSO_Y, 0f))

            fun part(
                mesh: MeshResource,
                mat: PhysicallyBasedMaterial,
                x: Float, y: Float, z: Float,
                euler: EulerAngles? = null,
            ): ModelEntity {
                val e = ModelEntity(mesh = mesh, material = mat)
                e.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(x, y - TORSO_Y, z))   // 相对躯干的局部坐标
                    euler?.let { setEulerAngles(it) }
                }
                torso.addChild(e)
                return e
            }

            val head = part(box(0.015f, 0.015f, 0.015f), bodyMat, 0f, 0.073f, 0f)
            part(box(0.020f, 0.0035f, 0.017f), accentMat, 0f, 0.0825f, 0f)          // 盔缨
            part(box(0.028f, 0.032f, 0.0022f), darkMat, 0f, 0.048f, -0.0085f)        // 披风
            part(box(0.027f, 0.005f, 0.014f), accentMat, 0f, 0.0335f, 0f)            // 腰带
            val armFront = part(box(0.0065f, 0.023f, 0.0065f), bodyMat, 0.016f, 0.052f, 0f)
            val armBack = part(box(0.0065f, 0.023f, 0.0065f), bodyMat, -0.016f, 0.052f, 0f)
            part(box(0.0085f, 0.026f, 0.0085f), darkMat, 0.0065f, 0.013f, 0f)        // 左腿
            part(box(0.0085f, 0.026f, 0.0085f), darkMat, -0.0065f, 0.013f, 0f)       // 右腿

            val blade = part(
                box(0.0032f, 0.058f, 0.0032f), darkMat, 0.024f, 0.060f, 0.004f,
                EulerAngles(0f, 0f, 24f)
            )
            val shield = part(
                box(0.030f, 0.034f, 0.0018f), accentMat, 0f, 0.052f, 0.011f
            ).also { it.components[ModelComponent::class.java]?.isVisible = false }

            val slash = part(
                box(0.0025f, 0.052f, 0.052f), accentMat, 0.030f, 0.058f, 0.010f,
                EulerAngles(0f, 0f, -32f)
            ).also { it.components[ModelComponent::class.java]?.isVisible = false }

            return PaperGeneral(torso, head, torso, blade, shield, slash, armFront, armBack)
        }
    }
}
