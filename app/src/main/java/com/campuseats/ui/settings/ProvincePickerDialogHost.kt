package com.campuseats.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

@Composable
internal fun ProvincePickerDialogHost(provincePicker: ProvincePickerController) {
    val context = LocalContext.current
    val provincePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            provincePicker.locate()
        } else {
            provincePicker.onPermissionDenied()
        }
    }

    if (provincePicker.dialogOpen) {
        ProvinceDialog(
            selected = provincePicker.draft,
            locating = provincePicker.locating,
            locateMessage = provincePicker.message,
            onSelectedChange = provincePicker::select,
            onLocate = {
                if (ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    provincePicker.locate()
                } else {
                    provincePermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
            },
            onDismiss = provincePicker::dismiss,
            onSave = { provincePicker.save() },
        )
    }
}
