package com.paperzhan.zjs.content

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
 * 纸兵：每方三人，站在纸墙后当"兵线"。
 *
 * 1.0.9 起按兵种换剪影：近战扛枪、远程挂弓、重甲立盾、术法举幡、游走双刃、
 * 骑兵带马、弩阵扛床弩。每人仍是 3～4 个方块，六个兵加起来不到两百个三角形，
 * 但一眼能分出"这是重甲、那是弓手"，兵线不再是三份复制粘贴。
 */
object PaperTroops {

    class Troop(
        val root: ModelEntity,
        val body: ModelEntity,
        val head: ModelEntity,
        var phase: Float,
        val dir: Float,
        val x: Float,
        val z: Float,
        val kindIdx: Int,
    ) {
        var down: Boolean = false

        /** 血条：兵被打掉血时把整体压扁一点，读得出"这排快没了" */
        fun tint(ratio: Float) {
            val s = 0.82f + 0.18f * ratio.coerceIn(0f, 1f)
            root.components[TransformComponent::class.java]?.setScaleVector(Vector3(s, 1f, s))
        }
    }

    /**
     * 每个兵自己一份材质，不做全局缓存。
     * 6.1.9 的 Material 没有 toGlobal()，一旦某个实体被 destroy，
     * 共享的材质会被一起 close，下一次 create 直接抛 "closed PhysicallyBasedMaterial"
     * ——换章重建兵阵时踩过一次。每个兵约 3 份材质，一共 12 份，代价可以接受。
     */
    private fun mat(c: Color4): PhysicallyBasedMaterial =
        PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(c)
            setMetallic(0f)
            setRoughness(0.95f)
        }

    /** 兵种 → 布色。同一阵营只在"近战"上沿用阵营主色，其余按兵种给色，方便读数 */
    private fun robeColor(kindIdx: Int, base: Color4): Color4 {
        val k = Troops.KINDS[kindIdx % Troops.KINDS.size]
        return when (k.kind) {
            "近战" -> base
            "远程" -> Color4(base.red * 0.72f + 0.10f, base.green * 0.72f + 0.08f, base.blue * 0.70f + 0.05f, 1f)
            "重甲" -> Color4(0.34f, 0.33f, 0.32f, 1f)
            "术法" -> Color4(0.30f, 0.22f, 0.34f, 1f)
            "游走" -> Color4(0.16f, 0.15f, 0.16f, 1f)
            "骑兵" -> Color4(base.red * 0.90f, base.green * 0.55f, base.blue * 0.40f, 1f)
            else -> base
        }
    }

    /**
     * @param sideX 一方的列阵横坐标（负=我方，正=敌方）
     * @param robe 军服主色：我方朱红，敌方墨青
     * @param kinds 三兵的兵种索引（来自 Troops.squad）
     */
    fun create(
        add: (Entity) -> Unit,
        groundY: Float,
        sideX: Float,
        robe: Color4,
        face: Float,
        kinds: List<Int> = listOf(0, 1, 2),
    ): List<Troop> {
        val out = ArrayList<Troop>(3)
        val zs = floatArrayOf(-0.058f, 0.002f, 0.062f)
        val xs = floatArrayOf(0.012f, -0.006f, 0.010f)
        val dark = mat(Color4(0.18f, 0.16f, 0.13f, 1f))
        repeat(3) { i ->
            val idx = kinds.getOrElse(i) { i }
            val k = Troops.KINDS[idx % Troops.KINDS.size]
            val m = mat(robeColor(idx, robe))
            // mesh 不能跨实体复用（会被首次 ModelComponent 消费掉），一个兵一套
            val heavy = k.kind == "重甲"
            val slim = k.kind == "游走"
            val bw = when {
                heavy -> 0.0130f
                slim -> 0.0080f
                else -> 0.0100f
            }
            val bh = when {
                heavy -> 0.0160f
                slim -> 0.0180f
                else -> 0.0170f
            }
            val bodyMesh = MeshResource.createBox(Vector3(bw, bh, 0.0026f), 0.0006f)
            val headMesh = MeshResource.createBox(Vector3(0.0072f, 0.0072f, 0.0034f), 0.0006f)
            val root = ModelEntity(mesh = bodyMesh, material = m)
            root.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(sideX + xs[i], groundY + 0.0085f, zs[i]))
                setEulerAngles(EulerAngles(0f, face, 0f))
            }
            add(root)

            val head = ModelEntity(mesh = headMesh, material = m)
            head.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 0.0122f, 0f))
            }
            root.addChild(head)

            // 兵种剪影：只加 1～2 个方块就能读出类型
            when (k.kind) {
                "重甲" -> {
                    val shield = ModelEntity(
                        mesh = MeshResource.createBox(Vector3(0.0092f, 0.0112f, 0.0012f), 0.0006f),
                        material = dark,
                    )
                    shield.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0.0032f * (if (sideX < 0f) 1f else -1f), 0.0012f, 0.0026f))
                    }
                    root.addChild(shield)
                    val hammer = ModelEntity(
                        mesh = MeshResource.createBox(Vector3(0.0016f, 0.0130f, 0.0016f), 0.0004f),
                        material = dark,
                    )
                    hammer.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(-0.0062f, 0.0040f, 0.0010f))
                        setEulerAngles(EulerAngles(0f, 0f, -12f))
                    }
                    root.addChild(hammer)
                }
                "远程" -> {
                    // 弓：两段斜臂 + 一根弦
                    val up = ModelEntity(
                        mesh = MeshResource.createBox(Vector3(0.0012f, 0.0090f, 0.0012f), 0.0004f),
                        material = dark,
                    )
                    up.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0.0052f, 0.0035f, 0.0018f))
                        setEulerAngles(EulerAngles(0f, 0f, -26f))
                    }
                    root.addChild(up)
                    val dn = ModelEntity(
                        mesh = MeshResource.createBox(Vector3(0.0012f, 0.0090f, 0.0012f), 0.0004f),
                        material = dark,
                    )
                    dn.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0.0052f, -0.0045f, 0.0018f))
                        setEulerAngles(EulerAngles(0f, 0f, 26f))
                    }
                    root.addChild(dn)
                }
                "术法" -> {
                    val pole = ModelEntity(
                        mesh = MeshResource.createBox(Vector3(0.0012f, 0.0300f, 0.0012f), 0.0004f),
                        material = dark,
                    )
                    pole.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(-0.0068f, 0.0060f, 0.0000f))
                    }
                    root.addChild(pole)
                    val flag = ModelEntity(
                        mesh = MeshResource.createBox(Vector3(0.0060f, 0.0090f, 0.0008f), 0.0004f),
                        material = mat(Color4(0.72f, 0.62f, 0.28f, 1f)),
                    )
                    flag.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(-0.0032f, 0.0170f, 0.0000f))
                    }
                    root.addChild(flag)
                }
                "游走" -> {
                    repeat(2) { hand ->
                        val blade = ModelEntity(
                            mesh = MeshResource.createBox(Vector3(0.0014f, 0.0072f, 0.0010f), 0.0004f),
                            material = dark,
                        )
                        blade.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(if (hand == 0) -0.0055f else 0.0055f, 0.0005f, 0.0020f))
                            setEulerAngles(EulerAngles(0f, 0f, if (hand == 0) 24f else -24f))
                        }
                        root.addChild(blade)
                    }
                }
                "骑兵" -> {
                    val horse = ModelEntity(
                        mesh = MeshResource.createBox(Vector3(0.0180f, 0.0060f, 0.0055f), 0.0006f),
                        material = mat(Color4(0.30f, 0.26f, 0.22f, 1f)),
                    )
                    horse.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0f, -0.0105f, 0f))
                    }
                    root.addChild(horse)
                    val lance = ModelEntity(
                        mesh = MeshResource.createBox(Vector3(0.0014f, 0.0340f, 0.0014f), 0.0004f),
                        material = dark,
                    )
                    lance.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(-0.0074f, 0.0050f, 0.0016f))
                        setEulerAngles(EulerAngles(0f, 0f, 30f))
                    }
                    root.addChild(lance)
                }
                else -> {
                    // 近战 / 弩阵：一支长兵斜挎在肩后，倾斜角略错开避免复制粘贴感
                    val longWeapon = ModelEntity(
                        mesh = MeshResource.createBox(
                            Vector3(0.0016f, if (k.name == "弩阵") 0.0200f else 0.0300f, 0.0016f),
                            0.0004f,
                        ),
                        material = dark,
                    )
                    longWeapon.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(-0.0070f, 0.0040f, -0.0020f))
                        setEulerAngles(EulerAngles(0f, 0f, 18f + i * 5f))
                    }
                    root.addChild(longWeapon)
                    if (k.name == "弩阵") {
                        val bow = ModelEntity(
                            mesh = MeshResource.createBox(Vector3(0.0120f, 0.0014f, 0.0014f), 0.0004f),
                            material = dark,
                        )
                        bow.components[TransformComponent::class.java]?.apply {
                            setPosition(Vector3(0f, 0.0085f, 0.0022f))
                            setEulerAngles(EulerAngles(0f, 0f, 0f))
                        }
                        root.addChild(bow)
                    }
                }
            }

            out.add(
                Troop(
                    root = root, body = root, head = head,
                    phase = i * 1.7f,
                    dir = if (sideX < 0f) 1f else -1f,
                    x = sideX + xs[i], z = zs[i],
                    kindIdx = idx,
                )
            )
        }
        return out
    }

    /** 单个兵被打空血：独自倒下，不等纸墙破 */
    fun fall(t: Troop, groundY: Float) {
        if (t.down) return
        t.down = true
        t.root.components[TransformComponent::class.java]?.setEulerAngles(
            EulerAngles(0f, 0f, if (t.dir > 0f) -88f else 88f)
        )
        t.root.components[TransformComponent::class.java]?.setPosition(
            Vector3(t.x, groundY + 0.0045f, t.z)
        )
    }

    /** @param fallen 纸墙被打穿：成排倒向纸城 */
    fun update(troops: List<Troop>, dt: Float, fallen: Boolean, groundY: Float) {
        troops.forEach { t ->
            if (fallen && !t.down) {
                t.down = true
                t.root.components[TransformComponent::class.java]?.setEulerAngles(
                    EulerAngles(0f, 0f, if (t.dir > 0f) -88f else 88f)
                )
                t.root.components[TransformComponent::class.java]?.setPosition(
                    Vector3(t.x, groundY + 0.0045f, t.z)
                )
                return@forEach
            }
            if (t.down) return@forEach
            t.phase += dt
            // 呼吸：上下 0.6 毫米，幅度小到只在 VR 近看时才察觉，但能让整排"活"起来
            val bob = kotlin.math.sin(t.phase * 2.1f) * 0.0006f
            t.root.components[TransformComponent::class.java]?.setPosition(
                Vector3(t.x, groundY + 0.0085f + bob, t.z)
            )
        }
    }
}