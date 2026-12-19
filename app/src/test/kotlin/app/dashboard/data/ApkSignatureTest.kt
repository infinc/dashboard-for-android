package app.dashboard.data

import com.google.crypto.tink.subtle.Ed25519Sign
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.io.encoding.Base64

class ApkSignatureTest {
    private val pair = Ed25519Sign.KeyPair.newKeyPair()
    private val publicB64 = Base64.encode(pair.publicKey)
    private val data = ByteArray(5000) { (it * 31).toByte() }
    private fun sign(bytes: ByteArray, key: ByteArray = pair.privateKey) = Base64.encode(Ed25519Sign(key).sign(bytes))

    @Test
    fun `正しい署名は通る`() {
        assertTrue(ApkSignature.verify(data, sign(data), publicB64))
        // 末尾の改行や空白は許す（ファイルに書いたとき）
        assertTrue(ApkSignature.verify(data, sign(data) + "\n", publicB64))
    }

    @Test
    fun `中身を 1 バイト変えると通らない`() {
        val tampered = data.copyOf().also { it[100] = (it[100] + 1).toByte() }
        assertFalse(ApkSignature.verify(tampered, sign(data), publicB64))
        assertFalse(ApkSignature.verify(data + byteArrayOf(0), sign(data), publicB64))
    }

    @Test
    fun `署名を壊したり別の鍵だと通らない`() {
        val good = sign(data)
        val bad = (if (good[0] == 'A') 'B' else 'A') + good.drop(1)
        assertFalse(ApkSignature.verify(data, bad, publicB64))
        val other = Ed25519Sign.KeyPair.newKeyPair()
        assertFalse(ApkSignature.verify(data, sign(data, other.privateKey), publicB64))
    }

    @Test
    fun `空や Base64 でないものは通らない`() {
        assertFalse(ApkSignature.verify(data, "", publicB64))
        assertFalse(ApkSignature.verify(data, "これは署名ではない", publicB64))
        assertFalse(ApkSignature.verify(data, Base64.encode(ByteArray(63)), publicB64))
        assertFalse(ApkSignature.verify(data, sign(data), "abc"))
        assertFalse(ApkSignature.verify(ByteArray(0), sign(data), publicB64))
    }

    @Test
    fun `埋め込みの公開鍵は 32 バイト`() {
        assertTrue(Base64.decode(ApkSignature.PUBLIC_KEY_B64).size == 32)
    }

    @Test
    fun `tools-sign-apk-mjs が作った署名を通す`() {
        // node の crypto で作った（tools/sign-apk.mjs と同じ形式）。Node ↔ Kotlin の互換の確認
        val pub = "FcJ4WFAB57R7t8bWgLvN5JQCXB5BXdSOAq9DQwG46/o="
        val sig = "UexDjX7WcXZVjWKmiREI9X8gX0r99S9bQZVs08CKCh5OUFtSmgWQ76Sc7Sxk7YhSdtMZPN8ePrqivsC924VhCA=="
        assertTrue(ApkSignature.verify("dashboard-test-payload".toByteArray(), sig, pub))
        assertFalse(ApkSignature.verify("dashboard-test-payloae".toByteArray(), sig, pub))
    }
}
