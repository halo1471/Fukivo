package com.example.panelceviri.ui.reader

/**
 * Activity düzeyi ses tuşu köprüsü.
 *
 * `MainActivity.onKeyDown/onKeyUp`, ses tuşlarında bu köprüyü sorgular.
 * Handler yalnızca Okuyucu ekranda kayıtlıyken bulunur ve dispose'da kesin
 * olarak kaldırılır; aksi hâlde sistem ses davranışı aynen çalışır.
 *
 * Dönüş değeri true ise tuş tüketilir (ACTION_DOWN ve ACTION_UP birlikte).
 */
object ReaderVolumeKeyBridge {

    @Volatile
    private var handler: ((isVolumeUp: Boolean, actionDown: Boolean, repeatCount: Int) -> Boolean)? = null

    @Synchronized
    fun register(handler: (isVolumeUp: Boolean, actionDown: Boolean, repeatCount: Int) -> Boolean) {
        this.handler = handler
    }

    @Synchronized
    fun unregister(handler: (isVolumeUp: Boolean, actionDown: Boolean, repeatCount: Int) -> Boolean) {
        if (this.handler === handler) {
            this.handler = null
        }
    }

    @Synchronized
    fun dispatch(isVolumeUp: Boolean, actionDown: Boolean, repeatCount: Int): Boolean =
        handler?.invoke(isVolumeUp, actionDown, repeatCount) ?: false

    /** Test ve güvenlik için kayıtlı handler var mı? */
    @Synchronized
    fun hasHandler(): Boolean = handler != null
}
