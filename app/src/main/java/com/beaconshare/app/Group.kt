package com.beaconshare.app

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A group is just a random 256-bit secret. From it we derive:
 *  - the relay topic (where messages are posted), and
 *  - an AES-256-GCM key (so the relay only ever sees ciphertext).
 * Anyone holding the invite code can read and post to the group.
 */
object Group {
    private val rng = SecureRandom()
    // BCN1.<secret>[.<server>[.<token>]]  (server and token are base64url)
    private val CODE = Regex("""BCN1\.([A-Za-z0-9_-]{43})(?:\.([A-Za-z0-9_-]{4,}))?(?:\.([A-Za-z0-9_-]{4,}))?""")

    data class Invite(val secret: String, val server: String?, val token: String?)

    fun newSecret(): String = b64url(ByteArray(32).also { rng.nextBytes(it) })

    fun topic(secret: String): String {
        val digest = sha256("beacon-topic:".toByteArray() + unb64url(secret))
        return "bcn_" + digest.take(16).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun key(secret: String) =
        SecretKeySpec(sha256("beacon-key:".toByteArray() + unb64url(secret)), "AES")

    fun encrypt(secret: String, plain: String): String {
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(secret), GCMParameterSpec(128, iv))
        cipher.updateAAD(topic(secret).toByteArray())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "b1:" + Base64.getEncoder().encodeToString(iv + ct)
    }

    /** Returns null for anything that isn't a valid message for this group. */
    fun decrypt(secret: String, body: String): String? = try {
        if (!body.startsWith("b1:")) {
            null
        } else {
            val raw = Base64.getDecoder().decode(body.substring(3).trim())
            if (raw.size < 12 + 16) {
                null
            } else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(secret), GCMParameterSpec(128, raw, 0, 12))
                cipher.updateAAD(topic(secret).toByteArray())
                String(cipher.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
            }
        }
    } catch (e: Exception) {
        null
    }

    /** The invite carries the server and its access token, so joiners only paste one thing. */
    fun shareCode(secret: String, server: String, token: String): String {
        val s = server.trim().trimEnd('/')
        val t = token.trim()
        return when {
            t.isNotEmpty() -> "BCN1.$secret.${b64url(s.toByteArray())}.${b64url(t.toByteArray())}"
            s != Prefs.DEFAULT_SERVER -> "BCN1.$secret.${b64url(s.toByteArray())}"
            else -> "BCN1.$secret"
        }
    }

    fun inviteText(secret: String, server: String, token: String): String =
        "Join my Beacon location group 📍\n\n" +
            "Install Beacon, tap \"Join group\" and paste this code:\n\n" +
            shareCode(secret, server, token)

    /** Finds a Beacon code anywhere in pasted text (e.g. a whole forwarded message). */
    fun parse(text: String): Invite? {
        val m = CODE.find(text) ?: return null
        val secret = m.groupValues[1]
        val bytes = try { unb64url(secret) } catch (e: Exception) { return null }
        if (bytes.size != 32) return null
        val server = decodePart(m.groupValues[2])
            ?.takeIf { it.startsWith("https://") } // never send the access token over plain HTTP
        val token = if (server != null) decodePart(m.groupValues[3])?.trim()?.takeIf { it.isNotEmpty() } else null
        return Invite(secret, server, token)
    }

    private fun decodePart(s: String): String? =
        if (s.isEmpty()) null else try { String(unb64url(s), Charsets.UTF_8) } catch (e: Exception) { null }

    private fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)
    private fun b64url(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    private fun unb64url(s: String): ByteArray = Base64.getUrlDecoder().decode(s)
}
