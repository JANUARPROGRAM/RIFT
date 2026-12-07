package com.rift.core

import android.content.Context
import com.rift.storage.DataStoreProfileRepository
import com.rift.storage.KeystoreSecretCipher
import com.rift.storage.ProfileRepository
import com.rift.storage.profileDataStore

/**
 * Wadah dependensi manual (tanpa framework DI).
 *
 * Alasan teknis: proyek satu modul, anotasi prosesor (Hilt/KSP) menambah beban
 * build yang berat di Termux ARM64 tanpa manfaat sepadan. Dependensi baru
 * ditambahkan di sini hanya ketika fase terkait benar-benar mengimplementasikannya.
 */
class AppContainer(val appContext: Context) {
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider

    val profileRepository: ProfileRepository by lazy {
        DataStoreProfileRepository(appContext.profileDataStore, KeystoreSecretCipher(), dispatchers)
    }
}
