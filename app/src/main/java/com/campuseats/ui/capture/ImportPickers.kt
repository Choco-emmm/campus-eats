package com.campuseats.ui.capture

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import com.campuseats.capture.ContextHint
import com.campuseats.ui.AppRoutes

internal class ImportPickers(
    val pickImage: () -> Unit,
    val pickFavorites: () -> Unit,
    val pickGroupList: () -> Unit,
    val currentFavoritesImportUris: () -> List<String>,
)

@Composable
internal fun rememberImportPickers(
    captureHost: SmartCaptureHostState,
    navController: NavHostController,
): ImportPickers {
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            // 今日 Tab 快捷识图：先验「用餐记录」，底层统一走智能捕获路由。
            captureHost.runCaptureImage(uri.toString(), ContextHint.MEAL)
        }
    }

    val groupListImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            navController.navigate(AppRoutes.groupListImport(uri.toString()))
        }
    }

    var favoritesImportUris by remember { mutableStateOf<List<String>>(emptyList()) }
    val favoritesImportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(9)
    ) { uris ->
        if (uris.isNotEmpty()) {
            favoritesImportUris = uris.map { it.toString() }
            // 商家 Tab 收藏清单导入：先验「店铺收藏」，底层统一走智能捕获路由。
            captureHost.runCaptureImages(favoritesImportUris, ContextHint.FAVORITES)
        }
    }

    val images = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    return ImportPickers(
        pickImage = { imagePicker.launch(images) },
        pickFavorites = { favoritesImportPicker.launch(images) },
        pickGroupList = { groupListImportPicker.launch(images) },
        currentFavoritesImportUris = { favoritesImportUris },
    )
}
