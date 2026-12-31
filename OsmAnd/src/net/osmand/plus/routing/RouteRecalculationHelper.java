package net.osmand.plus.routing;

import static net.osmand.plus.notifications.OsmandNotification.NotificationType.NAVIGATION;

import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.CallbackWithObject;
import net.osmand.Location;
import net.osmand.PlatformUtil;
import net.osmand.data.LatLon;
import net.osmand.map.WorldRegion;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.onlinerouting.engine.OnlineRoutingEngine;
import net.osmand.plus.routing.GPXRouteParams.GPXRouteParamsBuilder;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.router.FastRoutingState;
import net.osmand.router.MissingMapsCalculationResult;
import net.osmand.router.RouteCalculationProgress;
import net.osmand.util.Algorithms;

import org.apache.commons.logging.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

class RouteRecalculationHelper {
	private static final Log LOG = PlatformUtil.getLog(RouteRecalculationHelper.class);

	private static final int RECALCULATE_THRESHOLD_COUNT_CAUSING_FULL_RECALCULATE = 3;
	private static final int RECALCULATE_THRESHOLD_CAUSING_FULL_RECALCULATE_INTERVAL = 2 * 60 * 1000;
	private static final long SUGGEST_MAPS_ONLINE_SEARCH_WAITING_TIME = 60000;
	// Mapsand: a server that finds the ways (mine.ways.OnlineWays) is not asked every few seconds for as long as the phone is off the roads, on a ferry or in a train
	private static final int LEAST_REST_MILLIS = 10_000;
	private static final int MOST_REST_MILLIS = 60_000;
	private static final int FOLLOWED_MILLIS = 30_000;
	// Mapsand: see awaitStart
	private static final int START_LOOK_MILLIS = 50;
	private static final int MOST_START_MILLIS = 10_000;

	private final OsmandApplication app;
	private final RoutingHelper routingHelper;

	private final ExecutorService executor = new RouteRecalculationExecutor();
	private final Map<Future<?>, RouteRecalculationTask> tasksMap = new LinkedHashMap<>();
	private final SuppressedRecalculationPrompt suppressedRecalculationPrompt = new SuppressedRecalculationPrompt();
	private RouteRecalculationTask lastTask;

	private long lastTimeEvaluatedRoute;
	private String lastRouteCalcError;
	private String lastRouteCalcErrorShort;
	private long recalculateCountInInterval;
	private int evalWaitInterval;
	private boolean memoryLimitExceeded; // the last navigation calculation was stopped by NativeRoutingMemoryGuard
	private long followedSince; // Mapsand: the phone is on the route; 0 if it is not

	private Set<RouteCalculationProgressListener> calculationProgressListeners = new HashSet<>();

	// Mapsand: what stops the routes beside the trip's own, see calculateAside, and what each of them is after
	private final Map<RouteCalculationProgress, net.osmand.plus.mine.directions.KnownRoutes.Trip> asides = new LinkedHashMap<>();
	// Mapsand: a route that was worked out a moment ago is not worked out again
	private final net.osmand.plus.mine.directions.KnownRoutes knownRoutes;

	RouteRecalculationHelper(@NonNull RoutingHelper routingHelper) {
		this.routingHelper = routingHelper;
		this.app = routingHelper.getApplication();
		this.knownRoutes = new net.osmand.plus.mine.directions.KnownRoutes(app);
	}

	String getLastRouteCalcError() {
		return lastRouteCalcError;
	}

	String getLastRouteCalcErrorShort() {
		return lastRouteCalcErrorShort;
	}

	public void addCalculationProgressListener(@NonNull RouteCalculationProgressListener listener) {
		Set<RouteCalculationProgressListener> listeners = new HashSet<>(this.calculationProgressListeners);
		listeners.add(listener);
		this.calculationProgressListeners = listeners;
	}

	public void removeCalculationProgressListener(@NonNull RouteCalculationProgressListener listener) {
		Set<RouteCalculationProgressListener> listeners = new HashSet<>(this.calculationProgressListeners);
		listeners.remove(listener);
		this.calculationProgressListeners = listeners;
	}

