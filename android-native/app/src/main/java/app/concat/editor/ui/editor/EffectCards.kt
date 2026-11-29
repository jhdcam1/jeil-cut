// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext

/** An effect's card: the package drawn on the reference picture, bundled in assets/cards. */
@Composable
fun rememberEffectCard(id: String?): ImageBitmap? {
    val context = LocalContext.current
    return remember(id) {
        if (id == null) null else runCatching {
            context.assets.open("cards/" + id + ".jpg").use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap()
        }.getOrNull()
    }
}
