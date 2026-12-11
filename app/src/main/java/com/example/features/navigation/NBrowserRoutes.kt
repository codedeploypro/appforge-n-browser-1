package com.example.features.navigation

import kotlinx.serialization.Serializable

sealed interface NBrowserRoute {
    @Serializable data object Home : NBrowserRoute
    @Serializable data object Browser : NBrowserRoute
    @Serializable data object Tabs : NBrowserRoute
    @Serializable data object Extensions : NBrowserRoute
    @Serializable data object Downloads : NBrowserRoute
    @Serializable data object Bookmarks : NBrowserRoute
    @Serializable data object History : NBrowserRoute
    @Serializable data object Privacy : NBrowserRoute
    @Serializable data object Passwords : NBrowserRoute
    @Serializable data object Settings : NBrowserRoute
    @Serializable data object AiAssistant : NBrowserRoute
    @Serializable data object QrScanner : NBrowserRoute
}
