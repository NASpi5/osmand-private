package net.osmand.plus.helpers;

import androidx.annotation.NonNull;

import net.osmand.plus.OsmandApplication;

/**
 * Private fork: replaces the Play services version (see mine.gradle). Upstream still picks this
 * class by default, so it has to exist, but location comes from the Android API.
 */
public class GmsLocationServiceHelper extends AndroidApiLocationServiceHelper {

	public GmsLocationServiceHelper(@NonNull OsmandApplication app) {
		super(app);
	}
}
