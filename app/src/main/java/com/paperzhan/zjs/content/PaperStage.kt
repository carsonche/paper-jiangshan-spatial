package com.paperzhan.zjs.content

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 纸境戏台：一张纸城沙盘 + 两个纸将 + 一块悬浮 HUD。
 *
 * 场地是网页版导出的 paper_city.glb（25.6 万面 / 17 个 draw call / 30MB），
 * 一个 Entity 全吃下来；纸将和刀光用代码现拼，一共不到 300 面。
 * 这个档次的几何量对 PICO 4 Ultra 是零压力的，真正的成本是过绘制和像素填充，
 * 所以这里刻意：全场景只有 3 种材质、没有实时阴影、没有后处理、面板一律用 2D attachment。
 */
private const val HUD_ID = "paper_hud"

/** 纸城缩放：42 单位宽的城市 → 约 59 厘米的桌面沙盘 */
private const val CITY_SCALE = 0.014f
private const val CITY_Y = -0.10f

/** 纸面战场（地图表面）在世界坐标里的高度，纸将站在这里 */
private const val GROUND_Y = -0.0916f

/** 纸将的体量：按城市比例 2.4/42，再放大一点保证在沙盘上看得清 */
private const val GENERAL_SCALE = 0.52f
private const val PLAYER_X = -0.132f
private const val ENEMY_X = 0.132f

private const val HUD_Y = 0.20f
private const val HUD_SCALE = 0.72f


private class StageRefs {
    var city: Entity? = null
    var player: PaperGeneral? = null
    var enemy: PaperGeneral? = null
    var walls: PaperWalls? = null
    var lastRound: Int = 0
    var lastNs: Long = 0L
}

@Composable
fun PaperStage(modifier: Modifier = Modifier) {
    val duel = remember { PaperDuel() }
    val refs = remember { StageRefs() }
    var frame by remember { mutableStateOf(0) }

    // 逻辑 30Hz 单独跑：渲染帧率由 SDK 决定，战斗判定不吃渲染帧
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            val now = System.nanoTime()
            val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now
            duel.tick(dt)
            frame++
            delay(33)
        }
    }

    SpatialView(
        modifier = modifier,

        attachments = {
            AttachmentPanel(id = HUD_ID) {
                PaperHud(
                    duel = duel,
                    frame = frame,
                    onAttack = { duel.attack() },
                    onGuard = { duel.guard() },
                    onDodge = { duel.dodge() },
                    onSpecial = { duel.special() },
                    onRestart = { duel.restart() },
                )
            }
        },

        initial = { content, _ ->
            // 纸城：一次加载，整块挂进来
            val city = withContext(Dispatchers.IO) {
                Entity.load("asset://model/paper_city.glb")
            }
            city.apply {
                components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(0f, CITY_Y, 0f))
                    scaleBy(CITY_SCALE)
                }
                content.addEntity(this)
            }
            refs.city = city

            // 我方朱红、敌方墨青；强调色用金与炭
            val player = PaperGeneral.create(
                robe = Color4(0.70f, 0.22f, 0.17f, 1f),
                accent = Color4(0.85f, 0.64f, 0.25f, 1f),
                dark = Color4(0.20f, 0.15f, 0.11f, 1f),
            )
            val enemy = PaperGeneral.create(
                robe = Color4(0.29f, 0.33f, 0.31f, 1f),
                accent = Color4(0.76f, 0.72f, 0.62f, 1f),
                dark = Color4(0.13f, 0.12f, 0.11f, 1f),
            )
            listOf(player, enemy).forEach { g ->
                g.root.components[TransformComponent::class.java]?.scaleBy(GENERAL_SCALE)
                content.addEntity(g.root)
            }
            refs.player = player
            refs.enemy = enemy

            // 两面纸墙：原版 buildings 里 hp 32 的墙，这里做成独立纸片实体，打穿就折倒
            refs.walls = PaperWalls.create(
                addEntity = { entity -> content.addEntity(entity) },
                groundY = GROUND_Y,
                xA = -0.062f,
                xB = 0.062f,
            )

            refs.lastRound = duel.round

            syncScene(duel, refs)
        },

        update = { _, _ ->
            syncScene(duel, refs)
        },
    )
}

/** 把逻辑状态翻译成实体变换：这是整个移植里唯一"每帧要跑"的桥 */
private fun syncScene(duel: PaperDuel, refs: StageRefs) {
    val p = refs.player ?: return
    val e = refs.enemy ?: return

    val now = System.nanoTime()
    val dt = if (refs.lastNs == 0L) 0.016f else ((now - refs.lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
    refs.lastNs = now

    if (refs.lastRound != duel.round) {
        refs.lastRound = duel.round
        p.standUp(PLAYER_FACE)
        e.standUp(ENEMY_FACE)
        refs.walls?.reset()
    }

    // 破纸：两面墙 + 地基 + 纸屑共用两块动态网格，每帧 CPU 解算后重写顶点
    refs.walls?.update(
        hpA = duel.playerWallHp / PaperDuel.WALL_HP,
        isBrokenA = duel.playerWallBroken,
        hpB = duel.enemyWallHp / PaperDuel.WALL_HP,
        isBrokenB = duel.enemyWallBroken,
        dt = dt,
    )

    val lp = duel.playerLunge
    val le = duel.enemyLunge
    val shakeP = duel.playerShake
    val shakeE = duel.enemyShake

    // 站桩 → 出招前冲 → 受击后仰，全部靠位置与欧拉角，不改网格
    p.place(
        x = PLAYER_X + lp * 0.028f + shakeP * 0.0035f,
        y = GROUND_Y,
        z = shakeP * 0.002f,
        faceDeg = PLAYER_FACE,
    )
    e.place(
        x = ENEMY_X - le * 0.028f - shakeE * 0.0035f,
        y = GROUND_Y,
        z = -shakeE * 0.002f,
        faceDeg = ENEMY_FACE,
    )

    p.poseAttack(lp, 1f)
    e.poseAttack(le, -1f)
    p.poseHit(shakeP, 1f)
    e.poseHit(shakeE, -1f)

    p.setGuardVisible(duel.guardGlow > 0.06f)
    p.setSlashVisible(duel.slashFx > 0.35f)
    e.setSlashVisible(duel.enemyLunge > 0.72f)
    e.setGuardVisible(false)

    when (duel.phase) {
        PaperDuel.Phase.WIN -> e.layDown(ENEMY_FACE, -1f)
        PaperDuel.Phase.LOSE -> p.layDown(PLAYER_FACE, 1f)
        PaperDuel.Phase.FIGHT -> Unit
    }
}

private const val PLAYER_FACE = 90f
private const val ENEMY_FACE = -90f
