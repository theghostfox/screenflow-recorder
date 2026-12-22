package com.screenflow.recorder.util

import android.os.Environment
import android.os.StatFs

object StorageSpace {
    /** Reserve, damit das Video am Ende noch abgeschlossen werden kann; ohne Index am Dateiende ist es unlesbar. */
    const val STOP_BELOW_BYTES = 200L * 1024 * 1024
    const val MIN_BYTES_TO_START = 400L * 1024 * 1024

    /** Freier Speicher dort, wo Movies/ScreenFlow liegt; null, wenn er nicht ermittelbar ist. */
    fun freeBytes(): Long? = runCatching {
        StatFs(Environment.getExternalStorageDirectory().path).availableBytes
    }.getOrNull()
}
