package com.rift.storage

import java.net.InetAddress
import java.net.UnknownHostException

enum class NameError { EMPTY, TOO_LONG }
enum class HostError { EMPTY, INVALID }
enum class PortError { EMPTY, NOT_A_NUMBER, OUT_OF_RANGE }

/** Kesalahan per kolom; null berarti kolom valid. */
data class ValidationErrors(
    val name: NameError? = null,
    val host: HostError? = null,
    val port: PortError? = null,
) {
    companion object {
        val NONE = ValidationErrors()
    }
}

/** Masukan yang sudah dinormalisasi (trim, tanda kurung IPv6 dibuang). */
data class ValidatedInput(val name: String, val host: String, val port: Int)

sealed interface ValidationOutcome {
    data class Valid(val input: ValidatedInput) : ValidationOutcome
    data class Invalid(val errors: ValidationErrors) : ValidationOutcome
}

/** Validasi masukan profil koneksi. Murni (tanpa akses jaringan atau DNS). */
object ConnectionValidator {

    const val MAX_NAME_LENGTH = 60
    const val DEFAULT_PORT = 5901

    private val hostLabel = Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")
    private val ipv6Chars = Regex("^[0-9A-Fa-f:.]+(%[A-Za-z0-9_.-]+)?$")

    fun validate(name: String, host: String, portText: String): ValidationOutcome {
        val cleanName = name.trim()
        val cleanHost = host.trim().removeSurrounding("[", "]")
        val cleanPort = portText.trim()

        val nameError = when {
            cleanName.isEmpty() -> NameError.EMPTY
            cleanName.length > MAX_NAME_LENGTH -> NameError.TOO_LONG
            else -> null
        }
        val hostError = when {
            cleanHost.isEmpty() -> HostError.EMPTY
            !isValidHost(cleanHost) -> HostError.INVALID
            else -> null
        }
        val port = cleanPort.toIntOrNull()
        val portError = when {
            cleanPort.isEmpty() -> PortError.EMPTY
            cleanPort.any { !it.isDigit() } || port == null -> PortError.NOT_A_NUMBER
            port !in 1..65535 -> PortError.OUT_OF_RANGE
            else -> null
        }

        return if (nameError == null && hostError == null && portError == null && port != null) {
            ValidationOutcome.Valid(ValidatedInput(cleanName, cleanHost, port))
        } else {
            ValidationOutcome.Invalid(ValidationErrors(nameError, hostError, portError))
        }
    }

    private fun isValidHost(host: String): Boolean = when {
        host.contains(':') -> isValidIpv6(host)
        host.all { it.isDigit() || it == '.' } -> isValidIpv4(host)
        else -> isValidHostname(host)
    }

    private fun isValidIpv4(host: String): Boolean {
        val parts = host.split('.')
        return parts.size == 4 && parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    private fun isValidIpv6(host: String): Boolean {
        if (!ipv6Chars.matches(host) || host.count { it == ':' } < 2) return false
        // Hanya karakter literal IPv6, jadi getByName tidak melakukan pencarian DNS.
        return try {
            InetAddress.getByName(host.substringBefore('%'))
            true
        } catch (e: UnknownHostException) {
            false
        }
    }

    private fun isValidHostname(host: String): Boolean {
        if (host.length > 253) return false
        val labels = host.split('.')
        if (!labels.all { hostLabel.matches(it) }) return false
        // Label terakhir yang seluruhnya angka berarti alamat IPv4 yang salah ketik.
        return !labels.last().all { it.isDigit() }
    }
}
