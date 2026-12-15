package com.paperzhan.zjs.content

import android.content.Context
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import org.json.JSONObject
import kotlin.math.sqrt

/**
 * 原版网页工程的逐件纸模（assets/models/generals.json）。
 *
 * 网页版的做法是：一棵只有平移的节点树，每个叶子节点是一小片多边形纸片（v 顶点 / f 三角面 / c 颜色），
 * 全部按「父节点位置 + 自身位置」累加后塞进 BufferGeometry，再用顶点色上色。
 *
 * PICO Spatial 6.1.9 的 MeshResource 没有"顶点数组"入口，但有
 * [MeshResource.createWithMeshModel]（MeshModel + BoundingBox），所以这里把同一份数据
 * 在 Kotlin 侧做两件事：
 *  1. 解析节点树，把每片纸的局部坐标累加成"脚底在原点、身高统一"的世界坐标；
 *  2. 按颜色分组合并成一个 MeshModel（一个颜色一块网格 = 一个材质 = 一次 draw call）。
 *
 * 一个武将 78 片纸 / 约 1200 个三角形，合并后 9 块网格；十五个武将全建也只有一万八千面，
 * 比纸城 glb（25 万面）小两个数量级，所以可以全量预建、按需显隐。
 */
object PaperHeroModels {

    /** 一块同色纸面：一个 MeshResource + 一个材质色 */
    class Piece(val hex: String, val color: Color4, val mesh: MeshResource)

    /** 一个完整纸将：若干同色网格，全部以脚底为原点 */
    class Hero(val key: String, val pieces: List<Piece>, val height: Float)

    private var root: JSONObject? = null
    private val cache = HashMap<String, Hero>()
    private val meshes = HashMap<String, MeshResource>()
    private val colors = HashMap<String, Color4>()

    @Volatile
    var ready: Boolean = false
        private set

    /** 启动时在 IO 线程调一次：读 568KB json 并解析成 JSONObject（约 100~300ms） */
    fun load(ctx: Context): Boolean {
        if (ready) return true
        return try {
            val text = ctx.assets.open("model/generals.json").bufferedReader().use { it.readText() }
            root = JSONObject(text)
            ready = true
            android.util.Log.i("PaperHeroModels", "loaded generals.json ${text.length} chars")
            true
        } catch (t: Throwable) {
            android.util.Log.w("PaperHeroModels", "load failed: ${t.message}")
            false
        }
    }

    fun has(key: String): Boolean = root?.has(key) == true

