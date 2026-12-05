package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.ai.EditingTimelinePlan

enum class ProjectStatus {
    IMPORTED,
    AI_EDITED,
    EXPORTED
}

@Entity(tableName = "project_folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "video_projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val folderId: String,
    val sourceVideoPath: String,
    val exportedVideoPath: String? = null,
    val galleryUriString: String? = null,
    val thumbnailPath: String? = null,
    val status: String = ProjectStatus.IMPORTED.name,
    val sourceDurationMs: Long = 0L,
    val editedDurationMs: Long = 0L,
    val silenceSavedMs: Long = 0L,
    val detectedLanguage: String = "auto",
    val transcriptionEngine: String = "Firebase AI (Gemini)",
    val isFavorite: Boolean = false,
    val timelineJson: String? = null,
    val warningMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class VideoProject(
    val id: String,
    val title: String,
    val folderId: String,
    val sourceVideoPath: String,
    val exportedVideoPath: String?,
    val galleryUriString: String?,
    val thumbnailPath: String?,
    val status: ProjectStatus,
    val sourceDurationMs: Long,
    val editedDurationMs: Long,
    val silenceSavedMs: Long,
    val detectedLanguage: String,
    val transcriptionEngine: String,
    val isFavorite: Boolean,
    val timelinePlan: EditingTimelinePlan?,
    val warningMessage: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long
)
