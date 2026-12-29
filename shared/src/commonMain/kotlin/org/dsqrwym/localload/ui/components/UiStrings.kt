package org.dsqrwym.localload.ui.components

import androidx.compose.runtime.Composable
import org.dsqrwym.localload.engine.capabilities.EngineLimitation
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.ValidationErrorCode
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.err_invalid_concurrency
import org.dsqrwym.localload.shared.resources.err_invalid_duration
import org.dsqrwym.localload.shared.resources.err_invalid_error_rate
import org.dsqrwym.localload.shared.resources.err_invalid_header_name
import org.dsqrwym.localload.shared.resources.err_invalid_header_value
import org.dsqrwym.localload.shared.resources.err_invalid_io_threads
import org.dsqrwym.localload.shared.resources.err_invalid_number
import org.dsqrwym.localload.shared.resources.err_invalid_pipelining_factor
import org.dsqrwym.localload.shared.resources.err_invalid_port
import org.dsqrwym.localload.shared.resources.err_invalid_rate_spec
import org.dsqrwym.localload.shared.resources.err_invalid_request_count
import org.dsqrwym.localload.shared.resources.err_invalid_sample_interval
import org.dsqrwym.localload.shared.resources.err_invalid_timeout
import org.dsqrwym.localload.shared.resources.err_invalid_url
import org.dsqrwym.localload.shared.resources.err_invalid_warmup
import org.dsqrwym.localload.shared.resources.err_unsupported_scheme
import org.dsqrwym.localload.shared.resources.http_version_1_1
import org.dsqrwym.localload.shared.resources.http_version_2
import org.dsqrwym.localload.shared.resources.http_version_auto
import org.dsqrwym.localload.shared.resources.limitation_connection_limit
import org.dsqrwym.localload.shared.resources.limitation_cors
import org.dsqrwym.localload.shared.resources.limitation_forbidden_headers
import org.dsqrwym.localload.shared.resources.limitation_no_wire_bytes
import org.dsqrwym.localload.shared.resources.limitation_system_http_version
import org.dsqrwym.localload.shared.resources.msg_baseline_set
import org.dsqrwym.localload.shared.resources.msg_copied
import org.dsqrwym.localload.shared.resources.msg_exported_to
import org.dsqrwym.localload.shared.resources.msg_import_failed
import org.dsqrwym.localload.shared.resources.msg_imported
import org.dsqrwym.localload.shared.resources.msg_preset_applied
import org.dsqrwym.localload.shared.resources.msg_preset_deleted
import org.dsqrwym.localload.shared.resources.msg_preset_saved
import org.dsqrwym.localload.shared.resources.msg_preset_updated
import org.dsqrwym.localload.shared.resources.msg_storage_failed
import org.dsqrwym.localload.shared.resources.msg_validation_failed
import org.dsqrwym.localload.shared.resources.status_cancelled
import org.dsqrwym.localload.shared.resources.status_completed
import org.dsqrwym.localload.shared.resources.status_failed
import org.dsqrwym.localload.shared.resources.status_idle
import org.dsqrwym.localload.shared.resources.status_preparing
import org.dsqrwym.localload.shared.resources.status_running
import org.dsqrwym.localload.shared.resources.status_stopping
import org.dsqrwym.localload.shared.resources.status_warming_up
import org.dsqrwym.localload.viewmodel.BannerMessageKey
import org.dsqrwym.localload.viewmodel.FeedbackBanner
import org.dsqrwym.localload.viewmodel.FormErrorKind
import org.dsqrwym.localload.viewmodel.FormFieldError
import org.jetbrains.compose.resources.stringResource

@Composable
fun HttpVersion.displayLabel(): String = when (this) {
    HttpVersion.AUTO -> stringResource(Res.string.http_version_auto)
    HttpVersion.HTTP_1_1 -> stringResource(Res.string.http_version_1_1)
    HttpVersion.HTTP_2 -> stringResource(Res.string.http_version_2)
}

@Composable
fun EngineLimitation.displayText(): String = when (this) {
    EngineLimitation.BROWSER_CORS_RESTRICTED -> stringResource(Res.string.limitation_cors)
    EngineLimitation.BROWSER_CONNECTION_LIMIT -> stringResource(Res.string.limitation_connection_limit)
    EngineLimitation.BROWSER_FORBIDDEN_HEADERS -> stringResource(Res.string.limitation_forbidden_headers)
    EngineLimitation.BROWSER_NO_WIRE_BYTE_COUNTS -> stringResource(Res.string.limitation_no_wire_bytes)
    EngineLimitation.SYSTEM_MANAGED_HTTP_VERSION -> stringResource(Res.string.limitation_system_http_version)
}

