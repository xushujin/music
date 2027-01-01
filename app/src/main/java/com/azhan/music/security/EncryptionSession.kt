package com.azhan.music.security

import java.util.concurrent.ConcurrentHashMap
import javax.crypto.spec.SecretKeySpec

/**
 * 仅在内存里保存已解锁播放列表的文件密钥（按目录树 uri 索引）。
 * 进程被杀 / 用户点锁定后即失效，密钥本身不落盘（落盘的只有被密码包裹过的副本）。
 */
object EncryptionSession {

    private val keys = ConcurrentHashMap<String, SecretKeySpec>()

    fun register(playlistId: String, key: SecretKeySpec) {
        keys[playlistId] = key
    }

    fun key(playlistId: String): SecretKeySpec? = keys[playlistId]

    fun isUnlocked(playlistId: String): Boolean = keys.containsKey(playlistId)

    fun unregister(playlistId: String) {
        keys.remove(playlistId)
    }

    fun clear() {
        keys.clear()
    }
}
