package com.example.accountbook.ui.record

import androidx.lifecycle.viewModelScope
import com.example.accountbook.domain.model.Tag
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 记账页的标签选择与增删改（2026-11-27 从 [RecordViewModel] 抽出，P2-2）。
 *
 * 这些操作只碰表单里的 tagIds 与标签表，不参与保存事务；保存路径仍在 RecordViewModel。
 */

/** 勾选 / 取消勾选一个标签（可多选，保序增删） */
internal fun RecordViewModel.toggleTag(tagId: Long) {
    _state.update { state ->
        state.copy(
            tagIds = if (tagId in state.tagIds) state.tagIds - tagId else state.tagIds + tagId
        )
    }
}

/**
 * 新建标签并立即勾选（2026-10-17 批次 29 / R2 二期）。
 *
 * 查重先走 [TagRepository.countByName] 只是**前置检查**（给出可读文案），
 * 真正的硬保证是数据库的「名称唯一索引」——并发或遗漏时插入会抛异常，这里统一兜底成文案。
 */
internal fun RecordViewModel.createTag(rawName: String, onResult: (String?) -> Unit) {
    val name = rawName.trim()
    if (name.isEmpty()) {
        onResult("标签名不能为空")
        return
    }
    if (name.length > RecordViewModel.MAX_TAG_NAME_CHARS) {
        onResult("标签名最多 " + RecordViewModel.MAX_TAG_NAME_CHARS + " 个字")
        return
    }
    viewModelScope.launch {
        var failure: String? = null
        val newId = runCatching {
            val repository = tagRepository ?: error("标签功能不可用")
            if (repository.countByName(name) > 0) error("已有同名标签")
            repository.insert(
                Tag(
                    name = name,
                    colorHex = RecordViewModel.TAG_COLORS[_state.value.allTags.size % RecordViewModel.TAG_COLORS.size],
                    sortOrder = _state.value.allTags.size
                )
            )
        }.onFailure { failure = it.message ?: "新建标签失败" }.getOrNull()
        if (newId == null) {
            onResult(failure ?: "新建标签失败")
            return@launch
        }
        _state.update { it.copy(tagIds = it.tagIds + newId) }
        onResult(null)
    }
}

/**
 * 标签改名（2026-10-17 批次 29 / R2 二期）：查重**排除自己**（改成同名 = 无改动，直接成功关闭）；
 * 唯一索引仍是硬保证。名字长度与新建同一上限。
 */
internal fun RecordViewModel.renameTag(tag: Tag, rawName: String, onResult: (String?) -> Unit) {
    val name = rawName.trim()
    if (name.isEmpty()) {
        onResult("标签名不能为空")
        return
    }
    if (name.length > RecordViewModel.MAX_TAG_NAME_CHARS) {
        onResult("标签名最多 " + RecordViewModel.MAX_TAG_NAME_CHARS + " 个字")
        return
    }
    if (name == tag.name) {
        onResult(null)
        return
    }
    viewModelScope.launch {
        var failure: String? = null
        runCatching {
            val repository = tagRepository ?: error("标签功能不可用")
            if (repository.countByName(name) > 0) error("已有同名标签")
            repository.update(tag.copy(name = name))
        }.onFailure { failure = it.message ?: "改名失败" }
        onResult(failure)
    }
}

/**
 * 删除标签：**不删任何账单**，只去掉这个维度（关联行由外键 CASCADE 清理）。
 * 成功后同时把该标签从当前选中集合里摘掉，避免保存时写入已删除的 id。
 */
internal fun RecordViewModel.deleteTag(tag: Tag, onResult: (String?) -> Unit) {
    viewModelScope.launch {
        var failure: String? = null
        runCatching {
            val repository = tagRepository ?: error("标签功能不可用")
            repository.delete(tag.id)
        }.onFailure { failure = it.message ?: "删除失败" }
        if (failure == null) {
            _state.update { it.copy(tagIds = it.tagIds - tag.id) }
            initialTagIds = initialTagIds - tag.id
        }
        onResult(failure)
    }
}
