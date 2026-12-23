package pl.mobilemanagement.izarzadca.start_screen.login_or_register

import pl.mobilemanagement.izarzadca.common.model.api.LoginResponse
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST

interface SocialApiService {
    @Headers("Content-Type: application/json")
    @POST("Account/GoogleLogin")
    suspend fun signInWithGoogle(@Body socialSignInRequest: String): LoginResponse
}
