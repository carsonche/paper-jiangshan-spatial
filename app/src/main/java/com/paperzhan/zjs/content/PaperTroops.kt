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
 * 网页版的三兵是会往前走、会挡刀的单位；Spatial 这版先对齐"在场"这一层——
 * 三人列阵、呼吸起伏、纸墙一破就成排倒下，把"兵力"这件事读出来。
 * 每个兵 2 个方块（身 + 头）共 4 个三角形，六个人加起来还不如一把刀的面数。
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
    ) {
        var down: Boolean = false
    }

    private var bodyMesh: MeshResource? = null
    private var headMesh: MeshResource? = null
    private var spearMesh: MeshResource? = null

    private fun meshes(): Triple<MeshResource, MeshResource, MeshResource> {
        val b = bodyMesh ?: MeshResource.createBox(Vector3(0.010f, 0.017f, 0.0026f), 0.0006f)
            .also { bodyMesh = it }
        val h = headMesh ?: MeshResource.createBox(Vector3(0.0072f, 0.0072f, 0.0034f), 0.0006f)
            .also { headMesh = it }
        val s = spearMesh ?: MeshResource.createBox(Vector3(0.0016f, 0.030f, 0.0016f), 0.0004f)
            .also { spearMesh = it }
        return Triple(b, h, s)
    }

    private val matCache = HashMap<Long, PhysicallyBasedMaterial>()

    private fun mat(c: Color4): PhysicallyBasedMaterial =
        matCache.getOrPut((c.red * 1000).toLong() * 1_000_000 + (c.green * 1000).toLong() * 1000 + (c.blue * 1000).toLong()) {
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(c)
                setMetallic(0f)
                setRoughness(0.95f)
            }
        }

    /**
     * @param sideX 一方的列阵横坐标（负=我方，正=敌方）
     * @param robe 军服色：我方朱红，敌方墨青
     */
    fun create(
        add: (Entity) -> Unit,
        groundY: Float,
        sideX: Float,
        robe: Color4,
        face: Float,
    ): List<Troop> {
        val m = mat(robe)
        val dark = mat(Color4(0.18f, 0.16f, 0.13f, 1f))
        val out = ArrayList<Troop>(3)
        val zs = floatArrayOf(-0.058f, 0.002f, 0.062f)
        val xs = floatArrayOf(0.012f, -0.006f, 0.010f)
        repeat(3) { i ->
            // mesh 不能跨实体复用（会被首次 ModelComponent 消费掉），一个兵一套
            val bodyMesh = MeshResource.createBox(Vector3(0.010f, 0.017f, 0.0026f), 0.0006f)
            val headMesh = MeshResource.createBox(Vector3(0.0072f, 0.0072f, 0.0034f), 0.0006f)
            val spearMesh = MeshResource.createBox(Vector3(0.0016f, 0.030f, 0.0016f), 0.0004f)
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

            // 一杆纸枪斜挎在肩后，三个兵的倾斜角略错开，避免"复制粘贴感"
            val spear = ModelEntity(mesh = spearMesh, material = dark)
            spear.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(-0.007f, 0.004f, -0.002f))
                setEulerAngles(EulerAngles(0f, 0f, 18f + i * 5f))
            }
            root.addChild(spear)

            out.add(
                Troop(
                    root = root, body = root, head = head,
                    phase = i * 1.7f,
                    dir = if (sideX < 0f) 1f else -1f,
                    x = sideX + xs[i], z = zs[i],
                )
            )
        }
        return out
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