package com.mas.satipmas.activator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPrivateKey

/**
 * يتحقق من أن صيغة الأكواد مطابقة تماماً لأداة HTML ولـ License.kt في تطبيق سات لايف.
 * القيم المتوقعة مولّدة من نفس دوال الأداة القديمة (b32enc / buildPayload / rawToDer).
 */
class CodeGenTest {

    private fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    private fun bytes(h: String): ByteArray {
        val clean = h.replace(" ", "").replace("\n", "")
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    @Test
    fun deviceCodeAcceptsDashedAndLowercase() {
        val dev = CodeGen.parseDeviceCode("jbsw-y3df-orsxq")
        assertNotNull(dev)
        assertEquals(8, dev!!.size)
        assertEquals("48656c6c65746578", hex(dev))
        assertEquals("JBSW-Y3DF-ORSX-Q", CodeGen.formatDeviceCode(dev))
        // نفس الشكل بدون شرطات وبمسافات
        assertEquals(hex(dev), hex(CodeGen.parseDeviceCode(" JBSW Y3DF ORSXQ ")!!))
    }

    @Test
    fun deviceCodeRejectsWrongLengthOrAlphabet() {
        assertNull(CodeGen.parseDeviceCode(""))
        assertNull(CodeGen.parseDeviceCode("JBSW-Y3DF"))
        assertNull(CodeGen.parseDeviceCode("JBSW-Y3DF-ORSX-QQ"))
        // 0 و 1 و 8 و 9 ليست من أبجدية Base32
        assertNull(CodeGen.parseDeviceCode("JBS0-Y3DF-ORSX-Q"))
    }

    @Test
    fun payloadMatchesReferenceBytes() {
        val dev = CodeGen.parseDeviceCode("JBSWY3DFORSXQ")!!
        val now = CodeGen.EPOCH_MS + 724L * CodeGen.DAY_MS
        assertEquals(724, CodeGen.issuedDay(now))

        val p4 = CodeGen.buildPayload(4, true, 365, dev, now)
        assertEquals(15, p4.size)
        assertEquals("01040102d4016d48656c6c65746578", hex(p4))

        val p5 = CodeGen.buildPayload(5, true, 0, dev, now)
        assertEquals("01050102d4000048656c6c65746578", hex(p5))

        val p2 = CodeGen.buildPayload(2, false, 90, dev, now)
        assertEquals("01020002d4005a48656c6c65746578", hex(p2))
    }

    @Test
    fun base32MatchesLicenseImplementation() {
        assertEquals("JBSWY3DFORSXQ", CodeGen.base32Encode(bytes("48656c6c65746578")))
        val payload = CodeGen.buildPayload(4, true, 365, bytes("48656c6c65746578"), CodeGen.EPOCH_MS + 724L * CodeGen.DAY_MS)
        val code = CodeGen.encodeCode(payload, ByteArray(64))
        assertEquals(127, code.length)
        assertEquals(79, CodeGen.base32Decode(code)!!.size)
        assertEquals("AECACAWUAFWUQZLMNRSXIZLY", code.substring(0, 24))
    }

    @Test
    fun derAndRawAreConvertible() {
        val raw = bytes(
            "343423fe50ff89b8e33618f9699a2599e5dd853246e2fbc5e0877eb2b36dbd99" +
                "ead83424c58a0066868a29f1b5ab4b7a6bd612edd6af57e5f051595f6d29d4f2"
        )
        val der = bytes(
            "30450220343423fe50ff89b8e33618f9699a2599e5dd853246e2fbc5e0877eb2b36dbd99" +
                "022100ead83424c58a0066868a29f1b5ab4b7a6bd612edd6af57e5f051595f6d29d4f2"
        )
        assertEquals(hex(der), hex(CodeGen.rawToDer(raw)))
        assertEquals(hex(raw), hex(CodeGen.derToRaw(der)!!))
    }

    @Test
    fun derToRawPadsShortScalars() {
        // r و s بأطوال مختلفة (حالة شائعة عندما يبدأ الجزء بصفر)
        val der = bytes("300b0203010203020404050607")
        val raw = CodeGen.derToRaw(der)
        assertNotNull(raw)
        assertEquals(64, raw!!.size)
        assertEquals("010203", hex(raw.copyOfRange(29, 32)))
        assertEquals("04050607", hex(raw.copyOfRange(60, 64)))
        assertEquals("0000000000000000000000000000000000000000000000000000000000", hex(raw.copyOfRange(0, 29)))
    }

    @Test
    fun signingProducesSixtyFourBytesThatVerify() {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(256)
        val kp = kpg.generateKeyPair()
        val payload = CodeGen.buildPayload(4, true, 365, bytes("48656c6c65746578"), CodeGen.EPOCH_MS + 724L * CodeGen.DAY_MS)

        val sig = CodeGen.sign(kp.private as ECPrivateKey, payload)
        assertEquals(64, sig.size)

        val v = Signature.getInstance("SHA256withECDSA")
        v.initVerify(kp.public)
        v.update(payload)
        assertTrue(v.verify(CodeGen.rawToDer(sig)))

        // أي تغيير في البيانات يُفسد التوقيع
        val tampered = payload.copyOf()
        tampered[1] = 5
        val v2 = Signature.getInstance("SHA256withECDSA")
        v2.initVerify(kp.public)
        v2.update(tampered)
        assertFalse(v2.verify(CodeGen.rawToDer(sig)))
    }

    @Test
    fun embeddedPublicKeyRejectsForeignSignature() {
        // المفتاح العام المضمّن في License.kt يجب أن يرفض توقيعاً بمفتاح آخر،
        // ويقبل صفر توقيع لا شيء.
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(256)
        val kp = kpg.generateKeyPair()
        val payload = CodeGen.buildPayload(4, true, 365, bytes("48656c6c65746578"), CodeGen.EPOCH_MS + 724L * CodeGen.DAY_MS)
        val sig = CodeGen.sign(kp.private as ECPrivateKey, payload)

        assertFalse(CodeGen.verify(payload, sig))
        assertFalse(CodeGen.verify(payload, ByteArray(64)))
    }

    @Test
    fun embeddedPublicKeyIsTheLicenseKey() {
        // 91 بايت = SPKI لـ P-256، ويبدأ بـ 30 59 30 13 06 07 2a8648ce3d0201
        val enc = CodeGen.publicKey().encoded
        assertEquals(91, enc.size)
        assertEquals("3059301306072a8648ce3d020106082a8648ce3d03010703420004", hex(enc.copyOfRange(0, 27)))
    }

    @Test
    fun expiryFollowsIssuedDay() {
        assertNull(CodeGen.expiryMs(724, 0))
        assertEquals(CodeGen.EPOCH_MS + 1089L * CodeGen.DAY_MS, CodeGen.expiryMs(724, 365)!!)
    }

    @Test
    fun plansMatchAgreedSchedule() {
        // الخطط المتفق عليها: كلها بالمشاهدة، والمدة من الخطة نفسها.
        val byId = PLANS.associateBy { it.id }
        assertEquals(6, PLANS.size)
        assertEquals(7, byId.getValue(1).days)
        assertEquals(0, byId.getValue(1).price)
        assertEquals(90, byId.getValue(2).days)
        assertEquals(10, byId.getValue(2).price)
        assertEquals(180, byId.getValue(3).days)
        assertEquals(20, byId.getValue(3).price)
        assertEquals(365, byId.getValue(4).days)
        assertEquals(30, byId.getValue(4).price)
        assertEquals(0, byId.getValue(5).days)
        assertEquals(40, byId.getValue(5).price)
        assertEquals(7, byId.getValue(PLAN_EXTEND).days)
        assertTrue(PLANS.all { it.viewing })
        assertEquals(0, byId.getValue(5).days)
    }

    @Test
    fun planPayloadCarriesViewingAndDays() {
        val dev = CodeGen.parseDeviceCode("JBSWY3DFORSXQ")!!
        val now = CodeGen.EPOCH_MS + 730L * CodeGen.DAY_MS
        for (p in PLANS) {
            val payload = CodeGen.buildPayload(p.id, p.viewing, p.days, dev, now)
            assertEquals(p.id, payload[1].toInt() and 0xFF)
            assertEquals(1, payload[2].toInt() and 0x01)
            assertEquals(p.days, ((payload[5].toInt() and 0xFF) shl 8) or (payload[6].toInt() and 0xFF))
        }
    }

    @Test
    fun derivedPublicKeyMatchesJdk() {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(256)
        for (i in 0 until 5) {
            val kp = kpg.generateKeyPair()
            val d = (kp.private as ECPrivateKey).s
            val enc = CodeGen.publicKeyFromPrivate(d.toByteArray())
            assertNotNull(enc)
            assertEquals(hex(kp.public.encoded), hex(enc!!))
        }
    }

    @Test
    fun vaultBlobHasExpectedShape() {
        assertEquals(250_000, VaultBlob.ITERATIONS)
        assertEquals(16, java.util.Base64.getDecoder().decode(VaultBlob.SALT_B64).size)
        assertEquals(12, java.util.Base64.getDecoder().decode(VaultBlob.IV_B64).size)
        // النص المشفّر = JWK + وسم GCM بطول 16 بايت
        assertTrue(java.util.Base64.getDecoder().decode(VaultBlob.CT_B64).size > 80)
    }
}
