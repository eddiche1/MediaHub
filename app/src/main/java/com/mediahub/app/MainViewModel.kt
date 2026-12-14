package com.mediahub.app

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface DupState {
    data object Idle : DupState
    data class Scanning(val done: Int, val total: Int) : DupState
    data class Done(val groups: List<List<MediaFile>>) : DupState
}

@OptIn(FlowPreview::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {

    val repo = MediaRepository(app)
    private val privateStore = PrivateStore(app)

    private val _items = MutableStateFlow<List<MediaFile>>(emptyList())
    val items: StateFlow<List<MediaFile>> = _items.asStateFlow()

    private val _trashed = MutableStateFlow<List<MediaFile>>(emptyList())
    val trashed: StateFlow<List<MediaFile>> = _trashed.asStateFlow()

    private val _private = MutableStateFlow<List<MediaFile>>(emptyList())
    val privateItems: StateFlow<List<MediaFile>> = _private.asStateFlow()

    private val _dup = MutableStateFlow<DupState>(DupState.Idle)
    val dup: StateFlow<DupState> = _dup.asStateFlow()

    /** Non-null = show a blocking "please wait" dialog with this text. */
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    // MediaStore changes fire many times in a row, so we debounce them.
    private val changes = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            changes.tryEmit(Unit)
        }
    }

    private var dupJob: Job? = null

    init {
        val resolver = app.contentResolver
        resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        viewModelScope.launch { changes.debounce(400).collect { load() } }
        refresh()
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
        super.onCleared()
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val (live, trashed, priv) = withContext(Dispatchers.IO) {
            Triple(repo.query(false), repo.query(true), privateStore.list())
        }
        _items.value = live.sortedByDescending { it.dateMillis }
        _trashed.value = trashed.sortedByDescending { it.dateMillis }
        _private.value = priv

        // Drop duplicate-scan entries whose files were deleted meanwhile
        val cur = _dup.value
        if (cur is DupState.Done) {
            val alive = live.map { it.key }.toSet()
            _dup.value = DupState.Done(
                cur.groups.map { g -> g.filter { it.key in alive } }.filter { it.size > 1 },
            )
        }
    }

    // ---------- Duplicates ----------

    fun scanDuplicates() {
        dupJob?.cancel()
        dupJob = viewModelScope.launch {
            _dup.value = DupState.Scanning(0, 0)
            val groups = repo.findDuplicates { done, total ->
                _dup.value = DupState.Scanning(done, total)
            }
            _dup.value = DupState.Done(groups)
        }
    }

    fun cancelScan() {
        dupJob?.cancel()
        _dup.value = DupState.Idle
    }

    // ---------- Private section ----------

    /** Step 1 of "move to private": copy files. Originals are trashed afterwards by the UI. */
    suspend fun copyToPrivate(items: List<MediaFile>): List<Pair<MediaFile, File>> {
        _busy.value = "جاري النسخ إلى القسم الخاص..."
        try {
            return withContext(Dispatchers.IO) {
                items.mapNotNull { item -> privateStore.copyIn(item)?.let { item to it } }
            }
        } finally {
            _busy.value = null
        }
    }

    /** Used when the user refuses the system trash prompt: remove the copies we just made. */
    fun discardCopies(files: List<File>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { files.forEach { it.delete() } }
            load()
        }
    }

    fun restoreFromPrivate(items: List<MediaFile>) {
        viewModelScope.launch {
            _busy.value = "جاري الاستعادة إلى المعرض..."
            withContext(Dispatchers.IO) { items.forEach { privateStore.restore(it) } }
            _busy.value = null
            load()
        }
    }

    fun deletePrivate(items: List<MediaFile>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { items.forEach { privateStore.deleteForever(it) } }
            load()
        }
    }
}
