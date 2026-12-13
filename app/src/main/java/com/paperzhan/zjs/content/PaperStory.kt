package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.math.Vector3

/**
 * 剧情六章：数据照抄原版 assets/data/story.json。
 *
 * 每章的敌将、敌方血量、120 秒、舆图、一条达成目标都按原版搬过来。
 * 原版六章里有两条依赖"跳跃登楼"（登上 1 座 / 2 座楼阁），本版没有跳跃与碰撞系统，
 * 按同等强度换成"破敌墙且护住己墙"与"6 连击"，章卡文案同步改过。
 */
object PaperStory {

    enum class Goal {
        COMBO3,   // 打出 3 连击
        KILL3,    // 击败 3 名敌兵
        BREAK1,   // 破坏 1 面敌墙
        BREAK2,   // 破坏敌墙且己墙未破（原"登上 2 座楼阁"）
        COMBO6,   // 打出 6 连击（原"登上 1 座楼阁"）
        SURVIVE,  // 至少 1 名亲兵存活
        NONE,     // 自由对战
    }

    /**
     * @param enemyIdx 敌将在 PaperDuel.HEROES 里的索引（== 原版 story.json 的 enemy 字段）
     * @param mapIdx 本章舆图（== 原版 story.json 的 map 字段）
     */
    data class Chapter(
        val num: String,
        val title: String,
        val foe: String,
        val goal: String,
        val enemyIdx: Int,
        val hp: Float,
        val seconds: Float,
        val mapIdx: Int = 0,
        val goalType: Goal = Goal.NONE,
    )

    val CHAPTERS = listOf(
        Chapter("第一章", "纸城惊墨", "张辽", "打出 3 连击", 11, 105f, 120f, 0, Goal.COMBO3),
        Chapter("第二章", "长街夺页", "甘宁", "击败 3 名敌兵", 10, 115f, 120f, 1, Goal.KILL3),
        Chapter("第三章", "折巷破阵", "徐晃", "破坏 1 面敌墙", 12, 125f, 120f, 3, Goal.BREAK1),
        Chapter("第四章", "双阙问锋", "赵云", "破敌墙且护住己墙", 1, 135f, 120f, 2, Goal.BREAK2),
        Chapter("第五章", "六檐逐影", "岳飞", "打出 6 连击", 4, 145f, 120f, 4, Goal.COMBO6),
        Chapter("第六章", "北关归卷", "吕布", "至少 1 名亲兵存活", 3, 155f, 120f, 5, Goal.SURVIVE),
    )

    val count: Int get() = CHAPTERS.size

    /** 章节难度：前两章切磋、中两章劲敌、后两章名将（原版用 damage 系数表达同一件事） */
    fun tierOf(index: Int): Int = (index / 2).coerceIn(0, 2)

    fun card(index: Int, position: Vector3, width: Float): ModelEntity =
        PaperLabel.create(
            asset = "asset://ui/chapter_${index.coerceIn(0, count - 1)}.png",
            width = width,
            height = width * 420f / 720f,
            position = position,
        )

    fun finale(position: Vector3, width: Float): ModelEntity =
        PaperLabel.create(
            asset = "asset://ui/chapter_finale.png",
            width = width,
            height = width / 2f,
            position = position,
        )
}