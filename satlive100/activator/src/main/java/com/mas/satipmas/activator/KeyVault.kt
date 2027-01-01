package com.mas.satipmas.activator

import android.util.Base64
import org.json.JSONObject
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * يحمل المفتاح الخاص بعد فكّه، ولا يبقى في الذاكرة إلا أثناء فتح الأداة.
 * عند الانتقال للخلفية يُمسح المفتاح.
 */
object KeyVault {

    private var scalar: ByteArray? = null

    /** هل المفتاح الخاص ده هو صاحب المفتاح العام المضمّن في التطبيق؟ يُحسب عند الفتح. */
    var keyMatches: Boolean = false
        private set

    val unlocked: Boolean get() = scalar != null

    /** يفكّ المفتاح بكلمة السر. يرجع false لو كلمة السر غلط. */
    fun unlock(password: String): Boolean {
        lock()
        var keyBytes: ByteArray? = null
        var plain: ByteArray? = null
        return try {
            val salt = Base64.decode(VaultBlob.SALT_B64, Base64.DEFAULT)
            val iv = Base64.decode(VaultBlob.IV_B64, Base64.DEFAULT)
            val ct = Base64.decode(VaultBlob.CT_B64, Base64.DEFAULT)

            val spec = PBEKeySpec(password.toCharArray(), salt, VaultBlob.ITERATIONS, 256)
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            keyBytes = factory.generateSecret(spec).encoded

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(128, iv)
            )
            plain = cipher.doFinal(ct)

            val jwk = JSONObject(String(plain, Charsets.UTF_8))
            val d = Base64.decode(
                jwk.getString("d"),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            if (d.size != 32) {
                Arrays.fill(d, 0)
                false
            } else {
                scalar = d
                keyMatches = CodeGen.publicKeyMatchesVault(d)
                true
            }
        } catch (e: Exception) {
            false
        } finally {
            plain?.let { Arrays.fill(it, 0) }
            keyBytes?.let { Arrays.fill(it, 0) }
        }
    }

    /** يوقّع البيانات، أو null لو الأداة مقفولة. */
    fun sign(payload: ByteArray): ByteArray? {
        val d = scalar ?: return null
        return try {
            CodeGen.sign(CodeGen.privateKeyFromD(d), payload)
        } catch (e: Exception) {
            null
        }
    }

    fun lock() {
        scalar?.let { Arrays.fill(it, 0) }
        scalar = null
        keyMatches = false
    }
}
