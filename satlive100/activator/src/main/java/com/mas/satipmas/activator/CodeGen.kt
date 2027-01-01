package com.mas.satipmas.activator

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPrivateKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale

/**
 * نفس صيغة الأكواد التي يتحقق منها التطبيق في License.kt:
 * 15 بايت بيانات + 64 بايت توقيع = 79 بايت، مشفّرة Base32 (RFC 4648 بدون حشو).
 *
 * البيانات: [0]=1 إصدار، [1]=الخطة، [2]=المشاهدة، [3..4]=يوم الإصدار، [5..6]=الأيام، [7..14]=بصمة الجهاز.
 */
object CodeGen {

    const val EPOCH_MS = 1735689600000L   // 2025-01-01 UTC
    const val DAY_MS = 86_400_000L
    const val PAYLOAD_LEN = 15
    const val SIG_LEN = 64
    const val CODE_LEN = PAYLOAD_LEN + SIG_LEN
    const val DEVICE_CHARS = 13
    const val DEVICE_BYTES = 8

    /** المفتاح العام من License.kt (X.509 / SPKI). */
    const val PUB_B64 =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE4+DBhoo877/O5gWqaPBVIwVCLo+vHlCefuRKlOKW2ofuy+frt7JUSCwPmSo+VsR8szpkG5k/vQ07QuAjdyasMA=="

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val b64: Base64.Decoder = Base64.getDecoder()

