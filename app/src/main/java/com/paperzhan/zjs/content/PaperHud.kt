package com.paperzhan.zjs.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.material.backgroundMaterial

private val Ink = Color(0xFF2A231B)
private val PaperWhite = Color(0xFFF3EAD7)
private val Cinnabar = Color(0xFFB33A2B)
private val Moss = Color(0xFF5A6253)
private val Gold = Color(0xFFD9A441)

/**
 * 空间 HUD：一块悬浮在纸城上方的纸牌，显示双方血量、连击、气条和四个操作键。
 * 全部是 2D 内容，通过 AttachmentPanel 挂到 3D 空间里，所以它在头显里是薄薄一片，
 * 不占填充率——VR 里"文字用 2D 面板、不用 3D 模型"是最省的做法。
 */
@Composable
fun PaperHud(
    duel: PaperDuel,
    frame: Int,
    onAttack: () -> Unit,
    onGuard: () -> Unit,
    onDodge: () -> Unit,
    onSpecial: () -> Unit,
    onRestart: () -> Unit,
) {
    // frame 只用来强制重算，真正的数据在 duel 里
    @Suppress("UNUSED_EXPRESSION") frame

    Box(modifier = Modifier.size(width = 520.dp, height = 300.dp)) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .backgroundMaterial()
            .clip(RoundedCornerShape(18.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${duel.playerName} · 第 ${duel.round} 阵 · ${duel.tierLabel}",
                fontSize = 22.sp,
                fontWeight = FontWeight.Medium,
                color = PaperWhite,
            )
            Text(
                text = "剩 ${duel.timeLeft.toInt()} 秒",
                fontSize = 20.sp,
                color = if (duel.timeLeft < 10f) Cinnabar else PaperWhite,
            )
        }

        HpBar(label = "我方 · 纸将", hp = duel.playerHp, color = Cinnabar)
        HpBar(label = duel.enemyName, hp = duel.enemyHp, color = Moss)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "连击 ${duel.combo}", fontSize = 18.sp, color = Gold)
            Text(text = "破纸 ×${duel.brokenCount}", fontSize = 18.sp, color = Gold)
            Text(text = "架势 ${duel.stanceName}", fontSize = 18.sp, color = PaperWhite)
            Text(
                text = if (duel.specialReady) "绝技 就绪" else "绝技 ${duel.specialCdLeft}s",
                fontSize = 18.sp,
                color = if (duel.specialReady) Gold else PaperWhite,
            )
        }

        // 战报
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            duel.log.forEach { line ->
                Text(text = line, fontSize = 15.sp, color = PaperWhite.copy(alpha = 0.72f))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ActionButton("进攻", Modifier.weight(1f), onAttack)
            ActionButton("格挡", Modifier.weight(1f), onGuard)
            ActionButton("闪避", Modifier.weight(1f), onDodge)
            ActionButton(
                label = if (duel.specialReady) "绝技" else "绝技 ${duel.specialCdLeft}s",
                modifier = Modifier.weight(1f),
                onClick = onSpecial,
                enabled = duel.specialReady,
            )
        }
    }

    // 结算：盖在同一块面板上层，只留一个"再战"
    if (duel.phase != PaperDuel.Phase.FIGHT) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Ink.copy(alpha = 0.78f), RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = if (duel.phase == PaperDuel.Phase.WIN) "破纸 · 守将退场" else "纸将破 · 本阵失利",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (duel.phase == PaperDuel.Phase.WIN) Gold else Cinnabar,
                )
                Text(
                    text = "最高连击 ${duel.maxCombo} · 破纸 ${duel.brokenCount} 面",
                    fontSize = 18.sp,
                    color = PaperWhite,
                )
                ActionButton("再战一阵", Modifier.width(200.dp), onRestart)
            }
        }
    }
    }
}

@Composable
private fun HpBar(label: String, hp: Float, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text = label, fontSize = 15.sp, color = PaperWhite, modifier = Modifier.width(150.dp))
        Box(
            modifier = Modifier.weight(1f).height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Ink.copy(alpha = 0.55f)),
        ) {
            Box(
                modifier = Modifier
                    .width((250 * (hp / PaperDuel.MAX_HP).coerceIn(0f, 1f)).dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(color),
            )
        }
        Text(text = "${hp.toInt()}", fontSize = 15.sp, color = PaperWhite, modifier = Modifier.width(40.dp))
    }
}

@Composable
private fun ActionButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) Moss else Moss.copy(alpha = 0.35f))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = 20.sp, color = PaperWhite)
    }
}
