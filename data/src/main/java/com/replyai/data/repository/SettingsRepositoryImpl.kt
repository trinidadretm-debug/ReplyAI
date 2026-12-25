package com.replyai.data.repository

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.replyai.data.db.ProviderEntity
import com.replyai.data.db.ReplyDatabase
import com.replyai.domain.model.AgentRules
import com.replyai.domain.model.AgentSettings
import com.replyai.domain.model.ModelRef
import com.replyai.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsStore by preferencesDataStore(name = "replyai_settings")

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: ReplyDatabase
) : SettingsRepository {

    private object Keys {
        val AGENT = stringPreferencesKey("agent_settings")
        val RULES = stringPreferencesKey("agent_rules")
        val THEME = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val ONBOARDING = booleanPreferencesKey("onboarding_done")
        val PRIMARY = stringPreferencesKey("primary_model")
        val FALLBACK = stringPreferencesKey("fallback_model")
        val AGENT_ON_MIGRATED = booleanPreferencesKey("agent_default_on_migrated")
    }

    init {
        // El agente ahora viene activo por defecto: se enciende una sola vez en instalaciones que lo guardaron apagado.
        // Después se respeta lo que elija el usuario con el interruptor.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            context.settingsStore.edit {
                if (it[Keys.AGENT_ON_MIGRATED] != true) {
                    it[Keys.AGENT] = AppJson.encodeToString(it.decode(Keys.AGENT, AgentSettings()).copy(enabled = true))
                    it[Keys.AGENT_ON_MIGRATED] = true
                }
            }
        }
    }

    private val data = context.settingsStore.data

    private inline fun <reified T> Preferences.decode(key: Preferences.Key<String>, default: T): T =
        this[key]?.let { runCatching { AppJson.decodeFromString<T>(it) }.getOrNull() } ?: default

    override val agentSettings: Flow<AgentSettings> = data.map { it.decode(Keys.AGENT, AgentSettings()) }.distinctUntilChanged()
    override val rules: Flow<AgentRules> = data.map { it.decode(Keys.RULES, AgentRules()) }.distinctUntilChanged()
    override val themeMode: Flow<String> = data.map { it[Keys.THEME] ?: "system" }.distinctUntilChanged()
    override val language: Flow<String> = data.map { it[Keys.LANGUAGE] ?: "auto" }.distinctUntilChanged()
    override val onboardingDone: Flow<Boolean> = data.map { it[Keys.ONBOARDING] ?: false }.distinctUntilChanged()
    override val primaryModel: Flow<ModelRef?> = data.map { it.decode<ModelRef?>(Keys.PRIMARY, null) }.distinctUntilChanged()
    override val fallbackModel: Flow<ModelRef?> = data.map { it.decode<ModelRef?>(Keys.FALLBACK, null) }.distinctUntilChanged()

    override suspend fun updateAgent(transform: (AgentSettings) -> AgentSettings) {
        context.settingsStore.edit { it[Keys.AGENT] = AppJson.encodeToString(transform(it.decode(Keys.AGENT, AgentSettings()))) }
    }

    override suspend fun updateRules(transform: (AgentRules) -> AgentRules) {
        context.settingsStore.edit { it[Keys.RULES] = AppJson.encodeToString(transform(it.decode(Keys.RULES, AgentRules()))) }
    }

    override suspend fun setThemeMode(mode: String) {
        context.settingsStore.edit { it[Keys.THEME] = mode }
    }

    override suspend fun setLanguage(language: String) {
        context.settingsStore.edit { it[Keys.LANGUAGE] = language }
    }

    override suspend fun setOnboardingDone(done: Boolean) {
        context.settingsStore.edit { it[Keys.ONBOARDING] = done }
    }

    override suspend fun setPrimaryModel(ref: ModelRef?) {
        context.settingsStore.edit { if (ref == null) it.remove(Keys.PRIMARY) else it[Keys.PRIMARY] = AppJson.encodeToString(ref) }
    }

    override suspend fun setFallbackModel(ref: ModelRef?) {
        context.settingsStore.edit { if (ref == null) it.remove(Keys.FALLBACK) else it[Keys.FALLBACK] = AppJson.encodeToString(ref) }
    }

    @Serializable
    private data class CustomProviderBackup(val id: String, val name: String, val baseUrl: String)

    @Serializable
    private data class Backup(
        val version: Int = 1,
        val agent: AgentSettings,
        val rules: AgentRules,
        val theme: String,
        val language: String,
        val primary: ModelRef? = null,
        val fallback: ModelRef? = null,
        val customProviders: List<CustomProviderBackup> = emptyList()
    )

    /** Exporta la configuración (sin API keys ni mensajes) como JSON. */
    override suspend fun exportJson(): String {
        var backup: Backup? = null
        context.settingsStore.edit { prefs ->
            backup = Backup(
                agent = prefs.decode(Keys.AGENT, AgentSettings()),
                rules = prefs.decode(Keys.RULES, AgentRules()),
                theme = prefs[Keys.THEME] ?: "system",
                language = prefs[Keys.LANGUAGE] ?: "auto",
                primary = prefs.decode<ModelRef?>(Keys.PRIMARY, null),
                fallback = prefs.decode<ModelRef?>(Keys.FALLBACK, null)
            )
        }
        val customs = db.providerDao().all().filter { it.kind == "CUSTOM" }
            .map { CustomProviderBackup(it.id, it.name, it.baseUrl) }
        return AppJson.encodeToString(backup!!.copy(customProviders = customs))
    }

    override suspend fun importJson(json: String) {
        val backup = AppJson.decodeFromString<Backup>(json)
        context.settingsStore.edit { prefs ->
            prefs[Keys.AGENT] = AppJson.encodeToString(backup.agent.copy(enabled = false))
            prefs[Keys.RULES] = AppJson.encodeToString(backup.rules)
            prefs[Keys.THEME] = backup.theme
            prefs[Keys.LANGUAGE] = backup.language
            backup.primary?.let { prefs[Keys.PRIMARY] = AppJson.encodeToString(it) }
            backup.fallback?.let { prefs[Keys.FALLBACK] = AppJson.encodeToString(it) }
        }
        backup.customProviders.forEach {
            db.providerDao().upsert(ProviderEntity(id = it.id, kind = "CUSTOM", name = it.name, baseUrl = it.baseUrl, sortOrder = 10))
        }
    }

    override suspend fun clearAll() {
        context.settingsStore.edit { it.clear() }
    }
}
