package com.paperzhan.zjs.content

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerAction
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider

/**
 * PICO 手柄绑定（非 Compose 版）。
 *
 * 6.1.9 的 2D 内容在这台机器上整块不显示，Compose 的 DisposableEffect / LaunchedEffect
 * 不一定被驱动，所以手柄监听和战斗 tick 都改由 SpatialView 的 initial/update 回调驱动，
 * 不依赖 2D 组合。
 *
 * 映射（右手为主，左手也能用；两只手同时按不冲突）：
 *  · A / 扳机      → 进攻（选将界面 = 出战确认）
 *  · 握把 Grip     → 格挡
 *  · B / 摇杆按下  → 闪避
 *  · X             → 绝技
 *  · Y             → 再战 / 换下一个对手（结算界面），选将界面 = 直接出战
 *  · 摇杆左右      → 选将界面换将
 *
 * 全部走边沿触发：只在"从松开变按下"的那一帧回调一次，避免按住连发。
 * 摇杆是模拟量，用 0.6 / 0.35 两个阈值做迟滞，避免在临界点抖动连跳。
 */
object PaperInput {

    private const val TAG = "PaperInput"

    private const val STICK_ON = 0.62f
    private const val STICK_OFF = 0.34f

    /** 手柄是否真的可用：PENDING/FAILED 视为没有手柄，可走自动演示兜底 */
    var active: Boolean = false
        private set

    /**
     * 攻击键是否处于按住状态。原版是「按住攻击连击」，边沿触发做不出这个手感，
     * 所以额外暴露按住状态，由战斗 tick 自己去调 attack()，靠 attackCd 限速。
     */
    var attackHeld: Boolean = false
        private set

    /** 双手是否都握着把：捏合缩放用，和静音手势已经分开（静音改成双摇杆按下） */
    var bothGrip: Boolean = false
        private set

    /** 最近一次真实按键的 uptime，用来判断"没人操作"而不是"没有手柄" */
    private var lastInputAt: Long = 0L

    /** 超过 ms 毫秒没人碰手柄。模拟器里有 controller 设备但永远收不到按键，靠它兜底 */
    fun idleFor(ms: Long): Boolean = SystemClock.uptimeMillis() - lastInputAt >= ms

    private var provider: ControllerTrackingProvider? = null
    private var listener: ControllerTrackingProvider.ControllerActionListener? = null

    /** 最近一帧的按键数据：摇杆是模拟量，只能从这里拿 */
    @Volatile
    private var lastAction: ControllerActionData? = null

