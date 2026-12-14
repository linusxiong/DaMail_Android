package app.damail.android.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.damail.android.core.network.DamailException
import app.damail.android.feature.reader.data.AttachmentRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SourceUiState(
    val loading: Boolean = true,
    /** The first lines of the `.eml`; long sources are cut, the full file is what share and save use. */
    val lines: List<String> = emptyList(),
    val truncated: Boolean = false,
    val error: Throwable? = null,
    val notice: Notice? = null,
    val fileAction: FileAction? = null,
)

/** Downloads the original message once and shows its head; the same file backs share and save. */
class MessageSourceViewModel(
    private val files: AttachmentRepository,
    private val messageId: Long,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _state = MutableStateFlow(SourceUiState())
    val state: StateFlow<SourceUiState> = _state.asStateFlow()
    private var file: File? = null
    private var sequence = 0L

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val eml = files.downloadSource(messageId).also { file = it }
                val (lines, truncated) = withContext(io) { readHead(eml) }
                _state.update { it.copy(loading = false, lines = lines, truncated = truncated) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DamailException) {
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }

    fun share() = deliver(share = true)

    fun open() = deliver(share = false)

    fun save() {
        val eml = file ?: return
        viewModelScope.launch {
            val saved = files.saveToDownloads(eml, EML_TYPE)
            _state.update { it.copy(notice = Notice(++sequence, res = if (saved) R.string.reader_saved else R.string.reader_save_failed)) }
        }
    }

    private fun deliver(share: Boolean) {
        val eml = file ?: return
        _state.update { it.copy(fileAction = FileAction(++sequence, eml, EML_TYPE, share)) }
    }

    fun consumeNotice(seq: Long) = _state.update { if (it.notice?.seq == seq) it.copy(notice = null) else it }

    fun consumeFileAction(seq: Long) = _state.update { if (it.fileAction?.seq == seq) it.copy(fileAction = null) else it }

    private fun readHead(eml: File): Pair<List<String>, Boolean> {
        // InputStream.readNBytes needs API 33.
        val buffer = ByteArray(DISPLAY_BYTES)
        var read = 0
        eml.inputStream().use { input ->
            while (read < buffer.size) {
                val n = input.read(buffer, read, buffer.size - read)
                if (n < 0) break
                read += n
            }
        }
        return String(buffer, 0, read, Charsets.UTF_8).lines() to (eml.length() > DISPLAY_BYTES)
    }

    private companion object {
        const val DISPLAY_BYTES = 256 * 1024
        const val EML_TYPE = "message/rfc822"
    }
}
