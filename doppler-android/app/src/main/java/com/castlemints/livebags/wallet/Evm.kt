package com.castlemints.livebags.wallet

import org.bouncycastle.asn1.x9.X9ECParameters
import org.bouncycastle.crypto.digests.KeccakDigest
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.ec.CustomNamedCurves
import org.bouncycastle.crypto.signers.HMacDSAKCalculator
import org.bouncycastle.math.ec.ECPoint
import org.bouncycastle.math.ec.FixedPointCombMultiplier
import java.math.BigInteger
import java.security.SecureRandom

/**
 * Just enough Ethereum for the LiveBags phone wallet: secp256k1 keys, addresses, RLP and EIP-1559
 * transaction signing. Pure Kotlin on BouncyCastle, no Android imports, so the unit tests run on the JVM
 * and check every byte against viem's output.
 */
object Evm {
    private val curve: X9ECParameters = CustomNamedCurves.getByName("secp256k1")
    private val n: BigInteger = curve.n
    private val halfN: BigInteger = n.shiftRight(1)

    fun keccak256(input: ByteArray): ByteArray {
        val d = KeccakDigest(256)
        d.update(input, 0, input.size)
        return ByteArray(32).also { d.doFinal(it, 0) }
    }

    /** A new random private key, 32 bytes, in [1, n). */
    fun newPrivateKey(random: SecureRandom = SecureRandom()): ByteArray {
        while (true) {
            val b = ByteArray(32).also(random::nextBytes)
            val d = BigInteger(1, b)
            if (d.signum() > 0 && d < n) return b
        }
    }

    private fun publicPoint(priv: ByteArray): ECPoint = FixedPointCombMultiplier().multiply(curve.g, BigInteger(1, priv)).normalize()

    /** Lower-case 0x address of a private key. */
    fun address(priv: ByteArray): String {
        val pub = publicPoint(priv).getEncoded(false) // 0x04 || x || y
        val h = keccak256(pub.copyOfRange(1, pub.size))
        return "0x" + h.copyOfRange(12, 32).toHex()
    }

    /** EIP-55 mixed-case form of an address. */
    fun checksum(address: String): String {
        val lower = address.removePrefix("0x").lowercase()
        val h = keccak256(lower.toByteArray()).toHex()
        return "0x" + lower.mapIndexed { i, c -> if (c.isLetter() && h[i].digitToInt(16) >= 8) c.uppercaseChar() else c }.joinToString("")
    }

    fun isAddress(s: String?): Boolean = s != null && Regex("^0x[0-9a-fA-F]{40}$").matches(s)

    data class Signature(val r: BigInteger, val s: BigInteger, val yParity: Int)

    /** Deterministic (RFC 6979) secp256k1 signature of a 32-byte hash, with low s and the recovery bit. */
    fun sign(hash: ByteArray, priv: ByteArray): Signature {
        require(hash.size == 32) { "hash must be 32 bytes" }
        val d = BigInteger(1, priv)
        val e = BigInteger(1, hash)
        val k = HMacDSAKCalculator(SHA256Digest()).apply { init(n, d, hash) }
        while (true) {
            val kk = k.nextK()
            val p = FixedPointCombMultiplier().multiply(curve.g, kk).normalize()
            val r = p.affineXCoord.toBigInteger().mod(n)
            if (r.signum() == 0) continue
            var s = kk.modInverse(n).multiply(e.add(d.multiply(r))).mod(n)
            if (s.signum() == 0) continue
            var y = if (p.affineYCoord.toBigInteger().testBit(0)) 1 else 0
            if (p.affineXCoord.toBigInteger() >= n) y += 2
            if (s > halfN) { s = n.subtract(s); y = y xor 1 }
            return Signature(r, s, y and 1)
        }
    }

    // ---------- RLP ----------
    sealed class Rlp {
        class Bytes(val v: ByteArray) : Rlp()
        class List(val items: kotlin.collections.List<Rlp>) : Rlp()
    }

    fun rlp(item: Rlp): ByteArray = when (item) {
        is Rlp.Bytes -> {
            val v = item.v
            if (v.size == 1 && (v[0].toInt() and 0xff) < 0x80) v else lengthPrefix(v.size, 0x80) + v
        }
        is Rlp.List -> {
            val body = item.items.fold(ByteArray(0)) { acc, x -> acc + rlp(x) }
            lengthPrefix(body.size, 0xc0) + body
        }
    }

    private fun lengthPrefix(len: Int, offset: Int): ByteArray =
        if (len < 56) byteArrayOf((offset + len).toByte())
        else {
            val l = BigInteger.valueOf(len.toLong()).toUnsigned()
            byteArrayOf((offset + 55 + l.size).toByte()) + l
        }

    private fun num(v: BigInteger) = Rlp.Bytes(v.toUnsigned())
    private fun num(v: Long) = num(BigInteger.valueOf(v))

    /** One EIP-1559 (type 2) transaction with an empty access list. */
    data class Tx1559(
        val chainId: Long,
        val nonce: Long,
        val maxPriorityFeePerGas: BigInteger,
        val maxFeePerGas: BigInteger,
        val gasLimit: BigInteger,
        val to: String,
        val value: BigInteger,
        val data: ByteArray,
    ) {
        /** Most this transaction can cost: value plus gas at the fee cap. */
        val maxCostWei: BigInteger get() = value + gasLimit * maxFeePerGas
    }

    private fun fields(tx: Tx1559): kotlin.collections.List<Rlp> = listOf(
        num(tx.chainId), num(tx.nonce), num(tx.maxPriorityFeePerGas), num(tx.maxFeePerGas), num(tx.gasLimit),
        Rlp.Bytes(tx.to.removePrefix("0x").hexToBytes()), num(tx.value), Rlp.Bytes(tx.data), Rlp.List(emptyList()),
    )

    /** keccak256(0x02 || rlp(fields)): the hash the wallet signs. */
    fun signingHash(tx: Tx1559): ByteArray = keccak256(byteArrayOf(0x02) + rlp(Rlp.List(fields(tx))))

    /** Signed, serialized transaction, ready for eth_sendRawTransaction. */
    fun signTx(tx: Tx1559, priv: ByteArray): ByteArray {
        val sig = sign(signingHash(tx), priv)
        val all = fields(tx) + listOf(num(sig.yParity.toLong()), num(sig.r), num(sig.s))
        return byteArrayOf(0x02) + rlp(Rlp.List(all))
    }

    /** Transaction hash of a serialized transaction. */
    fun txHash(raw: ByteArray): String = "0x" + keccak256(raw).toHex()
}

/** Big-endian bytes with no leading zeros (zero is the empty array), as RLP wants integers. */
internal fun BigInteger.toUnsigned(): ByteArray {
    require(signum() >= 0) { "negative" }
    if (signum() == 0) return ByteArray(0)
    val b = toByteArray()
    return if (b[0].toInt() == 0) b.copyOfRange(1, b.size) else b
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

fun String.hexToBytes(): ByteArray {
    val s = removePrefix("0x")
    require(s.length % 2 == 0) { "odd hex" }
    return ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
