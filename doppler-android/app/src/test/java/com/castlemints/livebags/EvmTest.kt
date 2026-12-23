package com.castlemints.livebags

import com.castlemints.livebags.wallet.Evm
import com.castlemints.livebags.wallet.hexToBytes
import com.castlemints.livebags.wallet.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/** Every vector here was produced by viem's privateKeyToAccount(...).signTransaction({ type: 'eip1559' }). */
class EvmTest {
    data class V(val key: String, val address: String, val chainId: Long, val nonce: Long, val prio: String, val max: String,
                 val gas: String, val to: String, val value: String, val data: String, val raw: String, val hash: String)

    private val vectors = listOf(
        V("0x4c0883a69102937d6231471b5dbb6204fe5129617082792ae468d01a3f362318", "0x2c7536E3605D9C16a7a3D7b1898e529396a65c23", 8453L, 0L, "1000000", "12000000", "210000", "0x6fF5693b99212Da76ad316178A184AB56D299b43", "0", "0x3593564c00", "0x02f87082210580830f424083b71b0083033450946ff5693b99212da76ad316178a184ab56d299b4380853593564c00c080a005cddf1d404006f5322fb8a9823ad561ec30ab2d058c4df0f5c6559c8b3427b7a00cd371cec30acff50f318a105de650b682746dff422209eaa68d45273f3c622d", "0x405273b92c0f565678b536469a6471f05cea2658928f817be7fd6fe76d311cb0"),
        V("0x4c0883a69102937d6231471b5dbb6204fe5129617082792ae468d01a3f362318", "0x2c7536E3605D9C16a7a3D7b1898e529396a65c23", 8453L, 1234L, "0", "5000000000", "21000", "0x3333333333333333333333333333333333333333", "10000000000000000", "0x", "0x02f8728221058204d28085012a05f200825208943333333333333333333333333333333333333333872386f26fc1000080c001a016e73ef9baec16fbacb643ad2e8ffe2346d4d798a5d2908e4d23526719379351a07220493cca1ea9866215b3f30cc57f96b044cc5ce3b240deb6e2bcd63cc59227", "0x8e3bf2336f685d30119448166006fa88b9267c7ba537136386b9f341aed7ecf2"),
        V("0x4c0883a69102937d6231471b5dbb6204fe5129617082792ae468d01a3f362318", "0x2c7536E3605D9C16a7a3D7b1898e529396a65c23", 1L, 70000L, "2", "3", "500000", "0x0000000000000000000000000000000000000000", "1", "0xabababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababab", "0x02f90194018301117002038307a12094000000000000000000000000000000000000000001b9012cababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababc080a07c176a501b26d3eaa35571c6f09d6b6d8236dbef5654aa3b164b4ab116869315a0459cabd3d44e8b1158a26b4c74da18e93d52b23537ee1916a2bf60c789e1e001", "0x34ad88b4cf1b156b25dc47167cba80db457a7ed8432877ee25c16ed79b990d60"),
        V("0x0000000000000000000000000000000000000000000000000000000000000001", "0x7E5F4552091A69125d5DfCb7b8C2659029395Bdf", 8453L, 0L, "1000000", "12000000", "210000", "0x6fF5693b99212Da76ad316178A184AB56D299b43", "0", "0x3593564c00", "0x02f87082210580830f424083b71b0083033450946ff5693b99212da76ad316178a184ab56d299b4380853593564c00c080a0183ffd7c0147e36cb96d05459f3e0cd140508d16fa8cc6f0b5af2df092b6eaf3a05c93716f495e268df57fbe99b9bb5772c78cc78485ba84d724249cbbb31df1d8", "0xd42b4c6f3d0a054285a97af1710f19df493aaa2bb84392049988d4b5880485c2"),
        V("0x0000000000000000000000000000000000000000000000000000000000000001", "0x7E5F4552091A69125d5DfCb7b8C2659029395Bdf", 8453L, 1234L, "0", "5000000000", "21000", "0x3333333333333333333333333333333333333333", "10000000000000000", "0x", "0x02f8728221058204d28085012a05f200825208943333333333333333333333333333333333333333872386f26fc1000080c001a0db78b26b004c2ae7facdca6e20dddefc3aa78a7743f0f4097fcf0cec52434b84a06b9e0625baedbbcfc1a3c378d7e6a78a1af6b0065ae149123dccc9d4f45a6966", "0x0f04ea1e0a571eb8ffdd51aad290753796a7ea7cb1bbbaad122f157f28deb21b"),
        V("0x0000000000000000000000000000000000000000000000000000000000000001", "0x7E5F4552091A69125d5DfCb7b8C2659029395Bdf", 1L, 70000L, "2", "3", "500000", "0x0000000000000000000000000000000000000000", "1", "0xabababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababab", "0x02f90194018301117002038307a12094000000000000000000000000000000000000000001b9012cababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababc001a0edc4d50e2e06b4ab3cf2d57e36ab13498e627580e561f8673d559c307da8266ea00aab232ad0fe68dead0bce95cb67dbdef25a9bc115c0ca90fb52193e1e150a85", "0xb0e39c2e152d2dde09fbe94c427d9c75afe8b9d911158d6a2238569a503308fb"),
        V("0xfffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364140", "0x80C0dbf239224071c59dD8970ab9d542E3414aB2", 8453L, 0L, "1000000", "12000000", "210000", "0x6fF5693b99212Da76ad316178A184AB56D299b43", "0", "0x3593564c00", "0x02f87082210580830f424083b71b0083033450946ff5693b99212da76ad316178a184ab56d299b4380853593564c00c001a0a464c19bf96ca457ec6eff6a3870a9e71c5ee6385546ec4816185957d4ab16cea07774635d52f1ced74e679db0e5ef0e1a305392a8c1d54d623b9db43a3c3fced9", "0x8cf4b58d61a484275502d8af21c7a163c34b25b23c3c810633cb45a00d7cc150"),
        V("0xfffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364140", "0x80C0dbf239224071c59dD8970ab9d542E3414aB2", 8453L, 1234L, "0", "5000000000", "21000", "0x3333333333333333333333333333333333333333", "10000000000000000", "0x", "0x02f8728221058204d28085012a05f200825208943333333333333333333333333333333333333333872386f26fc1000080c001a0e5608e658d642f43da1b21e98f305a6ea5a1406be0c144b7054fdfeb249374cda00b04d7c3842fc297c77cdb4b39c6130a5e9d00e263963bd1feec4268af227318", "0x470726b78102a7dc4ddb574a5ad5e1bcee9d97a1709b4c9180a5b74e8f16b32a"),
        V("0xfffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364140", "0x80C0dbf239224071c59dD8970ab9d542E3414aB2", 1L, 70000L, "2", "3", "500000", "0x0000000000000000000000000000000000000000", "1", "0xabababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababab", "0x02f90194018301117002038307a12094000000000000000000000000000000000000000001b9012cababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababababc001a02b8ac5dba6d533778f78f6674409f7a857a462ea99c318517a9cbc48f556ec9ca04cf4b48c4d8db66ba21983631a691ef9ced4b5fcbde6ae047ccb0c3a2fb64c2a", "0xe1a3c31e4b354f6fd9d8d2fc10b3dcb7ae4878aede50d0bf5db4172671e63421"),
    )

    @Test fun addressesMatchViem() {
        for (v in vectors) {
            assertEquals(v.address.lowercase(), Evm.address(v.key.hexToBytes()))
            assertEquals(v.address, Evm.checksum(v.address))
        }
    }

    @Test fun signedTransactionsMatchViemByteForByte() {
        for (v in vectors) {
            val tx = Evm.Tx1559(v.chainId, v.nonce, BigInteger(v.prio), BigInteger(v.max), BigInteger(v.gas), v.to, BigInteger(v.value), v.data.hexToBytes())
            val raw = Evm.signTx(tx, v.key.hexToBytes())
            assertEquals(v.raw, "0x" + raw.toHex())
            assertEquals(v.hash, Evm.txHash(raw))
        }
    }

    @Test fun keccakOfEmpty() {
        assertEquals("c5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470", Evm.keccak256(ByteArray(0)).toHex())
    }

    @Test fun newKeysAreValid() {
        repeat(20) { assertTrue(Evm.isAddress(Evm.address(Evm.newPrivateKey()))) }
    }
}
