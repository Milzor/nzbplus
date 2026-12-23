package nl.milzor.nzbplus.ui.text

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.HasUserMessage
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.StageLog
import nl.milzor.nzbplus.core.api.Step
import nl.milzor.nzbplus.core.api.UserMessage

// Turns :core's language-neutral UserMessage into text. Every MessageKey maps to a string or
// plural resource here (the `when` is exhaustive, MessagesTest checks all four languages).

/** The resource for a [MessageKey]: a plain string, or a plural whose count is argument [countArg]. */
sealed interface MessageRes {
  data class Text(@StringRes val id: Int) : MessageRes

  data class Plural(@PluralsRes val id: Int, val countArg: Int) : MessageRes
}

fun MessageKey.resource(): MessageRes =
  when (this) {
    MessageKey.TEXT -> MessageRes.Text(R.string.msg_text)
    MessageKey.UNKNOWN_ERROR -> MessageRes.Text(R.string.msg_unknown_error)
    MessageKey.DETAIL -> MessageRes.Text(R.string.msg_detail)
    MessageKey.DONE -> MessageRes.Text(R.string.msg_done)
    MessageKey.NZB_NO_FILES -> MessageRes.Text(R.string.msg_nzb_no_files)
    MessageKey.NZB_INVALID -> MessageRes.Text(R.string.msg_nzb_invalid)
    MessageKey.NZB_INVALID_NO_ROOT -> MessageRes.Text(R.string.msg_nzb_invalid_no_root)
    MessageKey.NZB_INVALID_ROOT -> MessageRes.Text(R.string.msg_nzb_invalid_root)
    MessageKey.NZB_READ_FAILED -> MessageRes.Text(R.string.msg_nzb_read_failed)
    MessageKey.JOB_DATA_MISSING -> MessageRes.Text(R.string.msg_job_data_missing)
    MessageKey.NO_SERVERS -> MessageRes.Text(R.string.msg_no_servers)
    MessageKey.NO_SERVER_REACHABLE -> MessageRes.Text(R.string.msg_no_server_reachable)
    MessageKey.LOGIN_FAILED_AT -> MessageRes.Text(R.string.msg_login_failed_at)
    MessageKey.CONNECTION_FAILED_AT -> MessageRes.Text(R.string.msg_connection_failed_at)
    MessageKey.DISK_WRITE_FAILED -> MessageRes.Text(R.string.msg_disk_write_failed)
    MessageKey.CONNECTION_CLOSED -> MessageRes.Text(R.string.msg_connection_closed)
    MessageKey.NOT_CONNECTED -> MessageRes.Text(R.string.msg_not_connected)
    MessageKey.SERVER_REFUSED -> MessageRes.Text(R.string.msg_server_refused)
    MessageKey.SERVER_REAUTH -> MessageRes.Text(R.string.msg_server_reauth)
    MessageKey.UNEXPECTED_REPLY -> MessageRes.Text(R.string.msg_unexpected_reply)
    MessageKey.INVALID_REPLY -> MessageRes.Text(R.string.msg_invalid_reply)
    MessageKey.LOGIN_REQUIRED_NO_USER -> MessageRes.Text(R.string.msg_login_required_no_user)
    MessageKey.LOGIN_FAILED -> MessageRes.Text(R.string.msg_login_failed)
    MessageKey.TIMEOUT_AT -> MessageRes.Text(R.string.msg_timeout_at)
    MessageKey.CONNECTION_ERROR_AT -> MessageRes.Text(R.string.msg_connection_error_at)
    MessageKey.NO_SERVER_SET -> MessageRes.Text(R.string.msg_no_server_set)
    MessageKey.CONNECTED -> MessageRes.Text(R.string.msg_connected)
    MessageKey.CONNECTED_LOGGED_IN -> MessageRes.Text(R.string.msg_connected_logged_in)
    MessageKey.SERVER_NOT_FOUND -> MessageRes.Text(R.string.msg_server_not_found)
    MessageKey.CANNOT_CONNECT -> MessageRes.Text(R.string.msg_cannot_connect)
    MessageKey.CONNECTION_REFUSED -> MessageRes.Text(R.string.msg_connection_refused)
    MessageKey.CONNECT_TIMEOUT -> MessageRes.Text(R.string.msg_connect_timeout)
    MessageKey.TLS_ERROR -> MessageRes.Text(R.string.msg_tls_error)
    MessageKey.TLS_ERROR_HINT -> MessageRes.Text(R.string.msg_tls_error_hint)
    MessageKey.SERVER_CLOSED -> MessageRes.Text(R.string.msg_server_closed)
    MessageKey.SERVER_CLOSED_SSL_HINT -> MessageRes.Text(R.string.msg_server_closed_ssl_hint)
    MessageKey.ERROR -> MessageRes.Text(R.string.msg_error)
    MessageKey.DOWNLOAD_COMPLETE -> MessageRes.Text(R.string.msg_download_complete)
    MessageKey.DOWNLOAD_COMPLETE_MISSING -> MessageRes.Plural(R.plurals.msg_download_complete_missing, countArg = 0)
    MessageKey.EXTRA_PAR2_DOWNLOADED -> MessageRes.Text(R.string.msg_extra_par2_downloaded)
    MessageKey.EXTRA_PAR2_DOWNLOADED_MISSING -> MessageRes.Plural(R.plurals.msg_extra_par2_downloaded_missing, countArg = 0)
    MessageKey.WAITING_FOR_POSTPROCESS -> MessageRes.Text(R.string.msg_waiting_for_postprocess)
    MessageKey.POSTPROCESS_FAILED -> MessageRes.Text(R.string.msg_postprocess_failed)
    MessageKey.INCOMPLETE_NO_PAR2 -> MessageRes.Plural(R.plurals.msg_incomplete_no_par2, countArg = 0)
    MessageKey.INCOMPLETE_NO_PAR2_TOOL -> MessageRes.Plural(R.plurals.msg_incomplete_no_par2_tool, countArg = 0)
    MessageKey.REPAIR_NO_PAR2_FILE -> MessageRes.Text(R.string.msg_repair_no_par2_file)
    MessageKey.VERIFYING_WITH -> MessageRes.Text(R.string.msg_verifying_with)
    MessageKey.ALL_FILES_OK -> MessageRes.Text(R.string.msg_all_files_ok)
    MessageKey.REPAIRED -> MessageRes.Text(R.string.msg_repaired)
    MessageKey.REPAIRED_DETAILS -> MessageRes.Text(R.string.msg_repaired_details)
    MessageKey.REPAIR_NEEDS_MORE_BLOCKS -> MessageRes.Text(R.string.msg_repair_needs_more_blocks)
    MessageKey.REPAIR_FAILED -> MessageRes.Text(R.string.msg_repair_failed)
    MessageKey.TOO_FEW_PAR2_BLOCKS -> MessageRes.Text(R.string.msg_too_few_par2_blocks)
    MessageKey.REPAIR_NOT_POSSIBLE -> MessageRes.Text(R.string.msg_repair_not_possible)
    MessageKey.REPAIR_NOT_POSSIBLE_BLOCKS -> MessageRes.Plural(R.plurals.msg_repair_not_possible_blocks, countArg = 0)
    MessageKey.PAR2_START_FAILED -> MessageRes.Text(R.string.msg_par2_start_failed)
    MessageKey.PAR2_FAILED -> MessageRes.Text(R.string.msg_par2_failed)
    MessageKey.PAR2_LOADING -> MessageRes.Text(R.string.msg_par2_loading)
    MessageKey.PAR2_VERIFYING -> MessageRes.Text(R.string.msg_par2_verifying)
    MessageKey.PAR2_REPAIRING -> MessageRes.Text(R.string.msg_par2_repairing)
    MessageKey.PAR2_VERIFYING_REPAIR -> MessageRes.Text(R.string.msg_par2_verifying_repair)
    MessageKey.NO_OUTPUT -> MessageRes.Text(R.string.msg_no_output)
    MessageKey.EXIT_CODE -> MessageRes.Text(R.string.msg_exit_code)
    MessageKey.EXIT_CODE_DETAIL -> MessageRes.Text(R.string.msg_exit_code_detail)
    MessageKey.PAR2_EXIT_REPAIR_POSSIBLE -> MessageRes.Text(R.string.msg_par2_exit_repair_possible)
    MessageKey.PAR2_EXIT_REPAIR_NOT_POSSIBLE -> MessageRes.Text(R.string.msg_par2_exit_repair_not_possible)
    MessageKey.PAR2_EXIT_INSUFFICIENT_DATA -> MessageRes.Text(R.string.msg_par2_exit_insufficient_data)
    MessageKey.PAR2_EXIT_REPAIR_FAILED -> MessageRes.Text(R.string.msg_par2_exit_repair_failed)
    MessageKey.PAR2_EXIT_IO_ERROR -> MessageRes.Text(R.string.msg_par2_exit_io_error)
    MessageKey.PAR2_EXIT_INTERNAL_ERROR -> MessageRes.Text(R.string.msg_par2_exit_internal_error)
    MessageKey.EXIT_INVALID_COMMAND -> MessageRes.Text(R.string.msg_exit_invalid_command)
    MessageKey.EXIT_OUT_OF_MEMORY -> MessageRes.Text(R.string.msg_exit_out_of_memory)
    MessageKey.EXTRACTING_FILE -> MessageRes.Text(R.string.msg_extracting_file)
    MessageKey.PASSWORD_REQUIRED -> MessageRes.Text(R.string.msg_password_required)
    MessageKey.WRONG_PASSWORD -> MessageRes.Text(R.string.msg_wrong_password)
    MessageKey.PASSWORD_MISSING_OR_WRONG -> MessageRes.Text(R.string.msg_password_missing_or_wrong)
    MessageKey.EXTRACT_FAILED_FILE -> MessageRes.Text(R.string.msg_extract_failed_file)
    MessageKey.EXTRACT_FAILED -> MessageRes.Text(R.string.msg_extract_failed)
    MessageKey.FILES_EXTRACTED -> MessageRes.Plural(R.plurals.msg_files_extracted, countArg = 0)
    MessageKey.FILES_EXTRACTED_WARNING -> MessageRes.Plural(R.plurals.msg_files_extracted_warning, countArg = 0)
    MessageKey.VOLUME_MISSING -> MessageRes.Text(R.string.msg_volume_missing)
    MessageKey.CRC_ERROR -> MessageRes.Text(R.string.msg_crc_error)
    MessageKey.UNRAR_START_FAILED -> MessageRes.Text(R.string.msg_unrar_start_failed)
    MessageKey.UNRAR_FAILED -> MessageRes.Text(R.string.msg_unrar_failed)
    MessageKey.UNRAR_EXIT_FATAL -> MessageRes.Text(R.string.msg_unrar_exit_fatal)
    MessageKey.UNRAR_EXIT_LOCKED -> MessageRes.Text(R.string.msg_unrar_exit_locked)
    MessageKey.UNRAR_EXIT_WRITE_ERROR -> MessageRes.Text(R.string.msg_unrar_exit_write_error)
    MessageKey.UNRAR_EXIT_OPEN_FAILED -> MessageRes.Text(R.string.msg_unrar_exit_open_failed)
    MessageKey.UNRAR_EXIT_CREATE_FAILED -> MessageRes.Text(R.string.msg_unrar_exit_create_failed)
    MessageKey.UNRAR_EXIT_NO_FILES -> MessageRes.Text(R.string.msg_unrar_exit_no_files)
    MessageKey.UNRAR_EXIT_READ_ERROR -> MessageRes.Text(R.string.msg_unrar_exit_read_error)
    MessageKey.ZIP_ENCRYPTED -> MessageRes.Text(R.string.msg_zip_encrypted)
    MessageKey.ZIP_INVALID -> MessageRes.Text(R.string.msg_zip_invalid)
    MessageKey.ZIP_UNSAFE_PATH -> MessageRes.Text(R.string.msg_zip_unsafe_path)
    MessageKey.FILES_DELETED -> MessageRes.Plural(R.plurals.msg_files_deleted, countArg = 0)
    MessageKey.MOVING_TO_FINAL -> MessageRes.Text(R.string.msg_moving_to_final)
    MessageKey.MOVING_FILE -> MessageRes.Text(R.string.msg_moving_file)
    MessageKey.MOVE_FAILED -> MessageRes.Text(R.string.msg_move_failed)
    MessageKey.MOVED_TO -> MessageRes.Text(R.string.msg_moved_to)
    MessageKey.MOVE_INVALID_FOLDER -> MessageRes.Text(R.string.msg_move_invalid_folder)
    MessageKey.MOVE_NO_WRITE_ACCESS -> MessageRes.Text(R.string.msg_move_no_write_access)
    MessageKey.MOVE_CANNOT_CREATE_FOLDER -> MessageRes.Text(R.string.msg_move_cannot_create_folder)
    MessageKey.MOVE_CANNOT_CREATE_FILE -> MessageRes.Text(R.string.msg_move_cannot_create_file)
    MessageKey.MOVE_CANNOT_CREATE_IN_DOWNLOADS -> MessageRes.Text(R.string.msg_move_cannot_create_in_downloads)
    MessageKey.MOVE_CANNOT_OPEN -> MessageRes.Text(R.string.msg_move_cannot_open)
    MessageKey.MOVE_SIZE_MISMATCH -> MessageRes.Text(R.string.msg_move_size_mismatch)
    MessageKey.MOVE_COPY_INCOMPLETE -> MessageRes.Text(R.string.msg_move_copy_incomplete)
    MessageKey.MOVE_CANNOT_DELETE_SOURCE -> MessageRes.Text(R.string.msg_move_cannot_delete_source)
    MessageKey.IMPORT_CANNOT_OPEN -> MessageRes.Text(R.string.msg_import_cannot_open)
    MessageKey.IMPORT_NO_ACCESS -> MessageRes.Text(R.string.msg_import_no_access)
    MessageKey.IMPORT_TOO_LARGE -> MessageRes.Text(R.string.msg_import_too_large)
    MessageKey.IMPORT_NOT_NZB -> MessageRes.Text(R.string.msg_import_not_nzb)
    MessageKey.IMPORT_NOT_GZIP -> MessageRes.Text(R.string.msg_import_not_gzip)
    MessageKey.IMPORT_INCOMPLETE -> MessageRes.Text(R.string.msg_import_incomplete)
    MessageKey.FILE_UNREADABLE -> MessageRes.Text(R.string.msg_file_unreadable)
    MessageKey.WATCH_NO_ACCESS -> MessageRes.Text(R.string.msg_watch_no_access)
    MessageKey.WATCH_FOLDER_NOT_FOUND -> MessageRes.Text(R.string.msg_watch_folder_not_found)
    MessageKey.WATCH_SCAN_FAILED -> MessageRes.Text(R.string.msg_watch_scan_failed)
    MessageKey.SERVER_TEST_UNAVAILABLE -> MessageRes.Text(R.string.msg_server_test_unavailable)
    MessageKey.PASSWORD_WRONG_OR_MISSING_FILE -> MessageRes.Text(R.string.msg_password_wrong_or_missing_file)
  }

