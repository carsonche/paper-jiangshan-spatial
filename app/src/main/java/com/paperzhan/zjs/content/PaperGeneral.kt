package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.sin

/**
 * 台前的"纸将"。
 *
 * 1.2.0 起外观换成原版网页工程的逐件纸模（[PaperHeroModels]）：一个武将 78 片纸、约 1200 个三角形，
 * 头盔、护肩、札甲、披风、腰带、靴子和手里的兵器都在，和第一版长得一样。
 *
 * 兜底：万一 generals.json 没读到（资源被裁、解析失败），自动退回 1.0.x 的 12 个方块纸将，
 * 保证场景里永远有个"人"，不会出现空白。
 *
 * 动画：真实纸模是整块合并网格（按颜色一块），没法像方块那样单独转手臂，所以
 * 出手/受击改成整体倾身 + 前冲位移，配合纸屑与音效；站桩时加一点呼吸起伏，
 * 让玩家一眼看出这一具是"活的、自己在操控的那一个"。
 */
class PaperGeneral private constructor(
    val root: ModelEntity,
    private val boxes: List<ModelEntity>,
    val shield: ModelEntity,
    val slash: ModelEntity,
) {

    private val heroGroups = HashMap<String, List<ModelEntity>>()
    private val extras = ArrayList<ModelEntity>()
    private var heroKey: String? = null
    /** true = 正在用真实纸模，12 个兜底方块必须一直藏着 */
    private var usingModel = false

    private var face = 0f
    private var attackRoll = 0f
    private var hitRoll = 0f
    private var bob = 0f
    private var idleRoll = 0f
    private var guardOn = false
    private var slashOn = false
    private var wholeVisible = true

    /** 换成第 key 个武将的纸模（hero5…hero19）；同 key 重复调用直接返回 */
    fun showHero(key: String) {
        if (heroKey == key) return
        heroKey = key
        val hero = if (PaperHeroModels.has(key)) PaperHeroModels.hero(key, TARGET_HEIGHT) else null
        if (hero == null) {
            usingModel = false
            heroGroups.forEach { (_, list) -> list.forEach { vis(it, false) } }
            boxes.forEach { vis(it, wholeVisible) }
            return
        }
        usingModel = true
        boxes.forEach { vis(it, false) }
        val group = heroGroups.getOrPut(key) {
            hero.pieces.map { piece ->
                ModelEntity(mesh = piece.mesh, material = material(piece.color)).also { e ->
                    e.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0f))
                    root.addChild(e)
                }
            }
        }
        heroGroups.forEach { (k, list) -> list.forEach { vis(it, wholeVisible && k == key) } }
    }

    /** 挂一个附属纸片（靠旗等）：跟着整具一起显隐，别在收起时留下飘着的旗 */
    fun adopt(e: ModelEntity) {
        root.addChild(e)
        extras.add(e)
        vis(e, wholeVisible)
    }

    /** 整具显隐（纸模是多实体，必须逐个改，光动 root 的 isVisible 不会带走子节点） */
    fun setVisible(on: Boolean) {
        wholeVisible = on
        // 关键：有真实纸模时绝不能把兜底方块再点亮，否则方块会和纸模叠在一起
        boxes.forEach { vis(it, on && !usingModel) }
        heroGroups.forEach { (k, list) -> list.forEach { vis(it, on && k == heroKey) } }
        extras.forEach { vis(it, on) }
        vis(shield, on && guardOn)
        vis(slash, on && slashOn)
    }

    /** 当前摆位：脚底世界坐标 + 朝向 */
    fun place(x: Float, y: Float, z: Float, faceDeg: Float) {
        face = faceDeg
        root.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, y + bob, z))
        }
        applyPose()
    }

    /** 出招前冲：整体向对手方向倾身 */
    fun poseAttack(lunge: Float, direction: Float) {
        attackRoll = -7f * lunge * direction
        applyPose()
    }

    /** 受击：往后仰一下 */
    fun poseHit(shake: Float, direction: Float) {
        hitRoll = 6f * shake * direction
        applyPose()
    }

    /** 站桩呼吸：极小幅度上下 + 侧倾，0.0015m 在 0.3m 外看起来刚好是"活着" */
    fun idle(t: Float) {
        bob = sin(t * 1.7f) * 0.0015f
        idleRoll = sin(t * 0.85f) * 1.1f
        applyPose()
    }

    fun setGuardVisible(on: Boolean) {
        guardOn = on
        vis(shield, on && wholeVisible)
    }

    fun setSlashVisible(on: Boolean) {
        slashOn = on
        vis(slash, on && wholeVisible)
    }

    /** 倒地：绕 Z 轴放平 */
    fun layDown(faceDeg: Float, direction: Float) {
        face = faceDeg
        root.components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(0f, faceDeg, -88f * direction))
    }

    fun standUp(faceDeg: Float) {
        face = faceDeg
        attackRoll = 0f
        hitRoll = 0f
        applyPose()
    }

    private fun applyPose() {
        root.components[TransformComponent::class.java]?.setEulerAngles(
            EulerAngles(0f, face, attackRoll + hitRoll + idleRoll)
        )
    }

    companion object {
        /** 合并网格的目标身高（世界单位）；Stage 还会再乘 GENERAL_SCALE = 1.6 */
        private const val TARGET_HEIGHT = 0.088f

        private val boxCache = HashMap<String, MeshResource>()
        private val matCache = HashMap<Long, PhysicallyBasedMaterial>()

        fun material(c: Color4): PhysicallyBasedMaterial =
            matCache.getOrPut((c.red * 1000).toLong() * 1_000_000 + (c.green * 1000).toLong() * 1000 + (c.blue * 1000).toLong()) {
                PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                    setBaseColor(Color4(c.red, c.green, c.blue, 1f))
                    setMetallic(0f)
                    setRoughness(0.92f)   // 纸：全漫反射，几乎没有高光
                    // 纸片是单层薄片，原版是 DoubleSide。不关剔除的话，背朝镜头的那些纸片会整片消失，
                    // 纸将看起来就剩几块"不规则的方块"。
                    setCullingMode(MaterialCullingMode.NONE)
                }
            }

        private fun box(w: Float, h: Float, d: Float): MeshResource =
            boxCache.getOrPut("$w/$h/$d") {
                MeshResource.createBox(size = Vector3(w, h, d), cornerRadius = 0.0009f)
            }

        private fun vis(e: ModelEntity, on: Boolean) {
            // 被 destroy 过的附属纸片（自创武将换旗）还在列表里，这里静默跳过
            runCatching { e.components[ModelComponent::class.java]?.isVisible = on }
        }

        /**
         * @param key 原版模型键（hero5…hero19），对应 data/generals.json 里的武将
         * @param robe 兜底方块将的主色 / 强调色 / 暗色
         */
        fun create(key: String, robe: Color4, accent: Color4, dark: Color4): PaperGeneral {
            val bodyMat = material(robe)
            val accentMat = material(accent)
            val darkMat = material(dark)

            // 根节点只负责整体位移/旋转，本身是一颗看不见的 1mm 纸粒
            val root = ModelEntity(
                mesh = box(0.0008f, 0.0008f, 0.0008f),
                material = bodyMat,
            )
            vis(root, false)

            fun part(mesh: MeshResource, mat: PhysicallyBasedMaterial, x: Float, y: Float, z: Float): ModelEntity {
                val e = ModelEntity(mesh = mesh, material = mat)
                e.components[TransformComponent::class.java]?.setPosition(Vector3(x, y, z))
                root.addChild(e)
                return e
            }

            // ---- 兜底：1.0.x 的十二块方块纸将（只在纸模缺失时露出） ----
            val boxes = ArrayList<ModelEntity>()
            boxes.add(part(box(0.026f, 0.030f, 0.013f), bodyMat, 0f, 0.050f, 0f))
            boxes.add(part(box(0.015f, 0.015f, 0.015f), bodyMat, 0f, 0.073f, 0f))
            boxes.add(part(box(0.020f, 0.0035f, 0.017f), accentMat, 0f, 0.0825f, 0f))
            boxes.add(part(box(0.028f, 0.032f, 0.0022f), darkMat, 0f, 0.048f, -0.0085f))
            boxes.add(part(box(0.027f, 0.005f, 0.014f), accentMat, 0f, 0.0335f, 0f))
            boxes.add(part(box(0.0065f, 0.023f, 0.0065f), bodyMat, 0.016f, 0.052f, 0f))
            boxes.add(part(box(0.0065f, 0.023f, 0.0065f), bodyMat, -0.016f, 0.052f, 0f))
            boxes.add(part(box(0.0085f, 0.026f, 0.0085f), darkMat, 0.0065f, 0.013f, 0f))
            boxes.add(part(box(0.0085f, 0.026f, 0.0085f), darkMat, -0.0065f, 0.013f, 0f))
            boxes.add(part(box(0.0032f, 0.058f, 0.0032f), darkMat, 0.024f, 0.060f, 0.004f))
            boxes.add(part(box(0.030f, 0.034f, 0.0018f), accentMat, 0f, 0.052f, 0.011f))
            boxes.add(part(box(0.0025f, 0.052f, 0.052f), accentMat, 0.030f, 0.058f, 0.010f))

            // ---- 格挡盾 / 刀光：纸模自带兵器，这两片只做反馈 ----
            val shield = part(box(0.032f, 0.036f, 0.0018f), accentMat, 0f, 0.050f, 0.024f)
            vis(shield, false)
            val slash = part(box(0.0025f, 0.056f, 0.056f), accentMat, 0f, 0.052f, 0.030f)
            slash.components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(0f, 0f, -32f))
            vis(slash, false)

            val g = PaperGeneral(root, boxes, shield, slash)
            g.showHero(key)
            return g
        }
    }
}