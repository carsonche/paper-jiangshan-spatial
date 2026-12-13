package com.paperzhan.zjs.content

/**
 * 原版 arsenal.json 的 20 种绝技（迁移时逐条抄名与手感，伤害用相对倍率表达）。
 *
 * 原版每种绝技有自己的弹道/脉冲/召唤实现，这里先收敛成三个可验证的参数：
 *   hits   命中次数
 *   mul    单次伤害相对普通攻击的倍率
 *   effect 附加效果（治疗/震慑/护体，其余靠 hits+mul 表达差异）
 * 目的是让 20 种绝技在观感和节奏上真的不一样，而不是同一招换个名字。
 */
object Arsenal {

    enum class Effect { NONE, STUN, HEAL, SHIELD, BURN, SLOW, WEAKEN, BUFF }

    data class Skill(
        val id: String,
        val name: String,
        val style: String,
        val hits: Int,
        val mul: Float,
        val effect: Effect = Effect.NONE,
        val value: Float = 0f,
    )

    val SKILLS: List<Skill> = listOf(
        Skill("sweep",      "青龙偃月", "横斩", 3, 0.85f),
        Skill("dash",       "游龙出水", "突进", 1, 2.20f),
        Skill("stun",       "长坂怒吼", "震慑", 1, 0.80f, Effect.STUN, 1.2f),
        Skill("cleave",     "无双方天", "三连", 3, 1.10f),
        Skill("counter",    "山河一击", "反击", 1, 1.80f, Effect.BUFF, 4f),
        Skill("burn",       "赤壁业火", "灼烧", 2, 0.90f, Effect.BURN, 0.6f),
        Skill("frost",      "霜封千里", "冰封", 2, 0.70f, Effect.SLOW, 0.9f),
        Skill("chain",      "九霄惊雷", "连锁", 4, 0.55f),
        Skill("volley",     "万箭齐发", "齐射", 6, 0.35f),
        Skill("weaken",     "八阵迷踪", "乱阵", 1, 0.50f, Effect.WEAKEN, 1.0f),
        Skill("heal",       "春风化雨", "回气", 1, 0.40f, Effect.HEAL, 22f),
        Skill("shield",     "金钟护体", "护体", 0, 0f, Effect.SHIELD, 9f),
        Skill("lances",     "破军枪阵", "枪阵", 5, 0.45f),
        Skill("boomerang",  "落日飞轮", "回旋", 2, 1.20f),
        Skill("vortex",     "墨海归墟", "吸卷", 3, 0.75f),
        Skill("tornado",    "风卷残云", "旋风", 4, 0.60f),
        Skill("meteors",    "星落九州", "陨星", 5, 0.50f),
        Skill("cranes",     "纸鹤追魂", "追魂", 3, 0.65f),
        Skill("quake",      "地裂山崩", "裂地", 2, 1.40f, Effect.STUN, 0.8f),
        Skill("banner",     "百战军魂", "军魂", 1, 1.00f, Effect.BUFF, 5f),
    )

    /** 每名武将按索引绑定一招，保证 8 名将不会撞同一招 */
    fun forHero(heroIndex: Int): Skill = SKILLS[((heroIndex % SKILLS.size) + SKILLS.size) % SKILLS.size]

    fun byId(id: String): Skill = SKILLS.firstOrNull { it.id == id } ?: SKILLS[0]
}