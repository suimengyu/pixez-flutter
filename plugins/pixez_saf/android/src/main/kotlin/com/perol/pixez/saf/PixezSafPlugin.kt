package com.perol.pixez.saf

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel
import java.io.File

class PixezSafPlugin : FlutterPlugin, ActivityAware {
    private companion object {
        // 直寫固定目錄用的額外通道，避開 SAF 選擇器
        const val EXTRA_CHANNEL = "com.perol.pixez/saf_extra"
    }

    private lateinit var messenger: BinaryMessenger
    private var activityBinding: ActivityPluginBinding? = null
    private var handler: Safer? = null
    private var extraChannel: MethodChannel? = null

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        messenger = binding.binaryMessenger
        val appContext = binding.applicationContext
        extraChannel = MethodChannel(messenger, EXTRA_CHANNEL).apply {
            setMethodCallHandler { call, result ->
                when (call.method) {
                    "saveToDocuments" -> {
                        try {
                            val path = saveToDocuments(
                                appContext,
                                call.argument<String>("dir") ?: "PixEz",
                                call.argument<String>("name") ?: "novel.txt",
                                call.argument<String>("mime") ?: "text/plain",
                                call.argument<ByteArray>("data") ?: ByteArray(0),
                            )
                            result.success(path)
                        } catch (e: Exception) {
                            result.error("SAVE_FAILED", e.message ?: e.toString(), null)
                        }
                    }

                    else -> result.notImplemented()
                }
            }
        }
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        extraChannel?.setMethodCallHandler(null)
        extraChannel = null
        onDetachedFromActivity()
    }

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        val api = Safer(binding.activity)
        activityBinding = binding
        binding.addActivityResultListener(api)
        handler = api
        SafApi.setUp(messenger, api)
    }

    override fun onDetachedFromActivity() {
        handler?.let { activityBinding?.removeActivityResultListener(it) }
        activityBinding = null
        handler?.cancelSelection()
        handler = null
        SafApi.setUp(messenger, null)
    }

    override fun onDetachedFromActivityForConfigChanges() = onDetachedFromActivity()

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) =
        onAttachedToActivity(binding)

    /**
     * 把位元組直接寫到「文件」(Documents) 目錄下固定的子資料夾，全程不彈任何選擇器。
     * Android 10+ 走 MediaStore(Files)，不需要任何儲存權限；Android 9 及以下退回直接寫檔。
     * 回傳寫入後的檔案路徑。
     */
    @Suppress("DEPRECATION")
    private fun saveToDocuments(
        context: Context,
        dir: String,
        fileName: String,
        mime: String,
        data: ByteArray,
    ): String {
        val subDir = dir.trim().trim('/').ifEmpty { "PixEz" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveToDocumentsWithMediaStore(context, subDir, fileName, mime, data)
        }
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val folder = File(base, subDir)
        if (!folder.exists() && !folder.mkdirs()) {
            throw IllegalStateException("無法建立目錄 ${folder.absolutePath}")
        }
        val file = File(folder, fileName)
        file.writeBytes(data)
        return file.absolutePath
    }

    @SuppressLint("NewApi")
    private fun saveToDocumentsWithMediaStore(
        context: Context,
        subDir: String,
        fileName: String,
        mime: String,
        data: ByteArray,
    ): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOCUMENTS + "/" + subDir,
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            put(MediaStore.MediaColumns.SIZE, data.size)
        }
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("MediaStore 拒絕建立檔案")
        try {
            val stream = resolver.openOutputStream(uri)
                ?: throw IllegalStateException("無法開啟輸出流")
            stream.use { it.write(data) }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        val savedName = resolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: fileName
        return "/storage/emulated/0/${Environment.DIRECTORY_DOCUMENTS}/$subDir/$savedName"
    }
}
