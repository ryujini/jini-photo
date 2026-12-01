package com.ryujini.jiniphoto.update

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.ryujini.jiniphoto.R
import java.io.File

/**
 * 업데이트 알림을 눌렀을 때 곧바로 안드로이드 패키지 설치 화면을 여는 작은 화면.
 *
 * DownloadManager 기본 알림은 누르면 '내 파일'로 보내는 경우가 있어 설치가 열리지 않습니다.
 * 여기서는 앱 전용 저장소(`cacheDir/updates/`)의 APK 를 FileProvider 주소로 넘기고
 * `FLAG_GRANT_READ_URI_PERMISSION` 을 붙여 설치 화면이 확실히 열리게 합니다.
 * '출처를 알 수 없는 앱' 허용이 꺼져 있으면 설정으로 안내합니다.
 */
class InstallPromptActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val file = intent.getStringExtra(EXTRA_APK)?.let(::File)
        if (file == null || !UpdateApkFiles.isApk(file)) {
            Toast.makeText(this, R.string.update_file_missing, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val client = UpdateClient(this)
        if (!client.canInstallPackages()) {
            AlertDialog.Builder(this)
                .setMessage(R.string.update_need_permission)
                .setPositiveButton(R.string.update_open_settings) { _, _ ->
                    runCatching { startActivity(client.unknownSourcesIntent()) }
                    finish()
                }
                .setNegativeButton(R.string.close) { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
            return
        }

        val opened = runCatching { startActivity(client.installIntent(file)) }.isSuccess
        if (!opened) {
            Toast.makeText(this, R.string.update_open_failed, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    companion object {
        private const val EXTRA_APK = "apk_path"

        fun intent(context: Context, file: File): Intent =
            Intent(context, InstallPromptActivity::class.java)
                .putExtra(EXTRA_APK, file.absolutePath)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
