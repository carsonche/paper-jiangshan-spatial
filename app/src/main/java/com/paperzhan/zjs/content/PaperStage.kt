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
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.PointLightComponent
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

/** 纸城缩放：42 单位宽的城市 → 约 1.09 米的案头沙盘（原来 0.588 米，实机看只有一条纸带） */
private const val CITY_SCALE = 0.026f
private const val CITY_Y = -0.075f

/** 纸面战场（地图表面）在世界坐标里的高度，纸将站在这里。
 *  城模型里地面在自身坐标 y=0.6，乘 0.026 得 0.0156，相对 CITY_Y 偏移 */
private const val GROUND_Y = -0.0594f

/** 纸将的体量：放大到约 10 厘米高，在沙盘上能看清抬手与受击 */
private const val GENERAL_SCALE = 1.6f
private const val PLAYER_X = -0.245f
private const val ENEMY_X = 0.245f

/** 纸墙离城中轴的距离：跟着纸城一起放大 */
private const val WALL_X = 0.115f

/** 世界空间血条的基准高度：纸城檐口上方一指 */
private const val BARS_Y = 0.125f

/** 灯光强度：主光弱一点当"天光"，点光近身补亮纸将与屋檐 */
private const val KEY_INTENSITY = 1.1f
private const val FILL_INTENSITY = 0.55f

/** 一次性排查开关：临时不挂纸城，用来确认那块"同心圆背景板"到底是谁画的 */
private const val HIDE_CITY_FOR_PROBE = false

/** 6.1.9 的 AttachmentPanel 在 volumetric 容器里整块不显示，HUD 全部改成 3D，这里默认关掉 */
private const val HIDE_HUD_FOR_PROBE = true

/** 标题牌 / 提示牌：横向纸牌，贴在纸城上方与前方 */
private const val TITLE_W = 0.34f
private const val TITLE_Y = 0.335f
private const val HINT_W = 0.44f
private const val HINT_Y = -0.175f
private const val PLATE_Z = 0.06f


private class StageRefs {
    var city: Entity? = null
    var player: PaperGeneral? = null
    var enemy: PaperGeneral? = null
    var walls: PaperWalls? = null
    var bars: PaperBars? = null
    var lastRound: Int = 0
    var lastNs: Long = 0L
}

@Composable
fun PaperStage(modifier: Modifier = Modifier) {
    val duel = remember { PaperDuel() }
    val refs = remember { StageRefs() }
    var frame by remember { mutableStateOf(0) }

    // 逻辑不再挂在 Compose 的 LaunchedEffect 上：2D 内容不显示时它不一定被驱动。
    // tick 交给 SpatialView 的 update 回调（每帧一次），手柄监听在 initial 里起。

    SpatialView(
        modifier = modifier,

        attachments = {
            if (!HIDE_HUD_FOR_PROBE) {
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
            if (HIDE_CITY_FOR_PROBE) city.destroy()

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
                xA = -WALL_X,
                xB = WALL_X,
            )

            // 世界空间血条：不依赖 2D 面板，抬头就见
            refs.bars = PaperBars.create(
                add = { entity -> content.addEntity(entity) },
                baseY = BARS_Y,
            )

            // 标题牌 + 操作提示牌：字都烘在纹理里，避免 2D 面板在容器里不显示的老问题
            try {
                content.addEntity(
                    PaperLabel.create(
                        asset = "asset://ui/plate_title.png",
                        width = TITLE_W,
                        height = TITLE_W / 4f,
                        position = Vector3(0f, TITLE_Y, PLATE_Z),
                    )
                )
                content.addEntity(
                    PaperLabel.create(
                        asset = "asset://ui/plate_hint.png",
                        width = HINT_W,
                        height = HINT_W / (1024f / 300f),
                        position = Vector3(0f, HINT_Y, 0.34f),
                    )
                )
            } catch (t: Throwable) {
                android.util.Log.e("PaperStage", "plate load failed", t)
            }

            // 灯：不加灯整个沙盘只有环境光，纸雕浮雕会读成"一块黑板"。
            // 主光是暖白平行光（不投影，省一个 shadow pass），再补一盏近距离暖光把脸打亮。
            val key = Entity()
            key.components.set(
                DirectionalLightComponent::class.java,
                DirectionalLightComponent(Color4(1f, 0.96f, 0.90f, 1f), KEY_INTENSITY, false),
            )
            key.components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(-42f, -28f, 0f))
            content.addEntity(key)

            val fill = Entity()
            fill.components.set(
                PointLightComponent::class.java,
                PointLightComponent(Color4(1f, 0.93f, 0.84f, 1f), FILL_INTENSITY, 1.4f),
            )
            fill.components[TransformComponent::class.java]?.setPosition(Vector3(0.05f, 0.22f, 0.34f))
            content.addEntity(fill)

            refs.lastRound = duel.round

            // 手柄：A/扳机=进攻，握把=格挡，B/摇杆按下=闪避，X=绝技，Y=再战
            PaperInput.start(
                onAttack = { duel.attack() },
                onGuard = { duel.guard() },
                onDodge = { duel.dodge() },
                onSpecial = { duel.special() },
                onRestart = { duel.restart() },
            )

            syncScene(duel, refs, 0.016f)

            // 真正的驱动：主线程 Handler 30Hz。2D 内容不显示时 Compose 的帧循环和
            // SpatialView 的 update 都可能不被调用，只有这里能保证战斗在走。
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            val ticker = object : Runnable {
                private var last = 0L
                override fun run() {
                    val now = System.nanoTime()
                    val dt = if (last == 0L) 0.033f
                    else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    last = now
                    duel.tick(dt)
                    syncScene(duel, refs, dt)
                    main.postDelayed(this, 33)
                }
            }
            main.post(ticker)
        },

        update = { _, _ -> Unit },
    )
}

/** 把逻辑状态翻译成实体变换：这是整个移植里唯一"每帧要跑"的桥 */
private fun syncScene(duel: PaperDuel, refs: StageRefs, dt: Float) {
    val p = refs.player ?: return
    val e = refs.enemy ?: return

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

    refs.bars?.update(
        playerRatio = duel.playerHp / duel.playerMax,
        enemyRatio = duel.enemyHp / duel.enemyMax,
        timeRatio = duel.timeLeft / duel.rules.roundSeconds,
        specialReady = duel.specialReady,
        hide = duel.phase != PaperDuel.Phase.FIGHT,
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
