package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.math.Vector3

/**
 * 剧情六章：数据照抄原版 assets/data/story.json。
 *
 * 原版每章固定"敌将 / 敌方血量 / 120 秒 / 一条达成目标"，我们把这四项搬过来，
 * 章卡做成一张烘焙好的纸牌：进章先看牌，再开打。
 */
object PaperStory {

    /**
     * 章节目标。原版六章里有三条依赖"跳跃登楼"（登上 1 座 / 2 座楼阁），
     * 本版没有跳跃系统，按同等强度换成"破敌墙 + 护住己墙"与"6 连击"，
     * 章卡文案同步改过，不留下图文不一致的坑。
     */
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
     * @param enemyIdx 敌将在 PaperDuel.HEROES 里的索引（张辽 5 / 甘宁 6 / 徐晃 7）
     */
    data class Chapter(
        val num: String,
        val title: String,
        val foe: String,
        val goal: String,
        val enemyIdx: Int,
        val hp: Float,
        val seconds: Float,
        val goalType: Goal = Goal.NONE,
    )

    val CHAPTERS = listOf(
        Chapter("第一章", "纸城惊墨", "张辽", "打出 3 连击", 5, 105f, 120f),
        Chapter("第二章", "长街夺页", "甘宁", "击败 3 名敌兵", 6, 115f, 120f),
        Chapter("第三章", "折巷破阵", "徐晃", "破坏 1 座建筑", 7, 125f, 120f),
        Chapter("第四章", "双阙问锋", "赵云", "登上 1 座楼阁", 1, 135f, 120f),
        Chapter("第五章", "六檐逐影", "岳飞", "登上 2 座不同楼阁", 4, 145f, 120f),
        Chapter("第六章", "北关归卷", "吕布", "至少 1 名亲兵存活", 3, 155f, 120f),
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