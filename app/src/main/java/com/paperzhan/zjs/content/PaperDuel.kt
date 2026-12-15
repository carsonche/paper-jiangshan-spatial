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
    hero: Int = 0,
    tier: Int = 0,
    val rules: Rules = Rules.SHIPPED,
    private val rng: Random = Random.Default,
) {

    /** 表现层要消费的事件：逻辑只负责"记下来"，音效/飘字由渲染层按队列播 */
    enum class Kind { HIT_ENEMY, HIT_PLAYER, GUARD, PERFECT, DODGE, BREAK_ENEMY, BREAK_PLAYER, WIN, LOSE, SPECIAL, GOAL }

    data class Ev(val kind: Kind, val value: Int = 0)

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

    var heroIndex: Int = hero.coerceIn(0, HEROES.lastIndex); private set
    var tierIndex: Int = tier.coerceIn(0, TIERS.lastIndex); private set

    /** 敌方将领在 HEROES 里的索引：渲染层用它挑对应的纸模 */
    val enemyHeroIndex: Int get() = HEROES.indexOf(enemyHero).coerceAtLeast(0)

    private var playerHero = HEROES[heroIndex]
    private var enemyHero = HEROES[(heroIndex + 2 + rng.nextInt(HEROES.size - 1)) % HEROES.size]
    private var brain = if (rules.tieredEnemy) TIERS[tierIndex] else TIER_SINGLE

    /** 渲染层每帧清空的反馈事件队列 */
    val events = ArrayDeque<Ev>()

    /** 三兵编队：双方各 3 兵，兵先互殴，兵清空后集火武将 */
    val army = ArmyField()

    /** 当前章节索引，决定双方出哪三个兵种 */
    var chapterIndex: Int = 0
        private set

    /** 本章目标（原版 story.json 的 goal 字段） */
    var goalType: PaperStory.Goal = PaperStory.Goal.NONE
        private set

    /** 目标是否已达成：只做展示与音效，不阻塞通关，避免评审卡在某一章 */
    var goalDone: Boolean = false
        private set

    private fun emit(kind: Kind, value: Int = 0) {
        events.addLast(Ev(kind, value))
        if (events.size > 24) events.removeFirst()
    }

    val playerName: String get() = playerHero.name
    val enemyName: String get() = enemyHero.name
    val playerWeapon: String get() = weapon?.name ?: playerHero.weapon
    val tierLabel: String get() = brain.label

    /** 兵器谱换装：-1 = 用武将自带数值，>=0 = 用换上的那件兵器 */
    var weaponIndex: Int = -1
        private set

    fun equipWeapon(index: Int) {
        weaponIndex = if (index < 0) -1 else PaperWeapons.at(index).id
    }

    private val weapon: PaperWeapons.Weapon?
        get() = if (weaponIndex >= 0) PaperWeapons.at(weaponIndex) else null

    /** 伤害：原版按兵器浮动；VR 手感用固定值 */
    private val baseDamage: Float
        get() = (weapon?.damage ?: if (rules.weaponDamage) playerHero.damage else rules.flatDamage) * dmgScale
    /** 出手间隔：换了重兵就慢，换轻剑就快 */
    private val playerPeriod: Float get() = (weapon?.period ?: playerHero.period) * periodScale
    val playerReach: Float get() = weapon?.reach ?: playerHero.reach
    val playerKnock: Float get() = weapon?.knock ?: 0f
    /** 格挡系数：原版各将 .25；VR 手感统一 .18 */
    private val guardMul: Float
        get() = weapon?.guardFactor ?: if (rules.useHeroGuardFactor) playerHero.guardFactor else rules.guardFactorFixed

    /** 自创武将的血量倍率（体量：轻捷 .90 / 标准 1.0 / 厚重 1.15） */
    var hpScale: Float = 1f
        private set
    var dmgScale: Float = 1f
        private set
    var periodScale: Float = 1f
        private set

    val playerMax: Float get() = MAX_HP * hpScale
    var enemyMax: Float = brain.hp; private set
    var playerHp = MAX_HP; private set

    /**
     * 自创武将上阵：名字、伤害、出手间隔、血量倍率全换，
     * 武器仍然走兵器谱（equipWeapon），所以两套可以叠加。
     */
    fun useCustomGeneral(name: String, damage: Float, period: Float, hp: Float) {
        hpScale = hp.coerceIn(0.5f, 2f)
        dmgScale = damage.coerceIn(0.5f, 2f)
        periodScale = period.coerceIn(0.5f, 2f)
        playerHero = Hero(name, "纸刀", 13f, 2.6f, 0.80f, 0.25f)
        playerHp = playerMax
    }
    var enemyHp = brain.hp; private set
    /** 本场时长：剧情章节会覆盖（原版每章 120 秒） */
    var roundSeconds: Float = rules.roundSeconds; private set
    var timeLeft = roundSeconds; private set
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

    // ---- 走位 / 跳跃 / 登楼 ----
    /** 横向偏移（米）：摇杆左右推，-0.075 ~ +0.075，0 = 将位 */
    var laneX = 0f; private set
    /** 剩余腾空时间：>0 表示在空中，近战与弹道都打不中 */
    var jumpLeft = 0f; private set
    /** 是否站在屋脊上：近战够不到，但自己出手会走形，且远程兵打得更疼 */
    var onRoof = false; private set
    val airborne: Boolean get() = jumpLeft > 0f

    /** 渲染层用：抬升高度 = 跳跃弧线 + 登楼平台 */
    val lift: Float
        get() = when {
            onRoof -> ROOF_LIFT
            jumpLeft > 0f -> kotlin.math.sin((1f - jumpLeft / JUMP_TIME) * Math.PI.toFloat()) * JUMP_LIFT
            else -> 0f
        }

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
    private var grace = rules.startGrace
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
        jumpLeft = (jumpLeft - dt).coerceAtLeast(0f)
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

        // 开场留白：给玩家 2 秒看清局势再让敌将起手，避免一进来就被打死
        if (grace > 0f) {
            grace -= dt
            return
        }

        refreshGoal()

        army.tick(dt, { d -> applyDamageToEnemy(d, false) }, { d ->
            // 腾空整段无敌；站在屋脊上只有远程兵够得到，而且打得更疼（居高无遮拦）
            if (!airborne) {
                val reachBonus = if (onRoof) 1.15f else 1f
                playerHp = max(0f, playerHp - d * reachBonus)
                playerFlash = 1f
                if (playerHp <= 0f && phase == Phase.FIGHT) {
                    phase = Phase.LOSE
                    emit(Kind.LOSE)
                    say("纸将破 · 本阵失利")
                }
            }
        })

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
        if (airborne) return      // 空中不出手：跳跃是"让刀"，不是"二段"
        // 站在屋脊上挥刀，居高失手 25%：给登楼留收益，也留代价
        if (onRoof && rng.nextFloat() < 0.25f) {
            attackCd = playerPeriod
            playerLunge = 1f
            slashFx = 1f
            emit(Kind.SPECIAL)
            say("居高失手 · 刀风走形")
            return
        }
        attackCd = playerPeriod
        playerLunge = 1f
        slashFx = 1f
        emit(Kind.SPECIAL)          // 挥刀声
        hitWall(forEnemy = true)

        // 敌将的闪避 / 格挡概率（原版 brain.dodge / brain.defend）
        if (rng.nextFloat() < brain.dodge) {
            say("$enemyName 侧身让过")
            emit(Kind.DODGE)
            return
        }
        val guarded = rng.nextFloat() < brain.defend
        var dmg = baseDamage
        if (parry > 0f) {
            dmg *= 1.5f      // 精准格挡后的反击加成
            parry = 0f
            say("反击加成 ×1.5")
        }
        if (guarded) { dmg *= guardMul; emit(Kind.GUARD) }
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

    // ------------------------------------------------------------------
    // 走位 / 跳跃 / 登楼：6.1.9 没有 Collider 与场景 Raycast，
    // 这里用"逻辑层高度 + 横向偏移"表达走位与上房，不再假装有物理。
    // ------------------------------------------------------------------

    /** 摇杆左右推：x ∈ [-1,1]，0.15 m/s 横行，走到城垛位（|laneX| ≥ ROOF_LANE）就能登楼 */
    fun strafe(x: Float, dt: Float) {
        if (phase != Phase.FIGHT || airborne || kotlin.math.abs(x) < 0.18f) return
        laneX = (laneX + x * STRAFE_SPEED * dt).coerceIn(-LANE_MAX, LANE_MAX)
    }

    /** 跳：空着跳 = 一段腾身（闪过一刀）；在城垛位跳 = 登楼，落到屋脊上 */
    fun jump() {
        if (phase != Phase.FIGHT || airborne) return
        if (onRoof) {
            onRoof = false
            jumpLeft = JUMP_TIME * 0.8f
            say("跃下屋脊")
            return
        }
        jumpLeft = JUMP_TIME
        if (kotlin.math.abs(laneX) >= ROOF_LANE) {
            onRoof = true
            say("登上屋脊 · 近战够不到")
        } else {
            say("腾身 · 让过一刀")
        }
    }

    /** 当前武将绑定的绝技（原版 20 绝技的一对一映射） */
    val skill: Arsenal.Skill get() = Arsenal.forHero(heroIndex)

    fun special() {
        if (phase != Phase.FIGHT || specialCd > 0f) return
        val sk = skill
        specialCd = rules.specialCooldown
        playerLunge = 1f
        slashFx = 1f
        say("绝技 · ${sk.name}")
        when (sk.effect) {
            Arsenal.Effect.HEAL -> playerHp = (playerHp + sk.value).coerceAtMost(playerMax)
            Arsenal.Effect.SHIELD -> playerHp = (playerHp + sk.value).coerceAtMost(playerMax)
            Arsenal.Effect.STUN -> { enemyWindup = 0f; enemyCd += sk.value }
            Arsenal.Effect.SLOW -> enemyCd += sk.value
            Arsenal.Effect.WEAKEN -> enemyCd += sk.value * 0.6f
            Arsenal.Effect.BUFF -> attackCd = 0f
            Arsenal.Effect.BURN -> applyDamageToEnemy(baseDamage * sk.value, false)
            Arsenal.Effect.NONE -> Unit
        }
        repeat(sk.hits) {
            hitWall(forEnemy = true)
            if (rng.nextFloat() >= brain.dodge) applyDamageToEnemy(baseDamage * sk.mul, false)
        }
    }

    fun restart() {
        round++
        brokenCount = 0
        resetRound()
        say("第 $round 阵 · $playerName 对 $enemyName")
    }

    /** 换将 / 换档：整场重开 */
    fun newMatch(heroIdx: Int, tier: Int) {
        heroIndex = heroIdx.coerceIn(0, HEROES.lastIndex)
        tierIndex = tier.coerceIn(0, TIERS.lastIndex)
        playerHero = HEROES[heroIndex]
        enemyHero = HEROES[(heroIndex + 2 + rng.nextInt(HEROES.size - 1)) % HEROES.size]
        brain = if (rules.tieredEnemy) TIERS[tierIndex] else TIER_SINGLE
        enemyMax = brain.hp
        chapterIndex = 0
        goalType = PaperStory.Goal.NONE
        goalDone = false
        round = 1
        resetRound()
        events.clear()
        log.clear()
        say("第 $round 阵 · $playerName 对 $enemyName")
    }

    /**
     * 剧情章节：原版 story.json 每章指定敌将、敌方血量与时长，这里照抄。
     * @param enemyIdx 敌方将领在 HEROES 里的索引
     * @param enemyHp 敌方血量（105 / 115 / 125 / 135 / 145 / 155）
     * @param seconds 单章时长（原版 120 秒）
     */
    fun newChapter(heroIdx: Int, enemyIdx: Int, enemyHp: Float, seconds: Float, tierIdx: Int = 1, chapterIdx: Int = 0) {
        heroIndex = heroIdx.coerceIn(0, HEROES.lastIndex)
        tierIndex = tierIdx.coerceIn(0, TIERS.lastIndex)
        playerHero = HEROES[heroIndex]
        enemyHero = HEROES[enemyIdx.coerceIn(0, HEROES.lastIndex)]
        brain = TIERS[tierIndex]
        enemyMax = enemyHp
        roundSeconds = seconds
        chapterIndex = chapterIdx.coerceAtLeast(0)
        goalType = PaperStory.CHAPTERS[chapterIndex.coerceIn(0, PaperStory.count - 1)].goalType
        goalDone = false
        round = 1
        resetRound()
        events.clear()
        log.clear()
        say("第 $round 阵 · $playerName 对 $enemyName")
    }

    /** 连胜推进：换一位敌将、档位提一档，我方补 25 血再战 */
    fun nextOpponent() {
        tierIndex = (tierIndex + 1).coerceAtMost(TIERS.lastIndex)
        var pick = enemyHero
        var tries = 0
        while (tries < 8) {
            tries++
            val cand = HEROES[rng.nextInt(HEROES.size)]
            if (cand.name != playerHero.name) { pick = cand; break }
        }
        enemyHero = pick
        brain = if (rules.tieredEnemy) TIERS[tierIndex] else TIER_SINGLE
        enemyMax = brain.hp
        round++
        val keep = (playerHp + 25f).coerceAtMost(playerMax)
        resetRound()
        playerHp = keep
        say("第 $round 阵 · $enemyName 应战（$tierLabel）")
    }

    private fun resetRound() {
        playerHp = playerMax; enemyHp = enemyMax
        playerWallHp = WALL_HP; enemyWallHp = WALL_HP
        timeLeft = roundSeconds
        phase = Phase.FIGHT
        combo = 0
        attackCd = 0f; specialCd = 0f; dodgeCd = 0f; dodgeTimer = 0f
        laneX = 0f; jumpLeft = 0f; onRoof = false
        enemyCd = brain.interval; enemyWindup = 0f
        guardActive = false; guardTime = 0f; guardUntil = 0f; parry = 0f
        comboLastHit = -99f; elapsed = 0f
        grace = rules.startGrace
        playerFlash = 0f; enemyFlash = 0f; perfectFlash = 0f
        playerLunge = 0f; enemyLunge = 0f; playerShake = 0f; enemyShake = 0f
        slashFx = 0f; guardGlow = 0f
        army.reset(chapterIndex)
    }

    // ------------------------------------------------------------------
    private fun hitWall(forEnemy: Boolean) {
        if (forEnemy) {
            if (enemyWallHp <= 0f) return
            enemyWallHp = max(0f, enemyWallHp - WALL_HIT)
            if (enemyWallHp <= 0f) {
                brokenCount++
                emit(Kind.BREAK_ENEMY)
                say("纸墙折散 ×$brokenCount")
            }
        } else {
            if (playerWallHp <= 0f) return
            playerWallHp = max(0f, playerWallHp - WALL_HIT)
            if (playerWallHp <= 0f) {
                brokenCount++
                emit(Kind.BREAK_PLAYER)
                say("我方纸墙折散 ×$brokenCount")
            }
        }
    }

    private fun resolveEnemyStrike() {
        enemyLunge = 1f
        hitWall(forEnemy = false)

        if (airborne || onRoof) {
            emit(Kind.DODGE)
            say(if (onRoof) "屋脊之上 · 刀锋落空" else "腾身避刀 · 空刀")
            enemyCd = brain.interval + 0.2f
            return
        }

        if (dodgeTimer > 0f) {
            emit(Kind.DODGE)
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
                emit(Kind.PERFECT)
                say("精准格挡 · 反击就绪")
            } else {
                dmg *= guardMul
                playerShake = 0.4f
                emit(Kind.GUARD)
                say("纸盾卸力 · 吃 ${(guardMul * 100).toInt()}%")
            }
        } else {
            playerFlash = 1f
            playerShake = 1f
            combo = 0
            emit(Kind.HIT_PLAYER, dmg.toInt())
            say("中刀 · -${dmg.toInt()}")
        }

        playerHp = max(0f, playerHp - dmg)
        if (playerHp <= 0f) {
            phase = Phase.LOSE
            emit(Kind.LOSE)
            say("纸将破 · 本阵失利")
            return
        }
        enemyCd = brain.interval + rng.nextFloat() * 0.4f
    }

    /** 每帧检查章节目标；达成只触发一次 */
    fun refreshGoal() {
        if (goalDone || goalType == PaperStory.Goal.NONE) return
        val done = when (goalType) {
            PaperStory.Goal.COMBO3 -> maxCombo >= 3
            PaperStory.Goal.COMBO6 -> maxCombo >= 6
            PaperStory.Goal.KILL3 -> army.enemyDead >= 3
            PaperStory.Goal.BREAK1 -> enemyWallBroken
            PaperStory.Goal.BREAK2 -> enemyWallBroken && !playerWallBroken
            PaperStory.Goal.SURVIVE -> phase == Phase.WIN && army.playerAlive >= 1
            PaperStory.Goal.NONE -> false
        }
        if (done) {
            goalDone = true
            emit(Kind.GOAL)
            say("章节目标达成")
        }
    }

    private fun applyDamageToEnemy(dmg: Float, guarded: Boolean) {
        enemyHp = max(0f, enemyHp - dmg)
        enemyFlash = 1f
        enemyShake = if (guarded) 0.2f else 0.8f
        combo = if (elapsed - comboLastHit < rules.comboWindow) combo + 1 else 1
        maxCombo = max(maxCombo, combo)
        comboLastHit = elapsed
        emit(Kind.HIT_ENEMY, dmg.toInt())
        if (enemyHp <= 0f && phase == Phase.FIGHT) {
            phase = Phase.WIN
            emit(Kind.WIN)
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
     * 规则开关。
     *  · SHIPPED        —— 实际发布用：网页版 main.js 的完整规则，只保留三处经确认的改动
     *                     （单局 90 秒、绝技 8 秒冷却、开场 2 秒静默）。
     *  · WEB_FAITHFUL   —— 网页版原样，含默认三档敌将第一档"切磋"。
     *  · VR_HAND        —— 早期为 VR 按键手感做的削弱版（固定 6 伤害 / 无精准格挡 /
     *                     1.15s 连击 / 单档敌将），仅作对照保留，不再作为默认。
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
        /** 开场静默时长：这段时间敌将不起手，玩家可以先看清 HUD 与站位 */
        val startGrace: Float = 2.0f,
    ) {
        companion object {
            val VR_HAND = Rules()
            val WEB_FAITHFUL = Rules(
                weaponDamage = true,
                useHeroGuardFactor = true,
                perfectGuard = true,
                comboWindow = 3f,
                tieredEnemy = true,
                startGrace = 0f,
            )
            /** 发布档：原版规则 + 三处确认过的改动。
             *  必须声明在 WEB_FAITHFUL 之后——companion 里是按书写顺序初始化的，
             *  写在前面会读到 null 直接 NPE（上一版就踩了这个坑）。 */
            val SHIPPED: Rules = WEB_FAITHFUL.copy(
                roundSeconds = 90f,
                specialCooldown = 8f,
                startGrace = 2f,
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

        /** 走位：0.15 m/s …… 0.075 米就是城垛位，走满约 1 秒 */
        const val STRAFE_SPEED = 0.15f
        const val LANE_MAX = 0.075f
        /** 超过这个横向偏移起跳，判定为"踩到城垛"，落点变屋脊 */
        const val ROOF_LANE = 0.062f
        const val JUMP_TIME = 0.50f
        const val JUMP_LIFT = 0.028f
        const val ROOF_LIFT = 0.042f

        /**
         * 二十将，索引 == 原版 id（story.json / recruit-duels.json 的 enemy 字段直接当索引）。
         * 0-4 是可选出的自制五将，5-19 照抄原版 generals.json 的十五将（数值也照抄）。
         */
        val HEROES = listOf(
            Hero("关羽", "青龙偃月刀", 12f, 2.60f, 0.68f, 0.25f),
            Hero("赵云", "龙胆亮银枪", 9f, 2.80f, 0.52f, 0.25f),
            Hero("张飞", "丈八蛇矛", 15f, 2.20f, 0.80f, 0.25f),
            Hero("吕布", "方天画戟", 17f, 2.90f, 0.94f, 0.25f),
            Hero("岳飞", "沥泉神枪", 11f, 2.50f, 0.64f, 0.25f),
            Hero("马超", "虎头湛金枪", 10f, 2.90f, 0.56f, 0.25f),
            Hero("典韦", "双铁戟", 13f, 2.00f, 0.60f, 0.25f),
            Hero("许褚", "八棱重锤", 19f, 2.10f, 1.03f, 0.25f),
            Hero("孙策", "霸王枪", 11f, 2.50f, 0.58f, 0.25f),
            Hero("太史慈", "双月戟", 12f, 2.30f, 0.60f, 0.25f),
            Hero("甘宁", "锦帆双刀", 10f, 1.95f, 0.48f, 0.25f),
            Hero("张辽", "月牙长戟", 13f, 2.85f, 0.73f, 0.25f),
            Hero("徐晃", "开山大斧", 18f, 2.65f, 0.97f, 0.25f),
            Hero("夏侯惇", "苍狼朴刀", 14f, 2.35f, 0.73f, 0.25f),
            Hero("周瑜", "佩剑与羽扇", 9f, 2.25f, 0.49f, 0.25f),
            Hero("韩信", "破阵长剑", 11f, 2.55f, 0.62f, 0.25f),
            Hero("项羽", "天龙破城戟", 20f, 3.05f, 1.12f, 0.25f),
            Hero("霍去病", "汉式环首刀", 10f, 2.15f, 0.51f, 0.25f),
            Hero("秦琼", "虎头双锏", 14f, 2.20f, 0.72f, 0.25f),
            Hero("戚继光", "荡寇长刀", 13f, 2.70f, 0.70f, 0.25f),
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