	boolean isRouteBeingCalculated() {
		synchronized (routingHelper) {
			for (Future<?> future : tasksMap.keySet()) {
				if (!future.isDone()) {
					return true;
				}
			}
		}
		return false;
	}

	void resetEvalWaitInterval() {
		evalWaitInterval = 0;
		memoryLimitExceeded = false;
	}

	void stopCalculationIfParamsNotChanged() {
		synchronized (routingHelper) {
			//boolean hasPendingTasks = tasksMap.isEmpty();
			for (Entry<Future<?>, RouteRecalculationTask> taskFuture : tasksMap.entrySet()) {
				RouteRecalculationTask task = taskFuture.getValue();
				if (!task.isParamsChanged()) {
					taskFuture.getKey().cancel(false);
					task.stopCalculation();
				}
			}
			// Avoid offRoute/onRoute loop, #16571
			//if (hasPendingTasks) {
			//	if (isFollowingMode()) {
			//		getVoiceRouter().announceBackOnRoute();
			//	}
			//}
		}
	}

	void stopCalculation() {
		synchronized (routingHelper) {
			for (Entry<Future<?>, RouteRecalculationTask> taskFuture : tasksMap.entrySet()) {
				taskFuture.getValue().stopCalculation();
				taskFuture.getKey().cancel(false);
			}
		}
	}

	private OsmandSettings getSettings() {
		return routingHelper.getSettings();
	}

	private ApplicationMode getAppMode() {
		return routingHelper.getAppMode();
	}

	private boolean isFollowingMode() {
		return routingHelper.isFollowingMode();
	}

	private VoiceRouter getVoiceRouter() {
		return routingHelper.getVoiceRouter();
	}

	private Location getLastFixedLocation() {
		return routingHelper.getLastFixedLocation();
	}

	private boolean isDeviatedFromRoute() {
		return routingHelper.isDeviatedFromRoute();
	}

	private Location getLastProjection() {
		return routingHelper.getLastProjection();
	}

	private void setNewRoute(RouteCalculationResult prevRoute, RouteCalculationResult res, Location start) {
		boolean newRoute = !prevRoute.isCalculated();
		if (isFollowingMode()) {
			Location lastFixedLocation = getLastFixedLocation();
			if (lastFixedLocation != null) {
				start = lastFixedLocation;
			}
			// try remove false route-recalculated prompts by checking direction to second route node
			boolean wrongMovementDirection = false;
			List<Location> routeNodes = res.getImmutableAllLocations();
			if (routeNodes != null && res.currentRoute + 1 < routeNodes.size()) {
				wrongMovementDirection = SuppressedRecalculationPrompt.isRouteAgainstMovement(start, res);
				// set/reset evalWaitInterval only if new route is in forward direction
				if (wrongMovementDirection) {
					evalWaitInterval = 3000;
				} else {
					evalWaitInterval = Math.max(3000, evalWaitInterval * 3 / 2);
					evalWaitInterval = Math.min(evalWaitInterval, 120000);
				}
			}
			// trigger voice prompt only if new route is in forward direction
			// If route is in wrong direction after one more setLocation it will be recalculated
			if (shouldAnnounceNewRoute(res)) {
				if (newRoute) {
					suppressedRecalculationPrompt.reset();
					getVoiceRouter().newRouteIsCalculated(true);
				} else if (suppressedRecalculationPrompt.shouldAnnounce(System.currentTimeMillis(), wrongMovementDirection)) {
					getVoiceRouter().newRouteIsCalculated(false);
				}
			}
		}
		app.getWaypointHelper().setNewRoute(res);
		routingHelper.newRouteCalculated(newRoute, res);
		if (res.initialCalculation) {
			app.runInUIThread(() -> routingHelper.recalculateRouteDueToSettingsChange(false));
		}
	}

	void onRouteFollowed(long now) {
		suppressedRecalculationPrompt.onRouteFollowed(now);
		// Mapsand: each new route begins at the phone, which is on it for a moment wherever it goes
		if (followedSince == 0) {
			followedSince = now;
		} else if (now - followedSince > FOLLOWED_MILLIS) {
			evalWaitInterval = 0;
		}
	}

