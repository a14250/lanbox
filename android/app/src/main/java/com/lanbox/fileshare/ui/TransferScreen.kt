package com.lanbox.fileshare.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TransferScreen(onBack: () -> Unit) {
    val backdrop = rememberLanGlassBackdrop()
    val active = com.lanbox.fileshare.net.Transfers.activeCount
    Box(Modifier.fillMaxSize()) {
        // ---------- 内容层 ----------
        Box(Modifier.fillMaxSize().lanBoxSource(backdrop)) {
            LiquidBackground {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(Modifier.height(74.dp))   // 给悬浮玻璃顶栏让位
                    TransferPanel()
                    Spacer(Modifier.height(26.dp))
                }
            }
        }

        // ---------- 浮层：液态玻璃顶栏 ----------
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            GlassTopBar(
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .clickable { onBack() }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text("‹ 返回", color = AccentCyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "传输任务",
                    color = GlassText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                // 右侧：运行中数量（与左侧「返回」大致等宽，标题才居中）
                Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(
                        if (active > 0) "进行中 $active" else "空闲",
                        color = if (active > 0) AccentMint else TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}