    fun start(
        onAttack: () -> Unit,
        onGuard: () -> Unit,
        onDodge: () -> Unit,
        onSpecial: () -> Unit,
        onRestart: () -> Unit,
        onPrev: () -> Unit = {},
        onNext: () -> Unit = {},
        onMute: () -> Unit = {},
        onJump: () -> Unit = {},
    ) {
        if (provider != null) return
        val main = Handler(Looper.getMainLooper())
        val p = ControllerTrackingProvider()
        provider = p
        lastInputAt = SystemClock.uptimeMillis()

        // 上一次的按键状态，用来做边沿检测
        val prev = HashMap<String, Boolean>()
        fun edge(key: String, now: Boolean): Boolean {
            val was = prev[key] ?: false
            prev[key] = now
            return now && !was
        }

        // 摇杆左右：只认"越过 0.62 后触发一次，回到 0.34 以内才复位"
        var stickLatched = false

        // 双手摇杆按下 = 静音开关（双手握把让给捏合缩放，不能一个手势两用）
        var muteLatched = false

        fun handle(a: ControllerAction?, isLeft: Boolean) {
            if (a == null) return
            val side = if (isLeft) "L" else "R"
            val fire = ArrayList<() -> Unit>(4)
            val names = ArrayList<String>(4)

            val sx = a.thumbstickValue.x
            if (!stickLatched && sx > STICK_ON) {
                stickLatched = true
                fire.add(onNext); names.add("NEXT")
            } else if (!stickLatched && sx < -STICK_ON) {
                stickLatched = true
                fire.add(onPrev); names.add("PREV")
            } else if (stickLatched && kotlin.math.abs(sx) < STICK_OFF) {
                stickLatched = false
            }

            if (edge(side + "A", a.aButtonPressed) || edge(side + "TR", a.triggerPressed)) {
                fire.add(onAttack); names.add("ATTACK")
            }
            if (edge(side + "GRIP", a.gripPressed)) {
                fire.add(onGuard); names.add("GUARD")
            }
            if (edge(side + "B", a.bButtonPressed)) {
                fire.add(onDodge); names.add("DODGE")
            }
            // 左右分工：右手 X = 绝技，左手 X / 左摇杆按下 = 跳（登楼靠它）
            if (isLeft) {
                if (edge("LX", a.xButtonPressed) || edge("LSTICK", a.thumbstickPressed)) {
                    fire.add(onJump); names.add("JUMP")
                }
            } else {
                if (edge("RX", a.xButtonPressed)) {
                    fire.add(onSpecial); names.add("SPECIAL")
                }
                if (edge("RSTICK", a.thumbstickPressed)) {
                    fire.add(onDodge); names.add("DODGE")
                }
            }
            if (edge(side + "Y", a.yButtonPressed)) {
                fire.add(onRestart); names.add("RESTART")
            }
            lastInputAt = SystemClock.uptimeMillis()
            if (fire.isEmpty()) return
            Log.i(TAG, "action " + names.joinToString("+"))
            main.post { fire.forEach { it.invoke() } }
        }

        val l = object : ControllerTrackingProvider.ControllerActionListener {
            override fun onControllerAction(data: ControllerActionData) {
                lastAction = data
                val a = data.right ?: data.left
                if (a != null) attackHeld = a.aButtonPressed || a.triggerPressed
                bothGrip = data.left?.gripPressed == true && data.right?.gripPressed == true
                val bothStick = data.left?.thumbstickPressed == true && data.right?.thumbstickPressed == true
                if (bothStick && !muteLatched) {
                    muteLatched = true
                    lastInputAt = SystemClock.uptimeMillis()
                    Log.i(TAG, "action MUTE")
                    main.post { onMute() }
                } else if (!bothStick) {
                    muteLatched = false
                }
                handle(data.right, false)
                handle(data.left, true)
            }
        }
        listener = l

        try {
            val result = p.start()
            active = (result == DataProvider.StartResult.SUCCESS)
            Log.i(TAG, "controller start result=$result active=$active")
            p.addControllerActionListener(l)
        } catch (t: Throwable) {
            Log.e(TAG, "controller start failed", t)
        }
    }

    fun stop() {
        val l = listener
        val p = provider
        runCatching {
            if (l != null) p?.removeControllerActionListener(l)
            p?.stop()
        }
        listener = null
        provider = null
        active = false
        attackHeld = false
    }

    fun isReady(): Boolean = provider != null

    /**
     * 手柄位姿（世界坐标）。射线选 UI 用，右手优先，没有右手就用左手。
     * 拿不到时返回 null，调用方据此把激光藏起来，不能假设一定有位姿。
     */
    fun rightPose(): com.pico.spatial.tracking.controller.ControllerPose? {
        val d = provider?.latestData ?: return null
        return d.right ?: d.left
    }

    /** 摇杆模拟量（右手优先）：上下做缩放，左右翻页；没有手柄返回 0 */
    fun stick(): Pair<Float, Float> {
        val a: ControllerAction? = lastAction?.let { it.right ?: it.left }
        val v = a?.thumbstickValue ?: return Pair(0f, 0f)
        return Pair(v.x, v.y)
    }

    /** 两只手柄的间距（米）。双手各握一个把、前后拉伸，就是 VR 里的捏合缩放 */
    fun gripDistance(): Float? {
        val d = provider?.latestData ?: return null
        val l = d.left?.position ?: return null
        val r = d.right?.position ?: return null
        val dx = l.x - r.x
        val dy = l.y - r.y
        val dz = l.z - r.z
        return kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
    }
}

/** 是否真的拿到了手柄数据（只有 SUCCESS 才算可用） */
fun DataProvider.StartResult.ok(): Boolean = this == DataProvider.StartResult.SUCCESS