package com.azhan.music.data

import kotlinx.serialization.Serializable

/**
 * 一首歌。所有路径都用 SAF 的 content URI 字符串表示，避免申请存储权限。
 *
 * @param id        稳定标识。扫描时等于音频文件的 document uri；加密后仍保留旧 id，
 *                  这样收藏、歌词微调、上次播放记录都不会因为文件被加密而失效
 * @param uri       实际播放/删除用的 document uri。加密后指向隐藏的 .lenc 密文文件
 * @param treeUri   所属的目录树 uri（即 playlist id），用于反查歌词
 * @param relPath   相对目录树根的路径，形如 "专辑/song.mp3"，用于反查歌词
 * @param lrcUri    扫描时配到的同名 .lrc（可能为 null）
 * @param encrypted 音频文件是否已被 QYENC002 密文替换
 * @param lrcEncrypted 歌词文件是否已被加密
 */
@Serializable
data class Song(
    val id: String,
    val uri: String,
    val treeUri: String = "",
    val relPath: String = "",
    val fileName: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long = 0L,
    val size: Long = 0L,
    val modified: Long = 0L,
    val lrcUri: String? = null,
    val encrypted: Boolean = false,
    val lrcEncrypted: Boolean = false,
    /** 加密后密文文件的显示名（隐藏随机名）；用于卸载重装后按相对路径定位密文 */
    val encFileName: String? = null,
    /** 加密歌词的密文文件名 */
    val encLrcFileName: String? = null,
) {
    val baseName: String get() = fileName.substringBeforeLast('.')
    val displayArtist: String get() = artist?.takeIf { it.isNotBlank() } ?: "未知艺术家"
}

/**
 * 播放列表的加密元数据。只保存公开的盐值/迭代次数与被密码包裹的文件密钥，
 * 密码本身不落盘，也无法找回。
 */
@Serializable
data class PlaylistLock(
    val salt: String,
    val wrappedKey: String,
    val iterations: Int = 120_000,
)

/**
 * 自描述密文（QYENC002）头部里用 AES-GCM 加密保存的元数据。
 * 只有输入正确密码解开 fileKey 后才能读到，用于脱离数据库独立恢复原文件信息。
 */
@Serializable
data class EncryptedFileMeta(
    /** 原文件相对目录根的路径，如 "专辑/song.flac" 或 "专辑/song.lrc" */
    val relPath: String,
    /** 原文件名（含扩展名） */
    val fileName: String,
    /** 歌曲显示名（歌词则为文件名） */
    val title: String,
    /** 原明文大小（字节） */
    val size: Long,
    /** audio（音频）或 lrc（歌词） */
    val kind: String = KIND_AUDIO,
) {
    companion object {
        const val KIND_AUDIO = "audio"
        const val KIND_LRC = "lrc"
    }
}

/**
 * 一个播放列表 = 一个用户添加的目录。
 *
 * 加密后的列表落盘时 [songs] 恒为空，歌曲清单放在 [encryptedSongs] 密文里；
 * 只有输入正确密码解锁后，内存里的 [songs] 才会被填充。锁定时界面看不到任何曲目信息。
 */
@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val treeUri: String,
    val addedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val songs: List<Song> = emptyList(),
    val encrypted: Boolean = false,
    /**
     * 是否启用了列表锁定：歌曲清单用 fileKey 密封保存，锁定后/重启后隐藏歌名，需输入密码解锁。
     * 与音频文件本身是否加密无关（文件可以仍是明文）。
     */
    val listLocked: Boolean = false,
    val lock: PlaylistLock? = null,
    val encryptedSongs: String? = null,
    val encryptedCount: Int = 0,
    val encryptedLrcCount: Int = 0,
)

/** 是否处于「已加密但还没解锁」的状态（用于界面显示锁图标 / 解锁入口）。 */
val Playlist.isLocked: Boolean get() = (encrypted || listLocked) && songs.isEmpty()

/** 列表是否受锁定保护（整列表加密或单独设置的列表锁定）。 */
val Playlist.isListProtected: Boolean get() = encrypted || listLocked

/** 歌词相关的用户偏好：颜色、字号、每首歌的时间微调。 */
@Serializable
data class LyricPrefs(
    val color: Long = 0xFFFFD54F,
    val fontSize: Float = 22f,
    val offsets: Map<String, Long> = emptyMap(),
)

/**
 * 全局搜索命中的一条：歌 + 它来自哪个目录。
 * 不落盘，所以不需要 @Serializable。
 */
data class SongHit(val song: Song, val playlistName: String)

/** 定时退出倒计时到点后的动作。 */
@Serializable
enum class SleepAction { EXIT, PAUSE }

/** 外观：跟随系统 / 固定浅色 / 固定深色。 */
@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * 全局偏好（设置页）。
 *
 * @param sleepAction 倒计时到点后是退出应用还是只暂停
 * @param autoResume  启动时是否把上次播放的歌装回播放器（只装载、不自动播放）
 * @param lastSongId  上次播放的歌曲 id，仅用于上面的恢复
 * @param themeMode   外观。默认跟随系统；浅色/深色是两套独立的拟态配色，不是简单反色
 * @param skipOnError 播放出错时是否自动跳过当前文件、继续播放下一首
 */
@Serializable
data class AppPrefs(
    val sleepAction: SleepAction = SleepAction.EXIT,
    val autoResume: Boolean = true,
    val lastSongId: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val skipOnError: Boolean = true,
)
