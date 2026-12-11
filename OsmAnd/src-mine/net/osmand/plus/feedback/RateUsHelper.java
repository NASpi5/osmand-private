package net.osmand.plus.feedback;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.activities.MapActivity;

/**
 * Private fork: replaces the version that uses Play in-app review (see mine.gradle).
 * Never asks for a rating.
 */
public class RateUsHelper {

	public void storeRateResult(@Nullable FragmentActivity activity) {
	}

	public void updateState(@Nullable RateUsState state) {
	}

	public static boolean shouldShowRateDialog(OsmandApplication app) {
		return false;
	}

	public static void showRateDialog(@NonNull MapActivity mapActivity) {
	}
}
