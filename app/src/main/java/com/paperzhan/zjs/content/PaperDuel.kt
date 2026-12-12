package com.paperzhan.zjs.content

import kotlin.math.max
import kotlin.random.Random

/**
 * 《纸点江山》1v1 纸将对决逻辑层 —— 逐条对齐网页版 `src/main.js`。
 *
 * 对齐依据：
 *  · 角色数值      main.js:26-34       六将 damage / reach / period / guardFactor
 *  · 伤害结算      main.js:494-512     dealDamage：闪避归零、格挡 ×guardFactor、精准格挡归零并反震
 *  · 连击窗口      main.js:473/504     elapsed-lastHit < 3 才累加，> 3 清零
 *  · 攻击冷却      main.js:355         cooldown = 兵器 period
 *  · 闪避          main.js:357         duration 0.32、dodgeCd 1.2
 *  · 绝技冷却      game.params.json    specialCooldown = 8
 *  · 单局/胜负     game.params.json 90 + main.js:246   时间到比血量百分比
 *  · 破纸          main.js:147/351     墙 32 血、每刀 18、brokenCount++
 *  · 敌将三档      main.js:53-55       hp / damage / defend / dodge / interval / windup
 *
 * 未移植：三兵、建筑群与屋顶跳、20 种绝招差异、30 把兵器换装、6 张地图与剧情章节。
 */
