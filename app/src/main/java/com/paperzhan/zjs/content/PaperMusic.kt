package com.paperzhan.zjs.content

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log

/**
 * BGM：照原版（src/main.js 的 sounds / musicForState / syncMusic）搬过来。
 *
 * 原版只有两首循环曲，不按章节切歌：
 *   worldMusic  = assets/audio/opera-world.mp3     音量 .32   选将 / 章卡 / 结算
 *   battleMusic = assets/audio/general-battle.mp3  音量 .40   战斗 / 自动演示
 * 路由（原版 musicForState）：state 为 fight 或 demo 时放战斗曲，其余一律放世界曲；
 * muted 时全部停；同一首连续状态不重播（原版靠 currentMusic 比对）。
 *
 * 与原版的两处差别，都是为头显听感做的：
 *   · 切歌做 0.6 秒淡入，原版是硬切
 *   · 用 MediaPlayer 而不是 SoundPool：两首都是 500KB 级的长循环，SoundPool 会把整段
 *     解码常驻内存，且不适合长循环
 */
object PaperMusic {

    private const val TAG = "PaperMusic"

    const val WORLD = "audio/opera-world.mp3"
    const val BATTLE = "audio/general-battle.mp3"

    private const val WORLD_VOL = 0.32f
    private const val BATTLE_VOL = 0.40f
    private const val FADE = 0.6f

    private var ctx: Context? = null
    private val players = HashMap<String, MediaPlayer>()
    /** 播放器坏了就别再救：一次 error 之后 MediaPlayer 会停在 Idle，
     *  继续 seekTo/start 只会每秒刷几十条 "start called in state 0"，
     *  在模拟器上直接把主线程刷到卡死（1.0.9 取证时踩到过）。 */
    private val dead = HashSet<String>()
    /** 每首最后一次 start 的时刻，用来识别"刚开就播完"的死循环 */
    private val startedAt = HashMap<String, Long>()
    private var current: String? = null
    private var wanted: String? = null
    private var level = 0f
    private var watch = 0f
    private var suspended = false

    var muted = false
        private set

    fun attach(context: Context) {
        if (ctx != null) return
        ctx = context.applicationContext
        // 预加载：一次 500KB 本地解码只要几十毫秒，正好盖在开场读 glb 的那段时间里
        ensure(WORLD)
        ensure(BATTLE)
        Log.i(TAG, "ready world=${players[WORLD] != null} battle=${players[BATTLE] != null}")
    }

    /** 每帧都能调；状态没变就只是几次比较 */
    fun route(track: String?) {
        wanted = if (muted) null else track
    }

    fun toggleMute(): Boolean {
        muted = !muted
        if (muted) wanted = null
        Log.i(TAG, "mute=$muted")
        return muted
    }

    fun update(dt: Float) {
        val want = if (suspended || muted) null else wanted
        if (want != current) {
            // 原版切歌就是 stop + play；这里多一次 seekTo(0)，下一轮从头开始，不从断点续
            current?.let { key ->
                players[key]?.let { p ->
                    runCatching {
                        if (p.isPlaying) p.stop()
                        p.seekTo(0)
                    }.onFailure { Log.w(TAG, "stop $key: ${it.message}") }
                }
            }
            current = want
            level = 0f
            // 已被判死的曲子连 start 都不要调：MediaPlayer 之后每次 start 都会再抛一次
            // error(-38)，反复刷 error 一样是在主线程上做无用功。
            if (want != null && !dead.contains(want)) {
                ensure(want)?.let { p ->
                    runCatching {
                        p.setVolume(0f, 0f)
                        p.start()
                        startedAt[want] = System.currentTimeMillis()
                    }.onFailure { Log.w(TAG, "start $want: ${it.message}") }
                }
            }
            Log.i(TAG, "route=${current ?: "silence"}")
        }
        val key = current ?: return
        if (dead.contains(key)) return
        val p = players[key] ?: return
        if (level < 1f) {
            level = (level + dt / FADE).coerceAtMost(1f)
            val v = (if (key == BATTLE) BATTLE_VOL else WORLD_VOL) * level
            runCatching { p.setVolume(v, v) }
        }
        // 兜底：被系统（音频焦点、设备切换）停掉时自己救回来，每 0.5 秒看一次，
        // 间隔小一点，接续处的静音空档才听不出来
        watch += dt
        if (watch >= 0.5f) {
            watch = 0f
            if (!p.isPlaying && level >= 1f && !dead.contains(key)) {
                runCatching {
                    p.seekTo(0)
                    p.start()
                    startedAt[key] = System.currentTimeMillis()
                }.onFailure { Log.w(TAG, "revive $key: ${it.message}") }
            }
        }
    }

    /** 退后台 / 摘头显：先停，回来从头放（原版 paused 状态同样是全停） */
    fun suspendAll() {
        suspended = true
        current = null
        level = 0f
        players.values.forEach { p ->
            runCatching {
                if (p.isPlaying) p.stop()
                p.seekTo(0)
            }
        }
        Log.i(TAG, "suspended")
    }

    fun resume() {
        if (!suspended) return
        suspended = false
        level = 0f
        watch = 0f
        Log.i(TAG, "resume")
    }

    fun release() {
        players.values.forEach { p -> runCatching { p.release() } }
        players.clear()
        current = null
        wanted = null
        level = 0f
        ctx = null
    }

    private fun ensure(path: String): MediaPlayer? {
        players[path]?.let { return it }
        if (dead.contains(path)) return null
        val c = ctx ?: return null
        val mp = MediaPlayer()
        try {
            c.assets.openFd(path).use { fd ->
                mp.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            // 本机实测：setLooping(true) 对这两段 32 秒的 mp3 不生效，播完就停。
            // 所以自己接管循环——播完立刻从头再来一遍。
            mp.setOnCompletionListener { p ->
                if (path != current || dead.contains(path) || suspended) return@setOnCompletionListener
                // 刚 start 就"播完" = 播放器已经不正常，直接判死，别再自己喂自己
                val since = System.currentTimeMillis() - (startedAt[path] ?: 0L)
                if (since in 0..300L) {
                    dead.add(path)
                    Log.w(TAG, "loop $path: instant completion, mark dead")
                    return@setOnCompletionListener
                }
                runCatching {
                    p.seekTo(0)
                    p.start()
                    startedAt[path] = System.currentTimeMillis()
                }.onFailure { Log.w(TAG, "loop $path: ${it.message}") }
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "player error $path what=$what extra=$extra")
                dead.add(path)
                true
            }
            mp.prepare()
        } catch (t: Throwable) {
            Log.e(TAG, "load $path failed: ${t.message}")
            runCatching { mp.release() }
            return null
        }
        players[path] = mp
        return mp
    }
}