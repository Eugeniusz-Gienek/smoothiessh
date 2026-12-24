package io.github.eugeniusz_gienek.smoothiessh

/** What somebody typed or pasted as the address of a server: "server", "me@server:2222", "ssh -p 2222 me@server", "[fd00::1]:22" */
data class Address(val host: String, val user: String?, val port: Int?) {
    companion object {
        fun read(text: String): Address {
            var words = text.trim().removePrefix("ssh://").trimEnd('/').split(Regex("\\s+"))
            if (words.size > 1 && words[0] == "ssh") words = words.drop(1)
            var port: Int? = null
            var user: String? = null
            var rest = ""
            var i = 0
            while (i < words.size) {
                when {
                    words[i] == "-p" -> port = words.getOrNull(++i)?.toIntOrNull()
                    words[i] == "-l" -> user = words.getOrNull(++i)
                    words[i].startsWith("-p") -> port = words[i].drop(2).toIntOrNull()
                    rest.isEmpty() && !words[i].startsWith('-') -> rest = words[i]
                }
                i++
            }
            if ('@' in rest) {
                user = rest.substringBeforeLast('@')
                rest = rest.substringAfterLast('@')
            }
            if (rest.startsWith('[')) {
                port = rest.substringAfter("]:", "").toIntOrNull() ?: port
                rest = rest.drop(1).substringBefore(']')
            } else if (rest.count { it == ':' } == 1) {
                // More than one is an IPv6 address
                port = rest.substringAfter(':').toIntOrNull() ?: port
                rest = rest.substringBefore(':')
            }
            return Address(rest, user?.ifEmpty { null }, port?.takeIf { it in 1..65535 })
        }
    }
}