class PaperDuel(
    heroIndex: Int = 0,
    tier: Int = 1,
    val rules: Rules = Rules.VR_HAND,
    private val rng: Random = Random.Default,
) {

    data class Hero(
        val name: String,
        val weapon: String,
        val damage: Float,
        val reach: Float,
        val period: Float,
        val guardFactor: Float,
    )

    data class Tier(
        val label: String,
        val hp: Float,
        val damage: Float,
        val defend: Float,
        val dodge: Float,
        val interval: Float,
        val windup: Float,
    )

    enum class Phase { FIGHT, WIN, LOSE }

    private val playerHero = HEROES[heroIndex.coerceIn(0, HEROES.lastIndex)]
    private val enemyHero = HEROES[(heroIndex + 2 + rng.nextInt(HEROES.size - 1)) % HEROES.size]
    private val brain = if (rules.tieredEnemy) TIERS[tier.coerceIn(0, TIERS.lastIndex)] else TIER_SINGLE

    val playerName: String get() = playerHero.name
    val enemyName: String get() = enemyHero.name
    val playerWeapon: String get() = playerHero.weapon
    val tierLabel: String get() = brain.label

    /** 伤害：原版按兵器浮动；VR 手感用固定值 */
    private val baseDamage: Float get() = if (rules.weaponDamage) playerHero.damage else rules.flatDamage
    /** 格挡系数：原版各将 .25；VR 手感统一 .18 */
    private val guardMul: Float get() = if (rules.useHeroGuardFactor) playerHero.guardFactor else rules.guardFactorFixed

    val playerMax = MAX_HP
    val enemyMax: Float = brain.hp
    var playerHp = MAX_HP; private set
    var enemyHp = brain.hp; private set
    var timeLeft = rules.roundSeconds; private set
    var round = 1; private set
    var phase = Phase.FIGHT; private set
    var combo = 0; private set
    var maxCombo = 0; private set
    var brokenCount = 0; private set

    /** 自己那面纸墙：32 血、每刀 18，打穿记一次破纸 */
    var playerWallHp = WALL_HP; private set
    var enemyWallHp = WALL_HP; private set
    val playerWallBroken: Boolean get() = playerWallHp <= 0f
    val enemyWallBroken: Boolean get() = enemyWallHp <= 0f

    var perfectFlash = 0f; private set

    // 表现层动画量（0~1，自己衰减）
    var playerLunge = 0f; private set
    var enemyLunge = 0f; private set
    var playerFlash = 0f; private set
    var enemyFlash = 0f; private set
    var playerShake = 0f; private set
    var enemyShake = 0f; private set
    var guardGlow = 0f; private set
    var slashFx = 0f; private set

    val log = ArrayDeque<String>()

    // ---- 内部计时 ----
    private var guardActive = false
    private var guardTime = 0f
    private var guardUntil = 0f
    private var attackCd = 0f
    private var dodgeTimer = 0f
    private var dodgeCd = 0f
    private var specialCd = 0f
    private var comboLastHit = -99f
    private var elapsed = 0f
    private var parry = 0f
    private var enemyCd: Float = brain.interval
    private var enemyWindup = 0f

    val dodgeReady: Boolean get() = dodgeCd <= 0f
    val dodgeCdLeft: Int get() = kotlin.math.ceil(dodgeCd.coerceAtLeast(0f)).toInt()
    val specialReady: Boolean get() = specialCd <= 0f
    val specialCdLeft: Int get() = kotlin.math.ceil(specialCd.coerceAtLeast(0f)).toInt()

    val stanceName: String
        get() = when {
            dodgeTimer > 0f -> "闪身"
            guardActive && guardTime < PERFECT_GUARD -> "精准格挡"
            guardActive -> "格挡"
            else -> "架势"
        }

    // ------------------------------------------------------------------
    fun tick(dt: Float) {
        decay(dt)
        elapsed += dt

        if (guardActive) {
            guardTime += dt
            guardGlow = 0.55f
            if (elapsed >= guardUntil) guardActive = false   // 点击式格挡：0.9 秒自动收
        } else {
            guardTime = 0f
            guardGlow = (guardGlow - dt * 2.2f).coerceAtLeast(0f)
        }
        dodgeTimer = (dodgeTimer - dt).coerceAtLeast(0f)
        dodgeCd = (dodgeCd - dt).coerceAtLeast(0f)
        attackCd = (attackCd - dt).coerceAtLeast(0f)
        specialCd = (specialCd - dt).coerceAtLeast(0f)
        parry = (parry - dt).coerceAtLeast(0f)

        if (elapsed - comboLastHit > rules.comboWindow && combo > 0) combo = 0

        if (phase != Phase.FIGHT) return

        timeLeft -= dt
        if (timeLeft <= 0f) {
            timeLeft = 0f
            val p = playerHp / playerMax
            val e = enemyHp / enemyMax
            phase = if (p >= e) Phase.WIN else Phase.LOSE
            say(if (phase == Phase.WIN) "时辰到 · 血量占优" else "时辰到 · 血量落后")
            return
        }

        if (enemyWindup > 0f) {
            enemyWindup -= dt
            if (enemyWindup <= 0f) resolveEnemyStrike()
        } else {
            enemyCd -= dt
            if (enemyCd <= 0f) {
                enemyWindup = brain.windup
                say("$enemyName 蓄势 · ${enemyHero.weapon}")
            }
        }
    }

    // ------------------------------------------------------------------
    fun attack() {
        if (phase != Phase.FIGHT || attackCd > 0f || guardActive || dodgeTimer > 0f) return
        attackCd = playerHero.period
        playerLunge = 1f
        slashFx = 1f
        hitWall(forEnemy = true)

        // 敌将的闪避 / 格挡概率（原版 brain.dodge / brain.defend）
        if (rng.nextFloat() < brain.dodge) {
            say("$enemyName 侧身让过")
            return
        }
        val guarded = rng.nextFloat() < brain.defend
        var dmg = baseDamage
        if (parry > 0f) {
            dmg *= 1.5f      // 精准格挡后的反击加成
            parry = 0f
            say("反击加成 ×1.5")
        }
        if (guarded) dmg *= guardMul
        applyDamageToEnemy(dmg, guarded)
    }

    /** 点击即格挡 0.9 秒；在起手 0.23 秒内挨打 = 精准格挡 */
    fun guard() {
        if (phase != Phase.FIGHT || dodgeTimer > 0f) return
        guardActive = true
        guardTime = 0f
        guardUntil = elapsed + 0.9f
    }

    fun dodge() {
        if (phase != Phase.FIGHT || dodgeCd > 0f) return
        guardActive = false
        dodgeTimer = DODGE_DURATION
        dodgeCd = DODGE_COOLDOWN
    }

    fun special() {
        if (phase != Phase.FIGHT || specialCd > 0f) return
        specialCd = rules.specialCooldown
        playerLunge = 1f
        slashFx = 1f
        say("绝技 · ${playerHero.weapon}三段斩")
        repeat(3) {
            hitWall(forEnemy = true)
            if (rng.nextFloat() >= brain.dodge) applyDamageToEnemy(baseDamage * 0.9f, false)
        }
    }

    fun restart() {
        round++
        playerHp = MAX_HP; enemyHp = enemyMax
        playerWallHp = WALL_HP; enemyWallHp = WALL_HP
        timeLeft = rules.roundSeconds
        phase = Phase.FIGHT
        combo = 0; maxCombo = 0; brokenCount = 0
        attackCd = 0f; specialCd = 0f; dodgeCd = 0f; dodgeTimer = 0f
        enemyCd = brain.interval; enemyWindup = 0f
        guardActive = false; guardTime = 0f; guardUntil = 0f; parry = 0f
        comboLastHit = -99f; elapsed = 0f
        say("第 $round 阵 · $playerName 对 $enemyName")
    }

    // ------------------------------------------------------------------
    private fun hitWall(forEnemy: Boolean) {
        if (forEnemy) {
            if (enemyWallHp <= 0f) return
            enemyWallHp = max(0f, enemyWallHp - WALL_HIT)
            if (enemyWallHp <= 0f) {
                brokenCount++
                say("纸墙折散 ×$brokenCount")
            }
        } else {
            if (playerWallHp <= 0f) return
            playerWallHp = max(0f, playerWallHp - WALL_HIT)
            if (playerWallHp <= 0f) {
                brokenCount++
                say("我方纸墙折散 ×$brokenCount")
            }
        }
    }

    private fun resolveEnemyStrike() {
        enemyLunge = 1f
        hitWall(forEnemy = false)

        if (dodgeTimer > 0f) {
            say("闪身 · 空刀")
            enemyCd = brain.interval + 0.2f
            return
        }

        var dmg = enemyHero.damage * brain.damage

        if (guardActive) {
            if (rules.perfectGuard && guardTime < PERFECT_GUARD) {
                dmg = 0f                     // 原版：guardTime < .23 → 0 伤害
                perfectFlash = 1f
                parry = 3f                   // 反击窗口 3 秒
                enemyCd = brain.interval + 0.3f
                enemyWindup = 0f
                say("精准格挡 · 反击就绪")
            } else {
                dmg *= guardMul
                playerShake = 0.4f
                say("纸盾卸力 · 吃 ${(guardMul * 100).toInt()}%")
            }
        } else {
            playerFlash = 1f
            playerShake = 1f
            combo = 0
            say("中刀 · -${dmg.toInt()}")
        }

        playerHp = max(0f, playerHp - dmg)
        if (playerHp <= 0f) {
            phase = Phase.LOSE
            say("纸将破 · 本阵失利")
            return
        }
        enemyCd = brain.interval + rng.nextFloat() * 0.4f
    }

    private fun applyDamageToEnemy(dmg: Float, guarded: Boolean) {
        enemyHp = max(0f, enemyHp - dmg)
        enemyFlash = 1f
        enemyShake = if (guarded) 0.2f else 0.8f
        combo = if (elapsed - comboLastHit < rules.comboWindow) combo + 1 else 1
        maxCombo = max(maxCombo, combo)
        comboLastHit = elapsed
        if (enemyHp <= 0f && phase == Phase.FIGHT) {
            phase = Phase.WIN
            say("破纸 · $enemyName 退场")
        }
    }

    private fun decay(dt: Float) {
        playerLunge = (playerLunge - dt * 3.4f).coerceAtLeast(0f)
        enemyLunge = (enemyLunge - dt * 3.4f).coerceAtLeast(0f)
        playerFlash = (playerFlash - dt * 2.6f).coerceAtLeast(0f)
        enemyFlash = (enemyFlash - dt * 2.6f).coerceAtLeast(0f)
        playerShake = (playerShake - dt * 3.0f).coerceAtLeast(0f)
        enemyShake = (enemyShake - dt * 3.0f).coerceAtLeast(0f)
        slashFx = (slashFx - dt * 5.0f).coerceAtLeast(0f)
        perfectFlash = (perfectFlash - dt * 1.8f).coerceAtLeast(0f)
    }

    private fun say(text: String) {
        log.addFirst(text)
        while (log.size > 3) log.removeLast()
    }

    /**
     * 规则开关。两套预设：
     *  · VR_HAND    —— 上一版手感（固定 6 伤害 / 格挡 .18 / 无精准格挡 / 1.15s 连击 / 单档敌将），
     *                  只保留你认可的 90 秒单局与 8 秒绝技冷却。
     *  · WEB_FAITHFUL —— 完全照抄网页版 main.js。
     */
    data class Rules(
        val roundSeconds: Float = 90f,
        val specialCooldown: Float = 8f,
        val weaponDamage: Boolean = false,
        val flatDamage: Float = 6f,
        val useHeroGuardFactor: Boolean = false,
        val guardFactorFixed: Float = 0.18f,
        val perfectGuard: Boolean = false,
        val comboWindow: Float = 1.15f,
        val tieredEnemy: Boolean = false,
    ) {
        companion object {
            val VR_HAND = Rules()
            val WEB_FAITHFUL = Rules(
                weaponDamage = true,
                useHeroGuardFactor = true,
                perfectGuard = true,
                comboWindow = 3f,
                tieredEnemy = true,
            )
        }
    }

    companion object {
        const val MAX_HP = 100f
        const val ROUND_SECONDS = 90f
        const val COMBO_WINDOW = 3f
        const val PERFECT_GUARD = 0.23f
        const val DODGE_DURATION = 0.32f
        const val DODGE_COOLDOWN = 1.2f
        const val SPECIAL_COOLDOWN = 8f
        const val WALL_HP = 32f
        const val WALL_HIT = 18f

        val HEROES = listOf(
            Hero("关羽", "青龙偃月刀", 12f, 2.6f, 0.68f, 0.25f),
            Hero("赵云", "龙胆亮银枪", 9f, 2.8f, 0.52f, 0.25f),
            Hero("张飞", "丈八蛇矛", 15f, 2.2f, 0.80f, 0.25f),
            Hero("吕布", "方天画戟", 17f, 2.9f, 0.94f, 0.25f),
            Hero("岳飞", "沥泉神枪", 11f, 2.5f, 0.64f, 0.25f),
        )

        /** 原版 COMBAT_LEVELS：切磋 / 劲敌 / 名将 */
        /** 单档敌将：上一版手感用的那一档 */
        val TIER_SINGLE = Tier("对练", 100f, 1.00f, 0.35f, 0.30f, 0.60f, 0.85f)

        val TIERS = listOf(
            Tier("切磋", 100f, 0.82f, 0.30f, 0.20f, 0.72f, 0.90f),
            Tier("劲敌", 110f, 1.00f, 0.55f, 0.38f, 0.42f, 0.78f),
            Tier("名将", 125f, 1.10f, 0.72f, 0.48f, 0.28f, 0.68f),
        )
    }
}
