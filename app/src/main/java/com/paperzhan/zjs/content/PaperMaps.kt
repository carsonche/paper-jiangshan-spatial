package com.paperzhan.zjs.content

/**
 * 六张舆图：数据照抄原版 assets/data/maps.json，坐标是纸城自身单位（乘 CITY_SCALE 落到沙盘）。
 * 每种 kind 用 2~3 个盒子拼（台基 + 檐 + 柱），共享一张单位盒网格，材质按舆图配色。
 * 本文件由 _gen_roster.py 生成，改数据请改脚本，不要手改这里。
 */
object PaperMaps {

    data class Prop(val kind: String, val x: Float, val z: Float, val scale: Float, val rot: Float)

    data class Map(val name: String, val desc: String, val backdrop: String,
                   val keyR: Float, val keyG: Float, val keyB: Float,
                   val fillR: Float, val fillG: Float, val fillB: Float,
                   val props: List<Prop>)

    val MAPS = listOf(
        Map("宣纸古城", "庭院交锋，踏上两侧楼阁，破开纸墙。", "town",
            1.00f, 0.95f, 0.88f, 1.00f, 0.92f, 0.80f,
            listOf(
                Prop("pavilion", -7.00f, -2.60f, 1.15f, 0.000f),
                Prop("pavilion", 7.00f, -2.60f, 1.15f, 0.000f),
                Prop("pavilion", 0.00f, -5.65f, 1.28f, 0.000f),
                Prop("wall", -4.30f, -5.40f, 1.15f, 0.000f),
                Prop("wall", 4.30f, -5.40f, 1.15f, 0.000f),
                Prop("wall", -4.50f, 1.35f, 1.00f, 1.571f),
                Prop("wall", 4.50f, 1.35f, 1.00f, 1.571f),
                Prop("pavilion", -13.00f, -8.00f, 1.15f, 0.000f),
                Prop("pavilion", 13.00f, -8.00f, 1.15f, 0.000f),
                Prop("pavilion", 0.00f, -11.00f, 1.15f, 0.000f),
                Prop("pavilion", -12.00f, 4.20f, 1.15f, 0.000f),
                Prop("pavilion", 12.00f, 4.20f, 1.15f, 0.000f),
            )),
        Map("朱雀长街", "茶楼挑廊夹长街，三间牌坊贯通南北；沿铺面登檐追击。", "street",
            1.00f, 0.90f, 0.80f, 1.00f, 0.84f, 0.70f,
            listOf(
                Prop("teahouse", -7.00f, 4.00f, 1.02f, 0.000f),
                Prop("teahouse", -7.00f, -2.00f, 1.02f, 0.000f),
                Prop("teahouse", -7.00f, -8.00f, 1.02f, 0.000f),
                Prop("teahouse", 7.00f, 4.00f, 1.02f, 0.000f),
                Prop("teahouse", 7.00f, -2.00f, 1.02f, 0.000f),
                Prop("teahouse", 7.00f, -8.00f, 1.02f, 0.000f),
                Prop("paifang", 0.00f, -11.20f, 1.10f, 0.000f),
            )),
        Map("双阙校场", "双阙高耸，戏台横陈；宽阔校场与高低屋顶交锋。", "fort",
            0.94f, 0.96f, 1.00f, 0.86f, 0.92f, 1.00f,
            listOf(
                Prop("watchtower", -7.00f, -2.60f, 1.15f, 0.000f),
                Prop("watchtower", 7.00f, -2.60f, 1.15f, 0.000f),
                Prop("stage", 0.00f, -9.80f, 1.25f, 0.000f),
                Prop("stage", -11.00f, 5.00f, 0.68f, 0.000f),
                Prop("stage", 11.00f, 5.00f, 0.68f, 0.000f),
                Prop("wall", -13.00f, -6.00f, 1.00f, 1.571f),
                Prop("wall", 13.00f, -6.00f, 1.00f, 1.571f),
            )),
        Map("九折里坊", "马头墙连成错落里坊；穿行窄巷，破墙登上民居灰瓦。", "street",
            0.96f, 0.90f, 0.96f, 0.90f, 0.84f, 0.96f,
            listOf(
                Prop("courtyard", -7.00f, -1.00f, 1.05f, 0.000f),
                Prop("courtyard", 7.00f, -1.00f, 0.90f, 0.000f),
                Prop("courtyard", -12.00f, -8.00f, 0.90f, 1.571f),
                Prop("courtyard", 12.00f, -8.00f, 1.08f, 1.571f),
                Prop("courtyard", 0.00f, -10.00f, 1.15f, 0.000f),
                Prop("wall", -2.00f, -3.00f, 1.00f, 0.000f),
                Prop("wall", 3.00f, -5.80f, 1.00f, 0.000f),
                Prop("wall", -6.00f, -7.00f, 1.00f, 1.571f),
                Prop("wall", 6.00f, -8.00f, 1.00f, 0.000f),
                Prop("wall", -12.00f, 2.00f, 1.00f, 1.571f),
                Prop("wall", 12.00f, 2.00f, 1.00f, 1.571f),
                Prop("wall", -8.00f, 5.00f, 1.00f, 0.000f),
                Prop("wall", 8.00f, 5.00f, 1.00f, 0.000f),
            )),
        Map("环楼武境", "六座八角亭围成环，宝塔立于远处；沿放射状飞檐连续腾跃。", "town",
            0.90f, 0.98f, 0.94f, 0.84f, 0.96f, 0.90f,
            listOf(
                Prop("octagon", 7.40f, 0.00f, 1.12f, 0.000f),
                Prop("octagon", 3.70f, 6.41f, 1.12f, 0.000f),
                Prop("octagon", -3.70f, 6.41f, 1.12f, 0.000f),
                Prop("octagon", -7.40f, 0.00f, 1.12f, 0.000f),
                Prop("octagon", -3.70f, -6.41f, 1.12f, 0.000f),
                Prop("octagon", 3.70f, -6.41f, 1.12f, 0.000f),
            )),
        Map("北关烽台", "垛口烽台逐级升高，雄关横跨北境；争夺开阔城垛与关楼屋顶。", "fort",
            0.86f, 0.90f, 1.00f, 0.78f, 0.84f, 1.00f,
            listOf(
                Prop("bastion", -7.00f, 2.00f, 0.88f, 0.000f),
                Prop("bastion", 7.00f, 2.00f, 0.88f, 0.000f),
                Prop("bastion", 0.00f, -4.00f, 1.00f, 0.000f),
                Prop("bastion", -7.00f, -6.00f, 1.17f, 0.000f),
                Prop("bastion", 7.00f, -6.00f, 1.17f, 0.000f),
                Prop("gate", 0.00f, -11.00f, 1.08f, 0.000f),
                Prop("wall", -12.00f, -4.00f, 1.15f, 1.571f),
                Prop("wall", 12.00f, -4.00f, 1.15f, 1.571f),
            )),
    )

    val count: Int get() = MAPS.size

    fun at(i: Int): Map = MAPS[i.coerceIn(0, MAPS.lastIndex)]
}
