package com.paperzhan.zjs.content

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 纸境戏台：一张纸城沙盘 + 两个纸将 + 一块悬浮 HUD。
 *
 * 场地是网页版导出的 paper_city.glb（25.6 万面 / 17 个 draw call / 30MB），
 * 一个 Entity 全吃下来；纸将和刀光用代码现拼，一共不到 300 面。
 * 这个档次的几何量对 PICO 4 Ultra 是零压力的，真正的成本是过绘制和像素填充，
 * 所以这里刻意：全场景只有 3 种材质、没有实时阴影、没有后处理、面板一律用 3D 薄片。
 *
 * 流程：选将（三张将牌）→ 对战 → 结算牌 → Y 换下一个对手 / A 回选将。
 */
private const val HUD_ID = "paper_hud"

/** 纸城缩放：42 单位宽的城市 → 约 1.09 米的案头沙盘（原来 0.588 米，实机看只有一条纸带） */
// 沙盘整体：下移到桌面高度并朝观众前倾，否则平视只剩一条纸边
private const val WORLD_Y = -0.30f
private const val WORLD_TILT = 0f
private const val CITY_SCALE = 0.026f
private const val CITY_Y = -0.075f

/** 纸面战场（地图表面）在世界坐标里的高度，纸将站在这里。
 *  城模型里地面在自身坐标 y=0.6，乘 0.026 得 0.0156，相对 CITY_Y 偏移 */
private const val GROUND_Y = -0.0594f

/** 纸将的体量：放大到约 10 厘米高，在沙盘上能看清抬手与受击 */
private const val GENERAL_SCALE = 1.6f
private const val PLAYER_X = -0.245f
private const val ENEMY_X = 0.245f

/** 纸将站位的纵深：要站在标题纸牌（z=0.06）前面、手牌（z=0.235）后面，才不会被自己的牌子切掉半身 */
private const val GENERAL_Z = 0.155f

/** 纸墙离城中轴的距离：跟着纸城一起放大 */
private const val WALL_X = 0.115f

/** 世界空间血条的基准高度：纸城檐口上方一指 */
private const val BARS_Y = -0.245f

/** 灯光强度：主光弱一点当"天光"，点光近身补亮纸将与屋檐 */
private const val KEY_INTENSITY = 1.1f
private const val FILL_INTENSITY = 0.55f

/** 一次性排查开关：临时不挂纸城，用来确认那块"同心圆背景板"到底是谁画的 */
private const val HIDE_CITY_FOR_PROBE = false

/** 6.1.9 的 AttachmentPanel 在 volumetric 容器里整块不显示，HUD 全部改成 3D，这里默认关掉 */
private const val HIDE_HUD_FOR_PROBE = true

/** 标题牌 / 提示牌：横向纸牌，贴在纸城上方与前方 */
private const val TITLE_W = 0.34f
private const val TITLE_Y = -0.185f
private const val HINT_W = 0.34f
private const val HINT_Y = -0.315f
private const val PLATE_Z = 0.06f

/** 剧情用的大纸牌（章卡 / 通关牌）：和选将牌同一层，眼前 40cm */
private const val STORY_Y = 0.02f
private const val STORY_Z = 0.235f
private const val CHAPTER_W = 0.34f
private const val FINALE_W = 0.36f

/** 教学页两颗纸钮的高度：压在教学牌下沿以外，不和页脚数字打架 */
private const val TUT_BTN_Y = -0.300f

/** 飘字的高度：纸将头顶上方一点，不挡血条 */
private const val FLOAT_Y = -0.0594f + 0.155f
private const val FLOAT_Z = 0.115f

private enum class Screen { SELECT, CHAPTER, FIGHT, FINALE, ROSTER, ARMS, RECRUIT, PAUSE, FORGE, CODEX, TUTORIAL }

private class StageRefs {
    var city: Entity? = null
    var player: PaperGeneral? = null
    var enemy: PaperGeneral? = null
    var walls: PaperWalls? = null
    var bars: PaperBars? = null
    var float: PaperFloatText? = null
    var cards: PaperCards? = null
    /** 手把手教学：真打时五步引导 */
    var coach: PaperCoach? = null
    var hand: PaperHand? = null
    var skillFx: PaperSkillFx? = null
    var ray: PaperRay? = null
    var goalCard: Entity? = null
    var goalTimer: Float = 0f
    var attach: ((Entity?) -> Unit)? = null
    var hint: Entity? = null
    var troopsP: List<PaperTroops.Troop> = emptyList()
    var troopsE: List<PaperTroops.Troop> = emptyList()
    var startFight: (() -> Unit)? = null
    var selectElapsed: Float = 0f
    var demoTimer: Float = 0f
    var demoHits: Int = 0
    /** 演示里的横向走位方向（-1/0/1），只是给取证画面用 */
    var demoLane: Float = 0f
    var keyLight: Entity? = null
    var fillLight: Entity? = null
    var lastRound: Int = 0
    var lastNs: Long = 0L
    var screen: Screen = Screen.SELECT
    var selected: Int = 0
    var chapter: Int = 0
    var chapterTimer: Float = 0f
    var resultTimer: Float = 0f
    var chapterCard: Entity? = null
    var beginFight: (() -> Unit)? = null
    var advance: (() -> Unit)? = null
    var lastPhase: PaperDuel.Phase = PaperDuel.Phase.FIGHT

    /** 册页（纸将册 / 兵器谱） */
    var book: PaperBook? = null

    /** 舆图摆件：换章时整批重建 */
    var mapProps: PaperMapProps? = null
    var mapIndex: Int = -1

    /** 0 = 剧情六章，1 = 会武十三场 */
    var mode: Int = 0
    var duelIndex: Int = 0
    var duelWins: Int = 0

    /** 会武进度落盘：换一次进程不至于从头再来 */
    var prefs: android.content.SharedPreferences? = null
    /** 兵器谱换装：-1 = 武将自带，否则是 PaperWeapons 的 id */
    var weaponIndex: Int = -1
    /** 天空三层纸雕层板（远 / 中 / 近） */
    var sky: MutableList<ModelEntity> = ArrayList(3)

    /** 自创武将（捷制）：色片 + 体量片 + 上阵牌 */
    var forge: PaperForge? = null
    var forgeEntry: ModelEntity? = null
    /** 自创将背后的靠旗（旗 + 旗杆） */
    var pennant: MutableList<ModelEntity> = ArrayList(2)
    var custom: Boolean = false
    var forgePreviewTimer: Float = 0f

    /** PICO 侧交互层：视角 / 定位 / 图鉴 / 教学 / 记录 / 表演 */
    var view: PaperView? = null
    var codex: PaperCodex? = null
    var tutorial: PaperTutorial? = null
    var digits: PaperDigits? = null
    var digitsB: PaperDigits? = null
    var title: ModelEntity? = null
    var codexEntry: ModelEntity? = null
    var tutEntry: ModelEntity? = null
    var viewPlate: ModelEntity? = null
    var placePlate: ModelEntity? = null
    var showcasePlate: ModelEntity? = null
    var recordPlate: ModelEntity? = null
    /** 教学页底部两颗实体纸钮：审核卡在第一页就是这个原因——只有按键提示，没有可点的"继续 / 关闭" */
    var tutNextPlate: ModelEntity? = null
    var tutClosePlate: ModelEntity? = null

    /** 面板开关：熟悉手柄之后可以把提示牌 / 手牌 / 右侧 dock 一并收起，只留一颗小钮 */
    var panelHidePlate: ModelEntity? = null
    var panelShowPlate: ModelEntity? = null
    var uiHidden: Boolean = false

    /** 手牌"教过就收"：看过一次教学、认了手柄按键，斩/御/避/技 四张牌就不再挡视线 */
    var hintLearned: Boolean = false

    /** 表演模式：藏起手牌与提示牌，自动演武，适合录宣传片 */
    var showcase: Boolean = false

    /** 取证巡演专用时钟：与自动出招的 demoTimer 分开，否则一进战斗就被清零 */
    var tourClock: Float = 0f
    /** 双手握把捏合缩放：上一帧两手间距 */
    var pinchDist: Float = 0f
    /** 取证用的自动巡演阶段（CHROME_PREVIEW=9 时才有值） */
    var previewStage: Int = 0

    /** 本局已打时间（秒），用来记最快通关 */
    var fightClock: Float = 0f
    /** 会武当前连胜 / 历史最佳 / 最快通关（秒） */
    var streak: Int = 0
    var bestStreak: Int = 0
    var bestClear: Int = 0

    /** 图鉴收集：见过/用过即解锁 */
    val heroSeen = HashSet<Int>()
    val armSeen = HashSet<Int>()
    val mapSeen = HashSet<Int>()
    val duelSeen = HashSet<Int>()
}