	void onRouteNotFollowed() {
		suppressedRecalculationPrompt.onRouteNotFollowed();
		followedSince = 0; // Mapsand
	}

	void onRouteCleared() {
		suppressedRecalculationPrompt.onRouteCleared();
		followedSince = 0; // Mapsand
	}

	/** Mapsand: the server that finds a way where the phone finds none. Null while our plugin is off. */
	@Nullable
	private net.osmand.plus.mine.ways.OnlineWays getOnlineWays() {
		net.osmand.plus.mine.map.MapScreenPlugin mine =
				net.osmand.plus.plugins.PluginsHelper.getActivePlugin(net.osmand.plus.mine.map.MapScreenPlugin.class);
		return mine == null ? null : mine.getOnlineWays();
	}

	/** Mapsand: the route comes from there. */
	private boolean isTold(@NonNull RouteCalculationResult route) {
		net.osmand.plus.mine.ways.OnlineWays online = getOnlineWays();
		return online != null && online.hasTold(route);
	}

	/** Mapsand: the phone lacks maps for the route of the last task, but the server may still find it: until then none is missing. */
	private boolean isLooking() {
		net.osmand.plus.mine.ways.OnlineWays online = getOnlineWays();
		return online != null && lastTask != null && lastTask.params.calculationProgress.hasAnyMissingMaps()
				&& online.isLooking(lastTask.params.calculationProgress);
	}

	private boolean shouldAnnounceNewRoute(RouteCalculationResult res) {
		if (res.getAppMode().getRouteService() == RouteService.ONLINE) {
			OnlineRoutingEngine engine = app.getOnlineRoutingHelper().getEngineByKey(res.getAppMode().getRoutingProfile());
			if (engine != null && engine.isOnlineEngineWithApproximation()) {
				return res.initialCalculation; // announce at 1st phase (before approximation)
			}
		}
		return !res.initialCalculation; // announce at final
	}

	/**
	 * Mapsand: works out a route beside the trip's own (mine.directions.ModeTimes), without a word to anyone but
	 * the callback, which gets null if the route was given up. On the thread of all routes: the native router
	 * reads a map from one place of its file at a time, so two routes at once would read each other's bytes.
	 * mayAsk: a server may be asked for a way that the phone does not find.
	 */
	void calculateAside(@NonNull RouteCalculationParams params, boolean mayAsk, @NonNull CallbackWithObject<RouteCalculationResult> onResult) {
		RouteCalculationProgress progress = new RouteCalculationProgress();
		params.calculationProgress = progress;
		synchronized (routingHelper) {
			asides.put(progress, knownRoutes.tripOf(params));
		}
		executor.submit(() -> {
			RouteCalculationResult result = null;
			try {
				if (!progress.isCancelled) {
					result = findRoute(params, mayAsk);
				}
			} finally {
				synchronized (routingHelper) {
					asides.remove(progress);
				}
				onResult.processResult(progress.isCancelled ? null : result);
			}
		});
	}

	/** Mapsand: gives up the routes beside the trip's own. */
	void stopAsides() {
		synchronized (routingHelper) {
			stopAsides(lastTask != null && tasksMap.containsValue(lastTask) ? lastTask.params : null);
		}
	}

	/** Mapsand: all but one that finds the very route which the trip is after: it is nearer to its end than a new one. */
	private void stopAsides(@Nullable RouteCalculationParams wanted) {
		synchronized (routingHelper) {
			net.osmand.plus.mine.directions.KnownRoutes.Trip trip = wanted == null ? null : knownRoutes.tripOf(wanted);
			for (Entry<RouteCalculationProgress, net.osmand.plus.mine.directions.KnownRoutes.Trip> aside : asides.entrySet()) {
				if (!knownRoutes.isSame(aside.getValue(), trip)) {
					aside.getKey().isCancelled = true;
				}
			}
		}
	}

