package com.pattacare.patient.core.data.checkin

import kotlinx.coroutines.flow.MutableStateFlow

class MemoryPhotoFile : PhotoFile {
    var jpeg: ByteArray? = null

    override suspend fun exists() = jpeg != null

    override suspend fun read() = jpeg

    override suspend fun save(jpeg: ByteArray) {
        this.jpeg = jpeg
    }

    override suspend fun delete() {
        jpeg = null
    }
}

class MemoryPhotoSharing(initial: PhotoSharing = PhotoSharing()) : PhotoSharingStore {
    override val sharing = MutableStateFlow(initial)

    override suspend fun save(sharing: PhotoSharing) {
        this.sharing.value = sharing
    }
}
