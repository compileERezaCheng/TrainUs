package com.compileerezacheng.trainus.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.readAvatarPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ProfileAvatar(
    nick: String,
    photoPath: String?,
    photoGeneration: String?,
    repository: FirebaseSocialRepository,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    fallbackIcon: Int? = null,
    preview: Uri? = null,
) {
    val context = LocalContext.current
    var image by remember(photoPath, photoGeneration, preview) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(photoPath, photoGeneration, preview) {
        image = try {
            if (preview != null) readAvatarPreview(context.contentResolver, preview).asImageBitmap()
            else photoPath?.let {
                val bytes = repository.readProfilePhoto(it, photoGeneration)
                withContext(Dispatchers.IO) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    Box(
        modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val avatar = image
        if (avatar == null && fallbackIcon != null) {
            Icon(
                painterResource(fallbackIcon),
                contentDescription = null,
                modifier = Modifier.size(size * 0.48f),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        } else if (avatar == null) {
            Text(
                nick.trim().split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
                    .ifEmpty { stringResource(R.string.profile_initials_fallback) },
                style = MaterialTheme.typography.titleMedium,
            )
        } else {
            Image(bitmap = avatar, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
    }
}
