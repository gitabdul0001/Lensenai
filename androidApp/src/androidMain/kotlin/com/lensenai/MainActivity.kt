package com.lensenai

import AndroidPhotoPicker
import AndroidStorage
import MainView
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AndroidStorage.dir = filesDir.absolutePath
        AndroidStorage.appContext = applicationContext
        val picker = AndroidPhotoPicker(this)
        setContent {
            MainView(picker)
        }
    }
}
