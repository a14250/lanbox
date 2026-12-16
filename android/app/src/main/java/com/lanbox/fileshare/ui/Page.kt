package com.lanbox.fileshare.ui

import com.lanbox.fileshare.data.ServerConfig

sealed interface Page {
    data object Home : Page
    data class Browse(val config: ServerConfig) : Page
    data object Transfers : Page
}
