package com.silentcallrecorder.app.data

import com.silentcallrecorder.app.model.CallRecording
import java.io.File

class RecordingRepository {

    private val recordings = mutableListOf<CallRecording>()

    fun getAllRecordings(): List<CallRecording> {
        return recordings.sortedByDescending { it.timestampMillis }
    }

    fun getByCallType(type: CallRecording.CallType): List<CallRecording> {
        return getAllRecordings().filter { it.callType == type }
    }

    fun getFavorites(): List<CallRecording> {
        return getAllRecordings().filter { it.isFavorite }
    }

    fun searchRecordings(query: String): List<CallRecording> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return getAllRecordings()
        return getAllRecordings().filter {
            it.title.lowercase().contains(q) || it.phoneNumber.lowercase().contains(q)
        }
    }

    fun addRecording(item: CallRecording) {
        recordings.add(item)
    }

    fun toggleFavorite(id: Long) {
        val index = recordings.indexOfFirst { it.id == id }
        if (index != -1) {
            val current = recordings[index]
            recordings[index] = current.copy(isFavorite = !current.isFavorite)
        }
    }

    fun renameRecording(id: Long, newTitle: String): Boolean {
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) return false
        val index = recordings.indexOfFirst { it.id == id }
        if (index != -1) {
            recordings[index] = recordings[index].copy(title = cleanTitle)
            return true
        }
        return false
    }

    fun deleteRecording(id: Long): Boolean {
        val item = recordings.find { it.id == id } ?: return false
        val file = File(item.filePath)
        if (file.exists()) {
            file.delete()
        }
        return recordings.remove(item)
    }
}
