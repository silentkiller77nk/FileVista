package com.filevista.app.ui.billing

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.filevista.app.BuildConfig
import com.filevista.app.data.billing.AdFrequencyController
import com.filevista.app.data.billing.AdPlacement
import com.filevista.app.data.billing.BillingEvent
import com.filevista.app.data.billing.BillingPeriod
import com.filevista.app.data.billing.CloudflarePurchaseVerifier
import com.filevista.app.data.billing.CriticalFileOperation
import com.filevista.app.data.billing.DefaultPurchaseVerifier
import com.filevista.app.data.billing.EntitlementState
import com.filevista.app.data.billing.EntitlementStore
import com.filevista.app.data.billing.PlanOffer
import com.filevista.app.data.billing.PlayBillingManager
import com.filevista.app.data.billing.SubscriptionLifecycleState
import com.filevista.app.data.billing.SubscriptionPlanIds
import com.filevista.app.data.billing.SubscriptionTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class EntitlementUiState(
    val entitlement: EntitlementState = EntitlementState(),
    val offers: List<PlanOffer> = SubscriptionPlanIds.defaultOffers(),
    val selectedPeriod: BillingPeriod = BillingPeriod.ANNUAL,
    val billingMessage: String? = null,
    val isRestoring: Boolean = false
)

class EntitlementViewModel(
    private val store: EntitlementStore,
    private val appContext: Context,
    private val adController: AdFrequencyController = AdFrequencyController()
) : ViewModel() {
    private val _state = MutableStateFlow(EntitlementUiState())
    val state: StateFlow<EntitlementUiState> = _state.asStateFlow()

    private val billingManager by lazy {
        val verifier = if (BuildConfig.ENTITLEMENT_API_BASE_URL.isNotBlank()) {
            CloudflarePurchaseVerifier(BuildConfig.ENTITLEMENT_API_BASE_URL)
        } else {
            DefaultPurchaseVerifier()
        }
        PlayBillingManager(appContext, viewModelScope, verifier = verifier)
    }

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                store.load(allowDebugOverride = BuildConfig.DEBUG)
            }
            _state.update { it.copy(entitlement = loaded) }
        }
        viewModelScope.launch {
            billingManager.offers.collect { updatedOffers ->
                _state.update { it.copy(offers = updatedOffers) }
            }
        }
        viewModelScope.launch {
            billingManager.events.collect { event ->
                when (event) {
                    is BillingEvent.VerifiedEntitlement -> {
                        withContext(Dispatchers.IO) { store.save(event.entitlement) }
                        _state.update { it.copy(entitlement = event.entitlement) }
                    }
                    is BillingEvent.Message -> {
                        _state.update { it.copy(billingMessage = event.text) }
                    }
                }
            }
        }
    }

    fun selectPeriod(period: BillingPeriod) {
        _state.update { it.copy(selectedPeriod = period) }
    }

    fun consumeBillingMessage() {
        _state.update { it.copy(billingMessage = null) }
    }

    fun refreshOffers() {
        viewModelScope.launch(Dispatchers.IO) {
            billingManager.queryOffers()
        }
    }

    fun purchasePlan(activity: Activity, offer: PlanOffer) {
        viewModelScope.launch(Dispatchers.IO) {
            billingManager.launchPurchase(activity, offer)
        }
    }

    fun restorePurchases() {
        viewModelScope.launch {
            _state.update { it.copy(isRestoring = true) }
            try {
                withContext(Dispatchers.IO) { billingManager.restorePurchases() }
            } finally {
                _state.update { it.copy(isRestoring = false) }
            }
        }
    }

    fun setDebugTierOverride(tier: SubscriptionTier) {
        if (!BuildConfig.DEBUG) return
        val nextState = if (tier == SubscriptionTier.FREE) {
            EntitlementState()
        } else {
            EntitlementState(
                tier = tier,
                billingPeriod = _state.value.selectedPeriod,
                lifecycleState = SubscriptionLifecycleState.ACTIVE,
                verifiedByServer = false,
                expiryEpochMillis = 0L,
                lastVerifiedEpochMillis = System.currentTimeMillis(),
                autoRenewing = true,
                isDebugOverride = true
            )
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.save(nextState) }
            _state.update {
                it.copy(
                    entitlement = nextState,
                    billingMessage = "QA preview switched to ${tier.displayName} (Debug only)."
                )
            }
        }
    }

    fun canShowAd(
        placement: AdPlacement,
        activeCriticalOp: CriticalFileOperation? = null
    ): Boolean = adController.canShowAd(_state.value.entitlement, placement, activeCriticalOp)

    fun recordAdImpression() {
        adController.recordImpression()
    }

    override fun onCleared() {
        super.onCleared()
        billingManager.endConnection()
    }
}

class EntitlementViewModelFactory(
    private val store: EntitlementStore,
    private val appContext: Context
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(EntitlementViewModel::class.java)) {
            return EntitlementViewModel(store, appContext.applicationContext) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
