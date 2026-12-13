package com.paperzhan.zjs.platform

import com.paperzhan.zjs.content.PaperMusic
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

/**
 * 只多一件事：把 Activity 生命周期转给 BGM。
 * 退后台 / 摘头显音乐必停，回来从头放（原版 paused 状态同样是全停）。
 */
class LaunchActivity : SpatialLaunchActivity() {

    override fun onPause() {
        super.onPause()
        PaperMusic.suspendAll()
    }

    override fun onResume() {
        super.onResume()
        PaperMusic.resume()
    }

    override fun onDestroy() {
        PaperMusic.release()
        super.onDestroy()
    }
}