@Composable
fun PaperStage(modifier: Modifier = Modifier) {
    val duel = remember { PaperDuel() }
    val refs = remember { StageRefs() }
    var frame by remember { mutableStateOf(0) }
    val ctx = LocalContext.current

    // 逻辑不挂在 Compose 的 LaunchedEffect 上：2D 内容不显示时它不一定被驱动。
    // tick 交给主线程 30Hz Handler，手柄监听在 SpatialView 的 initial 里起。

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
            // 音效：assets/audio 下 6 个短音，走 SoundPool
            PaperSfx.init(ctx)
            // BGM：原版两首循环曲，战斗/非战斗切换
            PaperMusic.attach(ctx)

            // 纸城：一次加载，整块挂进来
            // 世界容器：纸城/纸将/纸兵/飘字都挂在它下面，整体下移并前倾
            val world = Entity()
            world.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, WORLD_Y, 0f))
                setEulerAngles(EulerAngles(WORLD_TILT, 0f, 0f))
            }
            content.addEntity(world)

            // 先挂一块「载入中」纸牌：glb 有 30MB，真机上要读一两秒，
            // 没有这张牌就是一片空房间，审核会判定成"进入后无法正常运行"
            val loading = PaperLabel.create(
                asset = "asset://ui/plate_loading.png",
                width = TITLE_W,
                height = TITLE_W / 4f,
                position = Vector3(0f, TITLE_Y, PLATE_Z + 0.012f),
            )
            content.addEntity(loading)

            val city = withContext(Dispatchers.IO) {
                runCatching { Entity.load("asset://model/paper_city.glb") }.getOrNull()
            }
            runCatching { loading.destroy() }
            city?.apply {
                components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(0f, CITY_Y, 0f))
                    scaleBy(CITY_SCALE)
                }
                world.addChild(this)
            }
            refs.city = city
            if (HIDE_CITY_FOR_PROBE) city?.destroy()

            // 原版逐件纸模：568KB json 只在 IO 线程解析一次，之后按武将键建网格
            withContext(Dispatchers.IO) { PaperHeroModels.load(ctx) }

            // 我方朱红、敌方墨青：这两套颜色只在纸模缺失时兜底用（方块纸将）
            val player = PaperGeneral.create(
                key = heroModelKey(duel.heroIndex),
                robe = Color4(0.70f, 0.22f, 0.17f, 1f),
                accent = Color4(0.85f, 0.64f, 0.25f, 1f),
                dark = Color4(0.20f, 0.15f, 0.11f, 1f),
            )
            val enemy = PaperGeneral.create(
                key = heroModelKey(duel.enemyHeroIndex),
                robe = Color4(0.29f, 0.33f, 0.31f, 1f),
                accent = Color4(0.76f, 0.72f, 0.62f, 1f),
                dark = Color4(0.13f, 0.12f, 0.11f, 1f),
            )
            listOf(player, enemy).forEach { g ->
                g.root.components[TransformComponent::class.java]?.scaleBy(GENERAL_SCALE)
                world.addChild(g.root)
            }
            // 背旗区分敌我：我方朱红描金，敌方墨青描灰。
            // 两具纸将长得是同一套纸模，只靠袍色分不清谁是自己——一面旗一眼就够。
            PaperForge.attachPennant(
                player,
                Color4(0.74f, 0.18f, 0.14f, 1f),
                Color4(0.86f, 0.66f, 0.26f, 1f),
            )
            PaperForge.attachPennant(
                enemy,
                Color4(0.24f, 0.28f, 0.27f, 1f),
                Color4(0.72f, 0.70f, 0.62f, 1f),
            )
            refs.player = player
            refs.enemy = enemy

            // 两面纸墙：原版 buildings 里 hp 32 的墙，这里做成独立纸片实体，打穿就折散
            refs.walls = PaperWalls.create(
                addEntity = { entity -> world.addChild(entity) },
                groundY = GROUND_Y,
                xA = -WALL_X,
                xB = WALL_X,
            )

            // 世界空间血条：不依赖 2D 面板，抬头就见
            refs.bars = PaperBars.create(
                add = { entity -> content.addEntity(entity) },
                baseY = BARS_Y,
            )

            // 纸兵：每方三人列阵在纸墙后
            refs.troopsP = PaperTroops.create(
                add = { e -> world.addChild(e) },
                groundY = GROUND_Y,
                sideX = -(WALL_X + 0.030f),
                robe = Color4(0.62f, 0.20f, 0.16f, 1f),
                face = PLAYER_FACE,
                kinds = Troops.squad(duel.chapterIndex, false),
            )
            refs.troopsE = PaperTroops.create(
                add = { e -> world.addChild(e) },
                groundY = GROUND_Y,
                sideX = (WALL_X + 0.030f),
                robe = Color4(0.26f, 0.30f, 0.29f, 1f),
                face = ENEMY_FACE,
                kinds = Troops.squad(duel.chapterIndex, true),
            )

            // 绝技纸片：和飘字共用同一套"短暂实体"策略
            refs.skillFx = PaperSkillFx(
                add = { e -> world.addChild(e) },
                remove = { e -> runCatching { e.destroy() } },
                addOverlay = { e -> content.addEntity(e) },
            )
            duel.army.lordXPlayer = PLAYER_X
            duel.army.lordXEnemy = ENEMY_X

            refs.attach = { e -> e?.let { content.addEntity(it) } }

            // 飘字 / 纸牌
            refs.float = PaperFloatText(
                add = { e -> world.addChild(e) },
                remove = { e -> runCatching { e.destroy() } },
            )
            refs.cards = PaperCards(
                add = { e -> content.addEntity(e) },
                remove = { e -> runCatching { e.destroy() } },
            )
            // 手把手教学：五张引导牌，真打时按动作推进
            refs.coach = PaperCoach(
                add = { e -> content.addEntity(e) },
                remove = { e -> runCatching { e.destroy() } },
            ).also { it.build() }
            // 手柄射线：纸屑光点 + 矩形命中，点 3D UI 用
            refs.ray = PaperRay(add = { e -> content.addEntity(e) })

            // 册页：一页一张大纸牌 + 两枚箭头
            refs.book = PaperBook(
                add = { e -> content.addEntity(e) },
                remove = { e -> runCatching { e.destroy() } },
            )
            // 自创武将：五色纸袍 + 三档体量，全部做成 3D 纸片给射线点
            refs.forge = PaperForge(add = { e -> content.addEntity(e) }).also {
                it.show()
                it.hide()
            }
            refs.forgeEntry = try {
                PaperLabel.create(
                    asset = "asset://ui/plate_forge.png",
                    width = FORGE_ENTRY_W,
                    height = FORGE_ENTRY_W * 180f / 360f,
                    position = Vector3(FORGE_ENTRY_X, FORGE_ENTRY_Y, 0.235f),
                ).also { content.addEntity(it) }
            } catch (t: Throwable) {
                android.util.Log.w("PaperStage", "forge entry failed: ${t.message}")
                null
            }
            // ---- PICO 侧交互层：视角、定位、图鉴、教学、记录、表演 ----
            refs.view = PaperView(baseY = WORLD_Y)
            refs.digits = PaperDigits(
                add = { e -> content.addEntity(e) },
                remove = { e -> runCatching { e.destroy() } },
            )
            refs.digitsB = PaperDigits(
                add = { e -> content.addEntity(e) },
                remove = { e -> runCatching { e.destroy() } },
            )
            refs.codex = PaperCodex(
                add = { e -> content.addEntity(e) },
                remove = { e -> runCatching { e.destroy() } },
                digits = refs.digits!!,
                unlocked = { cat -> unlockedCount(refs, cat) },
            )
            refs.tutorial = PaperTutorial(
                add = { e -> content.addEntity(e) },
                remove = { e -> runCatching { e.destroy() } },
                digits = refs.digits!!,
            )

            /** 造一块 3D 纸牌；失败返回 null，不让一块装饰牌拖垮整个场景 */
            fun plate(asset: String, w: Float, aspect: Float, x: Float, y: Float): ModelEntity? = try {
                PaperLabel.create(
                    asset = asset,
                    width = w,
                    height = w * aspect,
                    position = Vector3(x, y, 0.235f),
                ).also { content.addEntity(it) }
            } catch (t: Throwable) {
                android.util.Log.w("PaperStage", "plate $asset failed: ${t.message}")
                null
            }

            // 选将页顶部：图鉴 / 教学（中间是自创武将）
            refs.codexEntry = plate("asset://ui/plate_codex.png", 0.220f, 180f / 360f, -0.270f, 0.340f)
            refs.tutEntry = plate("asset://ui/plate_tut_entry.png", 0.220f, 180f / 360f, 0.270f, 0.340f)
            // 右下角常驻：视角 / 定位
            refs.viewPlate = plate("asset://ui/plate_view.png", 0.200f, 140f / 300f, 0.315f, -0.280f)
            refs.placePlate = plate("asset://ui/plate_place.png", 0.200f, 140f / 300f, 0.315f, -0.345f)
            // 暂停页：表演模式
            refs.showcasePlate = plate("asset://ui/plate_showcase.png", 0.300f, 170f / 460f, 0f, -0.250f)
            // 会武页底部：连胜 / 最快通关
            refs.recordPlate = plate("asset://ui/plate_record.png", 0.700f, 240f / 820f, 0f, -0.300f)
            // 教学页底部：继续 / 关闭（实体纸钮，射线可点；键盘与扳机也照旧能翻）
            refs.tutNextPlate = plate("asset://ui/btn_next.png", 0.200f, 180f / 560f, 0.180f, TUT_BTN_Y)
            refs.tutClosePlate = plate("asset://ui/btn_close.png", 0.200f, 180f / 560f, -0.180f, TUT_BTN_Y)
            // 面板开合：收起 / 显示（两颗常驻小钮，收起后仍有一颗能点回来）
            refs.panelHidePlate = plate("asset://ui/plate_panel_hide.png", 0.150f, 180f / 560f, 0.315f, -0.215f)
            refs.panelShowPlate = plate("asset://ui/plate_panel_show.png", 0.150f, 180f / 560f, 0.315f, -0.215f)

            // 舆图摆件：照 maps.json 的坐标用纸盒摆楼阁/茶楼/纸墙/门楼/塔
            refs.mapProps = PaperMapProps(
                cityScale = CITY_SCALE,
                cityY = CITY_Y,
                add = { e -> world.addChild(e) },
                remove = { e -> runCatching { e.destroy() } },
            )
            refs.prefs = ctx.getSharedPreferences("paper_jiangshan", android.content.Context.MODE_PRIVATE)
            refs.duelWins = refs.prefs?.getInt("duel_wins", 0) ?: 0
            refs.duelIndex = refs.duelWins
            refs.weaponIndex = refs.prefs?.getInt("weapon", -1) ?: -1
            refs.hintLearned = refs.prefs?.getBoolean("hint_learned", false) ?: false
            if (refs.weaponIndex >= 0) duel.equipWeapon(refs.weaponIndex)

            /** 图鉴收集与会武记录：一次写四个集合并回读，换进程不丢 */
            fun saveSeen() {
                refs.prefs?.edit()
                    ?.putString("seen_hero", refs.heroSeen.joinToString(","))
                    ?.putString("seen_arm", refs.armSeen.joinToString(","))
                    ?.putString("seen_map", refs.mapSeen.joinToString(","))
                    ?.putString("seen_duel", refs.duelSeen.joinToString(","))
                    ?.putInt("best_streak", refs.bestStreak)
                    ?.putInt("best_clear", refs.bestClear)
                    ?.apply()
            }
            fun loadSeen(key: String, into: MutableSet<Int>) {
                refs.prefs?.getString(key, "")?.split(",")?.forEach { t ->
                    t.trim().toIntOrNull()?.let { into.add(it) }
                }
            }
            loadSeen("seen_hero", refs.heroSeen)
            loadSeen("seen_arm", refs.armSeen)
            loadSeen("seen_map", refs.mapSeen)
            loadSeen("seen_duel", refs.duelSeen)
            refs.bestStreak = refs.prefs?.getInt("best_streak", 0) ?: 0
            refs.bestClear = refs.prefs?.getInt("best_clear", 0) ?: 0

            // 手牌：四张立在沙盘前沿的纸牌，出哪张弹哪张
            refs.hand = PaperHand(add = { e -> content.addEntity(e) }).also { it.create() }

            // 标题牌 + 操作提示牌：字都烘在纹理里，避免 2D 面板在容器里不显示的老问题
            try {
                refs.title = PaperLabel.create(
                    asset = "asset://ui/plate_title.png",
                    width = TITLE_W,
                    height = TITLE_W / 4f,
                    position = Vector3(0f, TITLE_Y, PLATE_Z),
                )
                refs.title?.let { content.addEntity(it) }
                val hint = PaperLabel.create(
                    asset = "asset://ui/plate_hint.png",
                    width = HINT_W,
                    height = HINT_W / (1024f / 300f),
                    position = Vector3(0f, HINT_Y, 0.26f),
                )
                content.addEntity(hint)
                refs.hint = hint
            } catch (t: Throwable) {
                android.util.Log.e("PaperStage", "plate load failed", t)
            }

            // 天空：6.1.9 无后处理 / 天空盒，纸板太像一块白墙，只用主光与补光的色温表现天色

            // 灯：不加灯整个沙盘只有环境光，纸雕浮雕会读成"一块黑板"。
            val key = Entity()
            key.components.set(
                DirectionalLightComponent::class.java,
                DirectionalLightComponent(Color4(1f, 0.96f, 0.90f, 1f), KEY_INTENSITY, false),
            )
            key.components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(-42f, -28f, 0f))
            content.addEntity(key)
            refs.keyLight = key

            val fill = Entity()
            fill.components.set(
                PointLightComponent::class.java,
                PointLightComponent(Color4(1f, 0.93f, 0.84f, 1f), FILL_INTENSITY, 1.4f),
            )
            fill.components[TransformComponent::class.java]?.setPosition(Vector3(0.05f, 0.22f, 0.34f))
            content.addEntity(fill)
            refs.fillLight = fill

            refs.lastRound = duel.round

            /**
             * 天色：档位给亮度，舆图给色温（宣纸暖白 / 长街灯红 / 校场冷青 / 坊巷暮紫 / 环楼竹青 / 烽台月白）。
             * 原版是三层天空 + 三档天色，6.1.9 没有后处理与天空盒接口，这里落到"主光 + 补光的色与强度"。
             */
            fun applyMood(tier: Int, mapIdx: Int = -1) {
                val keyColor: Color4
                val keyIntensity: Float
                val fillColor: Color4
                when (tier) {
                    0 -> { keyColor = Color4(1f, 0.96f, 0.90f, 1f); keyIntensity = 1.10f; fillColor = Color4(1f, 0.93f, 0.84f, 1f) }
                    1 -> { keyColor = Color4(1f, 0.86f, 0.70f, 1f); keyIntensity = 0.95f; fillColor = Color4(1f, 0.78f, 0.62f, 1f) }
                    else -> { keyColor = Color4(0.74f, 0.80f, 1.00f, 1f); keyIntensity = 0.92f; fillColor = Color4(0.72f, 0.76f, 1.00f, 1f) }
                }
                if (mapIdx >= 0) {
                    // Color4 在 6.1.9 里取不到 r/g/b，所以不做混色：舆图直接给主光与补光的色，档位只给亮度
                    val m = PaperMaps.at(mapIdx)
                    refs.keyLight?.components?.set(
                        DirectionalLightComponent::class.java,
                        DirectionalLightComponent(Color4(m.keyR, m.keyG, m.keyB, 1f), keyIntensity, false),
                    )
                    refs.fillLight?.components?.set(
                        PointLightComponent::class.java,
                        PointLightComponent(Color4(m.fillR, m.fillG, m.fillB, 1f), FILL_INTENSITY, 1.4f),
                    )
                    return
                }
                refs.keyLight?.components?.set(
                    DirectionalLightComponent::class.java,
                    DirectionalLightComponent(keyColor, keyIntensity, false),
                )
                refs.fillLight?.components?.set(
                    PointLightComponent::class.java,
                    PointLightComponent(fillColor, FILL_INTENSITY, 1.4f),
                )
            }


            /** 换舆图：摆件整批重建（同一张就不动） */
            fun buildMap(mapIdx: Int) {
                if (refs.mapIndex == mapIdx && refs.mapProps?.index == mapIdx) return
                refs.mapIndex = mapIdx
                refs.mapProps?.build(mapIdx, GROUND_Y)
            }

            fun backToSelect() {
                refs.screen = Screen.SELECT
                refs.mode = 0
                refs.book?.close()
                refs.cards?.duelMode = false
                refs.chapterCard?.let { c -> runCatching { c.destroy() } }
                refs.chapterCard = null
                refs.chapterTimer = 0f
                refs.resultTimer = 0f
                refs.hand?.setVisible(false)
                refs.cards?.hideResult()
                refs.cards?.showSelect(refs.selected)
            }

            /** 打开册页：纸将册 4 页 / 兵器谱 3 页 */
            fun openBook(roster: Boolean) {
                refs.screen = if (roster) Screen.ROSTER else Screen.ARMS
                refs.cards?.hideAll()
                refs.hand?.setVisible(false)
                if (roster) {
                    refs.book?.open("page_roster_", 4)
                } else {
                    // 兵器谱：一页一件，三十件逐件翻，翻到哪件就能装哪件
                    refs.book?.open("plate_arm_", PaperWeapons.size,
                        if (refs.weaponIndex >= 0) refs.weaponIndex else 0)
                }
                PaperSfx.play("fold", 0.8f, 1f)
            }

            fun closeBook() {
                refs.book?.close()
                backToSelect()
            }

            /** 装备当前页的兵器：伤害 / 距离 / 出手间隔 / 格挡系数全跟着变 */
            fun equipCurrentWeapon() {
                val idx = refs.book?.index ?: return
                val w = PaperWeapons.at(idx)
                refs.weaponIndex = w.id
                duel.equipWeapon(w.id)
                refs.armSeen.add(w.id)
                saveSeen()
                refs.prefs?.edit()?.putInt("weapon", w.id)?.apply()
                PaperSfx.play("strike", 0.8f, 1.1f)
                android.util.Log.i("PaperStage", "\u88c5\u5907 ${w.name}")
                closeBook()
            }

            /** 捷制：纸将站到中间当预览，色片 / 体量片 / 上阵牌全是 3D 纸片 */
            fun openForge() {
                val forge = refs.forge ?: return
                refs.screen = Screen.FORGE
                refs.cards?.hideAll()
                refs.hand?.setVisible(false)
                refs.book?.close()
                forge.show()
                PaperSfx.play("fold", 0.8f, 1.0f)
            }

            fun closeForge() {
                refs.forge?.hide()
                backToSelect()
            }

            /** 上阵：甲色挂靠旗、体量改血量 / 伤害 / 出手间隔，兵器沿用兵器谱，然后直接进第一章 */
            fun applyForge() {
                val forge = refs.forge ?: return
                val bulk = forge.bulk
                refs.pennant.forEach { e -> runCatching { e.destroy() } }
                refs.pennant.clear()
                duel.useCustomGeneral("自创将", bulk.dmg, bulk.period, bulk.hp)
                if (refs.weaponIndex >= 0) duel.equipWeapon(refs.weaponIndex)
                refs.custom = true
                refs.player?.let { g ->
                    refs.pennant.addAll(PaperForge.attachPennant(g, forge.pennantColor(), forge.poleColor()))
                }
                refs.prefs?.edit()
                    ?.putInt("forge_robe", forge.robeIndex)
                    ?.putInt("forge_bulk", forge.bulkIndex)
                    ?.apply()
                PaperSfx.play("chime", 0.9f, 1.16f)
                refs.forge?.hide()
                refs.selected = 0
                refs.startFight?.invoke()
                // 捷制完直接上阵：不再停章卡（下一帧自动收牌开打）
                refs.chapterTimer = 9f
            }

            /** 会武十三场：打到第几场就看第几场的牌 */
            fun openRecruit() {
                refs.mode = 1
                refs.screen = Screen.RECRUIT
                refs.chapterCard?.let { c -> runCatching { c.destroy() } }
                refs.chapterCard = null
                refs.chapterTimer = 0f
                refs.resultTimer = 0f
                refs.hand?.setVisible(false)
                refs.book?.close()
                refs.cards?.duelMode = true
                val done = refs.duelIndex >= PaperDuels.count
                refs.cards?.showDuels(refs.duelIndex.coerceAtMost(PaperDuels.count - 1), done)
                PaperSfx.play("chime", 0.7f, 1f)
            }

            /** 开一场会武：对手与章数照 recruit-duels.json，档位随场次递增 */
            /**
             * 换章 / 换场：兵种会变（每章三兵取自 Troops.KINDS 的连续段），
             * 所以兵阵要整批重建，否则第二关还是第一关那三个剪影。
             */
            fun rebuildTroops() {
                refs.troopsP.forEach { t -> runCatching { world.removeChild(t.root); t.root.destroy() } }
                refs.troopsE.forEach { t -> runCatching { world.removeChild(t.root); t.root.destroy() } }
                refs.troopsP = PaperTroops.create(
                    add = { e -> world.addChild(e) },
                    groundY = GROUND_Y,
                    sideX = -(WALL_X + 0.030f),
                    robe = Color4(0.62f, 0.20f, 0.16f, 1f),
                    face = PLAYER_FACE,
                    kinds = Troops.squad(duel.chapterIndex, false),
                )
                refs.troopsE = PaperTroops.create(
                    add = { e -> world.addChild(e) },
                    groundY = GROUND_Y,
                    sideX = (WALL_X + 0.030f),
                    robe = Color4(0.26f, 0.30f, 0.29f, 1f),
                    face = ENEMY_FACE,
                    kinds = Troops.squad(duel.chapterIndex, true),
                )
            }

                        fun startDuel(i: Int) {
                val d = PaperDuels.at(i)
                refs.mode = 1
                refs.duelIndex = i
                refs.duelSeen.add(i)
                saveSeen()
                refs.fightClock = 0f
                refs.chapter = d.chapter.coerceIn(0, PaperStory.count - 1)
                val ch = PaperStory.CHAPTERS[refs.chapter]
                val tier = when {
                    i < 4 -> 0
                    i < 9 -> 1
                    else -> 2
                }
                refs.screen = Screen.FIGHT
                refs.chapterTimer = 0f
                refs.resultTimer = 0f
                refs.cards?.duelMode = false
                refs.cards?.hideAll()
                refs.hand?.setVisible(true)
                buildMap(ch.mapIdx)
                applyMood(tier, ch.mapIdx)
                duel.newChapter(refs.selected, d.enemyIdx, 100f + i * 6f, 120f, tier, refs.chapter)
                refs.lastPhase = PaperDuel.Phase.FIGHT
                rebuildTroops()
                PaperSfx.play("strike", 0.8f, 0.95f)
            }

            /** 会武结算：赢了进下一场（落盘），输了重打同一场；十三场全胜亮收官牌 */
            fun recruitAdvance() {
                if (duel.phase == PaperDuel.Phase.WIN) {
                    refs.duelWins = (refs.duelWins + 1).coerceAtMost(PaperDuels.count)
                    refs.streak += 1
                    if (refs.streak > refs.bestStreak) refs.bestStreak = refs.streak
                    refs.prefs?.edit()?.putInt("duel_wins", refs.duelWins)?.apply()
                    saveSeen()
                    refs.duelIndex = refs.duelWins
                    PaperSfx.play("chime", 0.9f, 1f)
                }
                openRecruit()
            }

            /** 图鉴：四类纸牌一页一张，收集度用纸数字写在页脚 */
            fun openCodex(startCat: Int = 0) {
                refs.screen = Screen.CODEX
                refs.cards?.hideAll()
                refs.hand?.setVisible(false)
                refs.book?.close()
                refs.tutorial?.close()
                refs.codex?.open(startCat)
                PaperSfx.play("fold", 0.8f, 1f)
            }

            fun closeCodex() {
                refs.codex?.close()
                backToSelect()
            }

            /** 教学三页：翻完落一个 tut_done，之后从「教学」牌随时重看 */
            fun openTutorial(start: Int = 0) {
                refs.chapterTimer = 0f
                refs.screen = Screen.TUTORIAL
                refs.cards?.hideAll()
                refs.hand?.setVisible(false)
                refs.book?.close()
                refs.codex?.close()
                refs.tutorial?.open(start)
                PaperSfx.play("fold", 0.7f, 1.05f)
            }

            fun nextTutorial() {
                val t = refs.tutorial ?: return
                if (t.next()) {
                    t.close()
                    refs.screen = Screen.SELECT
                    refs.cards?.showSelect(refs.selected)
                    refs.prefs?.edit()?.putBoolean("tut_done", true)?.apply()
                    // 教学看完 = 按键认全了：以后进战斗不再摆四张手牌，手柄直接上
                    refs.hintLearned = true
                    refs.prefs?.edit()?.putBoolean("hint_learned", true)?.apply()
                    PaperSfx.play("fold", 0.7f, 1.1f)
                }
            }

            /** 「关闭」钮：不看教学也能直接进选将，落 tut_done 免得下次又被挡住 */
            fun closeTutorial() {
                refs.tutorial?.close()
                refs.screen = Screen.SELECT
                refs.cards?.showSelect(refs.selected)
                refs.prefs?.edit()?.putBoolean("tut_done", true)?.apply()
                refs.tutorial?.let { refs.chapterTimer = 0f }
                PaperSfx.play("fold", 0.7f, 0.95f)
            }

            /** 视角：平视 <-> 45° 俯瞰；定位：案头 / 眼前 / 近观 */
            fun toggleView() {
                refs.view?.toggleTop()
                PaperSfx.play("fold", 0.6f, if (refs.view?.top == true) 0.92f else 1.18f)
            }

            fun cyclePlace() {
                refs.view?.cyclePlace()
                PaperSfx.play("fold", 0.6f, 1.05f)
            }

            /** 表演模式：收起手牌/提示/标题，自动演武，适合录屏与路演循环播放 */
            fun openShowcase() {
                android.util.Log.i("PaperStage", "showcase on")
                if (duel.phase != PaperDuel.Phase.FIGHT) refs.advance?.invoke()
                // 表演模式必须是"干净舞台"：图鉴/教学/册页一律收起，否则纸页会盖在纸城上
                refs.codex?.close()
                refs.tutorial?.close()
                refs.book?.close()
                refs.goalCard?.let { c -> runCatching { c.destroy() } }
                refs.goalCard = null
                refs.showcase = true
                refs.cards?.hideAll()
                refs.hand?.setVisible(false)
                refs.screen = Screen.FIGHT
                refs.resultTimer = 0f
                refs.prefs?.edit()?.putBoolean("showcase", true)?.apply()
                PaperSfx.play("chime", 0.8f, 1f)
            }

            fun exitShowcase() {
                refs.showcase = false
                refs.screen = Screen.PAUSE
                refs.cards?.showPause()
                refs.hand?.setVisible(false)
                PaperSfx.play("fold", 0.6f, 0.9f)
            }

            fun openPause() {
                if (refs.screen != Screen.FIGHT) return
                refs.screen = Screen.PAUSE
                refs.cards?.duelMode = false
                refs.cards?.showPause()
                PaperSfx.play("fold", 0.7f, 0.9f)
            }

            fun resumeFight() {
                if (refs.screen != Screen.PAUSE) return
                refs.screen = Screen.FIGHT
                refs.cards?.hideAll()
                refs.hand?.setVisible(true)
                PaperSfx.play("fold", 0.6f, 1.2f)
            }


            /** 章卡：进章先看牌。实体用完即毁（MeshResource 不能跨实体复用） */
            fun showCard(index: Int, finale: Boolean) {
                refs.chapterCard?.let { c -> runCatching { c.destroy() } }
                refs.chapterCard = null
                val card = try {
                    if (finale) PaperStory.finale(Vector3(0f, STORY_Y, STORY_Z), FINALE_W)
                    else PaperStory.card(index, Vector3(0f, STORY_Y, STORY_Z), CHAPTER_W)
                } catch (t: Throwable) {
                    android.util.Log.e("PaperStage", "chapter card failed", t)
                    null
                }
                refs.chapterCard = card
                card?.let { content.addEntity(it) }
            }

            /** 进第 index 章：摆章卡，敌方血量与时长按原版 story.json */
