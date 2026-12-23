package nl.milzor.nzbplus.core.api

import kotlinx.serialization.Serializable

// User-facing text from :core. Core has no Android resources, so it reports a key plus arguments
// and the app turns that into text in the UI language (app: ui/text/Messages.kt). Messages are
// persisted in history.json, so never rename or remove a key; add new ones at the end.

/** A message for the user: a [key] and its positional [args] (`%1$s`, `%2$s`, ...). */
@Serializable
data class UserMessage(val key: MessageKey, val args: List<MessageArg> = emptyList()) {
  /** Language-neutral form for logs and exception messages, e.g. `LOGIN_FAILED(481 denied)`. */
  override fun toString(): String =
    if (args.isEmpty()) key.name else args.joinToString(", ", "${key.name}(", ")") { it.toString() }

  companion object {
    /** Builds a message; a [UserMessage] argument is nested, anything else becomes text. */
    fun of(key: MessageKey, vararg args: Any?): UserMessage = UserMessage(key, args.map(MessageArg::of))

    /** Text that is shown as is, such as an error from the OS or a tool. */
    fun text(value: String): UserMessage = of(MessageKey.TEXT, value)
  }
}

/** One argument of a [UserMessage]: plain [text] (file names, numbers, tool output) or a nested [message]. */
@Serializable
data class MessageArg(val text: String? = null, val message: UserMessage? = null) {
  override fun toString(): String = text ?: message?.toString().orEmpty()

  companion object {
    fun of(value: Any?): MessageArg = when (value) {
      is UserMessage -> MessageArg(message = value)
      is MessageArg -> value
      else -> MessageArg(text = value?.toString().orEmpty())
    }
  }
}

/** Implemented by exceptions that carry a message for the user. */
interface HasUserMessage {
  val userMessage: UserMessage?
}

/** An exception whose only purpose is to carry a [UserMessage]. */
open class UserMessageException(
  override val userMessage: UserMessage,
  cause: Throwable? = null,
) : Exception(userMessage.toString(), cause), HasUserMessage

/** The user message of any throwable: its own when it has one, otherwise its raw text. */
fun Throwable.toUserMessage(): UserMessage =
  (this as? HasUserMessage)?.userMessage ?: UserMessage.text(message ?: javaClass.simpleName)

/** Post-processing step of a job, as shown in the history log. */
@Serializable
enum class Step { DOWNLOAD, VERIFY, REPAIR, EXTRACT, CLEANUP, MOVE }

/**
 * Every user-facing message :core (and the app, for messages it persists) can produce. The app maps each key to a string (or plural)
 * resource; arguments are always strings, and for plurals the count is one of the arguments.
 */
@Serializable
enum class MessageKey {
  /** `%1$s` shown verbatim. */
  TEXT,
  UNKNOWN_ERROR,
  /** `%1$s: %2$s` (a file name or server and a detail). */
  DETAIL,
  DONE,

  // nzb parsing
  NZB_NO_FILES,
  NZB_INVALID,
  NZB_INVALID_NO_ROOT,
  NZB_INVALID_ROOT,
  NZB_READ_FAILED,
  JOB_DATA_MISSING,

  // downloading
  NO_SERVERS,
  NO_SERVER_REACHABLE,
  LOGIN_FAILED_AT,
  CONNECTION_FAILED_AT,
  DISK_WRITE_FAILED,

  // NNTP
  CONNECTION_CLOSED,
  NOT_CONNECTED,
  SERVER_REFUSED,
  SERVER_REAUTH,
  UNEXPECTED_REPLY,
  INVALID_REPLY,
  LOGIN_REQUIRED_NO_USER,
  LOGIN_FAILED,
  TIMEOUT_AT,
  CONNECTION_ERROR_AT,

  // server test
  NO_SERVER_SET,
  CONNECTED,
  CONNECTED_LOGGED_IN,
  SERVER_NOT_FOUND,
  CANNOT_CONNECT,
  CONNECTION_REFUSED,
  CONNECT_TIMEOUT,
  TLS_ERROR,
  TLS_ERROR_HINT,
  SERVER_CLOSED,
  SERVER_CLOSED_SSL_HINT,
  ERROR,

