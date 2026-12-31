package net.osmand.plus.helpers;

import static net.osmand.plus.AppInitEvents.BROUTER_INITIALIZED;
import static net.osmand.plus.AppInitEvents.FAVORITES_INITIALIZED;
import static net.osmand.plus.AppInitEvents.INDEX_REGION_BOUNDARIES;
import static net.osmand.plus.AppInitEvents.INIT_RENDERERS;
import static net.osmand.plus.AppInitEvents.MAPS_INITIALIZED;
import static net.osmand.plus.AppInitEvents.NATIVE_INITIALIZED;
import static net.osmand.plus.AppInitEvents.NATIVE_OPEN_GL_INITIALIZED;
import static net.osmand.plus.AppInitEvents.ROUTING_CONFIG_INITIALIZED;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;

import net.osmand.PlatformUtil;
import net.osmand.plus.AppInitEvents;
import net.osmand.plus.AppInitializeListener;
import net.osmand.plus.AppInitializer;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.views.corenative.NativeCoreContext;

import java.io.IOException;

public class MapAppInitializeListener implements AppInitializeListener {

	private final OsmandApplication app;
	private final MapActivity activity;

	private boolean renderingViewSetup;

	public MapAppInitializeListener(@NonNull MapActivity activity) {
		this.activity = activity;
		this.app = activity.getApp();
	}

	@Override
	public void onProgress(@NonNull AppInitializer init, @NonNull AppInitEvents event) {
		String tn = init.getCurrentInitTaskName();
		if (tn != null) {
			((TextView) activity.findViewById(R.id.ProgressMessage)).setText(tn);
		}
		boolean openGlInitialized = event == NATIVE_OPEN_GL_INITIALIZED && NativeCoreContext.isInit();
		// Mapsand: the new map engine needs neither OsmAnd's OpenGL core nor its native library. OsmAnd's layers
		// come over its map once the map styles are read, on a map activity that has put the map where it was
		// left (one that has not is set up in MapViewWithLayers.onResume). Not with a map in the car: as ever then
		boolean engine = net.osmand.plus.mine.engine.MapEngine.isOn(app);
		net.osmand.plus.auto.NavigationSession carSession = app.getCarNavigationSession();
		boolean stylesRead = event == INIT_RENDERERS && engine && (carSession == null || !carSession.hasStarted())
				&& activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
		if ((openGlInitialized || event == NATIVE_INITIALIZED || stylesRead) && !renderingViewSetup) {
			app.getOsmandMap().setupRenderingView();
			renderingViewSetup = true;
		} else if (openGlInitialized && !engine && !activity.getMapView().hasForeignEngine()) {
			// Mapsand: the engine was switched off while the app started: OsmAnd's OpenGL map can draw only now
			app.getOsmandMap().setupRenderingView();
		}
		if (openGlInitialized) {
			app.getOsmandMap().getMapLayers().updateLayers(activity);
		}
		if (event == MAPS_INITIALIZED) {
			// TODO investigate if this false cause any issues!
			activity.getMapView().refreshMap(false);
			activity.getDashboard().updateLocation(true, true, false);
			app.getTargetPointsHelper().lookupAddressAll();
		}
		if (event == FAVORITES_INITIALIZED) {
			activity.refreshMap();
		}
		if (event == INDEX_REGION_BOUNDARIES) {
			if (app.getAppInitializer().isRoutingConfigInitialized()) {
				activity.getRestoreNavigationHelper().checkRestoreRoutingMode();
			}
		}
		if (event == ROUTING_CONFIG_INITIALIZED) {
			boolean hasRegions = false;
			try {
				hasRegions = PlatformUtil.getOsmandRegions() != null;
			} catch (IOException ignore) {
			}
			if (hasRegions) {
				activity.getRestoreNavigationHelper().checkRestoreRoutingMode();
			}
		}
		if (event == BROUTER_INITIALIZED) {
			activity.getMapActions().updateDrawerMenu();
		}
	}

	@Override
	public void onFinish(@NonNull AppInitializer init) {
		if (!renderingViewSetup) {
			app.getOsmandMap().setupRenderingView();
		}
		// Mapsand: a map that came after what is waited for in onProgress, as by a short link that started the app, still has its trip to restore
		if (!app.getRoutingHelper().isFollowingMode()) {
			activity.getRestoreNavigationHelper().checkRestoreRoutingMode();
		}
		// Mapsand: the ends of a way that came just as the maps were read, see TargetPointsHelper.areMapsRead
		app.getTargetPointsHelper().lookupAddressAll();
		activity.getMapView().refreshMap(false);
		activity.getDashboard().updateLocation(true, true, false);
		activity.findViewById(R.id.init_progress).setVisibility(View.GONE);
		activity.findViewById(R.id.drawer_layout).invalidate();
	}
}