	/**
	 * Mapsand: the route for a trip that is only planned as it was worked out before, or a new one: the phone's own,
	 * or a server's where the phone has none and its owner wants that (mine.ways.OnlineWays).
	 */
	@NonNull
	private RouteCalculationResult findRoute(@NonNull RouteCalculationParams params, boolean mayAsk) {
		awaitStart(params.calculationProgress);
		net.osmand.plus.mine.directions.KnownRoutes.Trip trip = knownRoutes.tripOf(params);
		RouteCalculationResult known = isFollowingMode() ? null : knownRoutes.find(trip);
		if (known != null) {
			synchronized (routingHelper) {
				known.startOver();
			}
			return known;
		}
		net.osmand.plus.mine.ways.OnlineWays online = getOnlineWays();
		RouteCalculationResult result = online == null ? routingHelper.getProvider().calculateRouteImpl(params)
				: online.find(params, mayAsk, () -> routingHelper.getProvider().calculateRouteImpl(params));
		if (!params.calculationProgress.isCancelled) {
			knownRoutes.keep(trip, result);
		}
		return result;
	}

	/**
	 * Mapsand: whoever asks for a way while the app still starts waits for what finds one: the maps, the borders of the countries and the rules of the roads.
	 * OsmAnd found no way then, and nobody asked again for a trip that is only planned.
	 */
	private void awaitStart(@NonNull RouteCalculationProgress progress) {
		long begun = SystemClock.elapsedRealtime();
		boolean hasWaited = false;
		while (!isStarted() && !progress.isCancelled
				&& (app.isApplicationInitializing() || SystemClock.elapsedRealtime() - begun < MOST_START_MILLIS)) {
			hasWaited = true;
			SystemClock.sleep(START_LOOK_MILLIS);
		}
		if (hasWaited) {
			LOG.info("Directions: a way has waited " + (SystemClock.elapsedRealtime() - begun) + " ms for the app's start");
		}
	}

	/** Mapsand: the borders are read after the maps, the rules on a thread of their own. */
	private boolean isStarted() {
		try {
			return PlatformUtil.getOsmandRegions() != null && app.getAppInitializer().isRoutingConfigInitialized();
		} catch (IOException e) {
			LOG.warn("getOsmandRegions", e);
			return true;
		}
	}

	/** Mapsand: something has changed that they all go by. */
	void forgetKnownRoutes() {
		knownRoutes.forget();
	}

	/** Mapsand: whoever has left the planned way by now gets a new one at once, see LEAST_REST_MILLIS. */
	void beginTrip() {
		forgetKnownRoutes();
		evalWaitInterval = 0;
	}

	void startRouteCalculationThread(RouteCalculationParams params, boolean paramsChanged, boolean updateProgress) {
		stopAsides(params); // Mapsand: the trip's own route comes first
		synchronized (routingHelper) {
			getSettings().LAST_ROUTE_APPLICATION_MODE.set(getAppMode());
			RouteRecalculationTask newTask = new RouteRecalculationTask(this,
					params, paramsChanged, updateProgress);
			lastTask = newTask;
			onRouteCalculationStart(params);
			if (updateProgress) {
				updateProgressWithDelay(params);
			}
			Future<?> future = executor.submit(newTask);
			tasksMap.put(future, newTask);
		}
	}