  // download stage
  DOWNLOAD_COMPLETE,
  DOWNLOAD_COMPLETE_MISSING,
  EXTRA_PAR2_DOWNLOADED,
  EXTRA_PAR2_DOWNLOADED_MISSING,
  WAITING_FOR_POSTPROCESS,
  POSTPROCESS_FAILED,

  // par2
  INCOMPLETE_NO_PAR2,
  INCOMPLETE_NO_PAR2_TOOL,
  REPAIR_NO_PAR2_FILE,
  VERIFYING_WITH,
  ALL_FILES_OK,
  REPAIRED,
  REPAIRED_DETAILS,
  REPAIR_NEEDS_MORE_BLOCKS,
  REPAIR_FAILED,
  TOO_FEW_PAR2_BLOCKS,
  REPAIR_NOT_POSSIBLE,
  REPAIR_NOT_POSSIBLE_BLOCKS,
  PAR2_START_FAILED,
  PAR2_FAILED,
  PAR2_LOADING,
  PAR2_VERIFYING,
  PAR2_REPAIRING,
  PAR2_VERIFYING_REPAIR,
  NO_OUTPUT,
  EXIT_CODE,
  EXIT_CODE_DETAIL,
  PAR2_EXIT_REPAIR_POSSIBLE,
  PAR2_EXIT_REPAIR_NOT_POSSIBLE,
  PAR2_EXIT_INSUFFICIENT_DATA,
  PAR2_EXIT_REPAIR_FAILED,
  PAR2_EXIT_IO_ERROR,
  PAR2_EXIT_INTERNAL_ERROR,
  EXIT_INVALID_COMMAND,
  EXIT_OUT_OF_MEMORY,

  // unpacking
  EXTRACTING_FILE,
  PASSWORD_REQUIRED,
  WRONG_PASSWORD,
  PASSWORD_MISSING_OR_WRONG,
  EXTRACT_FAILED_FILE,
  EXTRACT_FAILED,
  FILES_EXTRACTED,
  FILES_EXTRACTED_WARNING,
  VOLUME_MISSING,
  CRC_ERROR,
  UNRAR_START_FAILED,
  UNRAR_FAILED,
  UNRAR_EXIT_FATAL,
  UNRAR_EXIT_LOCKED,
  UNRAR_EXIT_WRITE_ERROR,
  UNRAR_EXIT_OPEN_FAILED,
  UNRAR_EXIT_CREATE_FAILED,
  UNRAR_EXIT_NO_FILES,
  UNRAR_EXIT_READ_ERROR,
  ZIP_ENCRYPTED,
  ZIP_INVALID,
  ZIP_UNSAFE_PATH,

  // cleanup and moving
  FILES_DELETED,
  MOVING_TO_FINAL,
  MOVING_FILE,
  MOVE_FAILED,
  MOVED_TO,

  // used by the app (moving to Android storage, importing and the watched folder)
  MOVE_INVALID_FOLDER,
  MOVE_NO_WRITE_ACCESS,
  MOVE_CANNOT_CREATE_FOLDER,
  MOVE_CANNOT_CREATE_FILE,
  MOVE_CANNOT_CREATE_IN_DOWNLOADS,
  MOVE_CANNOT_OPEN,
  MOVE_SIZE_MISMATCH,
  MOVE_COPY_INCOMPLETE,
  MOVE_CANNOT_DELETE_SOURCE,
  IMPORT_CANNOT_OPEN,
  IMPORT_NO_ACCESS,
  IMPORT_TOO_LARGE,
  IMPORT_NOT_NZB,
  IMPORT_NOT_GZIP,
  IMPORT_INCOMPLETE,
  FILE_UNREADABLE,
  WATCH_NO_ACCESS,
  WATCH_FOLDER_NOT_FOUND,
  WATCH_SCAN_FAILED,
  SERVER_TEST_UNAVAILABLE,

  // archive password per job
  /** `%1$s` is the first volume of the archive. */
  PASSWORD_WRONG_OR_MISSING_FILE,
}