fun startChapter(index: Int) {
                refs.chapter = index.coerceIn(0, PaperStory.count - 1)
                refs.chapterTimer = 0f
                refs.resultTimer = 0f
                val ch = PaperStory.CHAPTERS[refs.chapter]
                val tier = PaperStory.tierOf(refs.chapter)
                refs.heroSeen.add(refs.selected)
                refs.mapSeen.add(ch.mapIdx)
                saveSeen()
                refs.fightClock = 0f
                refs.screen = Screen.CHAPTER
                refs.cards?.hideAll()
                refs.hand?.setVisible(false)
                duel.newChapter(refs.selected, ch.enemyIdx, ch.hp, ch.seconds, tier, refs.chapter)
                refs.lastPhase = PaperDuel.Phase.FIGHT
                rebuildTroops()
                buildMap(ch.mapIdx)
                applyMood(tier, ch.mapIdx)
                showCard(refs.chapter, false)
                PaperSfx.play("guard", 0.7f, 0.85f)
            }

            /** 章卡收走，正式开打 */
            fun beginFight() {
                refs.chapterTimer = 0f
                refs.resultTimer = 0f
                refs.fightClock = 0f
                refs.chapterCard?.let { c -> runCatching { c.destroy() } }
                refs.chapterCard = null
                refs.screen = Screen.FIGHT
                refs.cards?.hideAll()
                refs.hand?.setVisible(true)
                refs.lastPhase = PaperDuel.Phase.FIGHT
                PaperSfx.play("swing", 0.6f, 0.8f)
                // 第一次实战：五步手把手，做完全部落盘，之后不再打扰
                if (refs.prefs?.getBoolean("coach_done", false) != true) refs.coach?.start()
            }

            /** 结算之后：赢了进下一章，输了重打本章，第六章赢了出通关牌 */
            fun advanceFromResult() {
                if (refs.mode == 1) {
                    recruitAdvance()
                    return
                }
                when (duel.phase) {
                    PaperDuel.Phase.WIN -> {
                        val used = refs.fightClock.toInt()
                        if (used > 0 && (refs.bestClear <= 0 || used < refs.bestClear)) {
                            refs.bestClear = used
                            saveSeen()
                        }
                        if (refs.chapter >= PaperStory.count - 1) {
                            refs.screen = Screen.FINALE
                            refs.chapterTimer = 0f
                            refs.cards?.hideAll()
                            refs.hand?.setVisible(false)
                            showCard(0, true)
                            PaperSfx.play("win", 1f, 1f)
                        } else {
                            startChapter(refs.chapter + 1)
                        }
                    }
                    PaperDuel.Phase.LOSE -> startChapter(refs.chapter)
                    else -> Unit
                }
            }

            /**
             * 射线点到东西就交给它，返回 true 表示这次按键已被 UI 消费。
             * trigger / A 在 UI 界面本来也只是"继续"，所以不用额外加一个点选键。
             */
            fun clickAtHover(): Boolean {
                val id = refs.ray?.hitId ?: return false
                when {
                    id == "pageL" -> {
                        if (refs.screen != Screen.SELECT) return false
                        refs.cards?.turnPage(-1)
                        PaperSfx.play("fold", 0.5f, 1.25f)
                        return true
                    }
                    id == "pageR" -> {
                        if (refs.screen != Screen.SELECT) return false
                        refs.cards?.turnPage(1)
                        PaperSfx.play("fold", 0.5f, 0.95f)
                        return true
                    }
                    id == "bookL" -> {
                        refs.book?.turn(-1)
                        PaperSfx.play("fold", 0.5f, 1.2f)
                        return true
                    }
                    id == "bookR" -> {
                        refs.book?.turn(1)
                        PaperSfx.play("fold", 0.5f, 0.95f)
                        return true
                    }
                    id.startsWith("hero") -> {
                        if (refs.screen != Screen.SELECT) return false
                        val i = refs.cards?.heroAt(id) ?: -1
                        if (i < 0) return false
                        refs.selected = i.coerceIn(0, PaperDuel.HEROES.lastIndex)
                        startChapter(0)
                        return true
                    }
                    id == "duelCard" -> {
                        if (refs.screen != Screen.RECRUIT) return false
                        if (refs.duelIndex >= PaperDuels.count) {
                            refs.duelWins = 0
                            refs.duelIndex = 0
                            refs.prefs?.edit()?.putInt("duel_wins", 0)?.apply()
                            openRecruit()
                            return true
                        }
                        startDuel(refs.duelIndex)
                        return true
                    }
                    id == "chapter" -> {
                        if (refs.screen != Screen.CHAPTER) return false
                        beginFight()
                        return true
                    }
                    id == "finale" -> {
                        if (refs.screen != Screen.FINALE) return false
                        backToSelect()
                        return true
                    }
                    id == "result" -> {
                        // 暂停牌整块就是"继续"：指上去扣扳机即回到战斗
                        if (refs.screen == Screen.PAUSE) {
                            resumeFight()
                            return true
                        }
                        if (refs.screen != Screen.FIGHT || duel.phase == PaperDuel.Phase.FIGHT) return false
                        advanceFromResult()
                        return true
                    }
                    id == "codex" -> {
                        if (refs.screen != Screen.SELECT) return false
                        openCodex(0)
                        return true
                    }
                    id == "tutEntry" -> {
                        if (refs.screen != Screen.SELECT) return false
                        openTutorial(0)
                        return true
                    }
                    id == "view" -> {
                        toggleView()
                        return true
                    }
                    id == "place" -> {
                        cyclePlace()
                        return true
                    }
                    id == "panel" -> {
                        // 熟手收起整个 HUD：提示牌、手牌、右侧 dock 全退场，只剩一颗「显示面板」
                        refs.uiHidden = !refs.uiHidden
                        // 主动点「显示面板」= 想把按键提示叫回来，那就把"教过就收"也解除一次
                        if (!refs.uiHidden) {
                            refs.hintLearned = false
                            refs.prefs?.edit()?.putBoolean("hint_learned", false)?.apply()
                            if (refs.screen == Screen.FIGHT) refs.hand?.setVisible(true)
                        }
                        PaperSfx.play("fold", 0.7f, 1.06f)
                        android.util.Log.i("PaperStage", "panel hidden=" + refs.uiHidden)
                        return true
                    }
                    id == "showcase" -> {
                        if (refs.screen != Screen.PAUSE) return false
                        openShowcase()
                        return true
                    }
                    id == "tut" -> {
                        if (refs.screen != Screen.TUTORIAL) return false
                        nextTutorial()
                        return true
                    }
                    id == "tutNext" -> {
                        if (refs.screen != Screen.TUTORIAL) return false
                        nextTutorial()
                        return true
                    }
                    id == "tutClose" -> {
                        if (refs.screen != Screen.TUTORIAL) return false
                        closeTutorial()
                        return true
                    }
                    id == "codexBack" -> {
                        if (refs.screen != Screen.CODEX) return false
                        closeCodex()
                        return true
                    }
                    id.startsWith("cx") || id == "codexL" || id == "codexR" -> {
                        if (refs.screen != Screen.CODEX) return false
                        return refs.codex?.click(id) ?: false
                    }
                    id == "forge" -> {
                        if (refs.screen != Screen.SELECT) return false
                        openForge()
                        return true
                    }
                    id == "forgeGo" -> {
                        if (refs.screen != Screen.FORGE) return false
                        applyForge()
                        return true
                    }
                    id.startsWith("chipR") || id.startsWith("chipB") -> {
                        if (refs.screen != Screen.FORGE) return false
                        return refs.forge?.click(id) ?: false
                    }
                }
                return false
            }

            // 手柄：A/扳机=进攻（选将=出战），握把=格挡，B/摇杆按下=闪避，X=绝技，Y=推进
            // 表演模式里任意键先退出；教学页任意键翻页；图鉴用左右摇杆翻页
            PaperInput.start(
                onAttack = {
                    if (refs.showcase) { exitShowcase() }
                    else if (!clickAtHover()) {
                        when (refs.screen) {
                            Screen.TUTORIAL -> nextTutorial()
                            Screen.CODEX -> refs.codex?.turn(1)
                            Screen.SELECT -> startChapter(0)
                            Screen.CHAPTER -> beginFight()
                            Screen.FINALE -> backToSelect()
                            Screen.ROSTER -> refs.book?.turn(1)
                            Screen.RECRUIT -> startDuel(refs.duelIndex)
                            Screen.PAUSE -> resumeFight()
                            Screen.ARMS -> equipCurrentWeapon()
                            Screen.FORGE -> Unit
                            Screen.FIGHT -> {
                                if (duel.phase != PaperDuel.Phase.FIGHT) advanceFromResult()
                                else {
                                    refs.hand?.play(0)
                                    duel.attack()
                                }
                            }
                        }
                    }
                },
                onGuard = {
                    when {
                        refs.showcase -> exitShowcase()
                        refs.screen == Screen.TUTORIAL -> nextTutorial()
                        refs.screen == Screen.CODEX -> refs.codex?.turn(1)
                        // 选将界面握把 = 兵器谱；册页里握把 = 返回
                        refs.screen == Screen.SELECT -> openBook(false)
                        refs.screen == Screen.ROSTER || refs.screen == Screen.ARMS -> closeBook()
                        refs.screen == Screen.FIGHT && duel.phase == PaperDuel.Phase.FIGHT -> {
                            refs.hand?.play(1); duel.guard()
                        }
                    }
                },
                onDodge = {
                    when {
                        refs.showcase -> exitShowcase()
                        refs.screen == Screen.TUTORIAL -> nextTutorial()
                        refs.screen == Screen.CODEX -> closeCodex()
                        refs.screen == Screen.SELECT -> openForge()
                        refs.screen == Screen.FORGE -> closeForge()
                        refs.screen == Screen.ROSTER || refs.screen == Screen.ARMS ||
                            refs.screen == Screen.RECRUIT || refs.screen == Screen.PAUSE -> backToSelect()
                        refs.screen == Screen.FINALE -> backToSelect()
                        refs.screen == Screen.FIGHT && duel.phase == PaperDuel.Phase.FIGHT -> {
                            refs.hand?.play(2); duel.dodge()
                        }
                    }
                },
                onSpecial = {
                    when {
                        refs.showcase -> exitShowcase()
                        refs.screen == Screen.TUTORIAL -> nextTutorial()
                        refs.screen == Screen.CODEX -> closeCodex()
                        refs.screen == Screen.SELECT -> openBook(true)
                        refs.screen == Screen.CHAPTER -> beginFight()
                        refs.screen == Screen.ROSTER || refs.screen == Screen.ARMS -> refs.book?.turn(1)
                        refs.screen == Screen.RECRUIT || refs.screen == Screen.PAUSE -> backToSelect()
                        refs.screen == Screen.FIGHT && duel.phase == PaperDuel.Phase.FIGHT -> {
                            refs.hand?.play(3)
                            if (duel.specialReady) duel.special()
                        }
                    }
                },
                onRestart = {
                    when {
                        refs.showcase -> exitShowcase()
                        refs.screen == Screen.TUTORIAL -> nextTutorial()
                        refs.screen == Screen.CODEX -> closeCodex()
                        refs.screen == Screen.SELECT -> openRecruit()
                        refs.screen == Screen.CHAPTER -> beginFight()
                        refs.screen == Screen.FINALE -> backToSelect()
                        refs.screen == Screen.FIGHT -> openPause()
                        refs.screen == Screen.PAUSE -> resumeFight()
                        refs.screen == Screen.FORGE -> closeForge()
                        refs.screen == Screen.ROSTER || refs.screen == Screen.ARMS ||
                            refs.screen == Screen.RECRUIT -> backToSelect()
                    }
                },
                onJump = {
                    when {
                        refs.showcase -> exitShowcase()
                        refs.screen == Screen.TUTORIAL -> nextTutorial()
                        refs.screen == Screen.CHAPTER -> beginFight()
                        refs.screen == Screen.PAUSE -> resumeFight()
                        refs.screen == Screen.FIGHT && duel.phase == PaperDuel.Phase.FIGHT -> {
                            refs.hand?.play(2)
                            duel.jump()
                        }
                    }
                },
                onPrev = {
                    when (refs.screen) {
                        Screen.CODEX -> refs.codex?.turn(-1)
                        Screen.SELECT -> { refs.cards?.turnPage(-1); PaperSfx.play("fold", 0.5f, 1.2f) }
                        Screen.ROSTER, Screen.ARMS -> { refs.book?.turn(-1); PaperSfx.play("fold", 0.5f, 1.2f) }
                        else -> Unit
                    }
                },
                onNext = {
                    when (refs.screen) {
                        Screen.CODEX -> refs.codex?.turn(1)
                        Screen.SELECT -> { refs.cards?.turnPage(1); PaperSfx.play("fold", 0.5f, 0.95f) }
                        Screen.ROSTER, Screen.ARMS -> { refs.book?.turn(1); PaperSfx.play("fold", 0.5f, 0.95f) }
                        else -> Unit
                    }
                },
                // 两只手同时按下摇杆 = 静音开关；双手握把让给捏合缩放，不再兼任静音
                onMute = {
                    val m = PaperMusic.toggleMute()
                    PaperSfx.play("guard", 0.6f, if (m) 0.7f else 1.5f)
                },
            )

            refs.startFight = { startChapter(0) }
            refs.beginFight = { beginFight() }
            refs.advance = { advanceFromResult() }

            // 开局先进选将界面；第一次来先看三页教学
            refs.screen = Screen.SELECT
            refs.cards?.showSelect(refs.selected)
            val firstRun = refs.prefs?.getBoolean("tut_done", false) != true
            if (firstRun && CHROME_PREVIEW == 0) openTutorial(0)
            if (FORGE_PREVIEW) openForge()
            if (CHROME_PREVIEW == 1) openCodex(0)
            if (CHROME_PREVIEW == 2) openTutorial(0)
            if (CHROME_PREVIEW == 3) openShowcase()
            if (CHROME_PREVIEW == 4) refs.view?.toggleTop()
            syncScene(duel, refs, 0.016f)

            // 真正的驱动：主线程 Handler 30Hz。2D 内容不显示时 Compose 的帧循环和
            // SpatialView 的 update 都可能不被调用，只有这里能保证战斗在走。
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            val ticker = object : Runnable {
                private var last = 0L
                private var dbg = 0
                override fun run() {
                    // 一帧里任何子系统抛异常，都不能让整个 tick 停掉：
                    // 停掉的表现就是"画面还挂着、怎么按都没反应"（上一轮审核驳回的那个现象）。
                    try {
                    dbg++
                    if (dbg % 60 == 0) {
                        val ty = refs.title?.components?.get(TransformComponent::class.java)?.position?.y ?: -99f
                        android.util.Log.i(
                            "PaperStage",
                            "dbg screen=" + refs.screen + " show=" + refs.showcase + " ty=" + ty +
                                " stage=" + refs.previewStage + " top=" + (refs.view?.top == true) +
                                " lane=" + java.lang.String.format("%.3f", duel.laneX) +
                                " roof=" + duel.onRoof + " coach=" + (refs.coach?.step ?: -9),
                        )
                    }
                    val now = System.nanoTime()
                    val dt = if (last == 0L) 0.033f
                    else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    last = now
                    // BGM 路由：原版 fight/demo 放战斗曲，其余放世界曲
                    PaperMusic.route(
                        if (refs.screen == Screen.FIGHT || refs.screen == Screen.PAUSE) PaperMusic.BATTLE
                        else PaperMusic.WORLD
                    )
                    PaperMusic.update(dt)

                    // 取证巡演：2s 图鉴 → 10s 教学第二页 → 18s 第三页 → 26s 表演 → 34s 俯视
                    if (CHROME_PREVIEW == 9) {
                        refs.tourClock += dt
                        val t = refs.tourClock
                        when {
                            refs.previewStage == 0 && t > 1f -> { openCodex(0); refs.previewStage = 1 }
                            refs.previewStage == 1 && t > 9f -> { openTutorial(0); refs.previewStage = 2 }
                            refs.previewStage == 2 && t > 17f -> { openTutorial(2); refs.previewStage = 3 }
                            refs.previewStage == 3 && t > 25f -> { openShowcase(); refs.previewStage = 4 }
                            refs.previewStage == 4 && t > 38f -> {
                                refs.view?.toggleTop()
                                refs.chapterCard?.let { c -> runCatching { c.destroy() } }
                                refs.chapterCard = null
                                refs.screen = Screen.FIGHT
                                refs.previewStage = 5
                            }
                        }
                    }

                    // 视角与定位：只动 world 容器，纸牌 UI 保持正对观众
                    refs.view?.apply(world, dt)
                    // 摇杆上下 = 连续缩放；双手各握一个把前后拉 = VR 里的捏合缩放
                    val sy = PaperInput.stick().second
                    if ((refs.screen == Screen.FIGHT || refs.screen == Screen.SELECT) && kotlin.math.abs(sy) > 0.55f) {
                        refs.view?.zoomBy(sy * dt * 0.55f)
                    }
                    val gd = PaperInput.gripDistance()
                    if (PaperInput.bothGrip && gd != null && gd > 0.02f) {
                        val lastD = refs.pinchDist
                        if (lastD > 0.02f) refs.view?.zoomBy((gd / lastD - 1f) * 1.6f)
                        refs.pinchDist = gd
                    } else {
                        refs.pinchDist = 0f
                    }

                    // 入口牌 / 底部纸牌：按屏幕收放（纸牌 isVisible 不可靠，一律用位移）
                    fun lay(e: Entity?, on: Boolean, x: Float, y: Float, z: Float = 0.235f) {
                        e?.components[TransformComponent::class.java]?.setPosition(
                            Vector3(x, if (on) y else y - 3f, z)
                        )
                    }
                    val onSelect = refs.screen == Screen.SELECT && !refs.showcase && !refs.uiHidden
                    lay(refs.codexEntry, onSelect, -0.270f, 0.340f)
                    lay(refs.tutEntry, onSelect, 0.270f, 0.340f)
                    val onPlay = (refs.screen == Screen.FIGHT || refs.screen == Screen.SELECT ||
                        refs.screen == Screen.PAUSE) && !refs.showcase && !refs.uiHidden
                    lay(refs.viewPlate, onPlay, 0.315f, -0.280f)
                    lay(refs.placePlate, onPlay, 0.315f, -0.345f)
                    // 面板开关：收起后整个 HUD 退场，只留一颗「显示面板」钮
                    val dockable = (refs.screen == Screen.FIGHT || refs.screen == Screen.SELECT ||
                        refs.screen == Screen.PAUSE) && !refs.showcase
                    lay(refs.panelHidePlate, dockable && !refs.uiHidden, 0.315f, -0.215f)
                    lay(refs.panelShowPlate, dockable && refs.uiHidden, 0.315f, -0.215f)
                    lay(refs.showcasePlate, refs.screen == Screen.PAUSE, 0f, -0.250f)
                    lay(refs.recordPlate, refs.screen == Screen.RECRUIT, 0f, -0.300f)
                    // 教学页：继续 / 关闭两颗纸钮跟着纸牌一起出现
                    val onTut = refs.screen == Screen.TUTORIAL
                    lay(refs.tutNextPlate, onTut, 0.180f, TUT_BTN_Y)
                    lay(refs.tutClosePlate, onTut, -0.180f, TUT_BTN_Y)
                    // 表演模式 / 图鉴 / 教学 / 战斗：收起标题与提示牌，别和纸牌、纸将打架
                    val plain = !refs.showcase && !refs.uiHidden &&
                        refs.screen != Screen.CODEX && refs.screen != Screen.TUTORIAL &&
                        refs.screen != Screen.FIGHT
                    lay(refs.title, plain, 0f, TITLE_Y, PLATE_Z)
                    lay(refs.hint, plain, 0f, HINT_Y, 0.26f)
                    // 手牌只在战斗里出现，且"学过就收"：看完教学后默认不摆，手柄按键直接接管
                    if (refs.screen == Screen.FIGHT) {
                        refs.hand?.setVisible(!refs.uiHidden && !refs.hintLearned)
                    }
                    if (refs.showcase) {
                        refs.hand?.setVisible(false)
                        refs.cards?.hideAll()
                    }
                    // 会武页脚：当前连胜 / 最快通关
                    if (refs.screen == Screen.RECRUIT) {
                        refs.digits?.show(refs.streak.toString(), 0.240f, -0.262f, 0.235f, 0.060f)
                        refs.digitsB?.show(refs.bestClear.toString(), 0.240f, -0.340f, 0.235f, 0.060f)
                    } else if (refs.screen != Screen.CODEX && refs.screen != Screen.TUTORIAL) {
                        refs.digits?.clear()
                        refs.digitsB?.clear()
                    }

                    // 入口牌只在选将页：靠位置收起（纸牌实体的 isVisible 不一定生效）
                    refs.forgeEntry?.components[TransformComponent::class.java]?.setPosition(
                        Vector3(
                            FORGE_ENTRY_X,
                            FORGE_ENTRY_Y + if (refs.screen == Screen.SELECT) 0f else -3f,
                            0.235f,
                        )
                    )
                    if (FORGE_PREVIEW && refs.screen == Screen.FORGE) {
                        refs.forgePreviewTimer += dt
                        if (refs.forgePreviewTimer > 4f) applyForge()
                    }
                    if (refs.screen == Screen.SELECT) {
                        // 没有手柄（模拟器 / 纯手势设备）时，选将界面停 3 秒自动进第一章
                        refs.selectElapsed += dt
                        if ((PaperInput.idleFor(6000L) || FORCE_DEMO) && refs.selectElapsed > 3f) {
                            refs.startFight?.invoke()
                        }
                    }
                    if (refs.screen == Screen.CHAPTER) {
                        // 章卡停留：手柄按 A/Y 立刻开打；没有手柄就 3.4 秒自动收牌
                        refs.chapterTimer += dt
                        if ((PaperInput.idleFor(6000L) || FORCE_DEMO) && refs.chapterTimer > 3.4f) {
                            refs.beginFight?.invoke()
                        }
                    }
                    if (refs.screen == Screen.TUTORIAL) {
                        // 没人按键就 4.5 秒翻一页（五页约 22 秒自动进选将）。
                        // 页脚也写了「扣扳机继续」，三个入口并存——翻页按钮 / 任意键 / 计时。
                        refs.chapterTimer += dt
                        if (refs.chapterTimer > 4.5f) {
                            refs.chapterTimer = 0f
                            nextTutorial()
                        }
                    }
                    if (refs.screen == Screen.FIGHT) {
                        // 自动演示只在"根本没有可用手柄"时跑（模拟器 / 纯手势）。
                        // 真机上玩家发呆 6 秒不再抢操作——这是 1.0.9 修掉的手感问题。
                        // FORCE_DEMO 仅供取证构建临时打开。
                        if (refs.showcase || !PaperInput.active || FORCE_DEMO) {
                            refs.demoTimer += dt
                            if (refs.demoTimer > 0.62f) {
                                refs.demoTimer = 0f
                                refs.demoHits++
                                // 格挡 / 闪避 / 走位 / 登楼 / 进攻轮着来，画面里能看到全部动作
                                when {
                                    refs.demoHits % 11 == 4 -> { refs.hand?.play(2); duel.jump() }
                                    refs.demoHits % 9 == 2 -> {
                                        refs.demoLane = when (refs.demoHits % 27) {
                                            2 -> 1f
                                            11 -> -1f
                                            20 -> 1f
                                            else -> 0f
                                        }
                                    }
                                    refs.demoHits % 7 == 3 -> { refs.hand?.play(2); duel.dodge() }
                                    refs.demoHits % 3 == 1 -> { refs.hand?.play(1); duel.guard() }
                                    refs.demoHits % 6 == 0 -> { refs.hand?.play(3); duel.special() }
                                    else -> { refs.hand?.play(0); duel.attack() }
                                }
                            }
                        }
                        // 摇杆左右 = 走位：推住就横着挪，松手停在原地（真手柄走模拟量）
                        if (duel.phase == PaperDuel.Phase.FIGHT) {
                            val stickX = PaperInput.stick().first
                            duel.strafe(if (kotlin.math.abs(stickX) > 0.18f) stickX else refs.demoLane * 0.9f, dt)
                        }
                        // 原版手感：按住攻击键就连续出招，节奏由兵器 period 控制
                        if (PaperInput.active && PaperInput.attackHeld && duel.phase == PaperDuel.Phase.FIGHT) {
                            duel.attack()
                        }
                        duel.tick(dt)
                        // 手把手教学：只有真做出动作才翻下一张
                        if (!refs.showcase) {
                            if (refs.coach?.update(duel, dt) == true) PaperSfx.play("chime", 0.7f, 1.1f)
                            if (refs.coach?.finished == true) {
                                refs.prefs?.edit()?.putBoolean("coach_done", true)?.apply()
                            }
                        }
                        refs.fightClock += dt
                        if (duel.phase != PaperDuel.Phase.FIGHT) {
                            refs.resultTimer += dt
                            if ((refs.showcase && refs.resultTimer > 2.4f) ||
                                ((PaperInput.idleFor(6000L) || FORCE_DEMO) && refs.resultTimer > 3.6f)
                            ) {
                                refs.advance?.invoke()
                            }
                        }
                    }
                    drainEvents(duel, refs)
                    if (refs.screen != Screen.FIGHT) refs.coach?.close()
                    // 兵种弹道：ArmyField 记一条，这边画一枚纸条
                    while (true) {
                        val shot = duel.army.shots.removeFirstOrNull() ?: break
                        refs.skillFx?.shot(shot.fromX, shot.toX, GROUND_Y + 0.075f, 0.150f, shot.ranged)
                    }
                    refs.skillFx?.update(dt)
                    // 手柄射线：先收集这一帧可点的纸牌，再交给射线求交
                    refs.ray?.let { ray ->
                        val targets = ArrayList<PaperRay.Target>(8)
                        refs.cards?.targets()?.let { targets.addAll(it) }
                        refs.cards?.resultTarget()?.let { targets.add(it) }
                        refs.book?.targets()?.let { targets.addAll(it) }
                        if (refs.screen == Screen.FORGE) refs.forge?.targets()?.let { targets.addAll(it) }
                        if (refs.screen == Screen.SELECT && refs.forgeEntry != null) {
                            targets.add(
                                PaperRay.Target(
                                    "forge",
                                    Vector3(FORGE_ENTRY_X, FORGE_ENTRY_Y, 0.235f),
                                    FORGE_ENTRY_W / 2f,
                                    FORGE_ENTRY_W * 180f / 360f / 2f,
                                )
                            )
                        }
                        if (refs.screen == Screen.SELECT) {
                            targets.add(
                                PaperRay.Target("codex", Vector3(-0.270f, 0.340f, 0.235f), 0.110f, 0.055f)
                            )
                            targets.add(
                                PaperRay.Target("tutEntry", Vector3(0.270f, 0.340f, 0.235f), 0.110f, 0.055f)
                            )
                        }
                        val dock = refs.screen == Screen.FIGHT || refs.screen == Screen.SELECT ||
                            refs.screen == Screen.PAUSE
                        if (dock && !refs.showcase) {
                            targets.add(
                                PaperRay.Target("view", Vector3(0.315f, -0.280f, 0.235f), 0.100f, 0.0467f)
                            )
                            targets.add(
                                PaperRay.Target("place", Vector3(0.315f, -0.345f, 0.235f), 0.100f, 0.0467f)
                            )
                            targets.add(
                                PaperRay.Target("panel", Vector3(0.315f, -0.215f, 0.235f), 0.075f, 0.030f)
                            )
                        }
                        if (refs.screen == Screen.PAUSE) {
                            targets.add(
                                PaperRay.Target("showcase", Vector3(0f, -0.250f, 0.235f), 0.150f, 0.0554f)
                            )
                        }
                        if (refs.screen == Screen.CODEX) refs.codex?.targets()?.let { targets.addAll(it) }
                        if (refs.screen == Screen.TUTORIAL) refs.tutorial?.targets()?.let { targets.addAll(it) }
                        if (refs.screen == Screen.TUTORIAL) {
                            // 纸钮比看起来更好点：命中框放大到 0.13×0.052
                            targets.add(PaperRay.Target("tutNext", Vector3(0.180f, TUT_BTN_Y, 0.235f), 0.130f, 0.052f))
                            targets.add(PaperRay.Target("tutClose", Vector3(-0.180f, TUT_BTN_Y, 0.235f), 0.130f, 0.052f))
                        }
                        if (refs.screen == Screen.CHAPTER && refs.chapterCard != null) {
                            targets.add(
                                PaperRay.Target(
                                    "chapter",
                                    Vector3(0f, STORY_Y, STORY_Z),
                                    CHAPTER_W / 2f,
                                    CHAPTER_W * 420f / 720f / 2f,
                                )
                            )
                        }
                        if (refs.screen == Screen.FINALE && refs.chapterCard != null) {
                            targets.add(
                                PaperRay.Target("finale", Vector3(0f, STORY_Y, STORY_Z), FINALE_W / 2f, FINALE_W / 4f)
                            )
                        }
                        ray.update(targets)
                        if (refs.screen == Screen.SELECT) {
                            val id = ray.hitId
                            refs.cards?.setHover(if (id != null) refs.cards?.heroAt(id) ?: -1 else -1)
                        }
                    }
                    refs.float?.update(dt)
                    refs.hand?.update(dt)
                    if (refs.goalTimer > 0f) {
                        refs.goalTimer -= dt
                        if (refs.goalTimer <= 0f) {
                            refs.goalCard?.let { c -> runCatching { c.destroy() } }
                            refs.goalCard = null
                        }
                    }
                    syncScene(duel, refs, dt)
                    } catch (t: Throwable) {
                        android.util.Log.e("PaperStage", "tick failed: ${t.message}", t)
                    }
                    main.postDelayed(this, 33)
                }
            }
            main.post(ticker)
        },

        update = { _, _ -> Unit },
    )
}

