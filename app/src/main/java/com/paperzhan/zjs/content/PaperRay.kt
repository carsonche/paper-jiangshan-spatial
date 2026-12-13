package com.paperzhan.zjs.content

import android.util.Log
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/**
 * 手柄射线：一串纸屑光点 + 射线打矩形，用来直接点 3D UI。
 *
 * 为什么自己算：6.1.9 里没有 Raycaster / Collider，SpatialUI 的交互组件在 volumetric
 * 容器里也不生效。但 ControllerPose 给的是世界坐标的 position + rotation，足够自己做
 * 「射线 vs 矩形」：每块可点的纸牌都是一个正面朝 +Z 的矩形，求平面交点再判范围即可，
 * 没有物理引擎也成立。
 *
 * 光点只用位移和缩放，不换材质——材质绑在实体上，换材质要重建 ModelComponent，
 * 每帧换不划算，而「点变大 + 纸牌前移」已经足够表达"指到了"。
 */
class PaperRay(
    private val add: (ModelEntity) -> Unit,
) {

    /** 一块可点的矩形面板。center 是世界坐标，halfW/halfH 是半宽半高（米） */
    class Target(
        val id: String,
        val center: Vector3,
        val halfW: Float,
        val halfH: Float,
    )

    var hitId: String? = null
        private set
    var hitPoint: Vector3? = null
        private set

    /**
     * OpenXR 约定手柄正面朝 -Z，所以射线方向 = rotation 作用于 (0,0,-1)。
     * 真机上如果发现"指哪不中、反着才中"，把这里改成 1f 即可，不用动其他逻辑。
     */
    private val forwardSign = -1f

    private val dots = ArrayList<ModelEntity>(DOT_COUNT)
    private var mesh: MeshResource? = null
    private var mat: PhysicallyBasedMaterial? = null
    private var hitLogged = false
    private var poseLogged = false

    private fun build() {
        if (dots.isNotEmpty()) return
        val m = try {
            MeshResource.createPlane(0.010f, 0.010f, 0f).also { runCatching { it.toGlobal() } }
        } catch (t: Throwable) {
            Log.e(TAG, "dot mesh failed", t)
            return
        }
        val material = try {
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(0.99f, 0.96f, 0.90f, 1f))
                setMetallic(0f)
                setRoughness(1f)
                runCatching { toGlobal() }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "dot material failed", t)
            return
        }
        mesh = m
        mat = material
        repeat(DOT_COUNT) {
            val e = ModelEntity(mesh = m, material = material)
            // 先停到看不见的地方，等第一次拿到 pose 再摆
            e.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -1.2f, -0.6f))
            add(e)
            dots.add(e)
        }
        Log.i(TAG, "ray ready, dots=$DOT_COUNT")
    }

    /** 每帧调用：先取 pose，再对所有候选面板求交，最后摆光点 */
    fun update(targets: List<Target>) {
        if (dots.isEmpty()) build()
        // 没有可点的东西（战斗中）就不画激光，免得一手红白点在眼前晃
        if (targets.isEmpty()) {
            park()
            hitId = null
            hitPoint = null
            return
        }
        val pose = PaperInput.rightPose()
        if (pose == null) {
            park()
            hitId = null
            hitPoint = null
            return
        }
        val o = pose.position
        val raw = pose.rotation.rotateVector(Vector3(0f, 0f, 1f))
        val d = Vector3(raw.x * forwardSign, raw.y * forwardSign, raw.z * forwardSign).normalize()
        if (!poseLogged) {
            poseLogged = true
            Log.i(TAG, "pose o=${o.x},${o.y},${o.z} dir=${d.x},${d.y},${d.z}")
        }

        var best: Target? = null
        var bestT = 99f
        targets.forEach { t ->
            val denom = d.z
            if (denom >= -0.02f) return@forEach      // 只认从正面射来的
            val tt = (t.center.z - o.z) / denom
            if (tt <= 0.03f || tt > 2.2f) return@forEach
            val px = o.x + d.x * tt
            val py = o.y + d.y * tt
            if (kotlin.math.abs(px - t.center.x) <= t.halfW &&
                kotlin.math.abs(py - t.center.y) <= t.halfH
            ) {
                if (tt < bestT) {
                    bestT = tt
                    best = t
                }
            }
        }

        val id = best?.id
        if (hitId != id) {
            hitId = id
            if (id != null && !hitLogged) {
                hitLogged = true
                Log.i(TAG, "first hit=$id")
            }
        }
        val len = if (best != null) bestT else 0.55f
        hitPoint = if (best != null) Vector3(o.x + d.x * bestT, o.y + d.y * bestT, o.z + d.z * bestT) else null

        val step = len / DOT_COUNT
        val scale = if (best != null) 1.7f else 1f
        dots.forEachIndexed { i, e ->
            val tt = step * (i + 1)
            e.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(o.x + d.x * tt, o.y + d.y * tt, o.z + d.z * tt))
                setScaleVector(Vector3(scale, scale, scale))
            }
        }
    }

    fun park() {
        dots.forEach { e ->
            runCatching {
                e.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -1.2f, -0.6f))
            }
        }
    }

    companion object {
        private const val TAG = "PaperRay"
        private const val DOT_COUNT = 9
    }
}