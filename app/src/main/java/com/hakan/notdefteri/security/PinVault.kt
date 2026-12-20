package com.hakan.notdefteri.security

import android.util.Base64
import androidx.compose.runtime.mutableStateOf
import com.hakan.notdefteri.data.Item
import com.hakan.notdefteri.data.Repository
import com.hakan.notdefteri.data.Settings
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Şifreli depolar. 4 rakamlı PIN'den PBKDF2 ile 256 bit anahtar türetilir; şifreli bir depodaki
 * notların başlık ve içeriği AES-256-GCM ile şifrelenir ("p1:" önekiyle, uygulama parolasından ayrı).
 * PIN saklanmaz, yalnızca doğrulama özeti tutulur. 5 yanlış denemeden sonra 1 dakika bekletilir.
 * Kilit açıkken anahtar yalnızca bellekte durur.
 */
object PinVault {
    private const val ITERATIONS = 200_000
    private const val PREFIX = "p1:"
    private const val MAX_FAILS = 5
    private const val WAIT_MS = 60_000L
    private var key: SecretKeySpec? = null
        set(v) { field = v; unlockedState.value = v != null }
    // Ekranlar kilit durumunu izleyebilsin diye (kilit kapanınca şifreli depo ekranı kapanır)
    private val unlockedState = mutableStateOf(false)

    val hasPin: Boolean get() = Settings.pinSalt != null && Settings.pinCheck != null
    val isUnlocked: Boolean get() = unlockedState.value

    fun isSecure(depotId: Int): Boolean = depotId in Settings.secureDepots
    fun isPinData(content: String): Boolean = content.startsWith(PREFIX)
    fun isPinItem(item: Item?): Boolean = item != null && item.locked && isPinData(item.content)

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private fun derive(pin: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    private fun check(k: SecretKeySpec) =
        b64(MessageDigest.getInstance("SHA-256").digest(k.encoded + "pin-dogrulama".toByteArray()))

    /** Yanlış denemeler yüzünden kaç saniye beklenmesi gerektiği (0 = beklemeye gerek yok). */
    fun waitSeconds(): Int =
        ((Settings.pinLockUntil - System.currentTimeMillis() + 999) / 1000).toInt().coerceAtLeast(0)

    fun unlock(pin: String): Boolean {
        if (waitSeconds() > 0) return false
        val salt = Settings.pinSalt ?: return false
        val k = derive(pin, unb64(salt))
        return if (check(k) == Settings.pinCheck) {
            key = k
            Settings.pinFails = 0
            true
        } else {
            val fails = Settings.pinFails + 1
            if (fails >= MAX_FAILS) {
                Settings.pinFails = 0
                Settings.pinLockUntil = System.currentTimeMillis() + WAIT_MS
            } else Settings.pinFails = fails
            false
        }
    }

    fun lock() {
        key = null
    }

    /** Yeni PIN belirler. Önceden PIN varsa kilit açık olmalı; şifreli notlar yeni PIN'le yeniden şifrelenir. */
    fun setPin(pin: String): Boolean {
        val oldKey = key
        if (hasPin && oldKey == null) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val newKey = derive(pin, salt)
        if (oldKey != null) {
            val reencrypted = Repository.items.value.filter { isPinItem(it) }.mapNotNull { item ->
                val (t, c) = decryptWith(oldKey, item.content) ?: return@mapNotNull null
                item.copy(content = encryptWith(newKey, t, c))
            }
            Repository.addAll(reencrypted)
        }
        Settings.pinSalt = b64(salt)
        Settings.pinCheck = check(newKey)
        Settings.pinFails = 0
        key = newKey
        return true
    }

    private fun encryptWith(k: SecretKeySpec, title: String, content: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv))
        val plain = JSONObject().put("t", title).put("c", content).toString().toByteArray()
        return PREFIX + b64(iv) + ":" + b64(cipher.doFinal(plain))
    }

    private fun decryptWith(k: SecretKeySpec, data: String): Pair<String, String>? = try {
        val parts = data.removePrefix(PREFIX).split(":")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, unb64(parts[0])))
        val o = JSONObject(String(cipher.doFinal(unb64(parts[1]))))
        o.optString("t") to o.optString("c")
    } catch (e: Exception) {
        null
    }

    /** Kilit açıkken başlık ve içeriği şifreler; kilitliyse hata verir. */
    fun encrypt(title: String, content: String): String =
        encryptWith(key ?: error("Şifreli depo kilitli"), title, content)

    fun decrypt(item: Item): Pair<String, String>? {
        val k = key ?: return null
        return decryptWith(k, item.content)
    }

    /** Listede göstermek için: kilit açıksa çözülmüş kopyayı, değilse öğenin kendisini döndürür. Kopya asla kaydedilmez. */
    fun reveal(item: Item): Item {
        if (!isPinItem(item)) return item
        val (t, c) = decrypt(item) ?: return item
        return item.copy(title = t, content = c, locked = false)
    }

    /** Depoyu şifreli yapar: içindeki kilitsiz notlar ve görevler PIN ile şifrelenir. */
    fun secureDepot(depotId: Int): Boolean {
        val k = key ?: return false
        val items = Repository.items.value.filter { it.archived && it.depotId == depotId && !it.locked }
        Repository.addAll(items.map { it.copy(title = "", content = encryptWith(k, it.title, it.content), locked = true) })
        Settings.secureDepots = Settings.secureDepots + depotId
        return true
    }

    /**
     * Depodaki PIN'le şifrelenmiş öğeleri çözer. [removeFlag] true ise depo şifresiz olur.
     * Biri bile çözülemezse hiçbir şey değiştirmeden false döner.
     */
    fun decryptDepot(depotId: Int, removeFlag: Boolean = true): Boolean {
        val k = key ?: return false
        val items = Repository.items.value.filter { it.archived && it.depotId == depotId && isPinItem(it) }
        val plain = items.map { item ->
            val (t, c) = decryptWith(k, item.content) ?: return false
            item.copy(title = t, content = c, locked = false)
        }
        Repository.addAll(plain)
        if (removeFlag) Settings.secureDepots = Settings.secureDepots - depotId
        return true
    }
}