/** 把逻辑层攒下的反馈事件翻译成音效与飘字 */
private fun drainEvents(duel: PaperDuel, refs: StageRefs) {
    val float = refs.float
    while (true) {
        val ev = duel.events.removeFirstOrNull() ?: break
        when (ev.kind) {
            PaperDuel.Kind.SPECIAL -> {
                PaperSfx.play("swing", 0.9f, 1f)
                // 绝技的纸片走事件，不挂在手柄回调上：自动演示也调 special()，两条路径都要有
                refs.skillFx?.cast(duel.skill, PLAYER_X, GROUND_Y + 0.105f, 0.150f, 1f)
            }
            PaperDuel.Kind.HIT_ENEMY -> {
                PaperSfx.play("strike", 0.95f, 1f + (duel.combo.coerceAtMost(6) * 0.02f))
                PaperHaptics.light()
                float?.spawn("-${ev.value}", ENEMY_X, FLOAT_Y, FLOAT_Z, 0.030f)
                if (duel.combo >= 2) {
                    float?.spawn("x${duel.combo}", ENEMY_X - 0.055f, FLOAT_Y + 0.035f, FLOAT_Z, 0.022f)
                }
            }
            PaperDuel.Kind.HIT_PLAYER -> {
                PaperSfx.play("strike", 0.85f, 0.86f)
                float?.spawn("-${ev.value}", PLAYER_X, FLOAT_Y, FLOAT_Z, 0.030f)
            }
            PaperDuel.Kind.GUARD -> PaperSfx.play("guard", 0.9f, 1f)
            PaperDuel.Kind.PERFECT -> {
                PaperSfx.play("guard", 1f, 1.5f)
                PaperHaptics.perfect()
                float?.spawn("x", PLAYER_X, FLOAT_Y, FLOAT_Z, 0.018f)
            }
            PaperDuel.Kind.DODGE -> PaperSfx.play("swing", 0.45f, 0.75f)
            PaperDuel.Kind.BREAK_ENEMY, PaperDuel.Kind.BREAK_PLAYER -> {
                PaperSfx.play("break", 0.9f, 1f)
                PaperHaptics.heavy()
            }
            PaperDuel.Kind.GOAL -> {
                PaperSfx.play("win", 0.55f, 1.45f)
                refs.float?.spawn("x", PLAYER_X, FLOAT_Y + 0.055f, FLOAT_Z, 0.020f)
                refs.goalCard?.let { c -> runCatching { c.destroy() } }
                val card = try {
                    PaperLabel.create(
                        asset = "asset://ui/goal_done.png",
                        width = 0.26f,
                        height = 0.26f / 4f,
                        position = Vector3(0f, 0.02f, 0.24f),
                    )
                } catch (t: Throwable) {
                    android.util.Log.w("PaperStage", "goal card failed: ${t.message}")
                    null
                }
                refs.goalCard = card
                // 牌要挂进场景：drainEvents 拿不到 content，改用 refs 里存的挂载函数
                refs.attach?.invoke(card)
                refs.goalTimer = 1.8f
            }
            PaperDuel.Kind.WIN -> PaperSfx.play("win", 0.9f, 1f)
            PaperDuel.Kind.LOSE -> PaperSfx.play("lose", 0.9f, 1f)
        }
    }
}

