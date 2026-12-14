package app.damail.android.feature.compose

import app.damail.android.core.model.Address

/**
 * Parsing and validation of recipient input. The server runs the same checks (`z.email()` after
 * nodemailer's address parser) and rejects the whole save when one address is bad, so only
 * addresses that pass here ever become chips.
 */
internal object Recipients {
    /** Same rule as the server's `z.email()`. */
    private val EMAIL = Regex("^(?!\\.)(?!.*\\.\\.)([A-Za-z0-9_'+\\-.]*)[A-Za-z0-9_+-]@([A-Za-z0-9][A-Za-z0-9\\-]*\\.)+[A-Za-z]{2,}$")
    private val NAMED = Regex("^(.*?)<\\s*([^<>]*?)\\s*>$")
    private val SEPARATORS = charArrayOf(',', ';', '，', '；', '\n')

    data class Parsed(val addresses: List<Address>, val rejected: List<String>)

    /** Result of splitting what the user is typing at its last separator. */
    data class Split(val committed: String, val rest: String)

    fun isValid(address: String): Boolean = address.length <= MAX_ADDRESS && EMAIL.matches(address)

    /**
     * Parses a pasted or typed list: `a@b.com`, `Name <a@b.com>`, `"Last, First" <a@b.com>`,
     * separated by comma, semicolon or newline. Duplicates (case-insensitive) are dropped; tokens that are
     * not addresses are returned in [Parsed.rejected] so they can stay in the input for correction.
     */
    fun parse(text: String): Parsed {
        val addresses = LinkedHashMap<String, Address>()
        val rejected = mutableListOf<String>()
        for (token in tokens(text)) {
            val address = parseToken(token)
            if (address == null) {
                rejected += token
            } else {
                addresses.putIfAbsent(address.address!!.lowercase(), address)
            }
        }
        return Parsed(addresses.values.toList(), rejected)
    }

    /**
     * Splits typed [input] at its last top-level separator: everything before it is ready to become chips,
     * [Split.rest] is the unfinished token. Null when there is no separator yet.
     */
    fun split(input: String): Split? {
        var inQuote = false
        var inAngle = false
        var last = -1
        input.forEachIndexed { i, c ->
            when {
                c == '"' && !inAngle -> inQuote = !inQuote
                c == '<' && !inQuote -> inAngle = true
                c == '>' && !inQuote -> inAngle = false
                !inQuote && !inAngle && c in SEPARATORS -> last = i
            }
        }
        if (last < 0) return null
        return Split(input.substring(0, last), input.substring(last + 1))
    }

    /** Adds [added] to [existing], skipping addresses already present (case-insensitive). */
    fun merge(existing: List<Address>, added: List<Address>): List<Address> {
        if (added.isEmpty()) return existing
        val seen = existing.mapTo(HashSet()) { it.address.orEmpty().lowercase() }
        val fresh = added.filter { seen.add(it.address.orEmpty().lowercase()) }
        return if (fresh.isEmpty()) existing else existing + fresh
    }

    /** Chip text: the saved contact alias or name when there is one, else the address. */
    fun label(address: Address): String =
        address.alias?.takeIf { it.isNotBlank() } ?: address.name?.takeIf { it.isNotBlank() } ?: address.address.orEmpty()

    /** Human-readable `Name <addr>` for lists and details. */
    fun display(address: Address): String {
        val addr = address.address.orEmpty()
        val name = address.name?.takeIf { it.isNotBlank() && !it.equals(addr, ignoreCase = true) }
        return if (name != null) "$name <$addr>" else addr
    }

    /** A contact suggestion as a recipient: the display alias is local only, the name is what the other side sees. */
    fun fromContact(contact: Address): Address? {
        val address = contact.address?.trim()?.takeIf { isValid(it) } ?: return null
        return Address(name = contact.name?.takeIf { it.isNotBlank() }, address = address)
    }

    private fun parseToken(raw: String): Address? {
        var token = raw.trim().removePrefix("mailto:").trim()
        if (token.isEmpty()) return null
        val named = NAMED.matchEntire(token)
        if (named != null) {
            val address = named.groupValues[2].trim()
            if (!isValid(address)) return null
            val name = unquote(named.groupValues[1].trim()).takeIf { it.isNotEmpty() && !it.equals(address, ignoreCase = true) }
            return Address(name = name, address = address)
        }
        token = token.trim('<', '>', ' ')
        return if (isValid(token)) Address(address = token) else null
    }

    private fun unquote(name: String): String {
        val body = if (name.length >= 2 && name.startsWith('"') && name.endsWith('"')) name.substring(1, name.length - 1) else name
        return body.replace("\\\"", "\"").trim()
    }

    private fun tokens(text: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var inQuote = false
        var inAngle = false
        for (c in text) {
            when {
                c == '"' && !inAngle -> {
                    inQuote = !inQuote
                    current.append(c)
                }

                c == '<' && !inQuote -> {
                    inAngle = true
                    current.append(c)
                }

                c == '>' && !inQuote -> {
                    inAngle = false
                    current.append(c)
                }

                !inQuote && !inAngle && c in SEPARATORS -> {
                    current.toString().trim().takeIf { it.isNotEmpty() }?.let(out::add)
                    current.clear()
                }

                else -> current.append(c)
            }
        }
        current.toString().trim().takeIf { it.isNotEmpty() }?.let(out::add)
        return out
    }

    private const val MAX_ADDRESS = 320
}
