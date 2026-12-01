package com.compileerezacheng.trainus.data

import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.suspendCancellableCoroutine

internal suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resumeWith(Result.success(it)) }
    addOnFailureListener { continuation.resumeWith(Result.failure(it)) }
    addOnCanceledListener { continuation.cancel() }
}

internal suspend fun FirebaseUser.saveDisplayName(nick: String) {
    updateProfile(UserProfileChangeRequest.Builder().setDisplayName(nick).build()).awaitResult()
}
