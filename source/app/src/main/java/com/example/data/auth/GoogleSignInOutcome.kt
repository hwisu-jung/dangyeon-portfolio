package com.example.data.auth

import android.content.Intent
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes

internal sealed interface GoogleSignInOutcome {
    // Do not generate a data-class toString containing the ID token.
    class Authenticated(val idToken: String) : GoogleSignInOutcome
    data class Failed(val message: String, val googleStatusCode: Int? = null) : GoogleSignInOutcome
}

internal fun decodeGoogleSignInOutcome(resultCode: Int, data: Intent?): GoogleSignInOutcome {
    if (data == null) {
        return GoogleSignInOutcome.Failed(
            "로그인 결과를 받지 못했습니다. 다시 시도해 주세요. (화면 반환값: $resultCode)"
        )
    }

    // A cancelled activity can still carry the actual Google error, such as 10.
    // Read the SDK result instead of replacing that error with RESULT_CANCELED (0).
    return try {
        val account = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
        val idToken = account?.idToken
        if (idToken.isNullOrBlank()) {
            GoogleSignInOutcome.Failed("ID Token을 받아오지 못했습니다. 다시 로그인해 주세요.")
        } else {
            GoogleSignInOutcome.Authenticated(idToken)
        }
    } catch (error: ApiException) {
        val code = error.statusCode
        val message = when (code) {
            CommonStatusCodes.DEVELOPER_ERROR ->
                "Google 로그인 설정에 문제가 있습니다. 운영팀에 문의해 주세요. (Google 오류: $code)"
            GoogleSignInStatusCodes.SIGN_IN_CANCELLED, CommonStatusCodes.CANCELED ->
                "로그인을 취소했습니다. (Google 오류: $code)"
            CommonStatusCodes.NETWORK_ERROR ->
                "네트워크 연결을 확인한 뒤 다시 시도해 주세요. (Google 오류: $code)"
            else -> "Google 로그인에 실패했습니다. 다시 시도해 주세요. (Google 오류: $code)"
        }
        GoogleSignInOutcome.Failed(message, code)
    }
}
