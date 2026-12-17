package io.github.dp_sys.multifolderftp

import java.net.Inet6Address
import java.net.InetAddress
import java.net.URLEncoder

internal object FtpAddressFormatter {
    fun format(
        address: InetAddress,
        port: String,
        username: String,
        anonymousEnabled: Boolean
    ): String {
        val userInfo = if (anonymousEnabled) "" else "${encodeUsername(username)}@"
        val host = address.hostAddress.orEmpty()
        val formattedHost = if (address is Inet6Address) "[${host.replace("%", "%25")}]" else host
        return "ftp://$userInfo$formattedHost:$port"
    }

    private fun encodeUsername(username: String): String =
        URLEncoder.encode(username, "UTF-8").replace("+", "%20")
}
