package com.paperzhan.zjs.content

/**
 * 原版 weapons.json 的三十件兵器（迁移自 assets/data/weapons.json，数值照抄）。
 *
 * 原版把兵器当"手感参数"：换一件，伤害/距离/出手间隔/击退/格挡系数全变。
 * 这里让兵器谱可以真的换装，换完立刻作用到战斗里。
 */
object PaperWeapons {

    data class Weapon(
        val id: Int,
        val name: String,
        val style: String,
        val damage: Float,
        val reach: Float,
        val period: Float,
        val knock: Float,
        val guardFactor: Float,
    )

    val ALL: List<Weapon> = listOf(
        Weapon(0, "青铜剑", "sword", 10.0f, 2.00f, 0.49f, 2.4f, 0.25f),
        Weapon(1, "汉八面剑", "sword", 13.0f, 2.20f, 0.63f, 2.8f, 0.25f),
        Weapon(2, "唐横刀", "sword", 11.0f, 2.15f, 0.51f, 2.3f, 0.25f),
        Weapon(3, "环首刀", "sword", 12.0f, 2.10f, 0.56f, 2.6f, 0.25f),
        Weapon(4, "雁翎刀", "sweep", 12.0f, 2.30f, 0.61f, 3.0f, 0.25f),
        Weapon(5, "柳叶刀", "sweep", 9.0f, 2.00f, 0.44f, 2.0f, 0.25f),
        Weapon(6, "苗刀", "sweep", 16.0f, 2.75f, 0.83f, 3.6f, 0.25f),
        Weapon(7, "朴刀", "sweep", 15.0f, 2.65f, 0.77f, 3.5f, 0.25f),
        Weapon(8, "青龙偃月刀", "sweep", 18.0f, 2.90f, 0.96f, 4.4f, 0.25f),
        Weapon(9, "虎头枪", "thrust", 14.0f, 2.85f, 0.73f, 3.5f, 0.25f),
        Weapon(10, "亮银枪", "thrust", 10.0f, 3.00f, 0.58f, 2.4f, 0.25f),
        Weapon(11, "丈八蛇矛", "thrust", 17.0f, 2.80f, 0.90f, 4.3f, 0.25f),
        Weapon(12, "红缨枪", "thrust", 11.0f, 2.90f, 0.62f, 2.7f, 0.25f),
        Weapon(13, "方天画戟", "sweep", 19.0f, 3.00f, 1.05f, 4.7f, 0.25f),
        Weapon(14, "月牙戟", "sweep", 15.0f, 2.80f, 0.81f, 3.8f, 0.25f),
        Weapon(15, "青铜长戈", "sweep", 13.0f, 2.70f, 0.70f, 3.2f, 0.25f),
        Weapon(16, "开山斧", "heavy", 20.0f, 2.15f, 1.00f, 4.8f, 0.25f),
        Weapon(17, "宣花斧", "heavy", 17.0f, 2.50f, 0.90f, 4.0f, 0.25f),
        Weapon(18, "双刃战斧", "heavy", 22.0f, 2.30f, 1.14f, 5.0f, 0.25f),
        Weapon(19, "擂鼓瓮金锤", "heavy", 23.0f, 1.95f, 1.12f, 5.2f, 0.25f),
        Weapon(20, "八棱锤", "heavy", 18.0f, 2.05f, 0.87f, 4.3f, 0.25f),
        Weapon(21, "狼牙棒", "heavy", 19.0f, 2.35f, 0.97f, 4.5f, 0.25f),
        Weapon(22, "齐眉棍", "sweep", 9.0f, 2.55f, 0.53f, 2.6f, 0.25f),
        Weapon(23, "盘龙棍", "sweep", 13.0f, 2.60f, 0.68f, 3.3f, 0.25f),
        Weapon(24, "三尖两刃刀", "thrust", 17.0f, 3.05f, 0.94f, 4.0f, 0.25f),
        Weapon(25, "双短剑", "dual", 10.0f, 1.80f, 0.43f, 2.1f, 0.25f),
        Weapon(26, "双铁戟", "dual", 15.0f, 2.10f, 0.69f, 3.4f, 0.25f),
        Weapon(27, "虎头双锏", "dual", 16.0f, 1.95f, 0.74f, 3.9f, 0.25f),
        Weapon(28, "刀盾", "sword", 10.0f, 2.00f, 0.65f, 2.5f, 0.15f),
        Weapon(29, "铁骨折扇", "sword", 8.0f, 1.75f, 0.40f, 1.8f, 0.25f),
    )

    val size: Int get() = ALL.size

    fun at(index: Int): Weapon = ALL[((index % ALL.size) + ALL.size) % ALL.size]

    /** 按武将自带兵器的名字/手感挑一件最接近的，作为默认装备 */
    fun defaultFor(weaponName: String, damage: Float, reach: Float): Int {
        val byName = ALL.firstOrNull { weaponName.contains(it.name.take(2)) }
        if (byName != null) return byName.id
        return ALL.minByOrNull { kotlin.math.abs(it.damage - damage) + kotlin.math.abs(it.reach - reach) }?.id ?: 0
    }
}
