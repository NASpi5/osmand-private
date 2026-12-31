package net.osmand.plus.helpers;

import static net.osmand.plus.settings.enums.TrackApproximationType.AUTOMATIC;

import android.annotation.SuppressLint;
import android.os.AsyncTask;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.PlatformUtil;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.measurementtool.GpxApproximationParams;
import net.osmand.plus.mine.map.MapScreenPlugin;
import net.osmand.plus.mine.navigation.OldTrip;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.routing.GPXRouteParams.GPXRouteParamsBuilder;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.shared.gpx.GpxFile;

import org.apache.commons.logging.Log;

import java.io.File;
import java.util.ArrayList;

public class RestoreNavigationHelper {

	private static final Log LOG = PlatformUtil.getLog(RestoreNavigationHelper.class);

	private final OsmandApplication app;
	private final OsmandSettings settings;
	private final RoutingHelper routingHelper;
	private final TargetPointsHelper targetPointsHelper;

	private final MapActivity mapActivity;

	public RestoreNavigationHelper(@NonNull OsmandApplication app, @Nullable MapActivity mapActivity) {
		this.app = app;
		this.mapActivity = mapActivity;
		this.settings = app.getSettings();
		this.routingHelper = app.getRoutingHelper();
		this.targetPointsHelper = app.getTargetPointsHelper();
	}

	public void checkRestoreRoutingMode() {
		// This situation could be when navigation suddenly crashed and after restarting
		// it tries to continue the last route
		// Mapsand: by one of the phone's own public transport lines there is never a route, and a trip that is on kept its line only until the phone was turned.
		// One that is halted went on by that if it had no route yet
		boolean isThere = routingHelper.isPauseNavigation() || routingHelper.isFollowingMode() && routingHelper.isPublicTransportMode();
		if (settings.FOLLOW_THE_ROUTE.get() && !routingHelper.isRouteCalculated() && !routingHelper.isRouteBeingCalculated() && !isThere) {
			LOG.info("Try to restore route - proceed");
			restoreRoutingMode();
		} else {
			LOG.info("Try to restore route - nothing to restore");
		}
	}

	public void restoreRoutingMode() {
		String gpxPath = settings.FOLLOW_THE_GPX_ROUTE.get();
		TargetPoint pointToNavigate = targetPointsHelper.getPointToNavigate();
		if (pointToNavigate == null && gpxPath == null) {
			notRestoreRoutingMode();
		} else {
			// Mapsand: only one that was on a moment ago goes on by itself, and none that was halted
			OldTrip trip = toOffer(true);
			if (trip != null) {
				trip.setOffer(offerOf(pointToNavigate, gpxPath));
				LOG.info("Try to restore route - it was too long ago, and is offered");
				app.setModeWithoutTrip(settings.DEFAULT_APPLICATION_MODE.get());
				routingHelper.setAppMode(settings.getApplicationMode());
				settings.forgetPrivateAccess();
				notRestoreRoutingMode();
			} else {
				restoreRoutingModeInner(pointToNavigate, gpxPath);
			}
		}
	}

	/**
	 * Mapsand: the map comes back, or the car's screen, and a trip is on that has not got on for long: nobody has ended it. It is offered as after a new start.
	 */
	public void putAwayOldTrip() {
		// One that is halted as well: on the phone nothing tells of it, and the car's screen came back to its way again and again on another one
		OldTrip trip = routingHelper.isFollowingMode() || routingHelper.isPauseNavigation() ? toOffer(false) : null;
		if (trip != null) {
			trip.setOffer(offerOf(targetPointsHelper.getPointToNavigate(), settings.FOLLOW_THE_GPX_ROUTE.get()));
			LOG.info("A trip has not got on for long, and is offered");
			app.getOsmandMap().getMapActions().stopNavigationWithoutConfirm();
		}
	}

	/** Mapsand: null if the trip is to stay as it is. [isStart]: the app has just been started, and knows only from there that the trip was halted. */
	@Nullable
	private OldTrip toOffer(boolean isStart) {
		MapScreenPlugin mine = PluginsHelper.getActivePlugin(MapScreenPlugin.class);
		OldTrip trip = mine != null ? mine.getOldTrip() : null;
		if (trip == null) {
			return null;
		}
		// On the car's screen, where there is no map activity, one goes on that was halted because the car was switched off
		boolean isHalted = isStart && trip.getWasHalted() && (mapActivity != null || !trip.getWasHaltedByCar());
		return trip.isLongAgo() || isHalted ? trip : null;
	}

	/** To be asked before the trip is put away. The settings may have the mode of the car's screen by now. */
	@NonNull
	private OldTrip.Offer offerOf(@Nullable TargetPoint pointToNavigate, @Nullable String gpxPath) {
		return new OldTrip.Offer(pointToNavigate != null ? pointToNavigate.getOnlyName() : "", routingHelper.getAppMode(),
				targetPointsHelper.getIntermediatePointsWithTarget(), gpxPath);
	}