	public void recalculateRouteInBackground(Location start, LatLon end, List<LatLon> intermediates,
	                                         GPXRouteParamsBuilder gpxRoute, RouteCalculationResult previousRoute,
	                                         boolean paramsChanged, boolean onlyStartPointChanged) {
		if (start == null || end == null) {
			return;
		}
		if (memoryLimitExceeded && onlyStartPointChanged) {
			return; // the same route would be stopped again: wait for the target points or the settings to change
		}
		// Mapsand: OsmAnd gave up here while the app still starts, see awaitStart
		// do not evaluate very often
		if ((!isRouteBeingCalculated() && System.currentTimeMillis() - lastTimeEvaluatedRoute > evalWaitInterval)
				|| paramsChanged || !onlyStartPointChanged) {
			if (System.currentTimeMillis() - lastTimeEvaluatedRoute < RECALCULATE_THRESHOLD_CAUSING_FULL_RECALCULATE_INTERVAL) {
				recalculateCountInInterval++;
			}
			ApplicationMode mode = getAppMode();
			RouteCalculationParams params = new RouteCalculationParams();
			params.start = start;
			params.end = end;
			params.intermediates = intermediates;
			if (gpxRoute != null) {
				params.gpxRoute = gpxRoute.build(app, end);
			} else {
				params.gpxRoute = null;
			}
			params.onlyStartPointChanged = onlyStartPointChanged;
			if (recalculateCountInInterval < RECALCULATE_THRESHOLD_COUNT_CAUSING_FULL_RECALCULATE
					|| (gpxRoute != null && isDeviatedFromRoute())) {
				params.previousToRecalculate = previousRoute;
			} else {
				recalculateCountInInterval = 0;
			}
			params.leftSide = getSettings().DRIVING_REGION.get().leftHandDriving;
			params.fast = getSettings().FAST_ROUTE_MODE.getModeValue(mode);
			params.mode = mode;
			params.ctx = app;
			boolean updateProgress = false;
			if (params.mode.getRouteService() == RouteService.OSMAND) {
				params.calculationProgress = new RouteCalculationProgress();
				updateProgress = true;
			}
			if (getLastProjection() != null) {
				params.currentLocation = getLastFixedLocation();
			}
			if (params.mode.getRouteService() == RouteService.ONLINE) {
				OnlineRoutingEngine engine = app.getOnlineRoutingHelper().getEngineByKey(params.mode.getRoutingProfile());
				if (engine != null) {
					engine.updateRouteParameters(params, paramsChanged ? previousRoute : null);
				}
			}
			startRouteCalculationThread(params, paramsChanged, updateProgress);
		}
	}

	void updateProgressWithDelay(RouteCalculationParams params) {
		app.runInUIThread(() -> {
			updateProgressInUIThread(params);
		}, 300);
	}

	private void updateProgressInUIThread(RouteCalculationParams params) {
		Collection<RouteCalculationProgressListener> listeners = params.calculationProgressListener != null
				? Collections.singletonList(params.calculationProgressListener)
				: calculationProgressListeners;
		boolean isRouteBeingCalculated = !Algorithms.isEmpty(listeners);
		for (RouteCalculationProgressListener listener : listeners) {
			isRouteBeingCalculated &= onRouteCalculationUpdate(listener, params);
		}
		if (isRouteBeingCalculated) {
			updateProgressWithDelay(params);
		}
	}

	private void onRouteCalculationStart(@NonNull RouteCalculationParams params) {
		if (params.calculationProgressListener != null) {
			params.calculationProgressListener.onCalculationStart();
		} else {
			for (RouteCalculationProgressListener listener : calculationProgressListeners) {
				listener.onCalculationStart();
			}
		}
	}

	private boolean onRouteCalculationUpdate(@NonNull RouteCalculationProgressListener progressRoute,
	                                         @NonNull RouteCalculationParams params) {
		RouteCalculationProgress calculationProgress = params.calculationProgress;
		if (isRouteBeingCalculated()) {
			if (lastTask != null && lastTask.params == params) {
				progressRoute.onUpdateCalculationProgress((int) calculationProgress.getLinearProgress());
				if (calculationProgress.requestPrivateAccessRouting) {
					progressRoute.onRequestPrivateAccessRouting();
				}
				return true;
			}
		} else {
			if (calculationProgress.requestPrivateAccessRouting) {
				progressRoute.onRequestPrivateAccessRouting();
			}
			progressRoute.onCalculationFinish();
		}
		return false;
	}

	private void onRouteCalculationFinish(@NonNull RouteCalculationParams params) {
		if (params.calculationProgressListener != null) {
			params.calculationProgressListener.onCalculationFinish();
		} else {
			for (RouteCalculationProgressListener listener : calculationProgressListeners) {
				listener.onCalculationFinish();
			}
		}
	}

	protected boolean isCurrentSlowRoutingActive() {
		return lastTask != null
				&& lastTask.params.calculationProgress != null
				&& lastTask.params.calculationProgress.isSlowRoutingActive();
	}

