package nl.milzor.nzbplus.core.nntp

import java.io.EOFException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import nl.milzor.nzbplus.core.api.NntpAuthException
import nl.milzor.nzbplus.core.api.NntpConnectionFactory
import nl.milzor.nzbplus.core.api.NntpException
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.ServerTestResult
import nl.milzor.nzbplus.core.api.ServerTester

/** Connects and logs in once, and reports the outcome as a Dutch message for the settings screen. */
class NntpServerTester(
  private val factory: NntpConnectionFactory = DefaultNntpConnectionFactory(),
) : ServerTester {

  override suspend fun test(server: ServerConfig): ServerTestResult {
    if (server.host.isBlank()) return ServerTestResult(false, "Geen server ingesteld")
    val connection = factory.create(server)
    return try {
      connection.connect()
      val message = if (server.username.isEmpty()) "Verbonden (zonder inloggen)" else "Verbonden en ingelogd"
      ServerTestResult(true, message)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      ServerTestResult(false, describe(e, server))
    } finally {
      try {
        connection.close()
      } catch (_: Exception) {
      }
    }
  }

  private fun describe(e: Exception, server: ServerConfig): String {
    if (e is NntpAuthException) return "Inloggen mislukt: ${e.message}"
    val address = "${server.host}:${server.port}"
    return when (val cause = rootIoCause(e)) {
      is UnknownHostException -> "Server niet gevonden: ${server.host}"
      is ConnectException -> "Kan niet verbinden met $address (${cause.message ?: "verbinding geweigerd"})"
      is SocketTimeoutException -> "Time-out bij verbinden met $address"
      is SSLException ->
        "TLS-fout: ${cause.message}" +
          if (server.trustAllCertificates) "" else ". Controleer poort en SSL, of zet 'Certificaten altijd vertrouwen' aan."
      is EOFException -> "Server sloot de verbinding" + if (server.ssl) "" else ". Staat SSL goed ingesteld?"
      else -> if (e is NntpException) e.message ?: "Onbekende fout" else "Fout: ${e.message ?: e.javaClass.simpleName}"
    }
  }

  private fun rootIoCause(e: Throwable): Throwable? {
    var current: Throwable? = e
    var depth = 0
    while (current != null && depth++ < 10) {
      if (current is java.io.IOException) return current
      current = current.cause
    }
    return null
  }
}
