package com.studynexus.mobile.data

import kotlinx.serialization.SerializationException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** A problem described in words the user can act on. */
class UserFacingException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What to tell the user about this error. Technical details belong in the error log. */
fun Throwable.userMessage(): String = when (this) {
    is UserFacingException -> message.orEmpty()
    is UnknownHostException, is ConnectException, is NoRouteToHostException, is SocketTimeoutException, is SocketException,
    is SSLException,
    -> "Check your internet connection and try again."
    is SerializationException -> "This file isn't a StudyNexus file, or it's damaged."
    is SecurityException, is FileNotFoundException -> "The app can't open that place any more. Choose it again."
    is IOException -> "The file couldn't be read or saved."
    // The app's own checks explain themselves.
    is IllegalArgumentException, is IllegalStateException -> message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
    else -> "Something went wrong."
}
