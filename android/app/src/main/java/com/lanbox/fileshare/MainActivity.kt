package com.lanbox.fileshare

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lanbox.fileshare.ui.AppTheme
import com.lanbox.fileshare.ui.BrowseScreen
import com.lanbox.fileshare.ui.HomeScreen
import com.lanbox.fileshare.ui.Page
import com.lanbox.fileshare.ui.TransferScreen

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = (application as App).store
        setContent {
            AppTheme {
                var page by remember { mutableStateOf<Page>(Page.Home) }

                BackHandler(enabled = page != Page.Home) { page = Page.Home }

                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.fillMaxSize().widthIn(max = 640.dp)) {
                        AnimatedContent(
                            targetState = page,
                            transitionSpec = {
                                val forward = targetState != Page.Home
                                if (forward) {
                                    (slideInHorizontally(tween(300)) { it / 6 } + fadeIn(tween(220)))
                                        .togetherWith(slideOutHorizontally(tween(300)) { -it / 10 } + fadeOut(tween(180)))
                                } else {
                                    (slideInHorizontally(tween(300)) { -it / 6 } + fadeIn(tween(220)))
                                        .togetherWith(slideOutHorizontally(tween(300)) { it / 10 } + fadeOut(tween(180)))
                                }
                            },
                            label = "page"
                        ) { current ->
                            when (current) {
                                Page.Home -> HomeScreen(store) { page = it }
                                is Page.Browse -> BrowseScreen(
                                    config = current.config,
                                    onBack = { page = Page.Home },
                                    onOpenTransfers = { page = Page.Transfers }
                                )
                                Page.Transfers -> TransferScreen(onBack = { page = Page.Home })
                            }
                        }
                    }
                }
            }
        }
    }
}
