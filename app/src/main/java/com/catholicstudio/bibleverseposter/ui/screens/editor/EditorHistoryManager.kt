package com.catholicstudio.bibleverseposter.ui.screens.editor

import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState

class EditorHistoryManager(
    private val maxHistorySize: Int = MAX_HISTORY_ENTRIES
) {
    private val undoStack = ArrayDeque<PosterEditorState>()
    private val redoStack = ArrayDeque<PosterEditorState>()

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val undoCount: Int
        get() = undoStack.size

    val redoCount: Int
        get() = redoStack.size

    fun recordSnapshot(previousState: PosterEditorState) {
        if (undoStack.lastOrNull() == previousState) {
            return
        }
        if (undoStack.size >= maxHistorySize) {
            undoStack.removeFirst()
        }
        undoStack.addLast(previousState)
        redoStack.clear()
    }

    fun undo(currentState: PosterEditorState): PosterEditorState? {
        if (undoStack.isEmpty()) return null
        val previous = undoStack.removeLast()
        if (redoStack.size >= maxHistorySize) {
            redoStack.removeFirst()
        }
        redoStack.addLast(currentState)
        return previous
    }

    fun redo(currentState: PosterEditorState): PosterEditorState? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        if (undoStack.size >= maxHistorySize) {
            undoStack.removeFirst()
        }
        undoStack.addLast(currentState)
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        const val MAX_HISTORY_ENTRIES = 25
    }
}
