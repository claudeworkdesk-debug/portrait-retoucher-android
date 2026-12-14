package pl.msphotodesign.retoucher

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import pl.msphotodesign.retoucher.print.PhotoPrinter
import pl.msphotodesign.retoucher.ui.EditorScreen
import pl.msphotodesign.retoucher.ui.RetouchTheme

class MainActivity : ComponentActivity() {

    private val vm: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            RetouchTheme {
                val context = LocalContext.current

                val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (uri != null) vm.openImage(uri)
                }
                val pending = remember { mutableStateOf<(() -> Unit)?>(null) }
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    val action = pending.value
                    pending.value = null
                    if (granted) action?.invoke()
                    else Toast.makeText(context, "Brak zgody na zapis zdjęć w galerii", Toast.LENGTH_LONG).show()
                }

                LaunchedEffect(Unit) {
                    vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                }

                fun withStorage(action: () -> Unit) {
                    val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.WRITE_EXTERNAL_STORAGE
                        ) != PackageManager.PERMISSION_GRANTED
                    if (needsPermission) {
                        pending.value = action
                        permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else action()
                }

                EditorScreen(
                    vm = vm,
                    onOpen = { picker.launch("image/*") },
                    onExport = { withStorage { vm.export() } },
                    onAddToPrint = { withStorage { vm.addToPrintQueue() } },
                    onPrint = { PhotoPrinter.print(this@MainActivity, vm.printQueue, vm.duplicateSingle) }
                )
            }
        }
    }
}