@StringRes
fun Step.label(): Int =
  when (this) {
    Step.DOWNLOAD -> R.string.step_download
    Step.VERIFY -> R.string.step_verify
    Step.REPAIR -> R.string.step_repair
    Step.EXTRACT -> R.string.step_extract
    Step.CLEANUP -> R.string.step_cleanup
    Step.MOVE -> R.string.step_move
  }

/** [message] in the UI language; nested messages are rendered first. */
fun Strings.message(message: UserMessage): String {
  val args = message.args.map { arg -> arg.message?.let { message(it) } ?: arg.text.orEmpty() }.toTypedArray<Any>()
  return try {
    when (val res = message.key.resource()) {
      is MessageRes.Text -> get(res.id, *args)
      is MessageRes.Plural -> {
        val count = (args.getOrNull(res.countArg) as? String)?.toIntOrNull() ?: 0
        plural(res.id, count, *args)
      }
    }
  } catch (e: java.util.IllegalFormatException) {
    // Too few arguments (e.g. history written by a future version): show something useful.
    message.toString()
  }
}

/** Text for any error: its [UserMessage] when it has one, otherwise its own message. */
fun Strings.error(t: Throwable): String =
  (t as? HasUserMessage)?.userMessage?.let { message(it) } ?: t.message ?: t.javaClass.simpleName

/** Step name of a history log line; falls back to the Dutch text stored by versions before 0.0.3. */
fun Strings.stepLabel(stage: StageLog): String = stage.step?.let { get(it.label()) } ?: stage.stage

/** Message of a history log line, with the same fallback as [stepLabel]. */
fun Strings.stageText(stage: StageLog): String = stage.detail?.let { message(it) } ?: stage.message

/** Why a job failed, or null; falls back to the stored text of older versions. */
fun Strings.failureText(item: HistoryItem): String? = item.failure?.let { message(it) } ?: item.failMessage

/** [UserMessage] as text in the composition's language. */
@Composable
fun UserMessage.text(): String = rememberStrings().message(this)
