package com.paperzhan.zjs

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.paperzhan.zjs.content.PaperStage
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

/**
 * 入口：沿用模板的 DefaultWindowContainer（AndroidManifest 里已声明成 Volumetric 960×960×960 的
 * 空间容器），里面整块换成《纸点江山》的纸境戏台。
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                PaperStage(modifier = Modifier.fillMaxSize())
            }
        }
    }
