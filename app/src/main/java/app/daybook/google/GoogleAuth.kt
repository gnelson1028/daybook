package app.daybook.google

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

/** OAuth for the Calendar API through Google Identity Services. No client secret on the device. */
class GoogleAuth(context: Context) {
    private val client = Identity.getAuthorizationClient(context)
    private val request = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(CALENDAR_SCOPE)))
        .build()

    /** May return a result with a pending intent that the UI must launch for consent. */
    suspend fun authorize(): AuthorizationResult = client.authorize(request).await()

    /** A fresh access token, or null when the user still has to grant access in the UI. */
    suspend fun token(): String? = runCatching {
        val r = authorize()
        if (r.hasResolution()) null else r.accessToken
    }.getOrNull()

    fun resultFromIntent(data: Intent?): AuthorizationResult = client.getAuthorizationResultFromIntent(data)

    companion object {
        const val CALENDAR_SCOPE = "https://www.googleapis.com/auth/calendar"
    }
}
