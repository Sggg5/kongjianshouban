package com.atian.modelshelf

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal class FileImportResult(val models: List<ShelfModel>, val message: String?)

internal val systemFileResult = MutableStateFlow<FileImportResult?>(null)

class SystemFileActivity : ComponentActivity() {
    private lateinit var status: TextView
    private var opened = false
    private var reported = false

    private val documents = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode != RESULT_OK || data == null) {
            complete(emptyList(), null)
            return@registerForActivityResult
        }
        val files = buildList {
            data.data?.let(::add)
            data.clipData?.let { items ->
                for (index in 0 until items.itemCount) items.getItemAt(index).uri?.let(::add)
            }
        }.distinct().filter { it.scheme == "content" }
        if (files.isEmpty()) {
            complete(emptyList(), "系统未返回可读取的文件")
            return@registerForActivityResult
        }
        importFiles(files)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opened = savedInstanceState?.getBoolean("opened") == true
        status = TextView(this).apply {
            text = "正在打开系统文件…"
            textSize = 18f
        }
        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(status)
        })
    }

    override fun onPostResume() {
        super.onPostResume()
        if (opened) return
        opened = true
        window.decorView.post {
            if (!isFinishing && !isDestroyed) showDocuments()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("opened", opened)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (isFinishing && !reported) systemFileResult.value = FileImportResult(emptyList(), null)
        super.onDestroy()
    }

    private fun showDocuments() {
        try {
            documents.launch(pickerIntent(Intent.ACTION_OPEN_DOCUMENT))
        } catch (_: ActivityNotFoundException) {
            try {
                documents.launch(pickerIntent(Intent.ACTION_GET_CONTENT))
            } catch (_: ActivityNotFoundException) {
                complete(emptyList(), "当前头显没有可用的系统文件选择器")
            } catch (_: SecurityException) {
                complete(emptyList(), "系统拒绝打开文件选择器")
            }
        } catch (_: SecurityException) {
            complete(emptyList(), "系统拒绝打开文件选择器")
        }
    }

    private fun pickerIntent(action: String) = Intent(action).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("model/gltf-binary", "application/gltf-binary", "application/octet-stream"))
        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun importFiles(files: List<Uri>) {
        status.text = "正在导入模型…"
        lifecycleScope.launch {
            val result = ModelLibrary(applicationContext).importDocuments(files)
            complete(result.models, result.message)
        }
    }

    private fun complete(models: List<ShelfModel>, message: String?) {
        reported = true
        systemFileResult.value = FileImportResult(models, message)
        finish()
    }
}
