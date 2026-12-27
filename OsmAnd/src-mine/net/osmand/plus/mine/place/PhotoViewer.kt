package net.osmand.plus.mine.place

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import net.osmand.plus.R

/** How far a photo can be brought near, and how far a double tap brings it. */
private const val NEAREST = 5f
private const val NEAR = 2.5f

private val BEHIND_TEXT = Color(0x99000000)

/**
 * The photos of a place one at a time over the whole screen, with who took them: a swipe goes to the next, two
 * fingers or a double tap bring a photo nearer. A tap on the lines below opens its page at Wikimedia Commons.
 */
@Composable
fun PhotoViewer(photos: List<PlacePhoto>, first: Int, wikipedia: Wikipedia, openPage: (String) -> Unit,
	onClose: () -> Unit) {
	Dialog(onDismissRequest = onClose,
		properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
		val view = LocalView.current
		val window = (view.parent as? DialogWindowProvider)?.window
		SideEffect {
			window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = false }
		}
		val pager = rememberPagerState(first) { photos.size }
		Box(Modifier.fillMaxSize().background(Color.Black)) {
			HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
				Zoomed(pager.settledPage == page) {
					val photo = photos[page]
					val says = stringResource(R.string.mine_place_photo, page + 1)
					// The one from the strip is there at once, the large one lies over it when it has come
					Picture(wikipedia, photo.small, says, Modifier.fillMaxSize(), ContentScale.Fit)
					Picture(wikipedia, photo.large, says, Modifier.fillMaxSize(), ContentScale.Fit)
				}
			}
			Row(Modifier.statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
				IconButton(onClick = onClose) {
					Icon(painterResource(R.drawable.ic_action_close), stringResource(R.string.mine_close), tint = Color.White)
				}
				Text("${pager.currentPage + 1} / ${photos.size}", Modifier.padding(start = 8.dp), color = Color.White,
					style = MaterialTheme.typography.bodyLarge)
			}
			val photo = photos[pager.currentPage]
			Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(BEHIND_TEXT)
				.clickable { openPage(photo.page) }.navigationBarsPadding().padding(16.dp)) {
				Text(photo.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2,
					overflow = TextOverflow.Ellipsis)
				Text(listOf(photo.author, photo.licence, stringResource(R.string.mine_place_commons))
					.filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 4.dp),
					color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
			}
		}
	}
}

/** Something that two fingers or a double tap bring nearer. It is back at its own size when it leaves the screen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Zoomed(isShown: Boolean, content: @Composable () -> Unit) {
	var near by remember { mutableFloatStateOf(1f) }
	var moved by remember { mutableStateOf(Offset.Zero) }
	var size by remember { mutableStateOf(IntSize.Zero) }
	LaunchedEffect(isShown) {
		if (!isShown) {
			near = 1f
			moved = Offset.Zero
		}
	}
	fun bring(nearness: Float, by: Offset) {
		near = nearness.coerceIn(1f, NEAREST)
		// No farther than its edges
		val x = size.width * (near - 1) / 2
		val y = size.height * (near - 1) / 2
		moved = Offset((moved.x + by.x).coerceIn(-x, x), (moved.y + by.y).coerceIn(-y, y))
	}
	val fingers = rememberTransformableState { zoom, pan, _ -> bring(near * zoom, pan) }
	Box(Modifier.fillMaxSize().onSizeChanged { size = it }
		.pointerInput(Unit) { detectTapGestures(onDoubleTap = { bring(if (near > 1f) 1f else NEAR, Offset.Zero) }) }
		// One finger turns the pages, unless the photo is larger than the screen
		.transformable(fingers, canPan = { near > 1f })
		.graphicsLayer {
			scaleX = near
			scaleY = near
			translationX = moved.x
			translationY = moved.y
		}) {
		content()
	}
}
