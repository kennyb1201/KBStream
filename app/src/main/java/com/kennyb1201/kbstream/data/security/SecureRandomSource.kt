package com.kennyb1201.kbstream.data.security

import java.security.SecureRandom
import kotlin.random.Random

/**
 * The one cryptographically strong random source for auth secrets.
 *
 * `Random.Default` is a seeded PRNG, so pairing PINs, bearer tokens, OAuth
 * state values and the MAL PKCE verifier must not come from it. Tests that need
 * repeatable values pass their own [Random] explicitly; production defaults use
 * this source.
 */
internal object SecureRandomSource {

    private val secure = SecureRandom()

    val random: Random =
        object : Random() {
            override fun nextBits(bitCount: Int): Int {
                if (bitCount == 0) return 0
                return secure.nextInt() ushr (32 - bitCount)
            }

            override fun nextBytes(array: ByteArray): ByteArray {
                secure.nextBytes(array)
                return array
            }
        }
}
