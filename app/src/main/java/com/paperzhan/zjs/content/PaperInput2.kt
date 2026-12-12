package com.paperzhan.zjs.content

import android.os.Handler
import android.os.Looper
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
 * 映射（右手为主，左手也能用）：
 *  · A / 扳机      → 进攻
 *  · 握把 Grip     → 格挡
 *  · B / 摇杆按下  → 闪避
 *  · X             → 绝技
 *  · Y             → 再战一阵
 *
 * 全部走边沿触发：只在"从松开变按下"的那一帧回调一次，避免按住连发。
 */
object PaperInput {

    private const val TAG = "PaperInput"

    private var provider: ControllerTrackingProvider? = null
    private var listener: ControllerTrackingProvider.ControllerActionListener? = null

    fun start(
        onAttack: () -> Unit,
        onGuard: () -> Unit,
        onDodge: () -> Unit,
        onSpecial: () -> Unit,
        onRestart: () -> Unit,
    ) {
        if (provider != null) return
        val main = Handler(Looper.getMainLooper())
        val p = ControllerTrackingProvider()
        provider = p

        // 上一次的按键状态，用来做边沿检测
        val prev = HashMap<String, Boolean>()
        fun edge(key: String, now: Boolean): Boolean {
            val was = prev[key] ?: false
            prev[key] = now
            return now && !was
        }

        fun handle(a: ControllerAction?) {
            if (a == null) return
            val fire = ArrayList<() -> Unit>(4)
            if (edge("A", a.aButtonPressed) || edge("TR", a.triggerPressed)) fire.add(onAttack)
            if (edge("GRIP", a.gripPressed)) fire.add(onGuard)
            if (edge("B", a.bButtonPressed) || edge("STICK", a.thumbstickPressed)) fire.add(onDodge)
            if (edge("X", a.xButtonPressed)) fire.add(onSpecial)
            if (edge("Y", a.yButtonPressed)) fire.add(onRestart)
            if (fire.isEmpty()) return
            main.post { fire.forEach { it.invoke() } }
        }

        val l = object : ControllerTrackingProvider.ControllerActionListener {
            override fun onControllerAction(data: ControllerActionData) {
                handle(data.right)
                handle(data.left)
            }
        }
        listener = l

        try {
            val result = p.start()
            Log.i(TAG, "controller start result=$result")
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
    }

    fun isReady(): Boolean = provider != null
}

/** 是否真的拿到了手柄数据（只有 SUCCESS 才算可用） */
fun DataProvider.StartResult.ok(): Boolean = this == DataProvider.StartResult.SUCCESS