	protected boolean hasCurrentMissingMaps() {
		return lastTask != null
				&& lastTask.params.calculationProgress != null
				&& lastTask.params.calculationProgress.hasMixedOrMissingMaps() && !isLooking(); // Mapsand
	}

	@Nullable
	protected FastRoutingState.Status getCurrentFastRoutingComplication() {
		return lastTask != null && lastTask.params.calculationProgress != null && !isLooking() // Mapsand
				? lastTask.params.calculationProgress.getFastRoutingStatus() : null;
	}

	@Nullable
	protected MissingMapsCalculationResult getCurrentMissingMapsCalculationResult() {
		return lastTask != null && lastTask.params.calculationProgress != null ?
				lastTask.params.calculationProgress.missingMapsCalculationResult : null;
	}

	private class RouteRecalculationTask implements Runnable {

		private final RouteRecalculationHelper routingThreadHelper;
		private final RoutingHelper routingHelper;
		private final RouteCalculationParams params;
		private final boolean paramsChanged;
		private final boolean updateProgress;

		String routeCalcError;
		String routeCalcErrorShort;
		int evalWaitInterval;

		public RouteRecalculationTask(@NonNull RouteRecalculationHelper routingThreadHelper,
									  @NonNull RouteCalculationParams params, boolean paramsChanged,
									  boolean updateProgress) {
			this.routingThreadHelper = routingThreadHelper;
			this.routingHelper = routingThreadHelper.routingHelper;
			this.params = params;
			this.paramsChanged = paramsChanged;
			this.updateProgress = updateProgress;
			if (params.calculationProgress == null) {
				params.calculationProgress = new RouteCalculationProgress();
			}
		}

		public boolean isParamsChanged() {
			return paramsChanged;
		}

		public void stopCalculation() {
			params.calculationProgress.isCancelled = true;
			params.calculationProgress.memoryLimitExceeded = false; // a stop requested here wins over a stop by the memory guard
		}

		private OsmandSettings getSettings() {
			return routingHelper.getSettings();
		}

		private void showMixedMapsWarning(@NonNull OsmandApplication app, @Nullable RouteCalculationResult prev,
		                                  @NonNull RouteCalculationResult res) {
			List<WorldRegion> maps = getMapsToUpdate(res);
			if (res.isCalculated() && params.calculationProgress.getFastRoutingStatus() == FastRoutingState.Status.SUCCESS
					&& !Algorithms.isEmpty(maps) && !maps.equals(getMapsToUpdate(prev))) {
				List<String> names = new ArrayList<>();
				for (WorldRegion region : maps) {
					names.add(region.getLocaleName());
				}
				app.showToastMessage(R.string.route_calculation_fast_mixed_maps_warning, TextUtils.join(", ", names));
			}
		}

		@Nullable
		private List<WorldRegion> getMapsToUpdate(@Nullable RouteCalculationResult route) {
			MissingMapsCalculationResult result = route != null ? route.getMissingMapsCalculationResult() : null;
			return result != null ? result.getMapsToUpdate() : null;
		}

