package com.android.billingclient.api;

/**
 * Private fork: stands in for the Play Billing class so that upstream's InAppPurchasesImpl
 * compiles unmodified without the billing library. Never instantiated.
 */
public abstract class ProductDetails {

	public abstract String getProductId();

	public abstract String getTitle();

	public abstract String getDescription();
}
