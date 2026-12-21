package app.farmsy.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.delay

/// A photo from the network that recovers from a failed load — the Android twin
/// of iOS App/RemotePhoto.swift.
///
/// Coil loads once: if that load fails (a dropped connection) it stays failed
/// until the item is recomposed from scratch, and the photo rows drew a failure
/// with the same shimmer as loading, so a lost photo looked like one still on
/// its way for as long as the screen was open (#109). This retries a failed
/// load three times, after 1, 3 and 8 seconds, by giving the request a new key;
/// only then does it show `failed`, which callers draw differently from
/// `loading`. Scrolling the photo away and back starts the retries over.
@Composable
fun RemotePhoto(
    url: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    loading: @Composable () -> Unit,
    failed: @Composable () -> Unit,
) {
    if (url == null) {
        failed()
        return
    }
    // Failed loads so far; also the request's key, so a change starts a new load.
    var failures by remember(url) { mutableIntStateOf(0) }
    key(failures) {
        SubcomposeAsyncImage(
            model = url, contentDescription = null, contentScale = contentScale, modifier = modifier,
            loading = { loading() },
            error = {
                if (failures < RETRY_DELAYS_MS.size) {
                    loading()
                    LaunchedEffect(Unit) {
                        delay(RETRY_DELAYS_MS[failures])
                        failures++
                    }
                } else {
                    failed()
                }
            },
        )
    }
}

private val RETRY_DELAYS_MS = longArrayOf(1_000, 3_000, 8_000)
