package com.example.monthlyexpense.analysis

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Opt-in synthetic OCR smoke check; does not read screenshots, credentials or the ledger. */
internal object CloudPermissionOcrDeviceTest {
    fun verify(context: Context): JSONObject {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SERVICES)
        check(info.services.orEmpty().none { it.name == "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery" })
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC == 0)
        val bitmap = Bitmap.createBitmap(1200, 300, Bitmap.Config.ARGB_8888)
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 90f }
            canvas.drawText("TOTAL 123.45", 60f, 170f, paint)
            val text = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 60, TimeUnit.SECONDS).text
            check(text.replace(" ", "").contains("123.45"))
            return JSONObject().put("bundledChineseRecognizer", "passed").put("telemetryBackendAbsent", true)
        } finally { recognizer.close(); bitmap.recycle() }
    }
}
