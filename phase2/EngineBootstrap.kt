package com.srcreation.appcloner.engine

import android.content.Context
import android.util.Log
import com.lody.virtual.client.core.VirtualCore
import com.lody.virtual.client.stub.VASettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object EngineBootstrap {
    private val mutable = MutableStateFlow<EngineState>(EngineState.Starting)
    val state = mutable.asStateFlow()
    @Volatile private var attached = false

    fun attach(base: Context) {
        try {
            VASettings.ENABLE_IO_REDIRECT = true
            VASettings.ENABLE_INNER_SHORTCUT = false
            VirtualCore.get().startup(base)
            attached = true
            mutable.value = EngineState.Starting
        } catch (error: Throwable) {
            Log.e("SRAppCloner", "VirtualApp startup failed", error)
            mutable.value = EngineState.Failed(error.message ?: error.javaClass.simpleName)
        }
    }

    fun initialize() {
        if (!attached) return
        try {
            VirtualCore.get().initialize(object : VirtualCore.VirtualInitializer() {})
            mutable.value = EngineState.Initialized
        } catch (error: Throwable) {
            Log.e("SRAppCloner", "VirtualApp initialization failed", error)
            mutable.value = EngineState.Failed(error.message ?: error.javaClass.simpleName)
        }
    }
}
