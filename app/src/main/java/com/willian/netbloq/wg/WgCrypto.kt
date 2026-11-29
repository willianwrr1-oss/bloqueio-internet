package com.willian.netbloq.wg

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.digests.Blake2sDigest
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.math.ec.rfc7748.X25519

/**
 * Primitivas do WireGuard sobre o BouncyCastle (BLAKE2s, ChaCha20-Poly1305, X25519).
 * Nenhum algoritmo é implementado aqui: só a composição definida pela especificação.
 */
object WgCrypto {

    fun hash(vararg parts: ByteArray): ByteArray {
        val d = Blake2sDigest(256)
        for (p in parts) d.update(p, 0, p.size)
        val out = ByteArray(32)
        d.doFinal(out, 0)
        return out
    }

    /** HMAC com BLAKE2s (bloco de 64 bytes), como exige o WireGuard. */
    private fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val k = ByteArray(64)
        System.arraycopy(key, 0, k, 0, key.size)
        val ipad = ByteArray(64) { (k[it].toInt() xor 0x36).toByte() }
        val opad = ByteArray(64) { (k[it].toInt() xor 0x5c).toByte() }
        val inner = hash(ipad, *parts)
        return hash(opad, inner)
    }

    fun kdf1(key: ByteArray, input: ByteArray): ByteArray {
        val t0 = hmac(key, input)
        return hmac(t0, byteArrayOf(1))
    }

    fun kdf2(key: ByteArray, input: ByteArray): Pair<ByteArray, ByteArray> {
        val t0 = hmac(key, input)
        val t1 = hmac(t0, byteArrayOf(1))
        val t2 = hmac(t0, t1, byteArrayOf(2))
        return Pair(t1, t2)
    }

    fun kdf3(key: ByteArray, input: ByteArray): Triple<ByteArray, ByteArray, ByteArray> {
        val t0 = hmac(key, input)
        val t1 = hmac(t0, byteArrayOf(1))
        val t2 = hmac(t0, t1, byteArrayOf(2))
        val t3 = hmac(t0, t2, byteArrayOf(3))
        return Triple(t1, t2, t3)
    }

    /** MAC de 16 bytes (BLAKE2s com chave), usado em mac1. */
    fun mac16(key: ByteArray, data: ByteArray, off: Int, len: Int): ByteArray {
        val d = Blake2sDigest(key, 16, null, null)
        d.update(data, off, len)
        val out = ByteArray(16)
        d.doFinal(out, 0)
        return out
    }

    fun dh(priv: ByteArray, pub: ByteArray): ByteArray {
        val out = ByteArray(32)
        X25519.scalarMult(priv, 0, pub, 0, out, 0)
        return out
    }

    fun publicKey(priv: ByteArray): ByteArray {
        val out = ByteArray(32)
        X25519.scalarMultBase(priv, 0, out, 0)
        return out
    }

    private fun nonce(counter: Long): ByteArray {
        val n = ByteArray(12)
        for (i in 0 until 8) n[4 + i] = ((counter ushr (8 * i)) and 0xFF).toByte()
        return n
    }

    fun aeadEncrypt(
        key: ByteArray, counter: Long, plain: ByteArray, off: Int, len: Int, aad: ByteArray
    ): ByteArray {
        val c = ChaCha20Poly1305()
        c.init(true, AEADParameters(KeyParameter(key), 128, nonce(counter), aad))
        val out = ByteArray(c.getOutputSize(len))
        var n = c.processBytes(plain, off, len, out, 0)
        n += c.doFinal(out, n)
        return if (n == out.size) out else out.copyOf(n)
    }

    /** Devolve o texto aberto, ou null se a autenticação falhar. */
    fun aeadDecrypt(
        key: ByteArray, counter: Long, data: ByteArray, off: Int, len: Int, aad: ByteArray
    ): ByteArray? {
        return try {
            val c = ChaCha20Poly1305()
            c.init(false, AEADParameters(KeyParameter(key), 128, nonce(counter), aad))
            val out = ByteArray(c.getOutputSize(len))
            var n = c.processBytes(data, off, len, out, 0)
            n += c.doFinal(out, n)
            if (n == out.size) out else out.copyOf(n)
        } catch (e: InvalidCipherTextException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    fun constantTimeEquals(a: ByteArray, aOff: Int, b: ByteArray, bOff: Int, len: Int): Boolean {
        var r = 0
        for (i in 0 until len) r = r or (a[aOff + i].toInt() xor b[bOff + i].toInt())
        return r == 0
    }
}
