package br.com.medidor.app.ui

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import br.com.medidor.app.data.ProBilling

/** Connects the offer layout to Google Play; every purchase rule stays in [ProBilling]. */
@Composable
internal fun ProScreen(billing: ProBilling, onBack: () -> Unit) {
    val activity = LocalContext.current as? Activity
    val state = billing.state
    ProOffer(
        owned = state.owned,
        price = state.price,
        busy = state.busy,
        pending = state.pending,
        message = state.message,
        buyEnabled = state.configured && state.canBuy && !state.busy && activity != null,
        restoreEnabled = state.configured && !state.busy,
        onBuy = { activity?.let(billing::buy) },
        onRestore = { billing.refresh(true) },
        onBack = onBack
    )
}
