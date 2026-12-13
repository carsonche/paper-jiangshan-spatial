package com.paperzhan.zjs.content

/**
 * 原版三兵编队（spawnArmy / updateArmy / counterMultiplier）的迁移版。
 *
 * 原版有 10 个兵种、每方 3 兵、兵打兵也打将、兵种之间有克制。这里保留这三条语义：
 *   · 双方各 3 兵，数值照抄 troops.json
 *   · 兵先互殴，对面兵清空后才集火武将
 *   · 克制按兵种索引循环，克制方 ×1.3
 *
 * 不依赖 PaperDuel 的内部字段，伤害通过两个 lambda 回灌，方便单测和替换。
 */
object Troops {

    data class Kind(
        val name: String,
        val hp: Float,
        val damage: Float,
        val period: Float,
        val kind: String,
    )

    /** 顺序即克制环：0→1→2→…→9→0 */
    val KINDS: List<Kind> = listOf(
        Kind("刀盾", 36f, 5f, 1.10f, "近战"),
        Kind("长枪", 30f, 6f, 1.15f, "近战"),
        Kind("弓箭", 22f, 5f, 1.45f, "远程"),
        Kind("连弩", 26f, 7f, 1.65f, "远程"),
        Kind("长刀", 28f, 6f, 0.90f, "近战"),
        Kind("重锤", 44f, 9f, 1.80f, "重甲"),
        Kind("藤甲", 42f, 4f, 1.10f, "重甲"),
        Kind("火铳", 24f, 9f, 1.95f, "远程"),
        Kind("符咒", 22f, 4f, 1.40f, "术法"),
        Kind("刺客", 20f, 7f, 0.80f, "游走"),
    )

    fun squad(chapter: Int, enemy: Boolean): List<Int> {
        val base = chapter * 3 + if (enemy) 3 else 0
        return (0 until 3).map { (base + it) % KINDS.size }
    }

    fun counter(attacker: Int, target: Int): Float {
        val a = ((attacker % KINDS.size) + KINDS.size) % KINDS.size
        val t = ((target % KINDS.size) + KINDS.size) % KINDS.size
        return if ((a - t + KINDS.size) % 3 == 1) 1.3f else 1.0f
    }
}

class ArmyField {

    /**
     * 一次出手的视觉记录。原版远程兵走 unitProjectile 生成实体，
     * 这里只记一条"从哪打到哪"，由 PaperSkillFx 画成飞行的纸条。
     */
    class Shot(val fromX: Float, val toX: Float, val ranged: Boolean)

    val shots = ArrayDeque<Shot>()

    /** 武将站位：兵清空后要朝这个位置放箭，所以让场景把真实 x 写进来 */
    var lordXPlayer = -0.20f
    var lordXEnemy = 0.20f

    class Soldier(val idx: Int, val x: Float) {
        val kind get() = Troops.KINDS[idx]
        var hp = kind.hp
        var cd = 0.4f
        val alive get() = hp > 0f
        val ratio get() = (hp / kind.hp).coerceIn(0f, 1f)
    }

    var player: List<Soldier> = emptyList()
        private set
    var enemy: List<Soldier> = emptyList()
        private set

    /** 供 HUD 显示：存活数 / 总战力比 */
    val playerAlive: Int get() = player.count { it.alive }
    val enemyAlive: Int get() = enemy.count { it.alive }
    /** 已阵亡的敌兵数：章节目标"击败 3 名敌兵"用它判定 */
    val enemyDead: Int get() = enemy.count { !it.alive }
    val playerDead: Int get() = player.count { !it.alive }
    val playerPower: Float get() = if (player.isEmpty()) 0f else player.sumOf { it.ratio.toDouble() }.toFloat() / player.size
    val enemyPower: Float get() = if (enemy.isEmpty()) 0f else enemy.sumOf { it.ratio.toDouble() }.toFloat() / enemy.size

    fun reset(chapter: Int) {
        player = Troops.squad(chapter, false).mapIndexed { i, idx -> Soldier(idx, -0.10f + i * 0.05f) }
        enemy = Troops.squad(chapter, true).mapIndexed { i, idx -> Soldier(idx, 0.10f - i * 0.05f) }
    }

    fun clear() {
        player = emptyList()
        enemy = emptyList()
    }

    /**
     * @param hitEnemy  打敌将（对面兵清空后）
     * @param hitPlayer 打玩家（对面兵清空后）
     */
    fun tick(dt: Float, hitEnemy: (Float) -> Unit, hitPlayer: (Float) -> Unit) {
        if (player.isEmpty() && enemy.isEmpty()) return
        step(dt, player, enemy, hitEnemy, true)
        step(dt, enemy, player, hitPlayer, false)
    }

    private fun step(
        dt: Float,
        side: List<Soldier>,
        other: List<Soldier>,
        hitLord: (Float) -> Unit,
        playerSide: Boolean,
    ) {
        val foes = other.filter { it.alive }
        for (u in side) {
            if (!u.alive) continue
            u.cd -= dt
            if (u.cd > 0f) continue
            val empty = foes.isEmpty()
            // 对面兵清空后，兵改打武将：伤害按 0.15 折算、出手间隔拉长到 2.2 倍，
            // 否则三兵加起来每秒 5 点以上，90 秒单局里武将会被兵磨死
            u.cd = if (empty) u.kind.period * 2.2f else u.kind.period
            val ranged = u.kind.kind == "远程" || u.kind.kind == "术法"
            if (empty) {
                if (ranged) shots.add(Shot(u.x, if (playerSide) lordXEnemy else lordXPlayer, true))
                hitLord(u.kind.damage * 0.15f)
            } else {
                val target = foes.minByOrNull { kotlin.math.abs(it.x - u.x) } ?: foes.first()
                if (ranged) shots.add(Shot(u.x, target.x, true))
                val dmg = u.kind.damage * Troops.counter(u.idx, target.idx)
                target.hp = (target.hp - dmg).coerceAtLeast(0f)
            }
        }
    }
}