package com.calendaralarm.di

import android.app.Application
import android.content.Context
import androidx.work.WorkerParameters
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class KoinModulesTest {

    @Test
    fun verifyAppKoinModules() {
        appModule.verify(
            extraTypes = listOf(
                Context::class,
                Application::class,
                WorkerParameters::class,
            ),
        )
    }
}
