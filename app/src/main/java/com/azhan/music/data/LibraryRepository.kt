package com.azhan.music.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.azhan.music.media.MediaResolver
import com.azhan.music.security.EncryptionSession
import com.azhan.music.security.PlaylistCrypto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.text.Collator
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

sealed interface AddResult {
    data class Added(val name: String, val count: Int) : AddResult
    data class Rescanned(val name: String, val count: Int) : AddResult
    /** 目录里带有自描述加密文件（QYENC002），需要先输密码恢复。 */
    data class Encrypted(val name: String, val treeUri: String) : AddResult
    data class Failed(val message: String) : AddResult
}

/** 删除单曲文件的结果。 */
sealed interface DeleteResult {
    /**
     * @param fileMissing 文件本来就不在了（比如在别的 App 里删过），
     *                    这时只把曲库里的记录清掉，不需要报错吓用户。
     */
    data class Deleted(val title: String, val fileMissing: Boolean = false) : DeleteResult
    data class Failed(val message: String) : DeleteResult
}

data class ScanState(val playlistName: String, val currentDir: String, val found: Int)

/** 「重新扫描全部目录」的结果，用于给用户一句完整的反馈。 */
data class RescanSummary(val playlists: Int, val songs: Int, val failed: Int)

/** 播放列表加密/解密进度。 */
enum class CryptoAction { ENCRYPT, DECRYPT }

data class CryptoProgress(
    val playlistId: String,
    val action: CryptoAction,
    val completed: Int,
    val total: Int,
    val currentName: String,
)

/** 加密 / 解锁 / 解除加密的结果。 */
sealed interface CryptoResult {
    data class LockSet(val name: String) : CryptoResult
    data class Encrypted(val count: Int, val failed: List<String>) : CryptoResult
    data class Unlocked(val count: Int) : CryptoResult
    data class Decrypted(val count: Int, val failed: List<String>) : CryptoResult
    /** 会话里还没有目录密钥（如重启后），需先输入列表密码解锁，再自动继续原加密操作。 */
    data class NeedUnlock(val playlistId: String) : CryptoResult
    /** 卸载重装后凭密码恢复了加密目录。 */
    data class Restored(
        val name: String,
        val count: Int,
        val encryptedCount: Int,
        val missing: Int,
    ) : CryptoResult
    data class Failed(val message: String) : CryptoResult
}

/**
 * 曲库仓库。整个 App 只有一个实例（挂在 Application 上），UI 直接读它的 StateFlow。
 */
