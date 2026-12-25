package net.osmand.plus.mine.map

import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.EngineAreas

/** What the sheet of saved map areas shows. */
internal class AreasState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var areas by mutableStateOf<List<EngineAreas.Area>>(emptyList())
	/** The part of the map on the screen is small enough to save in one go. */
	var fits by mutableStateOf(true)
	/** How much of the area being saved is there, 0 to 1; null when none is being saved. */
	var saving by mutableStateOf<Float?>(null)
	var waiting by mutableStateOf(false)
	/** How the last one went, as a string; 0 for nothing to say. */
	var note by mutableIntStateOf(0)
}

/**
 * Parts of the new engine's map kept for use without a connection, as Google Maps has its offline maps: the
 * part on the screen is saved, and those saved before are listed and can be deleted. [EngineAreas] does it.
 */
internal class AreasSheet(private val activity: MapActivity) : EngineAreas.Watcher {

	val state = AreasState()

	private val app = activity.getApp()

	// The sheet draws in a window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { AreasSheetUi(this@AreasSheet) }
	}

	fun attach(parent: ViewGroup) {
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	fun detach() {
		if (EngineAreas.watcher === this) {
			EngineAreas.watcher = null
		}
	}

	fun open(night: Boolean) {
		state.night = night
		state.note = 0
		state.fits = EngineAreas.fits(activity.mapView.currentRotatedTileBox)
		EngineAreas.watcher = this
		EngineAreas.tell(app)
		state.open = true
	}

	fun close() {
		state.open = false
	}

	fun save() {
		state.note = 0
		if (!EngineAreas.save(app, activity.mapView.currentRotatedTileBox.copy())) {
			state.note = R.string.mine_areas_failed
		}
	}

	fun stop() = EngineAreas.stop(app)

	fun delete(area: EngineAreas.Area) {
		state.note = 0
		EngineAreas.delete(app, area)
	}

	/** The map goes to a saved area. */
	fun show(area: EngineAreas.Area) {
		if (area.west < area.east && area.south < area.north) {
			close()
			activity.mapView.fitRectToMap(area.west, area.east, area.north, area.south, 0, 0, 0)
		}
	}

	override fun onAreas(areas: List<EngineAreas.Area>) {
		state.areas = areas
	}

	override fun onSaving(share: Float?, waiting: Boolean) {
		state.saving = share
		state.waiting = waiting
	}

	override fun onOutcome(outcome: EngineAreas.Outcome) {
		state.note = when (outcome) {
			EngineAreas.Outcome.SAVED -> R.string.mine_areas_saved
			EngineAreas.Outcome.SAVED_IN_PART -> R.string.mine_areas_saved_in_part
			EngineAreas.Outcome.HALTED -> R.string.mine_areas_halted
			EngineAreas.Outcome.FAILED -> R.string.mine_areas_failed
			EngineAreas.Outcome.STOPPED -> 0
		}
	}
}
