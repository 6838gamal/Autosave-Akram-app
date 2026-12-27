package gamalprojects.autosavecontactscrm.akramalahmadi

import android.app.ActivityManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.lifecycle.ViewModelProvider
import gamalprojects.autosavecontactscrm.akramalahmadi.presentation.AutoSaveCrmApp
import gamalprojects.autosavecontactscrm.akramalahmadi.presentation.CrmViewModel

class MainActivity : ComponentActivity() {

    private lateinit var crmViewModel: CrmViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyCustomTaskDescription()

        crmViewModel = ViewModelProvider(this)[CrmViewModel::class.java]
        crmViewModel.handleSharedIntent(intent)

        setContent {
            MaterialTheme {
                Surface {
                    AutoSaveCrmApp(viewModel = crmViewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::crmViewModel.isInitialized) {
            crmViewModel.handleSharedIntent(intent)
        }
    }

    private fun applyCustomTaskDescription() {
        try {
            val label = getString(R.string.app_name)
            val color = 0xFF0C182E.toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val td = ActivityManager.TaskDescription.Builder()
                    .setLabel(label)
                    .setIcon(R.mipmap.ic_launcher)
                    .setPrimaryColor(color)
                    .build()
                setTaskDescription(td)
            } else {
                val drawable = androidx.core.content.ContextCompat.getDrawable(this, R.mipmap.ic_launcher)
                val iconBitmap = if (drawable != null) {
                    android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                        val canvas = android.graphics.Canvas(bmp)
                        drawable.setBounds(0, 0, canvas.width, canvas.height)
                        drawable.draw(canvas)
                    }
                } else {
                    BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher)
                }
                @Suppress("DEPRECATION")
                setTaskDescription(ActivityManager.TaskDescription(label, iconBitmap, color))
            }
        } catch (_: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        if (::crmViewModel.isInitialized) {
            crmViewModel.checkAllPermissionStates()
        }
    }
}