class LibraryRepository(
    private val context: Context,
    private val store: MusicStore,
) {

    private val scanner = MusicScanner(context)

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _scanning = MutableStateFlow<ScanState?>(null)
    val scanning: StateFlow<ScanState?> = _scanning.asStateFlow()

    /** 加密 / 解密进度（UI 用来显示不可取消的进度弹窗）。 */
    private val _cryptoProgress = MutableStateFlow<CryptoProgress?>(null)
    val cryptoProgress: StateFlow<CryptoProgress?> = _cryptoProgress.asStateFlow()

    /** 收藏的歌曲 id。只存 id，取歌时再去曲库里查，避免同一首歌存两份。 */
    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    /**
     * 只从列表移除、文件还留在手机里的歌曲 id。
     * 重新扫描目录时用它过滤，否则被移除的歌下次扫描又会冒出来。
     */
    private val _removed = MutableStateFlow<Set<String>>(emptySet())
    val removed: StateFlow<Set<String>> = _removed.asStateFlow()

    /** 全局偏好（设置页）。 */
    private val _prefs = MutableStateFlow(AppPrefs())
    val prefs: StateFlow<AppPrefs> = _prefs.asStateFlow()

    suspend fun load() {
        // 启用了列表锁定的列表启动时一律回到锁定状态：曲目清单只存在密文里，等用户输入密码再解密到内存
        _playlists.value = store.playlists.first().map { p ->
            if (p.encrypted || p.listLocked) p.copy(songs = emptyList()) else p
        }
        _favorites.value = store.favorites.first()
        _removed.value = store.removedSongs.first()
        _prefs.value = store.appPrefs.first()
        MediaResolver(context).clearSecureCache()
    }

    suspend fun updatePrefs(transform: (AppPrefs) -> AppPrefs) {
        val next = transform(_prefs.value)
        _prefs.value = next
        withContext(Dispatchers.IO) { store.saveAppPrefs(next) }
    }

    /** 记住最后播放的歌，供「启动时恢复上次播放」用。歌没变就不写盘。 */
    suspend fun rememberLastSong(songId: String) {
        if (_prefs.value.lastSongId == songId) return
        updatePrefs { it.copy(lastSongId = songId) }
    }

    fun isFavorite(songId: String?): Boolean =
        songId != null && _favorites.value.contains(songId)

    suspend fun toggleFavorite(songId: String) {
        val next = _favorites.value.toMutableSet().apply {
            if (!add(songId)) remove(songId)
        }
        _favorites.value = next
        withContext(Dispatchers.IO) { store.saveFavorites(next) }
    }

    /**
     * 收藏列表：按标题排序（和目录内一致）。
     * 只保留当前曲库里还在的歌 —— 目录被移除后，收藏里的 id 会自然失效被忽略；
     * 加密列表锁定期间曲目清单为空，收藏也会一并隐藏。
     */
    fun favoriteSongs(): List<Song> {
        val ids = _favorites.value
        if (ids.isEmpty()) return emptyList()
        val collator = Collator.getInstance(Locale.CHINA)
        return _playlists.value
            .asSequence()
            .flatMap { it.songs.asSequence() }
            .filter { it.id in ids }
            .distinctBy { it.id }
            .sortedWith(Comparator { a, b -> collator.compare(a.title, b.title) })
            .toList()
    }

    fun playlist(id: String?): Playlist? =
        if (id == null) null else _playlists.value.firstOrNull { it.id == id }

    fun song(id: String?): Song? {
        if (id == null) return null
        for (playlist in _playlists.value) {
            playlist.songs.firstOrNull { it.id == id }?.let { return it }
        }
        return null
    }

    suspend fun addDirectory(treeUri: Uri): AddResult {
        val id = treeUri.toString()
        if (_playlists.value.any { it.id == id }) return rescan(id)

        val root = DocumentFile.fromTreeUri(context, treeUri)
        val name = root?.name?.takeIf { it.isNotBlank() } ?: "未命名目录"
        // 目录里存在 QYENC002 密文：按自描述格式恢复，不扫描成普通目录
        val encryptedDocs = ArrayList<EncryptedDocRef>()
        if (root != null) collectEncryptedDocs(root, "", encryptedDocs)
        if (encryptedDocs.any { hasEncryptedHeader(it.doc) }) return AddResult.Encrypted(name, id)

        return try {
            val songs = scanTree(id, treeUri, name)
            val now = System.currentTimeMillis()
            val playlist = Playlist(
                id = id,
                name = name,
                treeUri = id,
                addedAt = now,
                updatedAt = now,
                songs = songs,
            )
            persist(_playlists.value + playlist)
            AddResult.Added(name, songs.size)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            AddResult.Failed(t.message ?: "扫描失败")
        } finally {
            _scanning.value = null
        }
    }

    suspend fun rescan(playlistId: String): AddResult {
        val playlist = playlist(playlistId) ?: return AddResult.Failed("目录不存在")
        if (playlist.encrypted || playlist.isLocked) {
            return AddResult.Failed("列表已锁定，请先解锁后再重新扫描")
        }
        return try {
            val songs = scanTree(playlistId, Uri.parse(playlistId), playlist.name)
            // 已加密条目优先保留（原明文若因 SAF 延迟删除仍被扫到，也按 id 去重掉，不会多出一份），
            // 同时过滤「仅从列表移除」的记录，避免重扫把移除过的歌带回来
            val hidden = _removed.value
            val kept = playlist.songs.filter { (it.encrypted || it.lrcEncrypted) && it.id !in hidden }
            val merged = (kept + songs).distinctBy { it.id }
            val collator = Collator.getInstance(Locale.CHINA)
            val sorted = merged.sortedWith(Comparator { a, b -> collator.compare(a.title, b.title) })
            val updated = playlist.copy(songs = sorted, updatedAt = System.currentTimeMillis())
            persist(_playlists.value.map { if (it.id == playlistId) updated else it })
            AddResult.Rescanned(playlist.name, sorted.size)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            AddResult.Failed(t.message ?: "扫描失败")
        } finally {
            _scanning.value = null
        }
    }

    /**
     * 移除目录（只移除曲库记录，不删除文件）。
     * 只要目录里还有密文（整列表加密或有单曲加密），就必须先解密，否则密文留在手机上再也解不开。
     *
     * @return true 表示已移除；false 表示目录不存在或仍有密文。
     */
    suspend fun remove(playlistId: String): Boolean {
        val playlist = playlist(playlistId) ?: return false
        if (playlist.encrypted || playlist.isLocked || playlist.songs.any { it.encrypted || it.lrcEncrypted }) return false
        EncryptionSession.unregister(playlistId)
        persist(_playlists.value.filterNot { it.id == playlistId })
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(playlistId),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        return true
    }

    // ---- 播放列表加密 ----

    fun isUnlocked(playlistId: String): Boolean = EncryptionSession.isUnlocked(playlistId)

    /**
     * 设置列表锁定密码：生成随机 fileKey 并用密码包裹成 [PlaylistLock] 保存，
     * 同时用 fileKey 把歌曲清单密封后**立即锁定列表**（内存与落盘都不保留明文歌名）。
     * **不改动任何音频文件**：文件是否加密与列表是否锁定相互独立。
     */
    suspend fun setPlaylistLock(playlistId: String, password: String): CryptoResult {
        val playlist = playlist(playlistId) ?: return CryptoResult.Failed("目录不存在")
        if (playlist.encrypted) return CryptoResult.Failed("已加密的列表不用再设置密码")
        if (playlist.lock != null) return CryptoResult.Failed("这个列表已经设置过锁定密码了")
        if (password.length < 4) return CryptoResult.Failed("密码至少需要 4 位")

        return withContext(Dispatchers.IO) {
            val key = PlaylistCrypto.newFileKey()
            val salt = PlaylistCrypto.newSalt()
            val wrapped = PlaylistCrypto.wrapKey(key, password.toCharArray(), salt, LOCK_ITERATIONS)
            val lock = PlaylistLock(
                salt = Base64.getEncoder().encodeToString(salt),
                wrappedKey = wrapped,
                iterations = LOCK_ITERATIONS,
            )
            val sealed = PlaylistCrypto.sealSongs(playlist.songs, key)
            // 列表一旦锁定就清掉内存密钥，下次查看或操作都需要输入密码解锁
            EncryptionSession.unregister(playlistId)
            val next = playlist.copy(
                lock = lock,
                listLocked = true,
                songs = emptyList(),
                encryptedSongs = sealed,
                encryptedCount = playlist.songs.size,
                encryptedLrcCount = playlist.songs.count { it.lrcEncrypted },
                updatedAt = System.currentTimeMillis(),
            )
            persist(_playlists.value.map { if (it.id == playlistId) next else it })
            CryptoResult.LockSet(playlist.name)
        }
    }

    /** 清除列表的锁定密码（仅在没有密文时可行：否则密文会永远解不开）。 */
    suspend fun clearPlaylistLock(playlistId: String, password: String): CryptoResult {
        val playlist = playlist(playlistId) ?: return CryptoResult.Failed("目录不存在")
        if (playlist.encrypted) return CryptoResult.Failed("请先解除列表加密")
        val lock = playlist.lock ?: return CryptoResult.Failed("这个列表没有设置锁定密码")
        val key = unwrapLockKey(lock, password) ?: return CryptoResult.Failed("密码错误")

        return withContext(Dispatchers.IO) {
            val songs = if (playlist.listLocked && playlist.songs.isEmpty()) {
                val payload = playlist.encryptedSongs
                    ?: return@withContext CryptoResult.Failed("加密数据缺失")
                PlaylistCrypto.openSongs(payload, key)
                    ?: return@withContext CryptoResult.Failed("解密失败，列表数据可能已损坏")
            } else {
                playlist.songs
            }
            if (songs.any { it.encrypted || it.lrcEncrypted }) {
                return@withContext CryptoResult.Failed("目录里还有加密歌曲，请先全部解密")
            }
            EncryptionSession.unregister(playlistId)
            val next = playlist.copy(
                lock = null,
                listLocked = false,
                songs = songs,
                encryptedSongs = null,
                encryptedCount = 0,
                encryptedLrcCount = 0,
                updatedAt = System.currentTimeMillis(),
            )
            persist(_playlists.value.map { if (it.id == playlistId) next else it })
            CryptoResult.LockSet(playlist.name)
        }
    }

    /**
     * 用列表已解锁的密钥加密整个列表：只把尚未加密的文件改写成隐藏的随机名 `.lenc` 密文并删原明文，
     * 然后把歌曲清单用同一把 fileKey 加密后落盘、锁定歌单。已单独加密的歌会直接跳过。
     *
     * 加密本身不再要求输入密码：只要会话里有密钥（设置密码或解锁后即注册）就直接执行；
     * 若会话尚无密钥（如重启后），返回 [CryptoResult.NeedUnlock]，由 UI 输一次列表密码解锁后自动继续。
     *
     * 中途个别文件失败（例如权限不足）不会丢数据：失败的原文件保持原样，列表仍会加密，
     * 并在结果里把失败文件名报给用户。
     */
    suspend fun encryptPlaylist(playlistId: String): CryptoResult {
        val playlist = playlist(playlistId) ?: return CryptoResult.Failed("目录不存在")
        if (playlist.encrypted) return CryptoResult.Failed("这个列表已经加密了")
        val lock = playlist.lock ?: return CryptoResult.Failed("请先设置列表锁定密码")
        val key = EncryptionSession.key(playlistId)
            ?: return CryptoResult.NeedUnlock(playlistId)
        // 列表处于锁定状态时内存里没有曲目，用密钥从密封清单还原出来
        val songs = playlist.songs.ifEmpty {
            val payload = playlist.encryptedSongs
                ?: return CryptoResult.Failed("列表已锁定，请先解锁后再加密")
            PlaylistCrypto.openSongs(payload, key)
                ?: return CryptoResult.Failed("解锁失败，请重新输入密码")
        }
        if (songs.isEmpty()) return CryptoResult.Failed("目录里没有可加密的歌曲")

        return withContext(Dispatchers.IO) {
            ensureTreeWritable(playlistId)

            val updated = ArrayList<Song>(songs.size)
            val failed = ArrayList<String>()
            _cryptoProgress.value = CryptoProgress(playlistId, CryptoAction.ENCRYPT, 0, songs.size, "")
            try {
                songs.forEachIndexed { index, song ->
                    _cryptoProgress.value = CryptoProgress(
                        playlistId, CryptoAction.ENCRYPT, index, songs.size, song.fileName,
                    )
                    try {
                        updated.add(encryptSongFiles(song, key, lock))
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        updated.add(song)
                        failed.add("${song.fileName}（${t.message ?: "加密失败"}）")
                    }
                    _cryptoProgress.value = CryptoProgress(
                        playlistId, CryptoAction.ENCRYPT, index + 1, songs.size, song.fileName,
                    )
                }

                if (updated.none { it.encrypted }) {
                    return@withContext CryptoResult.Failed(
                        "加密失败：${failed.firstOrNull() ?: "没有文件被加密"}"
                    )
                }

                EncryptionSession.register(playlistId, key)
                val sealed = PlaylistCrypto.sealSongs(updated, key)
                val next = playlist.copy(
                    songs = updated,
                    encrypted = true,
                    listLocked = false,
                    lock = lock,
                    encryptedSongs = sealed,
                    encryptedCount = updated.size,
                    encryptedLrcCount = updated.count { it.lrcEncrypted },
                    updatedAt = System.currentTimeMillis(),
                )
                persist(_playlists.value.map { if (it.id == playlistId) next else it })
                MediaResolver(context).clearAllCache()
                CryptoResult.Encrypted(updated.count { it.encrypted }, failed)
            } finally {
                _cryptoProgress.value = null
            }
        }
    }

    /** 输入密码解锁列表：只把歌曲清单解密到内存，不改动磁盘上的密文文件。 */
    suspend fun unlockPlaylist(playlistId: String, password: String): CryptoResult {
        val playlist = playlist(playlistId) ?: return CryptoResult.Failed("目录不存在")
        if (!playlist.encrypted && !playlist.listLocked) return CryptoResult.Failed("这个列表没有锁定")
        if (playlist.songs.isNotEmpty()) return CryptoResult.Unlocked(playlist.songs.size)

        return withContext(Dispatchers.IO) {
            val lock = playlist.lock ?: return@withContext CryptoResult.Failed("锁定信息已损坏")
            val key = unwrapLockKey(lock, password)
                ?: return@withContext CryptoResult.Failed("密码错误")
            val payload = playlist.encryptedSongs
                ?: return@withContext CryptoResult.Failed("清单数据缺失")
            val songs = PlaylistCrypto.openSongs(payload, key)
                ?: return@withContext CryptoResult.Failed("解密失败，清单数据可能已损坏")

            EncryptionSession.register(playlistId, key)
            val unlocked = playlist.copy(songs = songs)
            _playlists.value = _playlists.value.map { if (it.id == playlistId) unlocked else it }
            CryptoResult.Unlocked(songs.size)
        }
    }

    /** 立即锁定：清掉内存里的歌曲清单与密钥，并清空该会话解出来的明文缓存。 */
    suspend fun lockPlaylist(playlistId: String) {
        val playlist = playlist(playlistId) ?: return
        if (!playlist.encrypted && !playlist.listLocked) return
        EncryptionSession.unregister(playlistId)
        MediaResolver(context).clearSecureCache()
        _playlists.value = _playlists.value.map {
            if (it.id == playlistId) it.copy(songs = emptyList()) else it
        }
    }

    /**
     * 解除加密：输入密码后把每个加密文件解密回原来的文件名，并删除密文文件。
     * 全部还原成功后移除加密信息，目录恢复成普通明文播放列表。
     */
    suspend fun decryptPlaylist(playlistId: String, password: String): CryptoResult {
        val playlist = playlist(playlistId) ?: return CryptoResult.Failed("目录不存在")
        if (!playlist.encrypted) return CryptoResult.Failed("这个列表没有加密")
        val lock = playlist.lock ?: return CryptoResult.Failed("加密信息已损坏")
        val key = unwrapLockKey(lock, password)
            ?: return CryptoResult.Failed("密码错误")

        return withContext(Dispatchers.IO) {
            ensureTreeWritable(playlistId)
            val songs = playlist.songs.ifEmpty {
                val payload = playlist.encryptedSongs
                    ?: return@withContext CryptoResult.Failed("加密数据缺失")
                PlaylistCrypto.openSongs(payload, key)
                    ?: return@withContext CryptoResult.Failed("解密失败，加密数据可能已损坏")
            }
            EncryptionSession.register(playlistId, key)

            val out = ArrayList<Song>(songs.size)
            val failed = ArrayList<String>()
            _cryptoProgress.value = CryptoProgress(playlistId, CryptoAction.DECRYPT, 0, songs.size, "")
            try {
                songs.forEachIndexed { index, song ->
                    _cryptoProgress.value = CryptoProgress(
                        playlistId, CryptoAction.DECRYPT, index, songs.size, song.fileName,
                    )
                    try {
                        out.add(decryptSongFiles(song, key))
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        out.add(song)
                        failed.add("${song.fileName}（${t.message ?: "解密失败"}）")
                    }
                    _cryptoProgress.value = CryptoProgress(
                        playlistId, CryptoAction.DECRYPT, index + 1, songs.size, song.fileName,
                    )
                }

                val leftEncrypted = out.any { it.encrypted || it.lrcEncrypted }
                if (!leftEncrypted) {
                    // 文件全部还原为明文，但列表本身仍保持锁定（密码还在，可另行「清除锁定密码」）
                    val next = playlist.copy(
                        songs = out,
                        encrypted = false,
                        listLocked = true,
                        lock = lock,
                        encryptedSongs = PlaylistCrypto.sealSongs(out, key),
                        encryptedCount = out.size,
                        encryptedLrcCount = out.count { it.lrcEncrypted },
                        updatedAt = System.currentTimeMillis(),
                    )
                    persist(_playlists.value.map { if (it.id == playlistId) next else it })
                    CryptoResult.Decrypted(out.size, failed)
                } else {
                    val next = playlist.copy(
                        songs = out,
                        encryptedSongs = PlaylistCrypto.sealSongs(out, key),
                        encryptedCount = out.size,
                        encryptedLrcCount = out.count { it.lrcEncrypted },
                        updatedAt = System.currentTimeMillis(),
                    )
                    persist(_playlists.value.map { if (it.id == playlistId) next else it })
                    CryptoResult.Decrypted(out.count { !it.encrypted && !it.lrcEncrypted }, failed)
                }
            } finally {
                _cryptoProgress.value = null
            }
        }
    }

    // ---- 单曲加密（目录共用一个密码，逐首加解密） ----

    /**
     * 用列表已解锁的密钥只加密某一首歌（及同名歌词），不影响同目录其他歌曲，目录本身不锁定。
     * 要求该列表已通过 [setPlaylistLock] 设置锁定密码；加密本身不再输密码，
     * 会话无密钥时返回 [CryptoResult.NeedUnlock]，由 UI 输一次列表密码解锁后自动继续。
     * 这样单曲加密过的目录以后也能无缝升级成「整列表加密」。
     */
    suspend fun encryptSong(songId: String): CryptoResult {
        val song = song(songId) ?: return CryptoResult.Failed("这首歌不在曲库里了")
        val playlist = playlist(song.treeUri) ?: return CryptoResult.Failed("目录不存在")
        if (playlist.encrypted) return CryptoResult.Failed("已是整列表加密，请直接解除列表加密")
        val lock = playlist.lock ?: return CryptoResult.Failed("请先给这个列表设置锁定密码")
        if (song.encrypted && song.lrcEncrypted) return CryptoResult.Failed("这首歌已经加密了")
        val key = EncryptionSession.key(playlist.id)
            ?: return CryptoResult.NeedUnlock(playlist.id)

        return withContext(Dispatchers.IO) {
            ensureTreeWritable(playlist.id)
            val updated = try {
                encryptSongFiles(song, key, lock)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                return@withContext CryptoResult.Failed("加密失败：${t.message ?: "请检查写权限"}")
            }
            EncryptionSession.register(playlist.id, key)
            val next = playlist.copy(
                songs = playlist.songs.map { if (it.id == song.id) updated else it },
                updatedAt = System.currentTimeMillis(),
            )
            persist(_playlists.value.map { if (it.id == playlist.id) next else it })
            MediaResolver(context).clearSecureCache()
            CryptoResult.Encrypted(1, emptyList())
        }
    }

    /** 只解密某一首歌，还原成原文件名明文；密码须与该目录的密码一致。 */
    suspend fun decryptSong(songId: String, password: String): CryptoResult {
        val song = song(songId) ?: return CryptoResult.Failed("这首歌不在曲库里了")
        val playlist = playlist(song.treeUri) ?: return CryptoResult.Failed("目录不存在")
        if (playlist.encrypted) return CryptoResult.Failed("已是整列表加密，请直接解除列表加密")
        if (!song.encrypted && !song.lrcEncrypted) return CryptoResult.Failed("这首歌没有加密")
        val lock = playlist.lock ?: return CryptoResult.Failed("加密信息缺失")
        val key = unwrapLockKey(lock, password) ?: return CryptoResult.Failed("密码错误")

        return withContext(Dispatchers.IO) {
            ensureTreeWritable(playlist.id)
            EncryptionSession.register(playlist.id, key)
            val updated = try {
                decryptSongFiles(song, key)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                return@withContext CryptoResult.Failed("解密失败：${t.message ?: "请检查写权限"}")
            }
            // 列表锁定密码是列表级属性，解密单曲不清除它，之后加密其他歌或整个列表仍可复用
            val newSongs = playlist.songs.map { if (it.id == song.id) updated else it }
            val next = playlist.copy(
                songs = newSongs,
                updatedAt = System.currentTimeMillis(),
            )
            persist(_playlists.value.map { if (it.id == playlist.id) next else it })
            MediaResolver(context).clearSecureCache()
            CryptoResult.Decrypted(1, emptyList())
        }
    }

    /** 目录是否已有可用的内存密钥（用于播放/读歌词前判断要不要弹密码）。 */
    fun isDirectoryKeyUnlocked(playlistId: String): Boolean = EncryptionSession.isUnlocked(playlistId)

    /** 只把目录密钥解到内存会话里，不改动磁盘文件：供播放单曲加密的歌时按需解锁。 */
    suspend fun unlockDirectoryKey(playlistId: String, password: String): CryptoResult {
        val playlist = playlist(playlistId) ?: return CryptoResult.Failed("目录不存在")
        if (playlist.encrypted) return CryptoResult.Failed("这是整列表加密，请走解锁列表")
        val lock = playlist.lock ?: return CryptoResult.Failed("这个目录没有设置锁定密码")
        if (EncryptionSession.isUnlocked(playlistId)) {
            return CryptoResult.Unlocked(playlist.songs.count { it.encrypted })
        }
        val key = unwrapLockKey(lock, password) ?: return CryptoResult.Failed("密码错误")
        EncryptionSession.register(playlistId, key)
        return CryptoResult.Unlocked(playlist.songs.count { it.encrypted })
    }

    /**
     * 恢复一个加密目录：每个密文文件头部自带 salt/iterations/wrappedKey 与加密元数据，
     * 凭密码解开文件密钥后逐文件读出原路径/文件名/大小，不依赖任何旁路文件或数据库。
     * 恢复后即为已解锁状态，可立即播放 / 解密。
     */
    suspend fun restoreEncryptedDirectory(treeUri: String, password: String): CryptoResult {
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull()
            ?: return CryptoResult.Failed("目录地址无效")
        if (_playlists.value.any { it.id == treeUri }) {
            return CryptoResult.Failed("这个目录已经在曲库里了")
        }
        return withContext(Dispatchers.IO) {
            ensureTreeWritable(treeUri)
            val root = DocumentFile.fromTreeUri(context, uri)
                ?: return@withContext CryptoResult.Failed("无法访问目录")
            val name = root.name?.takeIf { it.isNotBlank() } ?: "未命名目录"
            val refs = ArrayList<EncryptedDocRef>()
            collectEncryptedDocs(root, "", refs)
            if (refs.isEmpty()) {
                return@withContext CryptoResult.Failed("目录里没有找到加密文件")
            }

            // 先用第一个有效文件头验证密码，并按 wrappedKey 缓存 fileKey（同目录所有文件共用一把）
            val firstHeader = refs.firstNotNullOfOrNull { readHeaderOf(it.doc) }
                ?: return@withContext CryptoResult.Failed("目录里没有找到轻响加密文件")
            val primaryKey = PlaylistCrypto.unwrapHeaderKey(firstHeader, password.toCharArray())
                ?: return@withContext CryptoResult.Failed("密码错误")
            val primaryKeyId = keyIdOf(firstHeader.wrappedKey)
            val keyCache = HashMap<String, SecretKeySpec>()
            keyCache[primaryKeyId] = primaryKey

            val entries = ArrayList<DecryptedEntry>()
            var missing = 0
            refs.forEach { ref ->
                val header = readHeaderOf(ref.doc)
                if (header == null) {
                    missing++
                    return@forEach
                }
                val kid = keyIdOf(header.wrappedKey)
                val key = if (kid == primaryKeyId) primaryKey else {
                    keyCache.getOrPut(kid) {
                        PlaylistCrypto.unwrapHeaderKey(header, password.toCharArray()) ?: primaryKey
                    }
                }
                val meta = PlaylistCrypto.decryptMeta(header, key)
                if (meta == null) {
                    missing++
                    return@forEach
                }
                entries.add(DecryptedEntry(ref, meta))
            }

            val recovered = ArrayList<Song>()
            val lrcEntries = ArrayList<Pair<EncryptedDocRef, EncryptedFileMeta>>()
            entries.forEach { (ref, meta) ->
                if (meta.kind == EncryptedFileMeta.KIND_LRC) {
                    lrcEntries.add(ref to meta)
                } else {
                    val fileName = meta.fileName.ifBlank { ref.doc.name ?: "unknown" }
                    val relPath = meta.relPath.ifBlank { ref.relPath }
                    recovered.add(
                        Song(
                            id = ref.doc.uri.toString(),
                            uri = ref.doc.uri.toString(),
                            treeUri = treeUri,
                            relPath = relPath,
                            fileName = fileName,
                            title = meta.title.ifBlank { fileName.substringBeforeLast('.') },
                            size = meta.size,
                            modified = ref.doc.lastModified(),
                            encrypted = true,
                            encFileName = ref.doc.name,
                        )
                    )
                }
            }
            // 加密歌词按原路径（去掉扩展名）配回对应音频
            lrcEntries.forEach { (ref, meta) ->
                val base = meta.relPath.substringBeforeLast('.')
                val idx = recovered.indexOfFirst { it.relPath.substringBeforeLast('.') == base }
                if (idx >= 0) {
                    recovered[idx] = recovered[idx].copy(
                        lrcUri = ref.doc.uri.toString(),
                        lrcEncrypted = true,
                        encLrcFileName = ref.doc.name,
                    )
                }
            }
            // 仍为 null 的歌词，尝试找同目录未加密的同名 .lrc
            for (i in recovered.indices) {
                val song = recovered[i]
                if (song.lrcUri != null) continue
                val parent = runCatching { parentDirOf(treeUri, song.relPath) }.getOrNull()
                val plainLrc = runCatching { parent?.findFile("${song.baseName}.lrc") }.getOrNull()
                if (plainLrc != null) {
                    recovered[i] = song.copy(lrcUri = plainLrc.uri.toString(), lrcEncrypted = false)
                }
            }

            // 目录里可能还有没加密的明文歌，一并扫进来
            val scanned = try {
                scanTree(treeUri, uri, name)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                emptyList()
            } finally {
                _scanning.value = null
            }
            if (recovered.isEmpty() && scanned.isEmpty()) {
                return@withContext CryptoResult.Failed("没有找到可恢复的加密音频文件")
            }
            val collator = Collator.getInstance(Locale.CHINA)
            val merged = (recovered + scanned)
                .distinctBy { it.id }
                .sortedWith(Comparator { a, b -> collator.compare(a.title, b.title) })

            EncryptionSession.register(treeUri, primaryKey)
            val wholeEncrypted = scanned.isEmpty() && recovered.isNotEmpty()
            val lock = PlaylistLock(
                salt = Base64.getEncoder().encodeToString(firstHeader.salt),
                wrappedKey = Base64.getEncoder().encodeToString(firstHeader.wrappedKey),
                iterations = firstHeader.iterations,
            )
            val now = System.currentTimeMillis()
            val playlist = Playlist(
                id = treeUri,
                name = name,
                treeUri = treeUri,
                addedAt = now,
                updatedAt = now,
                songs = merged,
                encrypted = wholeEncrypted,
                listLocked = !wholeEncrypted,
                lock = lock,
            )
            persist(_playlists.value + playlist)
            CryptoResult.Restored(
                name = name,
                count = merged.size,
                encryptedCount = merged.count { it.encrypted || it.lrcEncrypted },
                missing = missing,
            )
        }
    }

    private data class EncryptedDocRef(
        val doc: DocumentFile,
        /** 密文文件所在目录相对根路径（不含文件名） */
        val relDir: String,
        /** 密文文件自身相对根路径 */
        val relPath: String,
    )

    private data class DecryptedEntry(
        val ref: EncryptedDocRef,
        val meta: EncryptedFileMeta,
    )

    private fun keyIdOf(wrappedKey: ByteArray): String =
        Base64.getEncoder().encodeToString(wrappedKey)

    private fun hasEncryptedHeader(doc: DocumentFile): Boolean = runCatching {
        context.contentResolver.openInputStream(doc.uri)?.use { PlaylistCrypto.isEncryptedFile(it) } ?: false
    }.getOrDefault(false)

    private fun readHeaderOf(doc: DocumentFile): PlaylistCrypto.FileHeader? = runCatching {
        context.contentResolver.openInputStream(doc.uri)?.use { PlaylistCrypto.readHeader(it) }
    }.getOrNull()

    private fun collectEncryptedDocs(
        dir: DocumentFile,
        path: String,
        out: MutableList<EncryptedDocRef>,
        depth: Int = 0,
    ) {
        if (depth > 8 || out.size >= 6000) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                collectEncryptedDocs(child, if (path.isEmpty()) name else "$path/$name", out, depth + 1)
                if (out.size >= 6000) return
            } else if (name.endsWith(".lenc", ignoreCase = true)) {
                out.add(
                    EncryptedDocRef(
                        doc = child,
                        relDir = path,
                        relPath = if (path.isEmpty()) name else "$path/$name",
                    )
                )
            }
        }
    }

    private fun unwrapLockKey(lock: PlaylistLock, password: String): SecretKeySpec? = runCatching {
        val salt = Base64.getDecoder().decode(lock.salt)
        PlaylistCrypto.unwrapKey(lock.wrappedKey, password.toCharArray(), salt, lock.iterations)
    }.getOrNull()

    private fun ensureTreeWritable(playlistId: String) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                Uri.parse(playlistId),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    private fun parentDirOf(treeUri: String, relPath: String): DocumentFile {
        val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
            ?: throw IllegalStateException("无法访问目录")
        val segments = relPath.split('/').filter { it.isNotEmpty() }.dropLast(1)
        var dir = root
        for (segment in segments) {
            val next = dir.findFile(segment)?.takeIf { it.isDirectory }
                ?: throw IllegalStateException("找不到子目录 $segment")
            dir = next
        }
        return dir
    }

    private fun createHiddenDoc(parent: DocumentFile): DocumentFile {
        val name = ".${UUID.randomUUID().toString().replace("-", "")}.lenc"
        return parent.createFile("application/octet-stream", name)
            ?: throw IllegalStateException("无法创建加密文件（可能缺少写权限）")
    }

    private fun deleteDoc(uri: String): Boolean =
        runCatching { DocumentFile.fromSingleUri(context, Uri.parse(uri))?.delete() == true }
            .getOrDefault(false)

    private fun encryptSongFiles(song: Song, key: SecretKeySpec, lock: PlaylistLock): Song {
        if (song.encrypted) return song
        val parent = parentDirOf(song.treeUri, song.relPath)
        val salt = Base64.getDecoder().decode(lock.salt)
        val wrappedKey = Base64.getDecoder().decode(lock.wrappedKey)
        var newAudio: DocumentFile? = null
        var newLrc: DocumentFile? = null
        try {
            // 1) 先把音频密文写到新文件，原文件先不动
            val audioDoc = runCatching { DocumentFile.fromSingleUri(context, Uri.parse(song.uri)) }.getOrNull()
            val audioSize = audioDoc?.length()?.takeIf { it > 0L } ?: song.size
            if (audioSize <= 0L) throw IllegalStateException("无法读取原文件大小")
            val audioMeta = EncryptedFileMeta(
                relPath = song.relPath,
                fileName = song.fileName,
                title = song.title,
                size = audioSize,
                kind = EncryptedFileMeta.KIND_AUDIO,
            )
            newAudio = createHiddenDoc(parent)
            context.contentResolver.openInputStream(Uri.parse(song.uri))?.use { input ->
                context.contentResolver.openOutputStream(newAudio.uri, "wt")?.use { out ->
                    PlaylistCrypto.encryptStream(
                        input, out, key, salt, lock.iterations, wrappedKey, audioMeta,
                    )
                } ?: throw IllegalStateException("无法写入加密文件")
            } ?: throw FileNotFoundException("无法读取原文件")

            // 2) 同名歌词也加密成独立自描述密文
            val lrcUri = song.lrcUri
            if (!song.lrcEncrypted && lrcUri != null) {
                val bytes = context.contentResolver.openInputStream(Uri.parse(lrcUri))
                    ?.use { it.readBytes() }
                if (bytes != null && bytes.isNotEmpty()) {
                    val lrcName = runCatching { DocumentFile.fromSingleUri(context, Uri.parse(lrcUri))?.name }
                        .getOrNull()?.takeIf { it.isNotBlank() } ?: "${song.baseName}.lrc"
                    val dir = song.relPath.substringBeforeLast('/', "")
                    val lrcRelPath = if (dir.isEmpty()) lrcName else "$dir/$lrcName"
                    val lrcMeta = EncryptedFileMeta(
                        relPath = lrcRelPath,
                        fileName = lrcName,
                        title = lrcName,
                        size = bytes.size.toLong(),
                        kind = EncryptedFileMeta.KIND_LRC,
                    )
                    newLrc = createHiddenDoc(parent)
                    context.contentResolver.openOutputStream(newLrc.uri, "wt")?.use { out ->
                        PlaylistCrypto.encryptStream(
                            java.io.ByteArrayInputStream(bytes), out, key, salt, lock.iterations, wrappedKey, lrcMeta,
                        )
                    } ?: throw IllegalStateException("无法写入加密歌词")
                }
            }

            // 3) 两份密文都写好后再删原文件；音频删不掉则整体回滚
            if (!deleteDoc(song.uri)) {
                throw IllegalStateException("无法删除原文件（缺少写权限）")
            }
            var encryptedLrcUri: String? = song.lrcUri
            var lrcEncrypted = song.lrcEncrypted
            if (newLrc != null && lrcUri != null) {
                if (deleteDoc(lrcUri)) {
                    encryptedLrcUri = newLrc.uri.toString()
                    lrcEncrypted = true
                } else {
                    // 歌词删不掉就保留原歌词和原引用，不让它变成读不了的密文
                    runCatching { newLrc.delete() }
                    newLrc = null
                }
            }

            return song.copy(
                uri = newAudio.uri.toString(),
                encrypted = true,
                lrcUri = encryptedLrcUri,
                lrcEncrypted = lrcEncrypted,
                encFileName = newAudio.name,
                encLrcFileName = if (lrcEncrypted) newLrc?.name ?: song.encLrcFileName else null,
            )
        } catch (t: Throwable) {
            runCatching { newAudio?.delete() }
            runCatching { newLrc?.delete() }
            throw t
        }
    }

    private fun decryptSongFiles(song: Song, key: SecretKeySpec): Song {
        if (!song.encrypted && !song.lrcEncrypted) return song
        val parent = parentDirOf(song.treeUri, song.relPath)
        var result = song

        if (result.encrypted) {
            val doc = parent.createFile(mimeFor(result.fileName), result.fileName)
                ?: throw IllegalStateException("无法还原文件（可能缺少写权限）")
            try {
                context.contentResolver.openInputStream(Uri.parse(result.uri))?.use { input ->
                    context.contentResolver.openOutputStream(doc.uri, "wt")?.use { out ->
                        PlaylistCrypto.decryptStream(input, out, key)
                    } ?: throw IllegalStateException("无法写入还原文件")
                } ?: throw FileNotFoundException("无法读取加密文件")
                if (!deleteDoc(result.uri)) {
                    runCatching { doc.delete() }
                    throw IllegalStateException("无法删除加密文件")
                }
                val actualName = doc.name ?: result.fileName
                result = result.copy(
                    uri = doc.uri.toString(),
                    fileName = actualName,
                    encrypted = false,
                    encFileName = null,
                )
            } catch (t: Throwable) {
                runCatching { doc.delete() }
                throw t
            }
        }

        if (result.lrcEncrypted && result.lrcUri != null) {
            runCatching {
                val encryptedLrcUri = result.lrcUri ?: return@runCatching
                val lrcDoc = parent.createFile("text/plain", "${result.baseName}.lrc")
                    ?: return@runCatching
                try {
                    val plain = context.contentResolver.openInputStream(Uri.parse(encryptedLrcUri))?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        PlaylistCrypto.decryptStream(input, out, key)
                        out.toByteArray()
                    } ?: return@runCatching
                    context.contentResolver.openOutputStream(lrcDoc.uri, "wt")?.use { it.write(plain) }
                        ?: return@runCatching
                    if (!deleteDoc(encryptedLrcUri)) {
                        runCatching { lrcDoc.delete() }
                        return@runCatching
                    }
                    result = result.copy(
                        lrcUri = lrcDoc.uri.toString(),
                        lrcEncrypted = false,
                        encLrcFileName = null,
                    )
                } catch (_: Throwable) {
                    runCatching { lrcDoc.delete() }
                }
            }
        }
        return result
    }

    private fun mimeFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "wav", "wave" -> "audio/x-wav"
        "m4a", "m4b", "mp4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "ape" -> "audio/x-ape"
        "wma" -> "audio/x-ms-wma"
        "wv" -> "audio/x-wavpack"
        "dsf", "dff" -> "audio/x-dsd"
        else -> "audio/*"
    }

    /**
     * 删除一首歌对应的**本地文件**，并从曲库 / 收藏里移除。
     *
     * 走 SAF 的 `DocumentFile.delete()`，需要目录的写权限：
     * - 新添加的目录会同时申请读写（见 HomeScreen），删除开箱可用；
     * - 早期版本只申请了读权限的目录，这里会返回一条明确的提示，
     *   让用户移除目录后重新添加 —— tree uri 不变，收藏和歌词微调都不会丢。
     *
     * 文件已经不存在的（在别的 App 里删过）不算失败，直接清掉曲库记录。
     */
    suspend fun deleteSong(songId: String): DeleteResult = withContext(Dispatchers.IO) {
        val song = song(songId) ?: return@withContext DeleteResult.Failed("这首歌已经不在曲库里了")

        // 幂等：已经有读写授权时什么都不会发生；只有读权限的旧目录会抛 SecurityException，
        // 这里吞掉，真正的失败会在 delete() 时以更具体的文案报出来。
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                Uri.parse(song.treeUri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }

        val document = runCatching { DocumentFile.fromSingleUri(context, Uri.parse(song.uri)) }.getOrNull()
        if (document == null || !document.exists()) {
            removeSongFromLibrary(song)
            return@withContext DeleteResult.Deleted(song.title, fileMissing = true)
        }

        val deleted = try {
            document.delete()
        } catch (e: SecurityException) {
            return@withContext DeleteResult.Failed(
                "没有删除权限。请回首页移除这个目录后重新添加（重新授权会同时申请读写）"
            )
        } catch (t: Throwable) {
            return@withContext DeleteResult.Failed(t.message ?: "删除失败")
        }

        if (!deleted) {
            return@withContext DeleteResult.Failed("系统拒绝删除这个文件（可能被其他 App 占用或只读）")
        }

        // 加密列表解锁状态下删除歌曲：顺带清掉加密歌词，避免留下孤立密文
        if (song.lrcEncrypted && song.lrcUri != null) {
            runCatching { DocumentFile.fromSingleUri(context, Uri.parse(song.lrcUri))?.delete() }
        }

        removeSongFromLibrary(song)
        DeleteResult.Deleted(song.title)
    }

    /**
     * 只把歌从播放列表移除，**不动文件**。
     *
     * 会记住这个 id：重新扫描目录时按它过滤，被移除的歌不会又冒出来。
     * 返回被移除的歌，供 Snackbar 的「撤销」用；曲库里找不到时返回 null。
     */
    suspend fun removeFromPlaylist(songId: String): Song? = withContext(Dispatchers.IO) {
        val song = song(songId) ?: return@withContext null
        val nextRemoved = _removed.value + song.id
        _removed.value = nextRemoved
        store.saveRemovedSongs(nextRemoved)
        dropSongFromLists(song)
        song
    }

    /**
     * 撤销「仅移除」：把歌放回它原来的播放列表，并取消隐藏标记。
     * 用的是内存里保存的 Song 数据，不需要重新扫描目录。
     */
    suspend fun restoreSong(song: Song) = withContext(Dispatchers.IO) {
        if (_removed.value.contains(song.id)) {
            val nextRemoved = _removed.value - song.id
            _removed.value = nextRemoved
            store.saveRemovedSongs(nextRemoved)
        }

        val collator = Collator.getInstance(Locale.CHINA)
        val now = System.currentTimeMillis()
        val next = _playlists.value.map { playlist ->
            if (playlist.id != song.treeUri) {
                playlist
            } else {
                playlist.copy(
                    songs = (playlist.songs + song)
                        .distinctBy { it.id }
                        .sortedWith(Comparator { a, b -> collator.compare(a.title, b.title) }),
                    updatedAt = now,
                )
            }
        }
        persist(next)
    }

    /** 从播放列表里摘掉这首歌并落盘（不碰文件，也不碰收藏）。 */
    private suspend fun dropSongFromLists(song: Song) {
        val now = System.currentTimeMillis()
        val next = _playlists.value.map { playlist ->
            if (playlist.songs.none { it.id == song.id }) {
                playlist
            } else {
                playlist.copy(
                    songs = playlist.songs.filterNot { it.id == song.id },
                    updatedAt = now,
                )
            }
        }
        persist(next)
    }

    /** 文件删掉后同步清理曲库与收藏，避免留下点不开的死条目。 */
    private suspend fun removeSongFromLibrary(song: Song) {
        dropSongFromLists(song)

        // 物理删除后文件不会再被扫到，隐藏标记留着也没意义
        if (_removed.value.contains(song.id)) {
            val nextRemoved = _removed.value - song.id
            _removed.value = nextRemoved
            store.saveRemovedSongs(nextRemoved)
        }

        if (_favorites.value.contains(song.id)) {
            val left = _favorites.value - song.id
            _favorites.value = left
            store.saveFavorites(left)
        }
    }

    /**
     * 跨目录**全局**搜索：按显示名匹配所有目录里的歌，并带上它所属的目录名。
     * 空查询返回空列表（不返回全库，免得误触发一个巨大的列表）。
     */
    fun searchSongs(query: String): List<SongHit> {
        val keyword = query.trim()
        if (keyword.isEmpty()) return emptyList()
        val collator = Collator.getInstance(Locale.CHINA)
        return _playlists.value
            .asSequence()
            .flatMap { playlist ->
                playlist.songs.asSequence()
                    .filter { it.title.contains(keyword, ignoreCase = true) }
                    .map { SongHit(it, playlist.name) }
            }
            .distinctBy { it.song.id }
            .sortedWith(Comparator { a, b -> collator.compare(a.song.title, b.song.title) })
            .toList()
    }

    /** 曲库里的歌曲总数，搜索页空态提示用。 */
    fun totalSongCount(): Int = _playlists.value.sumOf { it.songs.size }

    /** 重新扫描所有目录，返回扫描摘要（成功目录数 / 歌曲总数 / 失败目录数）。 */
    suspend fun rescanAll(): RescanSummary {
        val all = _playlists.value.toList()
        var songs = 0
        var failed = 0
        all.forEach { playlist ->
            when (val result = rescan(playlist.id)) {
                is AddResult.Rescanned -> songs += result.count
                is AddResult.Added -> songs += result.count
                is AddResult.Encrypted -> Unit
                is AddResult.Failed -> failed++
            }
        }
        return RescanSummary(playlists = all.size, songs = songs, failed = failed)
    }

    /** 清空收藏，返回实际清掉的歌曲数（已失效的收藏不算）。 */
    suspend fun clearFavorites(): Int {
        val count = favoriteSongs().size
        if (_favorites.value.isEmpty()) return 0
        _favorites.value = emptySet()
        withContext(Dispatchers.IO) { store.saveFavorites(emptySet()) }
        return count
    }

    private suspend fun scanTree(playlistId: String, treeUri: Uri, name: String): List<Song> {
        _scanning.value = ScanState(name, "", 0)
        val raws = scanner.scan(treeUri) { dir, found ->
            _scanning.value = ScanState(name, dir, found)
        }
        _scanning.value = ScanState(name, "", raws.size)

        // 不读音频标签：标题直接用文件名（去扩展名），艺术家/专辑/时长都不读。
        // 时长由播放器在播放时实时提供，扫描阶段不预读，避免逐个开 MediaMetadataRetriever。
        // 同时过滤掉「只从列表移除」的歌，否则每次重新扫描都会把它们放回来。
        val hidden = _removed.value
        val collator = Collator.getInstance(Locale.CHINA)
        return raws
            .distinctBy { it.uri.toString() }
            .filterNot { it.uri.toString() in hidden }
            .map { raw ->
                Song(
                    id = raw.uri.toString(),
                    uri = raw.uri.toString(),
                    treeUri = playlistId,
                    relPath = raw.relPath,
                    fileName = raw.name,
                    title = raw.name.substringBeforeLast('.'),
                    artist = null,
                    album = null,
                    durationMs = 0L,
                    size = raw.size,
                    modified = raw.modified,
                    lrcUri = raw.lrcUri?.toString(),
                )
            }
            .sortedWith(Comparator { a, b -> collator.compare(a.title, b.title) })
    }

    /**
     * 写盘。加密列表永远不把明文歌曲清单写入 DataStore：
     * 已解锁且有歌曲时先重新用 fileKey 加密清单，再清空 songs 字段。
     */
    private suspend fun persist(list: List<Playlist>) {
        // 内存里也同步最新的密封清单，避免「解锁 → 修改 → 锁定 → 再次解锁」读到旧清单
        val synced = list.map { p ->
            if (!p.encrypted && !p.listLocked) {
                p
            } else {
                val key = EncryptionSession.key(p.id)
                if (key != null && p.songs.isNotEmpty()) {
                    p.copy(
                        encryptedSongs = PlaylistCrypto.sealSongs(p.songs, key),
                        encryptedCount = p.songs.size,
                        encryptedLrcCount = p.songs.count { it.lrcEncrypted },
                    )
                } else {
                    p
                }
            }
        }
        _playlists.value = synced
        val storage = synced.map { p ->
            if ((p.encrypted || p.listLocked) && p.songs.isNotEmpty()) {
                p.copy(songs = emptyList())
            } else {
                p
            }
        }
        withContext(Dispatchers.IO) { store.savePlaylists(storage) }
    }

    companion object {
        private const val LOCK_ITERATIONS = 120_000
    }
}
