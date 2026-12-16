package com.pattacare.patient.core.data.checkin

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The one wound photo of today, until the hospital has it. */
interface PhotoFile {
    suspend fun exists(): Boolean

    suspend fun read(): ByteArray?

    /** Throws IOException when there is no space left. */
    suspend fun save(jpeg: ByteArray)

    suspend fun delete()
}

/**
 * In the app's own folder, which other apps, the gallery and phone backups cannot read. Android
 * encrypts it with the rest of the phone.
 */
@Singleton
class PrivatePhotoFile
@Inject
constructor(@param:ApplicationContext private val context: Context) : PhotoFile {
    // Looked up on the background thread: the first time, Android makes the folder.
    private val file get() = File(context.noBackupFilesDir, "wound_photo.jpg")
    private val unfinished get() = File(context.noBackupFilesDir, "wound_photo.part")

    override suspend fun exists(): Boolean = withContext(Dispatchers.IO) { file.exists() }

    override suspend fun read(): ByteArray? = withContext(Dispatchers.IO) { file.takeIf { it.exists() }?.readBytes() }

    /** First next to it, so a phone that stops half way never leaves half a photo. */
    override suspend fun save(jpeg: ByteArray) = withContext(Dispatchers.IO) {
        unfinished.writeBytes(jpeg)
        if (!unfinished.renameTo(file)) throw IOException("The photo could not be saved")
    }

    override suspend fun delete() = withContext(Dispatchers.IO) {
        file.delete()
        unfinished.delete()
        Unit
    }
}
