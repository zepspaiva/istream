package io.couchwire.core.addons

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One request, its body as bytes; anything but a 2xx answer is an error. Cancelling the coroutine cancels the call. */
internal suspend fun OkHttpClient.fetchBytes(request: Request): ByteArray = suspendCancellableCoroutine { continuation ->
    val call = newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            response.use {
                if (!it.isSuccessful) {
                    continuation.resumeWithException(IOException("The server said ${it.code}"))
                    return
                }
                val bytes = runCatching { it.body.bytes() }
                bytes.fold({ body -> continuation.resume(body) }, { error -> continuation.resumeWithException(error) })
            }
        }
    })
}
