package com.example

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.example.data.local.AppDatabase
import com.example.data.clinical.ClinicalGroundingFacade
import com.example.data.clinical.DefaultClinicalGroundingFacade
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.repository.*
import com.example.data.sync.FirestoreManager
import com.example.data.auth.AuthManager
import com.example.data.health.DefaultSamsungHealthRepository
import com.example.data.health.SamsungHealthRepository



interface AppContainer {
    val glucoseBackup: com.example.data.sync.GlucoseBackupManager
    val reportManager: com.example.data.ai.BackendReportSession
    val ownerUid: String?
    val profilePreferences: android.content.SharedPreferences
    val clinicalGroundingFacade: ClinicalGroundingFacade
    val medicationRepository: MedicationRepository
    val glucoseRepository: GlucoseRepository
    val lifestyleRepository: LifestyleRepository
    val samsungHealthRepository: SamsungHealthRepository
    val reportRepository: ReportRepository
    val firestoreManager: FirestoreManager
    val authManager: AuthManager
    val dataStore: DataStore<Preferences>
    suspend fun syncAllFromFirebase()
}

class DefaultAppContainer(
    private val application: Application,
    override val ownerUid: String? = null,
    private val sharedAuthManager: AuthManager? = null
) : AppContainer {
    override val glucoseBackup by lazy {
        com.example.data.sync.GlucoseBackupManager(application, ownerUid,
            { com.example.data.auth.AccountStorage.ownsSession(ownerUid, authManager.currentUser.value?.uid) }, database)
    }
    override val reportManager by lazy { com.example.data.ai.BackendReportSession() }
    private val database: AppDatabase by lazy { AppDatabase.getDatabase(application, ownerUid) }
    override val profilePreferences = com.example.data.auth.AccountStorage.profile(application, ownerUid)

    private val clinicalReferenceCatalog by lazy {
        ReferenceCatalogLoader(application).load()
    }

    override val clinicalGroundingFacade: ClinicalGroundingFacade by lazy {
        DefaultClinicalGroundingFacade(clinicalReferenceCatalog)
    }

    override val authManager: AuthManager by lazy {
        sharedAuthManager ?: AuthManager(application)
    }

    override val firestoreManager: FirestoreManager by lazy {
        FirestoreManager(authManager, ownerUid)
    }

    override val medicationRepository: MedicationRepository by lazy {
        MedicationRepositoryImpl(database.medicationDao(), database.medicationLogDao(), firestoreManager)
    }
    
    override val glucoseRepository: GlucoseRepository by lazy {
        GlucoseRepositoryImpl(database.glucoseDao(), firestoreManager) {
            com.example.worker.GlucoseBackupWorker.request(application, ownerUid)
        }
    }
    
    override val lifestyleRepository: LifestyleRepository by lazy {
        LifestyleRepositoryImpl(database.lifestyleDao(), firestoreManager)
    }

    override val samsungHealthRepository: SamsungHealthRepository by lazy {
        DefaultSamsungHealthRepository(application, database.healthDailySummaryDao())
    }

    override val reportRepository: ReportRepository by lazy {
        ReportRepositoryImpl(database.reportInsightDao(), firestoreManager)
    }

    // Legacy bulk restore stays disabled. Consented glucose backup uses glucoseBackup separately.
    override suspend fun syncAllFromFirebase() = Unit

    override val dataStore: DataStore<Preferences> by lazy {
        com.example.data.auth.AccountStorage.settings(application, ownerUid)
    }
}

class YakSokApplication : Application() {
    @Volatile
    var customSplashCompletedForProcess: Boolean = false

    val authManager: AuthManager by lazy { AuthManager(this) }
    private val containers = mutableMapOf<String, AppContainer>()
    val container: AppContainer
        @Synchronized get() {
            val uid = authManager.currentUser.value?.uid
            return containers.getOrPut(com.example.data.auth.AccountStorage.key(uid)) {
                DefaultAppContainer(this, uid, authManager)
            }
        }

    override fun onCreate() {
        super.onCreate()
        
        // 크래시 로그 캡처
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, exception ->
            try {
                val prefs = getSharedPreferences("crash_logs", Context.MODE_PRIVATE)
                val sw = java.io.StringWriter()
                exception.printStackTrace(java.io.PrintWriter(sw))
                val log = "Time: ${java.util.Date()}\nThread: ${thread.name}\nException: ${exception.message}\nStackTrace:\n$sw\n\n"
                
                val existingLogs = prefs.getString("logs", "") ?: ""
                val newLogs = (log + existingLogs).take(10000) // 최대 길이 제한
                
                prefs.edit().putString("logs", newLogs).commit()
            } catch (e: Exception) {
                // 무시
            }
            defaultHandler?.uncaughtException(thread, exception)
        }

        com.example.util.MemoryManager.init(this)
    }
}
