package com.teamdogs.dogs.photos

import com.teamdogs.dogs.LocalizedMessage
import com.teamdogs.dogs.localized
import android.content.Context
import android.net.Uri
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.teamdogs.dogs.group.UserFacingException
import com.teamdogs.dogs.group.awaitGroup
import com.teamdogs.dogs.group.profileError
import com.teamdogs.dogs.prototype.importLocalPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Shared profile photos for dogs and members. The picked image is uploaded to a private staging path,
 * then the server re-encodes it and stores the published path on the dog or member document.
 * dogId == null means "my own photo".
 */
interface ProfilePhotoRepository {
    suspend fun upload(uri: Uri, dogId: String?)
    suspend fun remove(dogId: String?)
    /** Downloads (or reuses) a published profile photo and returns a local file path. */
    suspend fun localFile(path: String): String
    fun isCached(path: String): Boolean
}

class FirebaseProfilePhotoRepository(
    private val context: Context, private val uid: String, private val groupId: String,
    private val storage: FirebaseStorage = FirebaseStorage.getInstance("gs://dogs-dev-f9a4e.firebasestorage.app"),
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("asia-northeast3"),
) : ProfilePhotoRepository {
    private val cache = File(context.cacheDir, "profile_photos/$uid/$groupId")
    private val published = Regex("groups/${Regex.escape(groupId)}/profiles/[A-Za-z0-9_-]+\\.jpg")

    override suspend fun upload(uri: Uri, dogId: String?) {
        val image = File(importLocalPhoto(context, uri, "profile_$uid"))
        try {
            if (image.length() !in 1..5L * 1024 * 1024) throw UserFacingException(LocalizedMessage("사진 용량이 너무 커요. 다른 사진을 선택해 주세요.", "Photo too large. Choose a different photo."))
            val uploadId = UUID.randomUUID().toString()
            val task = storage.reference.child("groups/$groupId/profileUploads/$uid/$uploadId.jpg")
                .putFile(Uri.fromFile(image), StorageMetadata.Builder().setContentType("image/jpeg").build())
            try { task.awaitGroup() } catch (e: CancellationException) { task.cancel(); throw e }
            call(dogId, uploadId)
        } finally { image.delete() }
    }

    override suspend fun remove(dogId: String?) = call(dogId, null)

    private suspend fun call(dogId: String?, uploadId: String?) {
        val data = mapOf("groupId" to groupId, "target" to if (dogId == null) "me" else "dog", "dogId" to dogId, "uploadId" to uploadId)
        try {
            functions.getHttpsCallable("setProfilePhoto").apply { setTimeout(120, java.util.concurrent.TimeUnit.SECONDS) }
                .call(data).awaitGroup()
        } catch (e: FirebaseFunctionsException) { throw UserFacingException(profileError(e.code), e) }
    }

    // Published names are unique per upload, so a cached file never goes stale; a replaced photo has a new name.
    override suspend fun localFile(path: String): String = withContext(Dispatchers.IO) {
        require(published.matches(path)) { localized("프로필 사진 경로가 올바르지 않아요.", "Invalid profile photo path.") }
        val target = File(cache, path.substringAfterLast('/'))
        if (!target.exists()) {
            cache.mkdirs()
            val part = File(cache, "${UUID.randomUUID()}.part")
            val task = storage.reference.child(path).getFile(part)
            try { task.awaitGroup(); check(part.renameTo(target)) }
            catch (e: CancellationException) { task.cancel(); throw e }
            finally { part.delete() }
        }
        target.absolutePath
    }

    override fun isCached(path: String) = path.startsWith(cache.absolutePath)
}
