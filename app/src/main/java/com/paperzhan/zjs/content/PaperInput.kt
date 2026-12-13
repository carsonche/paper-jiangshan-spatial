package com.paperzhan.zjs.content

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.pico.spatial.tracking.controller.ControllerAction
import com.pico.spatial.tracking.controller.ControllerTrackingProvider

/**
 * PICO 手柄绑定。
 *
 * 映射（右手为主，左手也能用）：
 *  · A / 扳机   → 进攻
 *  · 握把 Grip  → 格挡（按下即挡 0.9 秒，和 HUD 按钮同一套逻辑）
 *  · B / 摇杆按下 → 闪避
 *  · X          → 绝技
 *  · Y          → 再战一阵
 *  · 摇杆左右   → 切将（预留，本版只做提示）
 *
 * 全部走边沿触发：只在"从松开变按下"的那一帧回调一次，避免按住连发。
 * 监听回调在系统线程上，统一切回主线程再动 duel，避免和 Compose 的 30Hz tick 抢状态。
 */
@Composable
fun PaperControllerBindings(
    onAttack: () -> Unit,
    onGuard: () -> Unit,
    onDodge: () -> Unit,
    onSpecial: () -> Unit,
    onRestart: () -> Unit,
    onConnected: (Boolean) -> Unit = {},
) {
    val attack by rememberUpdatedState(onAttack)
    val guard by rememberUpdatedState(onGuard)
    val dodge by rememberUpdatedState(onDodge)
    val special by rememberUpdatedState(onSpecial)
    val restart by rememberUpdatedState(onRestart)
    val connected by rememberUpdatedState(onConnected)

    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val provider = ControllerTrackingProvider()
        val started = provider.start()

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
            if (edge("A", a.aButtonPressed) || edge("TR", a.triggerPressed)) fire.add { attack() }
            if (edge("GRIP", a.gripPressed)) fire.add { guard() }
            if (edge("B", a.bButtonPressed) || edge("STICK", a.thumbstickPressed)) fire.add { dodge() }
            if (edge("X", a.xButtonPressed)) fire.add { special() }
            if (edge("Y", a.yButtonPressed)) fire.add { restart() }
            if (fire.isEmpty()) return
            main.post { fire.forEach { it.invoke() } }
        }

        val listener = object : ControllerTrackingProvider.ControllerActionListener {
            override fun onControllerAction(data: com.pico.spatial.tracking.controller.ControllerActionData) {
                // 右手优先；右手没按键再看左手
                handle(data.right)
                handle(data.left)
            }
        }
        provider.addControllerActionListener(listener)
        main.post { connected(started == com.pico.spatial.tracking.DataProvider.StartResult.SUCCESS) }

        onDispose {
            provider.removeControllerActionListener(listener)
            provider.stop()
        }
    }
}