package pl.mobilemanagement.izarzadca.tabs

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import io.intercom.android.sdk.Intercom
import io.intercom.android.sdk.IntercomError
import io.intercom.android.sdk.IntercomStatusCallback
import io.intercom.android.sdk.UserAttributes
import io.intercom.android.sdk.identity.Registration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import pl.mobilemanagement.izarzadca.common.user.token.AccountTypeDataSource
import pl.mobilemanagement.izarzadca.receptionist.ReceptionistApi
import pl.mobilemanagement.izarzadca.tabs.profile.community.model.RequestDepositRequest
import pl.mobilemanagement.izarzadca.tabs.profile.community.tabs.home.HomeApi
import pl.mobilemanagement.izarzadca.tabs.profile.community.tabs.home.models.Apartment
import pl.mobilemanagement.izarzadca.tabs.profile.community.tabs.home.models.ApartmentData
import retrofit2.HttpException
import javax.inject.Inject
import kotlin.coroutines.resumeWithException

class MainActivityViewModel @Inject constructor(
    private val homeApi: HomeApi,
    private val accountTypeDataSource: AccountTypeDataSource
): ViewModel() {

    enum class UserType {
        APP_USER, APP_USER_WITH_PROPERTY,
        SERVICE_PROVIDER, SERVICE_PROVIDER_WITH_PROPERTY
    }

    private val _apartments = MutableLiveData<List<Apartment>>()
    val apartments: LiveData<List<Apartment>> = _apartments

    private val _apartmentData = MutableLiveData<ApartmentData?>()
    val apartmentData: LiveData<ApartmentData?> = _apartmentData

    val displayPayments = apartmentData.map {
        it?.payments.orEmpty().take(3)
    }

    private val _selectedApartment = MutableLiveData<Apartment>()
    val selectedApartment: LiveData<Apartment> = _selectedApartment

    private val _userType = MutableLiveData<UserType>()
    val userType: LiveData<UserType> = _userType

    private val _loading = MutableLiveData<Boolean>()
    val loading: LiveData<Boolean> = _loading

    private val _isProfessional = MutableLiveData<Boolean>()
    val isProfessional: LiveData<Boolean> = _isProfessional

    // AI Receptionist tab: only when the user's country has
    // new_aireceptionist = Yes in Dynamics (all countries, no exceptions).
    private val _aiReceptionist = MutableLiveData<Boolean>(false)
    val aiReceptionist: LiveData<Boolean> = _aiReceptionist
    private val _aiReceptionistLoaded = MutableLiveData<Boolean>(false)
    val aiReceptionistLoaded: LiveData<Boolean> = _aiReceptionistLoaded

    // Provision only after the authenticated profile confirms both provider status
    // and country eligibility. The server endpoint is idempotent and reuses an
    // existing tenant; no subscription or phone-number purchase is initiated here.
    private var providerEligibleForReceptionist = false
    private var receptionistProvisioningStarted = false
    private var receptionistAuthenticatedSession: ReceptionistApi.AuthenticatedSession? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _loading.postValue(true)
                val apartmentList = homeApi.getApartmentList()
                _apartments.postValue(apartmentList)

                if(apartmentList.isNotEmpty()) {
                    _selectedApartment.postValue(apartmentList[0])
                }

                val userType = if(accountTypeDataSource.accountType.isProvider)
                    if(apartmentList.isEmpty()) UserType.SERVICE_PROVIDER
                    else UserType.SERVICE_PROVIDER_WITH_PROPERTY
                else
                    if(apartmentList.isEmpty()) UserType.APP_USER
                    else UserType.APP_USER_WITH_PROPERTY

                _userType.postValue(userType)

                // Load the first apartment's data right away: only
                // posting it as selected left apartmentData empty
                // until the user re-selected an apartment, so Home
                // showed no balance/payments on first open. Skip the
                // result if the user already picked another apartment.
                if(apartmentList.isNotEmpty()) {
                    val firstApartment = apartmentList[0]
                    val apartmentData = homeApi.getHomeScreenData(firstApartment.id)
                    val selectedId = _selectedApartment.value?.id
                    if(selectedId == null || selectedId == firstApartment.id) {
                        _apartmentData.postValue(apartmentData)
                    }
                }
            } catch(e: Exception) {
                e.printStackTrace()
            } finally {
                _loading.postValue(false)
            }
        }
    }

    fun setApartmentByIndex(index: Int) {
        setApartment(apartments.value!![index])
    }

    fun setApartment(apartment: Apartment) {
        _selectedApartment.value = apartment
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _loading.postValue(true)
                val apartmentData = homeApi.getHomeScreenData(apartment.id)
                _apartmentData.postValue(apartmentData)
            } catch(e: Exception) {
                e.printStackTrace()
            } finally {
                _loading.postValue(false)
            }
        }
    }

    fun loginIntercom(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            providerEligibleForReceptionist = false
            receptionistProvisioningStarted = false
            receptionistAuthenticatedSession = null
            // Clear prior-account UI eligibility before loading the new profile.
            // If the request fails or the session changes, stale provider/Receptionist
            // visibility must not leak into the newly authenticated account.
            _isProfessional.postValue(false)
            _aiReceptionist.postValue(false)
            _aiReceptionistLoaded.postValue(false)
            try {
                Intercom.client().logout()
                // Bind profile eligibility to the session that initiated this request.
                // If logout/account-switch happens while the profile is loading, discard it.
                val profileRequestSession = ReceptionistApi.captureAuthenticatedSession(appContext)
                val userData = homeApi.getUserData()
                if (profileRequestSession == null ||
                    !ReceptionistApi.isAuthenticatedSessionCurrent(appContext, profileRequestSession)) {
                    _isProfessional.postValue(false)
                    _aiReceptionist.postValue(false)
                    _aiReceptionistLoaded.postValue(true)
                    return@launch
                }
                _isProfessional.postValue(userData.isProfessional)
                _aiReceptionist.postValue(userData.aiReceptionist)
                providerEligibleForReceptionist = userData.isProfessional && userData.aiReceptionist
                receptionistAuthenticatedSession = if (providerEligibleForReceptionist) {
                    profileRequestSession
                } else null
                _aiReceptionistLoaded.postValue(true)
                val registration = Registration.create().withUserId(userData.userId).withUserAttributes(
                        UserAttributes.Builder()
                                .withEmail(userData.email)
                                .withPhone(userData.phone)
                                .build()
                )
                loginInIntercom(registration)
            } catch (e: Exception) {
                // Failed lookup still completes; keep the feature unavailable and use safe fallback routing.
                _aiReceptionistLoaded.postValue(true)
            }
        }
    }

    /** Start the existing idempotent tenant provision/recovery flow after eligible login. */
    fun provisionReceptionistAfterLogin(context: Context) {
        val authenticatedSession = receptionistAuthenticatedSession ?: return
        if (!providerEligibleForReceptionist || receptionistProvisioningStarted) return
        receptionistProvisioningStarted = true
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ReceptionistApi.provisionTenantIfNeeded(
                    appContext,
                    expectedAuthenticatedSession = authenticatedSession
                )
            } catch (e: Exception) {
                // Do not block sign-in or surface a provisioning error as a login failure.
                // Opening the Receptionist tab/settings can retry through the same API.
                android.util.Log.w("MainActivityViewModel", "Automatic AI Receptionist provisioning deferred", e)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun loginInIntercom(registration: Registration) = suspendCancellableCoroutine<Unit> { continuation ->
        Intercom.client().loginIdentifiedUser(registration, object : IntercomStatusCallback {
            override fun onSuccess() {
                continuation.resume(Unit, null)
            }

            override fun onFailure(intercomError: IntercomError) {
                continuation.resumeWithException(Exception(intercomError.errorMessage))
            }
        })
    }

    fun requestDeposit(amount: String, note: String) {
        val apartmentId = selectedApartment.value?.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _loading.postValue(true)
                val requestDepositRequest = RequestDepositRequest(
                    amount = amount,
                    note = note,
                    apartmentId = apartmentId
                )
                homeApi.requestDeposit(requestDepositRequest)
                val apartmentData = homeApi.getHomeScreenData(apartmentId)
                _apartmentData.postValue(apartmentData)
            } catch(e: HttpException) {
                e.printStackTrace()
            } finally {
                _loading.postValue(false)
            }
        }
    }

}