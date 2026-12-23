package nl.milzor.nzbplus.ui.settings

import nl.milzor.nzbplus.core.api.ServerConfig

/** Text-field state of the server dialog, with validation and conversion to [ServerConfig]. */
data class ServerForm(
  val id: String = "",
  val name: String = "",
  val host: String = "",
  val port: String = "563",
  val ssl: Boolean = true,
  val username: String = "",
  val password: String = "",
  val connections: String = "8",
  val priority: String = "0",
  val retentionDays: String = "0",
  val enabled: Boolean = true,
  val trustAllCertificates: Boolean = false,
) {
  enum class Field { HOST, PORT, CONNECTIONS, PRIORITY, RETENTION }

  val errors: Set<Field>
    get() = buildSet {
      if (host.isBlank() || host.trim().contains(' ')) add(Field.HOST)
      if (port.toIntOrNull()?.takeIf { it in 1..65535 } == null) add(Field.PORT)
      if (connections.toIntOrNull()?.takeIf { it in 1..MaxConnections } == null) add(Field.CONNECTIONS)
      if (priority.toIntOrNull()?.takeIf { it in 0..99 } == null) add(Field.PRIORITY)
      if (retentionDays.isNotBlank() && retentionDays.toIntOrNull()?.takeIf { it >= 0 } == null) add(Field.RETENTION)
    }

  val isValid: Boolean get() = errors.isEmpty()

  /** Switching SSL also switches the port when it was still the default for the other mode. */
  fun withSsl(enabled: Boolean): ServerForm {
    val newPort =
      when {
        enabled && port == "119" -> "563"
        !enabled && port == "563" -> "119"
        else -> port
      }
    return copy(ssl = enabled, port = newPort)
  }

  fun toConfig(): ServerConfig =
    ServerConfig(
      id = id,
      name = name.trim().ifEmpty { host.trim() },
      host = host.trim(),
      port = port.toInt(),
      ssl = ssl,
      username = username.trim(),
      password = password,
      connections = connections.toInt(),
      priority = priority.toInt(),
      enabled = enabled,
      retentionDays = retentionDays.toIntOrNull() ?: 0,
      trustAllCertificates = trustAllCertificates,
    )

  companion object {
    const val MaxConnections = 100

    fun from(server: ServerConfig): ServerForm =
      ServerForm(
        id = server.id,
        name = server.name,
        host = server.host,
        port = server.port.toString(),
        ssl = server.ssl,
        username = server.username,
        password = server.password,
        connections = server.connections.toString(),
        priority = server.priority.toString(),
        retentionDays = server.retentionDays.toString(),
        enabled = server.enabled,
        trustAllCertificates = server.trustAllCertificates,
      )
  }
}