/** 把逻辑状态翻译成实体变换：这是整个移植里唯一"每帧要跑"的桥 */
private fun syncScene(duel: PaperDuel, refs: StageRefs, dt: Float) {
    val p = refs.player ?: return
    val e = refs.enemy ?: return

    // 选中的武将换了就换纸模：原版十五位每位一套逐件纸模，选谁就长谁的样子
    p.showHero(heroModelKey(duel.heroIndex))
    e.showHero(heroModelKey(duel.enemyHeroIndex))

    if (refs.screen == Screen.FORGE) {
        // 捷制预览：纸将摆到中间，敌方先收起来
        e.setVisible(false)
        p.setVisible(true)
        p.place(-0.235f, GROUND_Y + 0.115f, 0.200f, 0f)
        p.poseAttack(0f, 1f)
        p.poseHit(0f, 1f)
        p.setGuardVisible(false)
        p.setSlashVisible(false)
        return
    }
    // 选将 / 章卡 / 教学 / 图鉴 / 会武：台前只留被玩家操控的那一具
    // （以前这两具一直并排站着，玩家会误以为旁边那具关羽是"卡住的"）
    val soloScreen = refs.screen == Screen.SELECT || refs.screen == Screen.CHAPTER ||
        refs.screen == Screen.TUTORIAL || refs.screen == Screen.CODEX ||
        refs.screen == Screen.ROSTER || refs.screen == Screen.ARMS || refs.screen == Screen.RECRUIT
    e.setVisible(!soloScreen)
    p.setVisible(true)
    if (soloScreen) {
        val t = (android.os.SystemClock.uptimeMillis() % 200000L) / 1000f
        // 站在纸城左前、正面朝观众：呼吸起伏 + 缓慢侧倾，一眼看出这是"活的、自己在操控的"那一个
        p.place(-0.175f, GROUND_Y, GENERAL_Z, 22f)
        p.poseAttack(0f, 1f)
        p.poseHit(0f, 1f)
        p.idle(t)
        p.setGuardVisible(false)
        p.setSlashVisible(false)
        return
    }

    if (refs.lastRound != duel.round) {
        refs.lastRound = duel.round
        p.standUp(PLAYER_FACE)
        e.standUp(ENEMY_FACE)
        refs.walls?.reset()
    }

    // 结算：胜/败各一张纸牌，第一次进入该状态时挂上去
    if (duel.phase != refs.lastPhase) {
        refs.lastPhase = duel.phase
        when (duel.phase) {
            PaperDuel.Phase.WIN -> { refs.hand?.setVisible(false); refs.resultTimer = 0f; refs.cards?.showResult(true) }
            PaperDuel.Phase.LOSE -> { refs.hand?.setVisible(false); refs.resultTimer = 0f; refs.cards?.showResult(false) }
            PaperDuel.Phase.FIGHT -> refs.cards?.hideResult()
        }
    }

    // 破纸：两面墙 + 地基 + 纸屑共用两块动态网格，每帧 CPU 解算后重写顶点
    refs.walls?.update(
        hpA = duel.playerWallHp / PaperDuel.WALL_HP,
        isBrokenA = duel.playerWallBroken,
        hpB = duel.enemyWallHp / PaperDuel.WALL_HP,
        isBrokenB = duel.enemyWallBroken,
        dt = dt,
    )

    PaperTroops.update(refs.troopsP, dt, duel.playerWallBroken, GROUND_Y)
    PaperTroops.update(refs.troopsE, dt, duel.enemyWallBroken, GROUND_Y)

    // 兵阵伤亡：一对一映射到 ArmyField 的三兵，谁的血空了谁自己倒
    fun rig(troops: List<PaperTroops.Troop>, soldiers: List<ArmyField.Soldier>) {
        soldiers.forEachIndexed { i, s ->
            val t = troops.getOrNull(i) ?: return@forEachIndexed
            if (!s.alive) PaperTroops.fall(t, GROUND_Y) else t.tint(s.ratio)
        }
    }
    rig(refs.troopsP, duel.army.player)
    rig(refs.troopsE, duel.army.enemy)

    refs.bars?.update(
        playerRatio = duel.playerHp / duel.playerMax,
        enemyRatio = duel.enemyHp / duel.enemyMax,
        timeRatio = duel.timeLeft / duel.roundSeconds,
        specialReady = duel.specialReady,
        hide = duel.phase != PaperDuel.Phase.FIGHT || refs.screen == Screen.SELECT,
    )

    val lp = duel.playerLunge
    val le = duel.enemyLunge
    val shakeP = duel.playerShake
    val shakeE = duel.enemyShake

    // 站桩 → 出招前冲 → 受击后仰，全部靠位置与欧拉角，不改网格；
    // 1.0.9 加两轴：laneX（摇杆走位）与 lift（腾身/屋脊高度）
    p.place(
        x = PLAYER_X + duel.laneX + lp * 0.028f + shakeP * 0.0035f,
        y = GROUND_Y + duel.lift,
        z = GENERAL_Z + shakeP * 0.002f,
        faceDeg = PLAYER_FACE,
    )
    e.place(
        x = ENEMY_X - le * 0.028f - shakeE * 0.0035f,
        y = GROUND_Y,
        z = GENERAL_Z - shakeE * 0.002f,
        faceDeg = ENEMY_FACE,
    )

    p.poseAttack(lp, 1f)
    e.poseAttack(le, -1f)
    p.poseHit(shakeP, 1f)
    e.poseHit(shakeE, -1f)
    // 站桩呼吸：纸模是整块网格，靠这 1.5mm 的起伏说明"人还在动"
    p.idle((android.os.SystemClock.uptimeMillis() % 200000L) / 1000f)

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

private const val PLAYER_FACE = 62f
private const val ENEMY_FACE = -118f

/**
 * 原版 generals.json 的键是 hero5…hero19，对应 data/generals.json 里的十五位武将（马超…戚继光）。
 * PICO 侧 HEROES 也是同一份顺序，所以第 i 位武将的模型键就是 hero(5 + i)。
 */
private const val HERO_MODEL_BASE = 5

private fun heroModelKey(index: Int): String = "hero" + (HERO_MODEL_BASE + index.coerceAtLeast(0))

/** 选将页顶部的「自创武将」入口牌 */
private const val FORGE_ENTRY_W = 0.220f
private const val FORGE_ENTRY_X = 0f
private const val FORGE_ENTRY_Y = 0.340f

/** 临时验证开关：直接进捷制界面，四秒后自动上阵 */
private const val FORGE_PREVIEW = false

/** 演示/取证开关：1 图鉴，2 教学，3 表演模式，4 俯视；0 = 正常进入 */
private const val CHROME_PREVIEW = 0

/** 取证构建专用：即便手柄在线也强制跑自动演示（正式包必须为 false） */
private const val FORCE_DEMO = false

/** 图鉴收集度：见过即解锁，按类别取集合大小 */
private fun unlockedCount(refs: StageRefs, cat: Int): Int = when (cat) {
    0 -> refs.heroSeen.size
    1 -> refs.armSeen.size
    2 -> refs.mapSeen.size
    else -> refs.duelSeen.size
}
