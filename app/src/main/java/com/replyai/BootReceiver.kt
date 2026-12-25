package com.replyai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.replyai.domain.repository.SettingsRepository
import com.replyai.service.AgentService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Tras reiniciar el teléfono, vuelve a levantar el agente si el onboarding ya se completó. */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var settings: SettingsRepository

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (settings.onboardingDone.first()) AgentService.start(context)
            } finally {
                pending.finish()
            }
        }
    }
}
