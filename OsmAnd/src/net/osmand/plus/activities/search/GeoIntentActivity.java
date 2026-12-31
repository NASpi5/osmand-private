package net.osmand.plus.activities.search;

import android.app.ProgressDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;

import net.osmand.PlatformUtil;
import net.osmand.data.Amenity;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.OsmandListActivity;
import net.osmand.plus.mine.map.MapScreenPlugin;
import net.osmand.plus.mine.place.LinkPartsKt;
import net.osmand.plus.mine.place.SearchLink;
import net.osmand.plus.mine.place.WayLink;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.util.Algorithms;
import net.osmand.util.GeoParsedPoint;
import net.osmand.util.GeoPointParserUtil;

import org.apache.commons.logging.Log;

import java.util.List;

public class GeoIntentActivity extends OsmandListActivity {

	private static final Log LOG = PlatformUtil.getLog(GeoIntentActivity.class);

	private ProgressDialog progressDialog;
	// Mapsand: the zoom of a place opened from a link that gives none
	private static final int PLACE_ZOOM = 16;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.search_address_offline);

		ActionBar actionBar = getSupportActionBar();
		if (actionBar != null) {
			actionBar.setTitle(R.string.search_osm_offline);
		}

		Intent intent = getIntent();
		if (intent != null) {
			ProgressDialog progress = ProgressDialog.show(this, getString(R.string.searching),
					getString(R.string.searching_address));
			GeoIntentTask task = new GeoIntentTask(intent, progress);

			progress.setOnCancelListener(dialog -> {
				task.cancel(true);
				// Mapsand: there is nothing on this screen without it
				finish();
			});
			progress.setCancelable(true);

			OsmAndTaskManager.executeTask(task);
			setIntent(null);
		}
	}

	private class GeoIntentTask extends AsyncTask<Void, Void, List<GeoParsedPoint>> {

		private final Intent intent;
		private final ProgressDialog progress;
		// Mapsand: the map's place for the link, found off the UI thread, and the link's name for it
		@Nullable
		private Amenity place;
		@Nullable
		private String placeName;
		// Mapsand: words to look for, and the spot that came with them: "geo:51.5,-0.12?q=..."
		@Nullable
		private String words;
		@Nullable
		private LatLon spot;
		// Mapsand: the way that the link asks for, which the map's screen opens
		@Nullable
		private WayLink way;
		// Mapsand: what to say of a short link that nobody has followed, and of one without a place
		private int unread;

		private GeoIntentTask(@NonNull Intent intent, @Nullable ProgressDialog progress) {
			this.intent = intent;
			this.progress = progress;
		}

		/**
		 * Extracts information from geo and map intents:
		 * <p>
		 * geo:47.6,-122.3<br/>
		 * geo:47.6,-122.3?z=11<br/>
		 * geo:0,0?q=34.99,-106.61(Treasure)<br/>
		 * geo:0,0?q=1600+Amphitheatre+Parkway%2C+CA<br/>
		 *
		 * @param uri The intent uri
		 * @return
		 */
		@Override
		protected List<GeoParsedPoint> doInBackground(Void... nothing) {
			try {
				// Mapsand: until the maps are open, which is all that the place of a link is read from. A link
				// opened while the app was not running waited behind this screen's dialog for the whole of the
				// app's start: seconds, the last of them for OsmAnd's own renderer, which the new map engine
				// does not use. The rest of the start goes on behind the map, as after a start from the launcher
				boolean starting = app.isApplicationInitializing();
				while (app.isApplicationInitializing() && !app.getResourceManager().isIndexesLoadedOnStart()) {
					Thread.sleep(50);
				}
				Uri uri = intent.getData();
				if (uri != null) {
					String url = uri.toString();
					// Mapsand: a short Google Maps link (maps.app.goo.gl) gives the place only in its redirect,
					// and one with plain http leads to the same link with https first
					boolean isAllowed = new net.osmand.plus.mine.privacy.OnlineHabits(app).getFollowsShortLinks();
					for (int hop = 0; isAllowed && hop < 2 && GeoPointParserUtil.isGooGlUrl(url); hop++) {
						String target = net.osmand.shared.util.PlatformUtil.INSTANCE.getNetworkAPI().resolveRedirectUrl(url);
						if (target == null) {
							break;
						}
						url = target;
					}
					if (GeoPointParserUtil.isGooGlUrl(url)) {
						unread = isAllowed ? net.osmand.plus.mine.privacy.DoorWordsKt.noConnectionText(app, R.string.mine_link_unread)
								: R.string.mine_link_switched_off;
						return null;
					}
					net.osmand.plus.mine.place.SharedPlace shared = new net.osmand.plus.mine.place.SharedPlace(app);
					// Mapsand: a way, or a search, before the parser takes it for a place
					way = PluginsHelper.isActive(MapScreenPlugin.class) ? WayLink.of(url) : null;
					SearchLink search = way != null ? null : SearchLink.of(url);
					if (search != null) {
						words = search.getWords();
						spot = search.getAt();
					}
					if (way != null || search != null) {
						return null;
					}
					List<GeoParsedPoint> points = null;
					try {
						points = GeoPointParserUtil.parsePoints(url);
					} catch (RuntimeException e) {
						// Mapsand: a percent sign in the words, or a zoom that is none. The words and the spot can be read all the same
						LOG.info("A link is not written as it should be");
					}
					// Mapsand: the place of that name by the pin, so that its sheet shows the place itself
					GeoParsedPoint first = Algorithms.isEmpty(points) ? null : points.get(0);
					if (first != null && first.isGeoPoint() && first.getLatitude() == 0 && first.getLongitude() == 0) {
						// What the parser has for "geo:0,0" and for a page of openstreetmap.org without a map
						return null;
					} else if (first != null && first.isGeoPoint()) {
						placeName = Algorithms.isEmpty(first.getLabel()) ? shared.nameIn(url) : first.getLabel();
						place = shared.find(placeName, first.getLatitude(), first.getLongitude());
						// OsmAnd opens its maps once more right after the start, and has none of them for a moment
						for (int again = 0; starting && place == null && placeName != null && again < 4; again++) {
							Thread.sleep(400);
							place = shared.find(placeName, first.getLatitude(), first.getLongitude());
						}
					} else {
						words = shared.wordsIn(url);
						if (words == null && first != null) {
							words = first.getQuery();
						}
						spot = shared.spotIn(url);
						if (spot == null && words != null && LinkPartsKt.spotOf(words) != null) {
							spot = LinkPartsKt.spotOf(words);
							words = null;
						}
						place = spot == null ? null : shared.findCalled(words, spot);
					}
					return points;
				}
			} catch (Exception e) {
				LOG.error(e);
			}
			return null;
		}

		@Override
		protected void onPostExecute(List<GeoParsedPoint> points) {
			if (progress != null && progress.isShowing()) {
				try {
					progress.dismiss();
				} catch (Exception e) {
					LOG.error(e);
				}
			}
			boolean isAsked = !Algorithms.isBlank(words);
			boolean isPlaced = !Algorithms.isEmpty(points) && points.get(0) != null && points.get(0).isGeoPoint();
			if (unread == 0 && way == null && !isPlaced && !isAsked && spot == null) {
				unread = R.string.mine_link_no_place;
			}
			if (unread != 0) {
				// Mapsand: nobody has said where a short link leads, or it leads to no place. It left an empty screen
				app.showToastMessage(unread);
				MapActivity.launchMapActivityMoveToTop(GeoIntentActivity.this);
				GeoIntentActivity.this.finish();
				return;
			}
			try {
				GeoParsedPoint point = Algorithms.isEmpty(points) ? null : points.get(0);
				MapScreenPlugin mine = PluginsHelper.getActivePlugin(MapScreenPlugin.class);
				if (way == null && mine != null) {
					// Mapsand: one of an earlier link may still wait for the map
					mine.setLinkedWay(null);
					mine.setPlaceHandedOver(true);
				}
				if (way != null && mine != null) {
					mine.setLinkedWay(way);
				} else if (point != null && point.isGeoPoint()) {
					// Mapsand: close up, as Google Maps opens a place, unless the link gives a zoom
					int zoom = point.getZoom() != GeoParsedPoint.NO_ZOOM ? point.getZoom()
							: Math.max(settings.getLastKnownMapZoom(), PLACE_ZOOM);
					if (place != null) {
						settings.setMapLocationToShow(place.getLocation().getLatitude(), place.getLocation().getLongitude(),
								zoom, new net.osmand.plus.mine.place.SharedPlace(app).describe(place), true, place);
					} else {
						PointDescription pd = new PointDescription(point.getLatitude(), point.getLongitude());
						if (!Algorithms.isEmpty(placeName)) {
							pd.setName(placeName);
						}
						settings.setMapLocationToShow(point.getLatitude(), point.getLongitude(), zoom, pd);
					}
				} else if (place != null) {
					// Mapsand: the words are the name of a place right there
					settings.setMapLocationToShow(place.getLocation().getLatitude(), place.getLocation().getLongitude(),
							PLACE_ZOOM, new net.osmand.plus.mine.place.SharedPlace(app).describe(place), true, place);
				} else if (isAsked) {
					if (spot != null) {
						// Mapsand: they are looked for around there
						settings.setMapLocationToShow(spot.getLatitude(), spot.getLongitude(), PLACE_ZOOM);
					}
					settings.setSearchRequestToShow(words);
				} else if (spot != null) {
					settings.setMapLocationToShow(spot.getLatitude(), spot.getLongitude(), PLACE_ZOOM,
							new PointDescription(spot.getLatitude(), spot.getLongitude()));
				}
				MapActivity.launchMapActivityMoveToTop(GeoIntentActivity.this);
				GeoIntentActivity.this.finish();
			} catch (Exception e) {
				LOG.error(e);
				GeoIntentActivity.this.finish();
			}
		}
	}

	@Override
	protected void onStop() {
		dismiss();
		super.onStop();
	}

	private void dismiss() {
		if (progressDialog != null) {
			progressDialog.dismiss();
			progressDialog = null;
		}
	}

	@Override
	public String getAnalyticsScreen() {
		return "geo_intent";
	}
}
