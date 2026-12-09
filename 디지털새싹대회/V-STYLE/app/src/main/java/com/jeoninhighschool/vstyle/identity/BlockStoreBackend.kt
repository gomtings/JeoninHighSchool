package com.jeoninhighschool.vstyle.identity

import android.content.Context
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.BlockstoreClient
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google Block Store에 설치 ID를 맡긴다. 앱을 지우고 다시 깔아도 같은 기기에서는 되돌려 받을 수 있다.
 * Play 서비스가 없거나 호출이 실패하면 예외가 나므로, 호출하는 쪽(InstallIdentity)이 조용히 건너뛴다.
 * 재설치 때 되돌려 받으려면 앱 서명키가 이전과 같아야 한다.
 */
class BlockStoreBackend(context: Context) : InstallIdBackend {
    private val client: BlockstoreClient = Blockstore.getClient(context.applicationContext)

    override suspend fun read(): String? {
        val request = RetrieveBytesRequest.Builder().setKeys(listOf(KEY)).build()
        val response = client.retrieveBytes(request).await()
        return response.blockstoreDataMap[KEY]?.bytes?.toString(Charsets.UTF_8)
    }

    override suspend fun write(id: String) {
        val data = StoreBytesData.Builder()
            .setKey(KEY)
            .setBytes(id.toByteArray(Charsets.UTF_8))
            .setShouldBackupToCloud(true)
            .build()
        client.storeBytes(data).await()
    }

    private companion object { const val KEY = "install_id" }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
