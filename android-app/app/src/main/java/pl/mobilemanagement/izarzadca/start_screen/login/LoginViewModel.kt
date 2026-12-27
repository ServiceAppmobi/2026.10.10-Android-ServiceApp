package pl.mobilemanagement.izarzadca.start_screen.login

import android.app.Application
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import pl.mobilemanagement.izarzadca.App
import pl.mobilemanagement.izarzadca.BuildConfig
import pl.mobilemanagement.izarzadca.R
import pl.mobilemanagement.izarzadca.common.di.api.UserLoginRequest
import pl.mobilemanagement.izarzadca.common.model.api.LoginResponse
import pl.mobilemanagement.izarzadca.common.model.api.SocialErrorResponse
import pl.mobilemanagement.izarzadca.common.model.api.SocialSignInRequest
import pl.mobilemanagement.izarzadca.common.notification.api.NotificationRegisterService
import pl.mobilemanagement.izarzadca.common.user.token.AccountTypeDataSource
import pl.mobilemanagement.izarzadca.common.user.token.TokenDataSource
import pl.mobilemanagement.izarzadca.start_screen.login.di.LoginServiceApi
import pl.mobilemanagement.izarzadca.start_screen.login_or_register.SocialApiService
import pl.mobilemanagement.izarzadca.start_screen.login_or_register.SocialData
import pl.mobilemanagement.izarzadca.tools.SingleLiveData
import pl.mobilemanagement.izarzadca.tools.rx.Rx
import retrofit2.HttpException
import rx.functions.Action1
import javax.inject.Inject

class LoginViewModel @Inject constructor(
    private val app: Application,
    private val tokenDataSource: TokenDataSource,
    private val accountTypeDataSource: AccountTypeDataSource
) : ViewModel() {

    private lateinit var socialApiService: SocialApiService
    private lateinit var loginServiceApi: LoginServiceApi
    private lateinit var notificationRegisterService: NotificationRegisterService

    enum class UserState {
        USER_EXIST,
        NEW_USER,
        LOGIN_SUCCESS;

        open var isProvider = false
    }

    var socialData = SocialData()

    private val _isUserExist = SingleLiveData<UserState>()
    val isUserExist: LiveData<UserState> = _isUserExist

    private val _error = SingleLiveData<String>()
    val error: LiveData<String> = _error

    private val _errorDialog = SingleLiveData<Throwable>()
    val errorDialog: LiveData<Throwable> = _errorDialog

    private val _loading = MutableLiveData<Boolean>()
    val loading: LiveData<Boolean> = _loading

    init {
        provideService()
    }

    fun setGoogleAccount(account: GoogleSignInAccount) {
        val socialSignInRequest = SocialSignInRequest(userToken = account.idToken.orEmpty())
        socialData.email = account.email
        socialData.firstName = account.givenName
        socialData.lastName = account.familyName
        sendGoogleSignInRequest(socialSignInRequest)
    }

    private fun sendGoogleSignInRequest(socialSignInRequest: SocialSignInRequest) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _loading.postValue(true)
                val loginResponse = socialApiService.signInWithGoogle(socialSignInRequest.userToken)
                if (loginResponse.accountType == null) {
                    _error.postValue(app.getString(R.string.unsupported_user))
                    return@launch
                }
                accountTypeDataSource.setVersionCode(BuildConfig.VERSION_CODE)
                tokenDataSource.saveTokenInfo(loginResponse.accessToken)
                accountTypeDataSource.saveAccountType(loginResponse.accountType)
                _isUserExist.postValue(UserState.USER_EXIST)
            } catch (e: HttpException) {
                val errorBody = e.response()?.errorBody()?.string()
                val socialError = errorBody?.let {
                    runCatching { Gson().fromJson(it, SocialErrorResponse::class.java) }.getOrNull()
                }
                if (socialError?.code == "500" || e.code() == 500) {
                    _isUserExist.postValue(UserState.NEW_USER)
                } else {
                    _error.postValue(socialError?.message ?: app.getString(R.string.unknown_error))
                }
            } catch (e: Exception) {
                _error.postValue(e.localizedMessage ?: app.getString(R.string.unknown_error))
            } finally {
                _loading.postValue(false)
            }
        }
    }

    fun setCountry(countryId: String) {
        accountTypeDataSource.setCountry(countryId)
        provideService()
    }

    fun hasCountry() = accountTypeDataSource.hasCountry()

    private fun provideService() {
        socialApiService = App.component.provideSocialApiService()
        loginServiceApi = App.component.provideLoginServiceApi()
        notificationRegisterService = App.component.provideNotificationRegisterService()
    }

    fun login(loginOrEmail: String, password: String) {
        val userLoginRequest = UserLoginRequest(loginOrEmail, password)
        loginServiceApi.userLogin(userLoginRequest)
            .compose(Rx.applySchedulers())
            .doOnSubscribe { _loading.postValue(true) }
            .doOnUnsubscribe { _loading.postValue(false) }
            .subscribe(Action1 { loginResponse: LoginResponse ->
                if (loginResponse.accountType == null) {
                    _error.postValue(app.getString(R.string.unsupported_user))
                    return@Action1
                }
                tokenDataSource.saveTokenInfo(loginResponse.accessToken)
                accountTypeDataSource.setVersionCode(BuildConfig.VERSION_CODE)
                accountTypeDataSource.saveAccountType(loginResponse.accountType)
                notificationRegisterService.registerAfterExplicitLogin(loginResponse.accessToken, null)
                notificationRegisterService.registerAfterExplicitLogin(loginResponse.accessToken, null)

                _isUserExist.postValue(UserState.LOGIN_SUCCESS.apply { isProvider = loginResponse.accountType.isProvider })
            }) {
                _errorDialog.postValue(it)
            }
    }
}
