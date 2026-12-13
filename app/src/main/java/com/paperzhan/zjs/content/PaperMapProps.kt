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
 * 舆图摆件：把原版 maps.json 的 buildings 用纸盒摆出来。
 *
 * 纸城本体是一张烘好的 glb，六张地图共用同一套街巷底子；"换地图"靠两层东西：
 * 一是这里的摆件（楼阁 / 茶楼 / 纸墙 / 门楼 / 塔，坐标全部照抄 maps.json），
 * 二是 PaperStage 里按舆图改主光与补光的颜色（暖白 / 灯红 / 冷青 / 暮紫 / 竹青 / 月白）。
 *
 * 一个摆件用 1~3 个盒子拼，全部共享同一张单位盒网格与同一个材质，
 * 所以 12 个摆件的 draw call 就是 12 个，但材质只有一份，切换舆图时整批重建。
 */
class PaperMapProps(
    private val cityScale: Float,
    private val cityY: Float,
    private val add: (Entity) -> Unit,
    private val remove: (Entity) -> Unit,
) {

    private val live = ArrayList<Entity>()
    private var box: MeshResource? = null
    private var mat: PhysicallyBasedMaterial? = null
    private var matFor = -1

    var index: Int = -1
        private set

    private fun unitBox(): MeshResource? {
        box?.let { return it }
        return try {
            MeshResource.createBox(Vector3(1f, 1f, 1f)).also {
                runCatching { it.toGlobal() }
                box = it
            }
        } catch (t: Throwable) {
            Log.w("PaperMapProps", "unit box failed: ${t.message}")
            null
        }
    }

    private fun material(mapIdx: Int): PhysicallyBasedMaterial? {
        if (matFor == mapIdx) return mat
        matFor = mapIdx
        val m = PaperMaps.at(mapIdx)
        return try {
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                // 瓦与墙都用舆图的补光色轻染，远看像同一套纸
                setBaseColor(Color4(0.92f * m.fillR + 0.06f, 0.90f * m.fillG + 0.06f, 0.86f * m.fillB + 0.06f, 1f))
                setMetallic(0f)
                setRoughness(0.95f)
                runCatching { toGlobal() }
            }.also { mat = it }
        } catch (t: Throwable) {
            Log.w("PaperMapProps", "material failed: ${t.message}")
            null
        }
    }

    private fun clear() {
        live.forEach { e -> runCatching { remove(e) } }
        live.clear()
    }

    /** 换舆图：cityY 是纸城本体在世界里的 y，groundY 是纸面高度 */
    fun build(mapIdx: Int, groundY: Float) {
        if (mapIdx == index) return
        index = mapIdx
        clear()
        val mesh = unitBox() ?: return
        val material = material(mapIdx) ?: return
        val map = PaperMaps.at(mapIdx)
        map.props.forEach { p ->
            parts(p.kind).forEach { part ->
                val e = try {
                    ModelEntity(mesh = mesh, material = material)
                } catch (t: Throwable) {
                    return@forEach
                }
                e.components[TransformComponent::class.java]?.apply {
                    val w = part.w * cityScale
                    val h = part.h * cityScale
                    val d = part.d * cityScale
                    setScaleVector(Vector3(w, h, d))
                    setPosition(
                        Vector3(
                            p.x * cityScale,
                            groundY + (part.base + part.h / 2f) * cityScale,
                            p.z * cityScale,
                        )
                    )
                    if (p.rot != 0f) setEulerAngles(EulerAngles(0f, Math.toDegrees(p.rot.toDouble()).toFloat(), 0f))
                }
                add(e)
                live.add(e)
            }
        }
        Log.i("PaperMapProps", "map=${map.name} props=${map.props.size} boxes=${live.size}")
    }

    private class Part(val w: Float, val h: Float, val d: Float, val base: Float)

    private fun parts(kind: String): List<Part> = when (kind) {
        "wall" -> listOf(Part(4.2f, 1.15f, 0.36f, 0f))
        "gate" -> listOf(
            Part(3.2f, 1.25f, 0.55f, 0f),
            Part(3.9f, 0.16f, 0.90f, 1.25f),
        )
        "teahouse" -> listOf(
            Part(3.0f, 0.95f, 2.35f, 0f),
            Part(3.6f, 0.16f, 2.90f, 0.95f),
        )
        "tower", "pagoda" -> listOf(
            Part(1.55f, 1.55f, 1.55f, 0f),
            Part(1.95f, 0.18f, 1.95f, 1.55f),
            Part(1.15f, 0.95f, 1.15f, 1.75f),
            Part(1.50f, 0.15f, 1.50f, 2.70f),
        )
        else -> listOf(
            Part(2.70f, 0.34f, 2.10f, 0f),
            Part(3.15f, 0.15f, 2.45f, 0.34f),
            Part(0.34f, 0.90f, 0.34f, 0.34f),
        )
    }
}