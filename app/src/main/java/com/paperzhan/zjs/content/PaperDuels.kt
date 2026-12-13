package com.paperzhan.zjs.content

/**
 * 会武十三场：标题 / 对手 / 场景文案照抄原版 assets/data/recruit-duels.json。
 * 对手索引 == HEROES 索引 == 原版 id；chapter 决定用哪张舆图与哪一章的目标。
 * 本文件由 _gen_roster.py 生成。
 */
object PaperDuels {

    data class Duel(val title: String, val enemyIdx: Int, val chapter: Int, val scene: String)

    val DUELS = listOf(
        Duel("长坂试胆", 2, 0, "张辽愿与你同行，张飞却仍要亲自试一试你的胆气。"),
        Duel("典韦守灯", 6, 0, "街口尚有一盏灯未收，典韦守在灯下等待接应。"),
        Duel("虎痴问力", 7, 0, "许褚将倒下的纸梁扶起，为撤离者留出通路。"),
        Duel("江东旧约", 8, 1, "茶楼前的灯影映出孙策的身形，他正召集护街的人手。"),
        Duel("长街信义", 9, 1, "太史慈守着一封未送达的纸书，等一个可信的同行者。"),
        Duel("独目辨墨", 13, 2, "夏侯惇在错巷中辨认风向，受损的纸墙在他身后摇晃。"),
        Duel("赤壁借灯", 14, 2, "周瑜以灯火试探巷中的墨流，准备引出一条归路。"),
        Duel("银枪破晓", 5, 3, "校场旌旗未歇，马超在高台下等候可以同行的将领。"),
        Duel("背水试阵", 15, 3, "韩信把纸旗摆成一线，为北行的队伍演练退路。"),
        Duel("霸王问志", 16, 4, "项羽立在六亭之间，墨影仍在他脚边盘旋。"),
        Duel("逐影远征", 17, 4, "霍去病循着亭外的残灯而来，准备追上撤离的队伍。"),
        Duel("双锏守门", 18, 5, "归卷后的关门尚待修补，秦琼仍在为百姓巡守。"),
        Duel("戚家整军", 19, 5, "戚继光将纸兵重新列阵，要把护城的本事传给后来者。"),
    )

    val count: Int get() = DUELS.size

    fun at(i: Int): Duel = DUELS[i.coerceIn(0, DUELS.lastIndex)]
}