@Composable
fun SessionState.displayLabel(): String = when (this) {
    is SessionState.Idle -> stringResource(Res.string.status_idle)
    is SessionState.Preparing -> stringResource(Res.string.status_preparing)
    is SessionState.WarmingUp -> stringResource(Res.string.status_warming_up)
    is SessionState.Running -> stringResource(Res.string.status_running)
    is SessionState.Stopping -> stringResource(Res.string.status_stopping)
    is SessionState.Completed -> stringResource(Res.string.status_completed)
    is SessionState.Cancelled -> stringResource(Res.string.status_cancelled)
    is SessionState.Failed -> stringResource(Res.string.status_failed)
}

@Composable
fun FormFieldError.displayText(): String = when (kind) {
    FormErrorKind.INVALID_NUMBER -> stringResource(Res.string.err_invalid_number)
    FormErrorKind.VALIDATION_ERROR -> when (code) {
        ValidationErrorCode.INVALID_URL -> stringResource(Res.string.err_invalid_url)
        ValidationErrorCode.UNSUPPORTED_SCHEME -> stringResource(Res.string.err_unsupported_scheme)
        ValidationErrorCode.INVALID_PORT -> stringResource(Res.string.err_invalid_port)
        ValidationErrorCode.INVALID_HEADER_NAME -> stringResource(Res.string.err_invalid_header_name)
        ValidationErrorCode.INVALID_HEADER_VALUE -> stringResource(Res.string.err_invalid_header_value)
        ValidationErrorCode.INVALID_CONCURRENCY -> stringResource(Res.string.err_invalid_concurrency)
        ValidationErrorCode.INVALID_DURATION -> stringResource(Res.string.err_invalid_duration)
        ValidationErrorCode.INVALID_REQUEST_COUNT -> stringResource(Res.string.err_invalid_request_count)
        ValidationErrorCode.INVALID_WARMUP -> stringResource(Res.string.err_invalid_warmup)
        ValidationErrorCode.INVALID_TIMEOUT -> stringResource(Res.string.err_invalid_timeout)
        ValidationErrorCode.INVALID_PIPELINING_FACTOR -> stringResource(Res.string.err_invalid_pipelining_factor)
        ValidationErrorCode.INVALID_IO_THREADS -> stringResource(Res.string.err_invalid_io_threads)
        ValidationErrorCode.INVALID_ERROR_RATE -> stringResource(Res.string.err_invalid_error_rate)
        ValidationErrorCode.INVALID_RATE_SPEC -> stringResource(Res.string.err_invalid_rate_spec)
        ValidationErrorCode.INVALID_SAMPLE_INTERVAL -> stringResource(Res.string.err_invalid_sample_interval)
        null -> stringResource(Res.string.err_invalid_number)
    }
}

@Composable
fun FeedbackBanner.displayText(): String = when (messageKey) {
    BannerMessageKey.COPIED -> stringResource(Res.string.msg_copied)
    BannerMessageKey.EXPORTED_TO -> stringResource(Res.string.msg_exported_to, argument ?: "")
    BannerMessageKey.IMPORTED -> stringResource(Res.string.msg_imported, argument?.toIntOrNull() ?: 0)
    BannerMessageKey.IMPORT_FAILED -> stringResource(Res.string.msg_import_failed, argument ?: "")
    BannerMessageKey.STORAGE_FAILED -> stringResource(Res.string.msg_storage_failed, argument ?: "")
    BannerMessageKey.PRESET_SAVED -> stringResource(Res.string.msg_preset_saved)
    BannerMessageKey.PRESET_UPDATED -> stringResource(Res.string.msg_preset_updated)
    BannerMessageKey.PRESET_APPLIED -> stringResource(Res.string.msg_preset_applied)
    BannerMessageKey.PRESET_DELETED -> stringResource(Res.string.msg_preset_deleted)
    BannerMessageKey.BASELINE_SET -> stringResource(Res.string.msg_baseline_set)
    BannerMessageKey.VALIDATION_FAILED -> stringResource(Res.string.msg_validation_failed)
}