		@Override
		public void run() {
			if (!updateProgress) {
				updateProgressWithDelay(params);
			}
			RouteProvider provider = routingHelper.getProvider();
			OsmandSettings settings = getSettings();
			// Mapsand: one that is known already is taken, and one that a server has found
			RouteCalculationResult res = routingThreadHelper.findRoute(params, params.alternateResultListener == null);
			routingHelper.getApplication().getMemoryLog().onRouteCalculated();
			if (params.calculationProgress.isCancelled && !params.calculationProgress.memoryLimitExceeded) {
				return; // stopped by stopCalculation() or the caller; a stop by NativeRoutingMemoryGuard is an error to show
			}
			boolean onlineSourceWithoutInternet = !res.isCalculated() &&
					params.mode.getRouteService().isOnline() && !settings.isInternetConnectionAvailable();
			if (onlineSourceWithoutInternet && settings.GPX_ROUTE_CALC_OSMAND_PARTS.get()) {
				if (params.previousToRecalculate != null && params.previousToRecalculate.isCalculated()) {
					res = provider.recalculatePartOfflineRoute(res, params);
				}
			}
			RouteCalculationResult prev = routingHelper.getRoute();
			OsmandApplication app = routingHelper.getApplication();
			if (res.isCalculated() || res.hasMissingMaps()) {
				if (params.alternateResultListener != null) {
					params.alternateResultListener.onRouteCalculated(res);
				} else {
					if (!routingHelper.setRoute(res, params.calculationProgress)) {
						return; // stopped while waiting for a location update, e.g. one that reached the destination
					}
					int waited = routingThreadHelper.evalWaitInterval; // Mapsand
					routingThreadHelper.setNewRoute(prev, res, params.start);
					showMixedMapsWarning(app, prev, res);
					if (routingThreadHelper.isTold(res)) { // Mapsand: the phone found none
						app.getSettings().IGNORE_MISSING_MAPS = false;
						if (params.onlyStartPointChanged) {
							evalWaitInterval = routingThreadHelper.isFollowingMode()
									? Math.min(Math.max(LEAST_REST_MILLIS, waited * 2), MOST_REST_MILLIS) : MOST_REST_MILLIS;
						}
					}
				}
			} else {
				if (params.alternateResultListener == null) { // only the navigation route is recalculated on location updates
					routingThreadHelper.memoryLimitExceeded = params.calculationProgress.memoryLimitExceeded;
				}
				evalWaitInterval = Math.max(3000, routingThreadHelper.evalWaitInterval * 3 / 2); // for Issue #3899
				evalWaitInterval = Math.min(evalWaitInterval, 120000);
				if (onlineSourceWithoutInternet) {
					routeCalcError = app.getString(R.string.error_calculating_route)
							+ ":\n" + app.getString(R.string.internet_connection_required_for_online_route);
					routeCalcErrorShort = app.getString(R.string.error_calculating_route);
					app.showToastMessage(routeCalcError);
				} else {
					String last = routingThreadHelper.lastRouteCalcError; // Mapsand
					if (res.getErrorMessage() != null) {
						routeCalcError = app.getString(R.string.error_calculating_route) + ":\n" + res.getErrorMessage();
						routeCalcErrorShort = app.getString(R.string.error_calculating_route);
					} else {
						routeCalcError = app.getString(R.string.empty_route_calculated);
						routeCalcErrorShort = app.getString(R.string.empty_route_calculated);
					}
					app.getSettings().IGNORE_MISSING_MAPS = false; // reset on routing error
					// Mapsand: once is enough while it goes on trying. The card of the directions has our own words for it, and is asked for again by itself
					boolean isSaid = routingHelper.isRoutePlanningMode() ? last != null : params.onlyStartPointChanged && routeCalcError.equals(last);
					if (!isSaid) {
						app.showToastMessage(routeCalcError);
					}
				}
			}
			if (!updateProgress) {
				app.runInUIThread(() -> routingThreadHelper.onRouteCalculationFinish(params));
			}
			app.getNotificationHelper().refreshNotification(NAVIGATION);
		}
	}

	private class RouteRecalculationExecutor extends ThreadPoolExecutor {

		public RouteRecalculationExecutor() {
			super(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
		}

		protected void afterExecute(Runnable r, Throwable t) {
			super.afterExecute(r, t);
			RouteRecalculationTask task = null;
			synchronized (routingHelper) {
				if (r instanceof Future<?>) {
					task = tasksMap.remove(r);
				}
			}
			// Mapsand: one that was given up says nothing: who drives beside the way, now off it and now on it, would ask the server each time
			boolean isGivenUp = task != null && task.params.calculationProgress.isCancelled
					&& !task.params.calculationProgress.memoryLimitExceeded && isTold(routingHelper.getRoute());
			if (t == null && task != null && !isGivenUp) {
				evalWaitInterval = task.evalWaitInterval;
				lastRouteCalcError = task.routeCalcError;
				lastRouteCalcErrorShort = task.routeCalcErrorShort;
			}
			if (task != null) { // Mapsand: a route beside the trip's own does not count
				lastTimeEvaluatedRoute = System.currentTimeMillis();
			}
		}
	}
}
