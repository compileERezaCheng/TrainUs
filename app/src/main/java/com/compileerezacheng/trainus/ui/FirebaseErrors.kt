package com.compileerezacheng.trainus.ui

import android.content.Context
import androidx.annotation.StringRes
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.SocialOperationException
import com.google.firebase.firestore.FirebaseFirestoreException

internal fun Context.firebaseError(failure: Exception, @StringRes fallback: Int): String =
    when {
        failure is SocialOperationException -> getString(failure.messageRes, *failure.arguments)
        (failure as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.UNAVAILABLE ->
            getString(R.string.social_connection_error)
        else -> getString(fallback)
    }
