package com.quran.shared.auth.flow

import org.publicvalue.multiplatform.oidc.OpenIdConnectException
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorCodeCanceledLogin
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorCodePresentationContextInvalid
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorDomain
import platform.Foundation.NSError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class WebAuthenticationSessionTest {
    @Test
    fun `closing the sheet is a cancellation`() {
        assertNull(callbackUrlOrThrow(null, sessionError(ASWebAuthenticationSessionErrorCodeCanceledLogin)))
    }

    @Test
    fun `any other session error is a failure with its domain and code`() {
        val failure = assertFailsWith<OpenIdConnectException.AuthenticationFailure> {
            callbackUrlOrThrow(null, sessionError(ASWebAuthenticationSessionErrorCodePresentationContextInvalid))
        }
        assertEquals(
            "ASWebAuthenticationSession failed: $ASWebAuthenticationSessionErrorDomain 3",
            failure.message
        )
    }

    @Test
    fun `ending with neither a redirect nor an error is a failure`() {
        assertFailsWith<OpenIdConnectException.AuthenticationFailure> { callbackUrlOrThrow(null, null) }
    }

    private fun sessionError(code: Long) =
        NSError(domain = ASWebAuthenticationSessionErrorDomain!!, code = code, userInfo = null)
}
