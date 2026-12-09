package com.seeker_lens_mobile.domain

import java.math.BigInteger
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

data class ParsedPocketQr(
    val raw: String,
    val sourceKind: String,
    val resolvedMintOrQuery: String,
    val recipient: String? = null,
    val amount: String? = null,
    val label: String? = null,
)

data class DecodedSplMint82(
    val decimals: Int,
    val supplyAtomic: Long,
    val isInitialized: Boolean,
    val mintAuthorityActive: Boolean,
    val mintAuthority: String?,
    val freezeAuthorityActive: Boolean,
    val freezeAuthority: String?,
)

object SolanaWireCodec {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val CHAR_INDEX = IntArray(128) { -1 }.apply {
        ALPHABET.forEachIndexed { idx, c -> this[c.code] = idx }
    }

    const val WRAPPED_SOL_MINT = "So11111111111111111111111111111111111111112"
    const val SPL_MEMO_PROGRAM_ID = "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr"

    private val BASE58_REGEX = Regex("""\b([1-9A-HJ-NP-Za-km-z]{32,44})\b""")

    fun base58Encode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        var zeros = 0
        while (zeros < bytes.size && bytes[zeros].toInt() == 0) zeros++
        var num = BigInteger(1, bytes)
        val fiftyEight = BigInteger.valueOf(58L)
        val sb = StringBuilder()
        while (num > BigInteger.ZERO) {
            val divRem = num.divideAndRemainder(fiftyEight)
            sb.append(ALPHABET[divRem[1].toInt()])
            num = divRem[0]
        }
        repeat(zeros) { sb.append('1') }
        return sb.reverse().toString()
    }

    fun base58Decode32(input: String): ByteArray {
        val s = input.trim()
        require(s.length in 32..44) { "Invalid Solana Base58 length: ${s.length}" }
        var zeros = 0
        while (zeros < s.length && s[zeros] == '1') zeros++
        var num = BigInteger.ZERO
        val fiftyEight = BigInteger.valueOf(58L)
        for (ch in s) {
            val idx = if (ch.code < 128) CHAR_INDEX[ch.code] else -1
            require(idx >= 0) { "Invalid Base58 char: $ch" }
            num = num.multiply(fiftyEight).add(BigInteger.valueOf(idx.toLong()))
        }
        val rawBody = if (num == BigInteger.ZERO) ByteArray(0) else num.toByteArray().let { arr ->
            if (arr.size > 1 && arr[0].toInt() == 0) arr.copyOfRange(1, arr.size) else arr
        }
        val out = ByteArray(zeros + rawBody.size)
        System.arraycopy(rawBody, 0, out, zeros, rawBody.size)
        require(out.size == 32) { "Expected 32-byte Solana key, got ${out.size}" }
        return out
    }

    fun isValidSolanaPubkey(candidate: String): Boolean =
        runCatching { base58Decode32(candidate) }.isSuccess

    /**
     * Parse any pocket QR code, NFC NDEF URI, DEX URL, or ticker scanned on Solana Seeker.
     */
    fun parsePocketQrPayload(raw: String): ParsedPocketQr {
        val text = raw.trim()
        if (text.isEmpty()) {
            return ParsedPocketQr(WRAPPED_SOL_MINT, "default_sol", WRAPPED_SOL_MINT)
        }
        if (text.lowercase().startsWith("solana:")) {
            val body = text.substring(7)
            val qIdx = body.indexOf('?')
            val recipientPart = if (qIdx >= 0) body.substring(0, qIdx) else body
            val queryPart = if (qIdx >= 0) body.substring(qIdx + 1) else ""
            val params = mutableMapOf<String, String>()
            if (queryPart.isNotEmpty()) {
                queryPart.split('&').forEach { pair ->
                    val kv = pair.split('=', limit = 2)
                    if (kv.size == 2) {
                        params[kv[0].lowercase()] = runCatching {
                            URLDecoder.decode(kv[1], "UTF-8")
                        }.getOrDefault(kv[1])
                    }
                }
            }
            val splToken = params["spl-token"]
            val resolvedMint = if (splToken != null && isValidSolanaPubkey(splToken)) {
                splToken
            } else {
                WRAPPED_SOL_MINT
            }
            return ParsedPocketQr(
                raw = text,
                sourceKind = "solana_pay_qr",
                resolvedMintOrQuery = resolvedMint,
                recipient = recipientPart.takeIf { isValidSolanaPubkey(it) },
                amount = params["amount"],
                label = params["label"],
            )
        }
        if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
            val matches = BASE58_REGEX.findAll(text).map { it.value }.toList()
            val valid = matches.lastOrNull { isValidSolanaPubkey(it) }
            if (valid != null) {
                return ParsedPocketQr(text, "dex_url_qr", valid)
            }
        }
        if (isValidSolanaPubkey(text)) {
            return ParsedPocketQr(text, "direct_mint", text)
        }
        val embedded = BASE58_REGEX.findAll(text).map { it.value }.firstOrNull { isValidSolanaPubkey(it) }
        if (embedded != null) {
            return ParsedPocketQr(text, "embedded_mint_qr", embedded)
        }
        return ParsedPocketQr(text, "ticker_query", text.lowercase())
    }

    /**
     * Decode the 82-byte binary Solana SPL Mint C-struct directly on device.
     */
    fun decodeSplMint82(raw: ByteArray): DecodedSplMint82 {
        require(raw.size >= 82) { "SPL Mint requires >= 82 bytes, got ${raw.size}" }
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val mintOpt = buf.int
        val mintAuthBytes = ByteArray(32).also { buf.get(it) }
        val supply = buf.long
        val decimals = buf.get().toInt() and 0xFF
        val isInit = buf.get().toInt() != 0
        val freezeOpt = buf.int
        val freezeAuthBytes = ByteArray(32).also { buf.get(it) }

        require(mintOpt in 0..1 && freezeOpt in 0..1) { "Invalid SPL Mint COption tag" }
        val hasMint = mintOpt == 1
        val hasFreeze = freezeOpt == 1
        return DecodedSplMint82(
            decimals = decimals,
            supplyAtomic = supply,
            isInitialized = isInit,
            mintAuthorityActive = hasMint,
            mintAuthority = if (hasMint) base58Encode(mintAuthBytes) else null,
            freezeAuthorityActive = hasFreeze,
            freezeAuthority = if (hasFreeze) base58Encode(freezeAuthBytes) else null,
        )
    }

    fun encodeCompactU16(value: Int): ByteArray {
        require(value in 0..0xFFFF) { "compact-u16 out of range: $value" }
        val out = ArrayList<Byte>(3)
        var rem = value
        while (true) {
            val elem = rem and 0x7F
            rem = rem ushr 7
            if (rem == 0) {
                out.add(elem.toByte())
                break
            }
            out.add((elem or 0x80).toByte())
        }
        return out.toByteArray()
    }

    /**
     * Build a wire-format unsigned Solana Legacy Transaction invoking SPL Memo v2
     * (`MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr`) for MWA `signTransactions` / `signAndSendTransactions`.
     */
    fun buildUnsignedSplMemoTransaction(
        feePayerBase58: String,
        recentBlockhashBase58: String,
        memoText: String,
    ): ByteArray {
        val payerBytes = base58Decode32(feePayerBase58)
        val memoProgBytes = base58Decode32(SPL_MEMO_PROGRAM_ID)
        val blockhashBytes = base58Decode32(recentBlockhashBase58)
        require(!payerBytes.contentEquals(memoProgBytes)) { "Fee payer cannot equal Memo program" }

        val memoBytes = memoText.toByteArray(Charsets.UTF_8)
        require(memoBytes.size <= 566) { "Memo exceeds single-transaction MTU (566 bytes)" }

        val header = byteArrayOf(1, 0, 1)
        val accounts = encodeCompactU16(2) + payerBytes + memoProgBytes
        val instruction = byteArrayOf(1) +
            encodeCompactU16(1) +
            byteArrayOf(0) +
            encodeCompactU16(memoBytes.size) +
            memoBytes
        val instructions = encodeCompactU16(1) + instruction
        val message = header + accounts + blockhashBytes + instructions
        return encodeCompactU16(1) + ByteArray(64) + message
    }

    /**
     * RFC 6962 domain-separated Merkle leaf digest: SHA-256(0x00 || payload_utf8).
     */
    fun sha256Rfc6962LeafHex(canonicalUtf8: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(0.toByte())
        md.update(canonicalUtf8.toByteArray(Charsets.UTF_8))
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