    fun base32Encode(b: ByteArray): String {
        val sb = StringBuilder()
        var buf = 0
        var bits = 0
        for (x in b) {
            buf = (buf shl 8) or (x.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                sb.append(ALPHABET[(buf shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) sb.append(ALPHABET[(buf shl (5 - bits)) and 31])
        return sb.toString()
    }

    fun base32Decode(s: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var buf = 0
        var bits = 0
        for (c in s) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buf = (buf shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buf shr (bits - 8)) and 0xFF)
                bits -= 8
            }
        }
        return out.toByteArray()
    }

    /** يقبل الشكل المشرَّح والمسافات والحروف الصغيرة، ويُرجع الحروف الصحيحة فقط. */
    fun normalizeDeviceCode(text: String): String =
        text.uppercase(Locale.ROOT).filter { (it in 'A'..'Z') || (it in '2'..'7') }

    /** 13 حرفاً Base32 = 8 بايت، وإلا null. */
    fun parseDeviceCode(text: String): ByteArray? {
        val c = normalizeDeviceCode(text)
        if (c.length != DEVICE_CHARS) return null
        val b = base32Decode(c) ?: return null
        return if (b.size == DEVICE_BYTES) b else null
    }

    fun formatDeviceCode(dev: ByteArray): String = base32Encode(dev).chunked(4).joinToString("-")

    fun formatCode(code: String): String = code.chunked(8).joinToString("-")

    fun issuedDay(nowMs: Long): Int = ((nowMs - EPOCH_MS) / DAY_MS).toInt()

    fun buildPayload(plan: Int, viewing: Boolean, days: Int, dev: ByteArray, nowMs: Long): ByteArray {
        require(dev.size == DEVICE_BYTES) { "device code must be 8 bytes" }
        require(days in 0..0xFFFF) { "days out of range" }
        val issued = issuedDay(nowMs)
        val p = ByteArray(PAYLOAD_LEN)
        p[0] = 1
        p[1] = (plan and 0xFF).toByte()
        p[2] = if (viewing) 1.toByte() else 0.toByte()
        p[3] = ((issued shr 8) and 0xFF).toByte()
        p[4] = (issued and 0xFF).toByte()
        p[5] = ((days shr 8) and 0xFF).toByte()
        p[6] = (days and 0xFF).toByte()
        System.arraycopy(dev, 0, p, 7, DEVICE_BYTES)
        return p
    }

    /** يوم الانتهاء، أو null للاشتراك الدائم. */
    fun expiryMs(issued: Int, days: Int): Long? =
        if (days == 0) null else EPOCH_MS + (issued.toLong() + days) * DAY_MS

    fun ecSpec(): ECParameterSpec {
        val ap = AlgorithmParameters.getInstance("EC")
        ap.init(ECGenParameterSpec("secp256r1"))
        return ap.getParameterSpec(ECParameterSpec::class.java)
    }

    fun privateKeyFromD(d: ByteArray): ECPrivateKey {
        val kf = KeyFactory.getInstance("EC")
        return kf.generatePrivate(ECPrivateKeySpec(BigInteger(1, d), ecSpec())) as ECPrivateKey
    }

    fun publicKey(): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b64.decode(PUB_B64)))

    /** يوقّع بـ SHA256withECDSA ثم يحوّل التوقيع إلى r||s (64 بايت) كما تتوقعه License.kt. */
    fun sign(priv: ECPrivateKey, payload: ByteArray): ByteArray {
        val s = Signature.getInstance("SHA256withECDSA")
        s.initSign(priv)
        s.update(payload)
        return derToRaw(s.sign()) ?: throw IllegalStateException("توقيع غير صالح")
    }

    /** r||s إلى DER، مطابق لـ rawToDer في License.kt. */
    fun rawToDer(raw: ByteArray): ByteArray {
        fun enc(x: ByteArray): ByteArray {
            var i = 0
            while (i < x.size - 1 && x[i].toInt() == 0) i++
            var v = x.copyOfRange(i, x.size)
            if ((v[0].toInt() and 0x80) != 0) v = byteArrayOf(0) + v
            return byteArrayOf(0x02, v.size.toByte()) + v
        }
        val body = enc(raw.copyOfRange(0, 32)) + enc(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    /** DER إلى r||s مع إعادة الحشو إلى 32 بايت لكل جزء. */
    fun derToRaw(der: ByteArray): ByteArray? {
        if (der.size < 8 || der[0] != 0x30.toByte()) return null
        var i = 1
        var len = der[i].toInt() and 0xFF
        i++
        if ((len and 0x80) != 0) {
            val n = len and 0x7F
            len = 0
            for (k in 0 until n) {
                if (i >= der.size) return null
                len = (len shl 8) or (der[i].toInt() and 0xFF)
                i++
            }
        }
        val out = ByteArray(64)
        for (part in 0..1) {
            if (i + 1 >= der.size || der[i] != 0x02.toByte()) return null
            i++
            val ilen = der[i].toInt() and 0xFF
            i++
            if (i + ilen > der.size) return null
            var v = der.copyOfRange(i, i + ilen)
            i += ilen
            var st = 0
            while (st < v.size - 1 && v[st] == 0.toByte()) st++
            v = v.copyOfRange(st, v.size)
            if (v.size > 32) return null
            System.arraycopy(v, 0, out, part * 32 + (32 - v.size), v.size)
        }
        return out
    }

    /** التحقق بالمفتاح العام نفسه الذي يستخدمه التطبيق. */
    fun verify(payload: ByteArray, sigRaw: ByteArray): Boolean = try {
        val s = Signature.getInstance("SHA256withECDSA")
        s.initVerify(publicKey())
        s.update(payload)
        s.verify(rawToDer(sigRaw))
    } catch (e: Exception) {
        false
    }

    // ===== اشتقاق المفتاح العام من المفتاح الخاص (P-256) =====
    // للتأكد إن المفتاح الخاص المخزَّن هو نفسه المفتاح العام المضمّن في التطبيق.

    private val FP = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
    private val FA = FP.subtract(BigInteger.valueOf(3))
    private val FB = BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16)
    private val GX = BigInteger("6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296", 16)
    private val GY = BigInteger("4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5", 16)

    private class Pt(val x: BigInteger, val y: BigInteger, val inf: Boolean = false)

    private fun add(p1: Pt, p2: Pt): Pt {
        if (p1.inf) return p2
        if (p2.inf) return p1
        val lam: BigInteger
        if (p1.x == p2.x) {
            if ((p1.y + p2.y).mod(FP) == BigInteger.ZERO) return Pt(BigInteger.ZERO, BigInteger.ZERO, true)
            lam = (BigInteger.valueOf(3) * p1.x * p1.x + FA).mod(FP) * p1.y.shiftLeft(1).mod(FP).modInverse(FP).mod(FP)
        } else {
            lam = (p2.y - p1.y).mod(FP) * (p2.x - p1.x).mod(FP).modInverse(FP).mod(FP)
        }
        val x3 = (lam * lam - p1.x - p2.x).mod(FP)
        val y3 = (lam * (p1.x - x3) - p1.y).mod(FP)
        return Pt(x3, y3)
    }

    /** ضرب نقطة في عدد (double-and-add). */
    fun scalarMult(k: BigInteger): Pair<BigInteger, BigInteger> {
        var r = Pt(BigInteger.ZERO, BigInteger.ZERO, true)
        var q = Pt(GX, GY)
        var n = k
        while (n > BigInteger.ZERO) {
            if (n.testBit(0)) r = add(r, q)
            q = add(q, q)
            n = n.shiftRight(1)
        }
        return Pair(r.x, r.y)
    }

    private fun fixed32(v: BigInteger): ByteArray {
        val b = v.toByteArray()
        return when {
            b.size == 32 -> b
            b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
            else -> ByteArray(32 - b.size) + b
        }
    }

    /** SPKI للمفتاح العام المشتق من d، أو null لو d خارج المدى. */
    fun publicKeyFromPrivate(d: ByteArray): ByteArray? = try {
        val k = BigInteger(1, d)
        if (k <= BigInteger.ZERO || k >= FP) null else {
            val (x, y) = scalarMult(k)
            val head = byteArrayOf(
                0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(),
                0x3D, 0x02, 0x01, 0x06, 0x08, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(),
                0x3D, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00, 0x04
            )
            head + fixed32(x) + fixed32(y)
        }
    } catch (e: Exception) {
        null
    }

    /** هل المفتاح الخاص ده هو صاحب المفتاح العام المضمّن في License.kt؟ */
    fun publicKeyMatchesVault(d: ByteArray): Boolean {
        val enc = publicKeyFromPrivate(d) ?: return false
        return enc.contentEquals(b64.decode(PUB_B64))
    }

    fun encodeCode(payload: ByteArray, sig: ByteArray): String {
        val all = ByteArray(payload.size + sig.size)
        System.arraycopy(payload, 0, all, 0, payload.size)
        System.arraycopy(sig, 0, all, payload.size, sig.size)
        return base32Encode(all)
    }
}
