package net.osmand.plus.inapp;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.Version;
import net.osmand.plus.inapp.InAppPurchases.InAppPurchase.PurchaseOrigin;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.util.Algorithms;

import java.lang.ref.WeakReference;
import java.util.Map;

/**
 * Private fork: replaces the Play Billing version in src-google (see mine.gradle).
 * Nothing can be bought here. Paid features are on because the app name contains "~".
 */
public class InAppPurchaseHelperImpl extends InAppPurchaseHelper {

	public InAppPurchaseHelperImpl(OsmandApplication ctx) {
		super(ctx);
		purchases = new InAppPurchasesImpl(ctx);
	}

	/** OsmAnd's server knows this phone from its cloud, or by a code that somebody has typed in. Without either there is nothing to ask it for. */
	private boolean hasAccount() {
		OsmandSettings settings = ctx.getSettings();
		return !Algorithms.isEmpty(settings.BACKUP_DEVICE_ID.get()) || !Algorithms.isEmpty(settings.BACKUP_ACCESS_TOKEN.get())
				|| !Algorithms.isEmpty(settings.BILLING_USER_ID.get()) || !Algorithms.isEmpty(settings.BACKUP_PROMOCODE.get());
	}

	@Override
	public boolean needRequestInventory() {
		return hasAccount() && super.needRequestInventory();
	}

	@Override
	public boolean needRequestPromo() {
		return hasAccount() && super.needRequestPromo();
	}

	/** OsmAnd asks what has been bought at each start of the app and on several of its screens. By a tap it may go on doing so. */
	@Override
	public void requestInventory(boolean userRequested) {
		if (userRequested || hasAccount()) {
			super.requestInventory(userRequested);
		}
	}

	/** Not for how many days the phone has had the app, how often that was started, where it came from and a number for this very phone. */
	@Override
	protected void addUserInfo(Map<String, String> parameters) {
		parameters.put("version", Version.getVersionForServers(ctx));
		parameters.put("lang", ctx.getLanguage());
	}

	@Override
	public boolean isPurchasedLocalFullVersion() {
		return false;
	}

	@Override
	public boolean isPurchasedLocalDeepContours() {
		return false;
	}

	@Override
	public boolean isSubscribedToLocalLiveUpdates() {
		return false;
	}

	@Override
	public boolean isSubscribedToLocalOsmAndPro() {
		return false;
	}

	@Override
	public boolean isSubscribedToLocalMaps() {
		return false;
	}

	@Override
	public void isInAppPurchaseSupported(@NonNull Activity activity, @Nullable InAppPurchaseInitCallback callback) {
		if (callback != null) {
			callback.onSuccess();
		}
	}

	@NonNull
	@Override
	public String getPlatform() {
		return PLATFORM_GOOGLE;
	}

	// Not reached: exec() returns early for developer versions
	@Override
	protected void execImpl(@NonNull InAppPurchaseTaskType taskType, @NonNull InAppCommand command) {
		stop(true);
	}

	@Override
	public void purchaseFullVersion(@NonNull Activity activity) {
	}

	@Override
	public void purchaseDepthContours(@NonNull Activity activity) {
	}

	@Override
	public void purchaseContourLines(@NonNull Activity activity) {
	}

	@Override
	public void manageSubscription(@NonNull Context ctx, @Nullable String sku, @Nullable PurchaseOrigin origin) {
	}

	@Override
	protected InAppCommand getPurchaseSubscriptionCommand(WeakReference<Activity> activity, String sku, String userInfo) {
		return null;
	}

	@Override
	protected InAppCommand getRequestInventoryCommand(boolean userRequested) {
		return null;
	}

	@Override
	protected boolean isBillingManagerExists() {
		return false;
	}

	@Override
	protected boolean isLocalBillingUnavailable() {
		return true;
	}

	@Override
	protected void destroyBillingManager() {
	}
}
