package com.example.panelceviri.ui.reader

import android.content.pm.ActivityInfo
import com.example.panelceviri.domain.reader.ReaderScreenOrientation

/**
 * Anlamsal yön tercihini Android `ActivityInfo` sabitine çevirir.
 * Kilitli yönler sensörsüzdür; PORTRAIT/LANDSCAPE sensörlü eksen içi dönüşe izin verir.
 */
fun ReaderScreenOrientation.toActivityInfo(): Int = when (this) {
    ReaderScreenOrientation.DEFAULT -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    ReaderScreenOrientation.FREE -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    ReaderScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    ReaderScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    ReaderScreenOrientation.LOCKED_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    ReaderScreenOrientation.LOCKED_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    ReaderScreenOrientation.REVERSE_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
}
