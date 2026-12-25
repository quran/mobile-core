package com.quran.shared.auth.flow

import io.ktor.http.Url
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.publicvalue.multiplatform.oidc.OpenIdConnectException
import org.publicvalue.multiplatform.oidc.preferences.Preferences
import org.publicvalue.multiplatform.oidc.preferences.setResponseUri
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorCodeCanceledLogin
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorDomain
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import kotlin.coroutines.resumeWithException

private class RetainedSession(
    val session: ASWebAuthenticationSession,
    val presentationContextProvider: KeyWindowPresentationContextProvider,
)

/**
 * The last session and its (weakly referenced) presentation provider, kept until the next session replaces it:
 * releasing it on completion, before the sheet's dismissal animation ends, crashes in UIKit (FB12132525). Set only
 * after `start()` succeeds, so a failed start never releases a sheet that may still be on screen. Main thread only.
 */
private var currentSession: RetainedSession? = null

/**
 * Stores the redirect back to [redirectUrl]'s scheme in [preferences] as the response URI.
 *
 * @return false when the user closed the sheet.
 */
internal suspend fun startWebAuthenticationSession(
    requestUrl: Url,
    redirectUrl: String,
    preferences: Preferences,
): Boolean {
    val responseUrl = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<NSURL?> { continuation ->
            val url = NSURL.URLWithString(requestUrl.toString())
            if (url == null) {
                continuation.resumeWithException(OpenIdConnectException.InvalidUrl(requestUrl.toString()))
                return@suspendCancellableCoroutine
            }
            val session = ASWebAuthenticationSession(
                uRL = url,
                callbackURLScheme = Url(redirectUrl).protocol.name,
                completionHandler = { callbackUrl, error ->
                    // May be called more than once (kalinjul/kotlin-multiplatform-oidc#89).
                    if (continuation.isActive) {
                        continuation.resumeWith(runCatching { callbackUrlOrThrow(callbackUrl, error) })
                    }
                },
            )
            val presentationContextProvider = KeyWindowPresentationContextProvider()
            session.presentationContextProvider = presentationContextProvider
            if (session.start()) {
                currentSession = RetainedSession(session, presentationContextProvider)
            } else if (continuation.isActive) {
                continuation.resumeWithException(
                    OpenIdConnectException.AuthenticationFailure("ASWebAuthenticationSession did not start")
                )
            }
        }
    } ?: return false
    preferences.setResponseUri(Url(responseUrl.toString()))
    return true
}

/** Returns null when the user closed the sheet, and throws when the session ended any other way without a redirect. */
internal fun callbackUrlOrThrow(callbackUrl: NSURL?, error: NSError?): NSURL? {
    if (callbackUrl != null) return callbackUrl
    if (
        error?.domain == ASWebAuthenticationSessionErrorDomain &&
        error?.code == ASWebAuthenticationSessionErrorCodeCanceledLogin
    ) {
        return null
    }
    // Only the domain and code: the error's description can quote a URL.
    throw OpenIdConnectException.AuthenticationFailure(
        "ASWebAuthenticationSession failed: ${error?.domain} ${error?.code}"
    )
}

/** Presents over the app's key window rather than a new, empty one. */
private class KeyWindowPresentationContextProvider :
    NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {
    override fun presentationAnchorForWebAuthenticationSession(
        session: ASWebAuthenticationSession,
    ): ASPresentationAnchor {
        val scenes = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        val scene = scenes.firstOrNull { it.activationState == UISceneActivationStateForegroundActive }
            ?: scenes.firstOrNull()
        val windows = scene?.windows.orEmpty().filterIsInstance<UIWindow>()
        return windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull() ?: ASPresentationAnchor()
    }
}
