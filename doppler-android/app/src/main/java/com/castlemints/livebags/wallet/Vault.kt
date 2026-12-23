package com.castlemints.livebags.wallet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The LiveBags wallet: one Base key that lives only on this phone, so a bag can be sold from the lock
 * screen without opening another wallet app.
 *
 * The secp256k1 key is encrypted with an AES key that Android Keystore makes and never lets out (in the
 * phone's secure hardware where it has one). Keystore keeps that AES key usable while the phone is locked,
 * which is what lets Bagsy's second tap sign the sale on the lock screen. Sale proceeds go to the payout
 * address (the user's main wallet), so this wallet only ever needs to hold the bags and a little ETH for gas.
 */
object Vault {
    private const val KEY_ALIAS = "livebags_wallet_wrap_v1"
    private const val PREFS = "vault"
    private const val K_BLOB = "blob"
    private const val K_IV = "iv"
    private const val K_ADDR = "address"
    private const val K_PAYOUT = "payout"
    private const val K_AUTH = "fingerprint_to_sell"
    private const val K_AUTO = "auto_sell_targets"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun exists(c: Context): Boolean = prefs(c).contains(K_BLOB)

    /** The wallet's address, or null before it is made. */
    fun address(c: Context): String? = prefs(c).getString(K_ADDR, null)

    /** Makes the wallet on first use and returns its address. */
    @Synchronized
    fun ensure(c: Context): String {
        address(c)?.let { return it }
        val priv = Evm.newPrivateKey()
        try {
            store(c, priv)
            return Evm.checksum(Evm.address(priv))
        } finally {
            priv.fill(0)
        }
    }

    private fun store(c: Context, priv: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        val blob = cipher.doFinal(priv)
        prefs(c).edit(commit = true) {
            putString(K_BLOB, Base64.encodeToString(blob, Base64.NO_WRAP))
            putString(K_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            putString(K_ADDR, Evm.checksum(Evm.address(priv)))
        }
    }

    /** Runs [block] with the private key and wipes it right after. Never hand the key to anything else. */
    fun <T> withKey(c: Context, block: (ByteArray) -> T): T {
        val p = prefs(c)
        val blob = Base64.decode(p.getString(K_BLOB, null) ?: throw IllegalStateException("No LiveBags wallet on this phone yet"), Base64.NO_WRAP)
        val iv = Base64.decode(p.getString(K_IV, null), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, iv)) }
        val priv = cipher.doFinal(blob)
        try {
            check(Evm.checksum(Evm.address(priv)) == address(c)) { "Wallet key check failed" }
            return block(priv)
        } finally {
            priv.fill(0)
        }
    }

    /** Signs one EIP-1559 transaction with the phone key. */
    fun signTx(c: Context, tx: Evm.Tx1559): ByteArray = withKey(c) { Evm.signTx(tx, it) }

    /** The key as hex, for the user's own backup (the app asks for the screen lock first). */
    fun exportHex(c: Context): String = withKey(c) { "0x" + it.toHex() }

    // ---- Settings that belong with the wallet ----

    /** Where sale proceeds go: the user's main wallet. Null means they stay in this wallet. */
    fun payout(c: Context): String? = prefs(c).getString(K_PAYOUT, null)

    fun setPayout(c: Context, address: String?) {
        require(address == null || Evm.isAddress(address)) { "That isn't a 0x address" }
        prefs(c).edit { if (address == null) remove(K_PAYOUT) else putString(K_PAYOUT, Evm.checksum(address)) }
    }

    /** Ask for a fingerprint (or the screen lock) before a lock-screen sale. Off by default: two taps guard it. */
    fun fingerprintToSell(c: Context): Boolean = prefs(c).getBoolean(K_AUTH, false)
    fun setFingerprintToSell(c: Context, on: Boolean) = prefs(c).edit { putBoolean(K_AUTH, on) }

    /** Sell from the phone the moment take-profit or stop-loss is hit. Off by default. */
    fun autoSellAtTargets(c: Context): Boolean = prefs(c).getBoolean(K_AUTO, false)
    fun setAutoSellAtTargets(c: Context, on: Boolean) = prefs(c).edit { putBoolean(K_AUTO, on) }
}
