package com.opencodego.chat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.opencodego.chat.ui.AppViewModel
import com.opencodego.chat.ui.AppViewModelFactory
import com.opencodego.chat.ui.OpenCodeChatRoot

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels {
        AppViewModelFactory((application as OpenCodeChatApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            OpenCodeChatRoot(vm = viewModel, window = window)
        }
    }
}
