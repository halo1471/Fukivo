package com.example.panelceviri.extension

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Paket ekleme/kaldirma olaylarini surec icindeki dinleyicilere iletir. */
object ExtensionRefreshBus {

    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events = _events.asSharedFlow()

    fun notifyChanged() {
        _events.tryEmit(Unit)
    }
}
