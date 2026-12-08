package com.example.comiclibrary.ui.tags

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.comiclibrary.data.local.dao.SubfolderDao
import com.example.comiclibrary.data.local.entity.TagEntity
import com.example.comiclibrary.data.repository.LocalComicTagRepository
import com.example.comiclibrary.ui.component.TagOperationState
import com.example.comiclibrary.ui.component.tagErrorMessage
import com.example.comiclibrary.util.NaturalSort
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal fun sortTagsByUsage(tags: List<TagEntity>, counts: Map<Long, Int>): List<TagEntity> =
    tags.sortedWith(compareByDescending<TagEntity> { counts[it.id] ?: 0 }
        .then(compareBy(NaturalSort.comparator()) { it.name }))

internal data class ComicTagsContent(
    val loading: Boolean = true,
    val comicName: String? = null,
    val tags: List<TagEntity> = emptyList(),
    val assigned: Set<Long> = emptySet(),
    val counts: Map<Long, Int> = emptyMap(),
    val error: String? = null
)

@HiltViewModel
class LocalComicTagsViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val subfolders: SubfolderDao,
    private val repository: LocalComicTagRepository
) : ViewModel() {
    private val folderUri = savedState.get<String>("folderUri")
    val isLibrary = folderUri == null

    internal val content = combine(
        folderUri?.let(subfolders::observeByUri) ?: flowOf(null),
        repository.observeAllTags(),
        folderUri?.let(repository::observeTagsForSubfolder) ?: flowOf(emptyList()),
        repository.observeSubfolderTagUsage()
    ) { comic, tags, assigned, usage ->
        ComicTagsContent(false, comic?.name, sortTagsByUsage(tags, usage), assigned.mapTo(hashSetOf()) { it.id }, usage)
    }.flowOn(Dispatchers.Default).catch {
        emit(ComicTagsContent(loading = false, error = "无法加载标签"))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ComicTagsContent())

    private val _operation = MutableStateFlow(TagOperationState())
    val operation = _operation.asStateFlow()

    fun toggle(id: Long) = operate("toggle", "标签已更新") {
        repository.toggleSubfolderTag(requireComic(), id)
    }

    fun create(name: String) = operate("create", "已创建「${name.trim()}」") {
        if (isLibrary) repository.createTag(name)
        else repository.createAndAssignTag(name, requireComic())
    }

    fun rename(id: Long, name: String) = operate("rename", "标签已重命名") {
        repository.renameTag(id, name)
    }

    fun delete(id: Long) = operate("delete", "标签已删除") {
        repository.deleteTag(id)
    }

    private suspend fun requireComic(): String {
        val uri = requireNotNull(folderUri)
        require(subfolders.findByUri(uri) != null) { "漫画已移动或删除，请返回重试" }
        return uri
    }

    private fun operate(action: String, message: String, block: suspend () -> Unit) {
        if (_operation.value.isBusy) return
        _operation.value = _operation.value.copy(isBusy = true, error = null, successMessage = null)
        viewModelScope.launch {
            try {
                block()
                _operation.value = TagOperationState(
                    completedVersion = _operation.value.completedVersion + 1,
                    completedAction = action,
                    successMessage = message
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _operation.value = _operation.value.copy(isBusy = false, error = tagErrorMessage(e))
            }
        }
    }
}