	/** Mapsand: somebody goes on with a trip that was put away. */
	public void goOn(@NonNull OldTrip.Offer trip) {
		LOG.info("Try to restore route - somebody goes on with it");
		// Not as the one that is used when no trip is on: the map goes back to that at its end
		settings.setApplicationMode(trip.getMode(), false);
		routingHelper.setAppMode(trip.getMode());
		// Until its track is read: a destination without a trip counts as left over, and goes
		settings.FOLLOW_THE_ROUTE.set(true);
		targetPointsHelper.reorderAllTargetPoints(trip.getPoints(), false);
		restoreRoutingModeInner(targetPointsHelper.getPointToNavigate(), trip.getTrack());
	}

	@SuppressLint("StaticFieldLeak")
	private void restoreRoutingModeInner(@Nullable TargetPoint pointToNavigate, @Nullable String gpxPath) {
		AsyncTask<String, Void, GpxFile> task = new AsyncTask<String, Void, GpxFile>() {
			@Override
			protected GpxFile doInBackground(String... params) {
				if (gpxPath != null) {
					GpxFile gpxFile = SharedUtil.loadGpxFile(new File(gpxPath));
					return gpxFile.getError() == null ? gpxFile : null;
				}
				return null;
			}

			@Override
			protected void onPostExecute(@Nullable GpxFile gpxFile) {
				if (pointToNavigate == null) {
					notRestoreRoutingMode();
				} else {
					enterRoutingMode(createGpxRouteParams(gpxFile));
				}
			}

			@Nullable
			private GPXRouteParamsBuilder createGpxRouteParams(@Nullable GpxFile gpxFile) {
				GPXRouteParamsBuilder builder = null;
				if (gpxFile != null) {
					builder = new GPXRouteParamsBuilder(gpxFile, settings);

					if (settings.GPX_ROUTE_CALC_OSMAND_PARTS.get()) {
						builder.setCalculateOsmAndRouteParts(true);
					}
					if (settings.GPX_ROUTE_CALC.get()) {
						builder.setCalculateOsmAndRoute(true);
					}
					int segmentIndex = settings.GPX_SEGMENT_INDEX.get();
					if (segmentIndex != -1) {
						builder.setSelectedSegment(segmentIndex);
					}
					int routeIndex = settings.GPX_ROUTE_INDEX.get();
					if (routeIndex != -1) {
						builder.setSelectedRoute(routeIndex);
					}
					builder.setPassWholeRoute(settings.GPX_PASS_WHOLE_ROUTE.get());
					builder.setReverse(settings.GPX_ROUTE_REVERSE.get());
					builder.setReverseStrategy(settings.GPX_REVERSE_STRATEGY.get());
					ApplicationMode appMode = routingHelper.getAppMode();
					if (!gpxFile.isAttachedToRoads() && settings.DETAILED_TRACK_GUIDANCE.getModeValue(appMode) == AUTOMATIC) {
						GpxApproximationParams params = new GpxApproximationParams();
						params.setAppMode(appMode);
						params.setDistanceThreshold(settings.GPX_APPROXIMATION_DISTANCE.getModeValue(appMode));

						builder.setApproximationParams(params);
					}
				}
				return builder;
			}
		};
		OsmAndTaskManager.executeTask(task, gpxPath);
	}

	public void enterRoutingMode(@Nullable GPXRouteParamsBuilder gpxRoute) {
		app.logRoutingEvent("enterRoutingMode gpxRoute " + gpxRoute);

		app.getMapViewTrackingUtilities().backToLocationImpl();
		settings.FOLLOW_THE_GPX_ROUTE.set(gpxRoute != null ? gpxRoute.getFile().getPath() : null);

		routingHelper.setGpxParams(gpxRoute);
		if (targetPointsHelper.getPointToStart() == null) {
			targetPointsHelper.setStartPoint(null, false, null);
		}
		settings.FOLLOW_THE_ROUTE.set(true);
		routingHelper.setFollowingMode(true);
		targetPointsHelper.updateRouteAndRefresh(true);
		app.initVoiceCommandPlayer(app, routingHelper.getAppMode(), null,
				true, false, false, false);
		if (mapActivity != null) {
			if (mapActivity.getDashboard().isVisible()) {
				mapActivity.getDashboard().hideDashboard();
			}
			AndroidUtils.requestNotificationPermissionIfNeeded(mapActivity);
		}
	}

	private void notRestoreRoutingMode() {
		if (mapActivity != null) {
			mapActivity.updateApplicationModeSettings();
		}
		routingHelper.clearCurrentRoute(null, new ArrayList<>());
		targetPointsHelper.removeAllWayPoints(false, false);
		app.getOsmandMap().refreshMap();
	}
}
