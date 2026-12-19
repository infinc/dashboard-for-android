package app.dashboard.data

import com.google.crypto.tink.subtle.Ed25519Verify
import java.io.File
import kotlin.io.encoding.Base64

/**
 * APK の署名（Ed25519）の確認。アプリ内の更新でダウンロードした APK を、システムのインストーラーへ渡す前に確かめる。
 *
 * 署名ファイル（`dashboard.apk.sig`）は「APK の中身そのものへの 64 バイトの署名」を Base64 にした 1 行
 * （FlareStackIDE の `.dmg.sig` と同じ形。作るのは `tools/sign-apk.mjs`）。
 * Android 自体の APK 署名（keystore）とは別で、置き場や通信経路での差し替えを見つけるためのもの。
 * 署名するのは APK だけで、カードや設定には署名しない。
 */
object ApkSignature {
    /** 公開鍵（Base64、生の 32 バイト）。鍵を作り直すと、いまの版からは更新できなくなる。 */
    const val PUBLIC_KEY_B64 = "mb5Qy2HQE39nXkIyEQGP4xttrjHvN75FQqO3zlRWs5s="

    /** [sigText]（`.sig` の中身）が [apk] への正しい署名か。読めない・壊れている・合わないときは false。 */
    fun verify(apk: File, sigText: String, publicKeyB64: String = PUBLIC_KEY_B64): Boolean =
        runCatching { verify(apk.readBytes(), sigText, publicKeyB64) }.getOrDefault(false)

    fun verify(data: ByteArray, sigText: String, publicKeyB64: String = PUBLIC_KEY_B64): Boolean = try {
        val sig = Base64.decode(sigText.trim())
        val key = Base64.decode(publicKeyB64.trim())
        if (sig.size != 64 || key.size != 32) {
            false
        } else {
            Ed25519Verify(key).verify(sig, data)
            true
        }
    } catch (e: Exception) {
        false
    }
}
