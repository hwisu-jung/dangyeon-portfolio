package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
object SplashRoute

@Serializable
object LoginRoute

@Serializable
object SignUpRoute

@Serializable
object OnboardingRoute

@Serializable
object HomeRoute

@Serializable
object MedicationListRoute

@Serializable
data class MedicationAddEditRoute(val medicationId: Long = -1L)

@Serializable
object GlucoseListRoute

@Serializable
data class GlucoseAddEditRoute(val recordId: Long = -1L)

@Serializable
object LifestyleListRoute

@Serializable
data class LifestyleAddEditRoute(val recordId: Long = -1L, val focusTab: String? = null)

@Serializable
object RecordTabRoute

@Serializable
object ReportRoute

@Serializable
object ReportArchiveRoute

@Serializable
object SurveyChecklistRoute

@Serializable
object SurveyFormRoute

@Serializable
object SurveyResultRoute

@Serializable
object MoreTabRoute

@Serializable
object SettingsRoute

@Serializable
object CustomerSupportRoute

@Serializable
object ProfileRoute

@Serializable
object CalendarRoute
