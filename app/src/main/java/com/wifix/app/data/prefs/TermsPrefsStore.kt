package com.wifix.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.wifix.app.core.security.AppMetadata
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.termsDataStore by preferencesDataStore(name = "wifix_terms_prefs")

class TermsPrefsStore(private val context: Context) {

    private val keyAcceptedVersion = intPreferencesKey("accepted_terms_version")

    val isAcceptedFlow: Flow<Boolean> = context.termsDataStore.data.map { prefs ->
        (prefs[keyAcceptedVersion] ?: 0) >= AppMetadata.TERMS_VERSION
    }

    suspend fun acceptCurrentTerms() {
        context.termsDataStore.edit { prefs ->
            prefs[keyAcceptedVersion] = AppMetadata.TERMS_VERSION
        }
    }
}