    /**
     * 取一个武将的网格。targetHeight 是世界单位下的身高（脚底 0 到头盔顶）。
     * 首次调用才建网格，之后走缓存。
     */
    fun hero(key: String, targetHeight: Float): Hero? {
        cache[key]?.let { return it }
        val json = root ?: return null
        val nodes = json.optJSONArray(key) ?: return null

        // name -> 累加后的世界平移
        val offsets = HashMap<String, FloatArray>()
        val positions = ArrayList<Vector3>()
        val indices = ArrayList<Int>()
        val normals = ArrayList<Vector3>()
        // hex -> 该颜色的顶点/法线/索引 + 自带包围盒（min xyz, max xyz），包围盒要按色各算一份
        val byColor = LinkedHashMap<String, Bucket>()

        fun offsetOf(name: String?): FloatArray {
            if (name == null) return floatArrayOf(0f, 0f, 0f)
            offsets[name]?.let { return it }
            // 没算过：按 parent 链回溯（模型只有几层，递归代价可忽略）
            val node = findNode(nodes, name) ?: return floatArrayOf(0f, 0f, 0f)
            val pos = node.optJSONArray("pos")
            val local = floatArrayOf(
                pos?.optDouble(0, 0.0)?.toFloat() ?: 0f,
                pos?.optDouble(1, 0.0)?.toFloat() ?: 0f,
                pos?.optDouble(2, 0.0)?.toFloat() ?: 0f,
            )
            val parent = offsetOf(node.optString("parent", "").takeIf { it.isNotEmpty() && it != "null" })
            val out = floatArrayOf(local[0] + parent[0], local[1] + parent[1], local[2] + parent[2])
            offsets[name] = out
            return out
        }

        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE

        for (i in 0 until nodes.length()) {
            val n = nodes.optJSONObject(i) ?: continue
            if (!n.has("v")) {
                offsetOf(n.optString("name"))
                continue
            }
            val base = offsetOf(n.optString("name"))
            val v = n.optJSONArray("v") ?: continue
            val f = n.optJSONArray("f") ?: continue
            val hex = n.optString("c", "#cccccc")
            val bucket = byColor.getOrPut(hex) { Bucket() }

            for (fi in 0 until f.length()) {
                val face = f.optJSONArray(fi) ?: continue
                if (face.length() < 3) continue
                val tri = IntArray(3) { k -> face.optInt(k, 0) }
                val p0 = vertex(v, tri[0], base) ?: continue
                val p1 = vertex(v, tri[1], base) ?: continue
                val p2 = vertex(v, tri[2], base) ?: continue
                // 平法线（纸片是折出来的，平直面比平滑更还原）
                val nrm = normal(p0, p1, p2)
                val start = bucket.pos.size
                for (p in arrayOf(p0, p1, p2)) {
                    bucket.pos.add(p)
                    bucket.nor.add(nrm)
                    bucket.grow(p)
                    if (p.x < minX) minX = p.x
                    if (p.x > maxX) maxX = p.x
                    if (p.y < minY) minY = p.y
                    if (p.y > maxY) maxY = p.y
                    if (p.z < minZ) minZ = p.z
                    if (p.z > maxZ) maxZ = p.z
                }
                val bi = bucket.idx
                bi.add(start); bi.add(start + 1); bi.add(start + 2)
                indices.add(start); positions.add(p0)
            }
        }

        if (byColor.isEmpty()) return null
        val rawHeight = (maxY - minY).coerceAtLeast(0.0001f)
        val scale = targetHeight / rawHeight
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f

        val built = ArrayList<Piece>()
        for ((hex, bucket) in byColor) {
            val pos = bucket.pos
            val nor = bucket.nor
            val idx = bucket.idx
            val scaled = ArrayList<Vector3>(pos.size)
            for (p in pos) scaled.add(Vector3((p.x - cx) * scale, (p.y - minY) * scale, (p.z - cz) * scale))
            val model = MeshModel(scaled, idx, nor)
            // BoundingBox 的第二个参数是 halfExtent（半尺寸），不是 max——传错会让引擎按错误包围盒剔除
            val lo = Vector3((bucket.minX - cx) * scale, (bucket.minY - minY) * scale, (bucket.minZ - cz) * scale)
            val hi = Vector3((bucket.maxX - cx) * scale, (bucket.maxY - minY) * scale, (bucket.maxZ - cz) * scale)
            val box = BoundingBox(
                Vector3((lo.x + hi.x) * 0.5f, (lo.y + hi.y) * 0.5f, (lo.z + hi.z) * 0.5f),
                Vector3(
                    ((hi.x - lo.x) * 0.5f).coerceAtLeast(0.0005f),
                    ((hi.y - lo.y) * 0.5f).coerceAtLeast(0.0005f),
                    ((hi.z - lo.z) * 0.5f).coerceAtLeast(0.0005f),
                ),
            )
            val mesh = meshes.getOrPut("$key|$hex") {
                MeshResource.createWithMeshModel(model, box, "paper_${key}_${hex.replace("#", "")}")
            }
            built.add(Piece(hex, colorOf(hex), mesh))
        }
        val hero = Hero(key, built, targetHeight)
        cache[key] = hero
        android.util.Log.i("PaperHeroModels", "built $key pieces=${built.size} tris=${indices.size}")
        return hero
    }

    /** 一个颜色的合并网格，带自己的 min/max，用来算正确的包围盒 */
    private class Bucket {
        val pos = ArrayList<Vector3>()
        val nor = ArrayList<Vector3>()
        val idx = ArrayList<Int>()
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE

        fun grow(p: Vector3) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
            if (p.z < minZ) minZ = p.z
            if (p.z > maxZ) maxZ = p.z
        }
    }

    private fun findNode(nodes: org.json.JSONArray, name: String): JSONObject? {
        for (i in 0 until nodes.length()) {
            val n = nodes.optJSONObject(i) ?: continue
            if (n.optString("name") == name) return n
        }
        return null
    }

    private fun vertex(v: org.json.JSONArray, index: Int, base: FloatArray): Vector3? {
        val a = v.optJSONArray(index) ?: return null
        return Vector3(
            a.optDouble(0, 0.0).toFloat() + base[0],
            a.optDouble(1, 0.0).toFloat() + base[1],
            a.optDouble(2, 0.0).toFloat() + base[2],
        )
    }

    private fun normal(a: Vector3, b: Vector3, c: Vector3): Vector3 {
        val ux = b.x - a.x; val uy = b.y - a.y; val uz = b.z - a.z
        val vx = c.x - a.x; val vy = c.y - a.y; val vz = c.z - a.z
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        return if (len < 1e-6f) Vector3(0f, 1f, 0f) else Vector3(nx / len, ny / len, nz / len)
    }

    private fun colorOf(hex: String): Color4 = colors.getOrPut(hex) {
        val v = hex.removePrefix("#").toLongOrNull(16) ?: 0xcccccc
        Color4(
            ((v shr 16) and 0xFF) / 255f,
            ((v shr 8) and 0xFF) / 255f,
            (v and 0xFF) / 255f,
            1f,
        )
    }
}