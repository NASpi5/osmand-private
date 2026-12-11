package net.osmand.plus.inapp;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.inapp.InAppPurchases.InAppPurchase.PurchaseOrigin;

import java.lang.ref.WeakReference;

/**
 * Private fork: replaces the Play Billing version in src-google (see mine.gradle).
 * Nothing can be bought here. Paid features are on because the app name contains "~".
 */
public class InAppPurchaseHelperImpl extends InAppPurchaseHelper {

	public InAppPurchaseHelperImpl(OsmandApplication ctx) {
		super(ctx);
		purchases = new InAppPurchasesImpl(ctx);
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
