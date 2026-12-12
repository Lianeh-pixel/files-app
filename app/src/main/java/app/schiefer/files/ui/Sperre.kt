package app.schiefer.files.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** App-Sperre mit Fingerabdruck, Gesicht oder der Bildschirmsperre des Handys. */
object Sperre {
    private const val ARTEN = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    fun moeglich(a: FragmentActivity) = BiometricManager.from(a).canAuthenticate(ARTEN) == BiometricManager.BIOMETRIC_SUCCESS

    fun fragen(a: FragmentActivity, ok: () -> Unit) {
        val abfrage = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = ok()
        })
        runCatching {
            abfrage.authenticate(BiometricPrompt.PromptInfo.Builder()
                .setTitle("Files entsperren").setAllowedAuthenticators(ARTEN).build())
        }
    }
}

@Composable
fun SperrBildschirm(entsperren: () -> Unit) {
    LaunchedEffect(Unit) { entsperren() }
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        dismissOnBackPress = false, dismissOnClickOutside = false)) {
        GanzerBildschirm()
        Column(Modifier.fillMaxSize().background(Farbe.Hintergrund).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(Farbe.Schiefer), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Lock, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("Files ist gesperrt", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Farbe.Text)
            Spacer(Modifier.height(18.dp))
            Button(onClick = entsperren, colors = ButtonDefaults.buttonColors(containerColor = Farbe.Schiefer, contentColor = Color.White)) {
                Text("Entsperren")
            }
        }
    }
}
