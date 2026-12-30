package net.osmand.plus.routepreparationmenu;

import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentManager;

import net.osmand.data.QuadRect;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.ContextMenuFragment;
import net.osmand.plus.download.DownloadIndexesThread.DownloadEvents;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.mapcontextmenu.MenuController.MenuState;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.track.fragments.TrackSelectSegmentBottomSheet.OnSegmentSelectedListener;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.InsetTarget;
import net.osmand.plus.utils.InsetTargetsCollection;
import net.osmand.plus.widgets.TextViewExProgress;
import net.osmand.shared.gpx.GpxFile;

public class MapRouteInfoMenuFragment extends ContextMenuFragment
		implements OnSegmentSelectedListener, DownloadEvents {
	public static final String TAG = MapRouteInfoMenuFragment.class.getName();

	@Nullable
	private MapRouteInfoMenu menu;
	private FrameLayout bottomContainer;
	private View modesLayoutToolbar;
	private View modesLayoutToolbarContainer;
	private View modesLayoutListContainer;
	private View modesLayout;

	private int menuTitleHeight;
	// Mapsand: takes the sheet to its place (mine.map.SheetSwap)
	@Nullable
	private net.osmand.plus.mine.map.SheetGlide glide;
	// Mapsand: the finger on it, on an upright screen
	@Nullable
	private net.osmand.plus.mine.map.SheetHand hand;
	private final OnSheet onSheet = new OnSheet();
	private boolean hasNewState;
	/** Mapsand: what the bar over the page was last made for */
	private int toolbarPlace = Integer.MIN_VALUE;

	@Override
	public int getMainLayoutId() {
		return R.layout.plan_route_info;
	}

	@Override
	public int getTopViewId() {
		return R.id.route_menu_top_shadow_all;
	}

	@Override
	@IdRes
	protected int getToolbarViewId() {
		return R.id.route_menu_top_shadow_all;
	}

	@Override
	public int getHeaderViewHeight() {
		return menuTitleHeight;
	}

	@Override
	public boolean isHeaderViewDetached() {
		return true;
	}

	@Override
	public int getToolbarHeight() {
		return 0;
	}

	@Override
	public int getInitialMenuState() {
		if (menu != null) {
			if (isPortrait()) {
				return menu.getInitialMenuStatePortrait();
			} else {
				return menu.getInitialMenuState();
			}
		}
		return super.getInitialMenuState();
	}

	@Override
	public int getSupportedMenuStates() {
		if (menu != null) {
			return menu.getSupportedMenuStates();
		}
		return super.getSupportedMenuStates();
	}

	@Override
	public int getSupportedMenuStatesPortrait() {
		if (menu != null) {
			return menu.getSupportedMenuStatesPortrait();
		}
		return super.getSupportedMenuStatesPortrait();
	}

	@Override
	public boolean resolveNightMode() {
		// Follow the current profile like MapRouteInfoMenu, which paints the rest of this view
		return app.getDaynightHelper().isNightMode(settings.getApplicationMode(), getThemeUsageContext());
	}

	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
	                         Bundle savedInstanceState) {
		MapActivity mapActivity = requireMapActivity();
		menu = mapActivity.getMapRouteInfoMenu();

		View view = super.onCreateView(inflater, container, savedInstanceState);
		if (view != null) {
			bottomContainer = view.findViewById(R.id.bottom_container);
			modesLayoutToolbar = view.findViewById(R.id.modes_layout_toolbar);
			modesLayoutToolbarContainer = view.findViewById(R.id.modes_layout_toolbar_container);
			modesLayoutListContainer = view.findViewById(R.id.modes_layout_list_container);
			modesLayout = view.findViewById(R.id.modes_layout);

			net.osmand.plus.mine.map.MapScreenPlugin screen = getMapScreen();
			glide = screen == null ? null : screen.sheetGlide(mapActivity, getMainView(), getTopView(), view.findViewById(R.id.control_buttons),
					new int[] {R.id.modes_layout, R.id.mine_directions_summary, R.id.mine_directions_foot, R.id.route_menu_cards_container},
					savedInstanceState == null && glide == null, this::onGlideEnd, this::updateToolbar);
			hand = null;
			toolbarPlace = Integer.MIN_VALUE;
			if (glide != null && isPortrait()) {
				net.osmand.plus.mine.place.SheetLayout sheet = (net.osmand.plus.mine.place.SheetLayout) getMainView();
				hand = new net.osmand.plus.mine.map.SheetHand(sheet, glide, onSheet);
				sheet.setListener(null);
				sheet.setOnTouchListener(null);
				sheet.setHand(hand);
				((net.osmand.plus.mine.place.SheetBar) modesLayoutToolbar).setSheet(sheet, hand);
			}

			// Mapsand: the map beside the sheet hears of each touch there and can be moved, as in Google Maps; what a
			// tap does is for its layers (mine.directions.OtherRoutesLayer). OsmAnd closes the sheet at any touch
			if (screen == null) {
				view.setOnClickListener(v -> dismiss());
			}

			buildBottomView();

			if (!isPortrait()) {
				view.findViewById(R.id.app_modes_fold_container).setVisibility(View.GONE);
				int widthNoShadow = getLandscapeNoShadowWidth();
				modesLayoutToolbar.setLayoutParams(new FrameLayout.LayoutParams(widthNoShadow, ViewGroup.LayoutParams.WRAP_CONTENT));
				FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(widthNoShadow, ViewGroup.LayoutParams.WRAP_CONTENT);
				params.gravity = Gravity.BOTTOM | Gravity.START;
				view.findViewById(R.id.control_buttons).setLayoutParams(params);
				View appModesView = view.findViewById(R.id.app_modes);
				AndroidUtils.setPadding(appModesView, 0, 0, appModesView.getPaddingRight(), 0);
			}
		}
		return view;
	}

	@Override
	public InsetTargetsCollection getInsetTargets() {
		InsetTargetsCollection collection = super.getInsetTargets();
		collection.add(InsetTarget.createLeftSideContainer(true, R.id.control_buttons));
		collection.add(InsetTarget.createBottomContainer(R.id.bottom_buttons_container).landscapeLeftSided(true));
		collection.add(InsetTarget.createLeftSideContainer(true, true, modesLayoutToolbar));
		return collection;
	}

	@Override
	public void onResume() {
		super.onResume();
		if (menu == null) {
			dismiss();
			return;
		}
		updateInfo();
		View mainView = getMainView();
		if (mainView != null) {
			View progressBar = mainView.findViewById(R.id.progress_bar);
			RoutingHelper routingHelper = app.getRoutingHelper();
			boolean progressVisible = progressBar != null && progressBar.getVisibility() == View.VISIBLE;
			boolean routeCalculating = routingHelper.isRouteBeingCalculated() || app.getTransportRoutingHelper().isRouteBeingCalculated();
			if (progressVisible && !routeCalculating) {
				hideRouteCalculationProgressBar();
				openMenuHalfScreen();
			} else if (!progressVisible && routeCalculating && !routingHelper.isOsmandRouting()) {
				updateRouteCalculationProgress(0);
			}
		}
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			mapActivity.getWidgetsVisibilityHelper().hideWidgets();
		}
		menu.onResume();
	}

	@Override
	public void onPause() {
		super.onPause();
		if (menu != null) {
			menu.onPause();
		}
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			mapActivity.getWidgetsVisibilityHelper().showWidgets();
		}
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		if (hand != null) {
			hand.end();
		}
		if (glide != null) {
			glide.stop();
		}
		if (menu != null) {
			menu.onDismiss(this, getCurrentMenuState(), null, false);
		}
	}

	private void buildBottomView() {
		LinearLayout cardsContainer = getCardsContainer();
		if (cardsContainer != null && menu != null) {
			menu.build(cardsContainer);
		}
	}

	@Override
	protected void setViewY(int y, boolean animated, boolean adjustMapPos) {
		// Mapsand: by a glide, unless a finger takes it there
		if (glide == null || !glide.move(y, !animated)) {
			super.setViewY(y, animated, adjustMapPos);
		}
		updateToolbar();
	}

	@Override
	protected void updateMainViewLayout(int posY) {
		View view = getView();
		if (hand != null && view != null) {
			// Mapsand: as high as it is at the end of its page: it is moved then, and not laid out anew. A page that gets shorter comes down from further up
			int end = Math.min(Math.min(getMinY(), getFullScreenTopPosY()), getViewY());
			if (getMainView().getLayoutParams().height != view.getHeight() - end) {
				super.updateMainViewLayout(end);
			}
		} else {
			// Mapsand: on its way down the sheet is as high as it takes to reach the foot of the screen
			super.updateMainViewLayout(glide != null ? glide.reach(posY) : posY);
		}
		updateToolbar();
	}

	/** Mapsand: it is not to be put anywhere else as long as a finger has it, or its page runs on */
	@Override
	public boolean isMoving() {
		return hand != null ? hand.isBusy() : super.isMoving();
	}

	/** Mapsand: what is on the sheet is about to be something else */
	public void stopPage() {
		if (hand != null) {
			hand.stopRun();
		}
	}

	/** Mapsand: a tap on its head that something there has taken */
	public void onHeadTapped() {
		if (hand != null) {
			onSheet.onHeadTapped();
		}
	}

	@Override
	protected int getAimedY() {
		return glide != null ? glide.aimOr(getViewY()) : super.getAimedY();
	}

	/** Mapsand: OsmAnd takes the sheet somewhere itself, after a finger has let it go or at the tap on a button */
	@Override
	protected void animateMainView(int posY, boolean needCloseMenu, int previousMenuState, int newMenuState) {
		if (hand != null) {
			glide.carry(posY, needCloseMenu && isHideable() ? this::dismiss : null);
			return;
		}
		if (glide != null) {
			glide.leave(posY);
		}
		super.animateMainView(posY, needCloseMenu, previousMenuState, newMenuState);
	}

	/** Mapsand: the sheet is where it was to go. Cut: OsmAnd's own animation was under way, and its end is still to come */
	private void onGlideEnd(int y, boolean isCut) {
		if (hand != null) {
			updateMainViewLayout(y);
			hand.onArrival();
			onNewState();
			return;
		}
		super.updateMainViewLayout(y);
		updateToolbar();
		if (isCut) {
			runLayoutListener();
		}
	}

	/** Mapsand: what is to be done once the sheet stands at another of its heights */
	private void onNewState() {
		if (hasNewState) {
			hasNewState = false;
			doAfterMenuStateChange(0, getCurrentMenuState());
			getMainView().requestLayout();
		}
	}

	/** Mapsand: what a finger does with this sheet, and where that can be */
	private class OnSheet implements net.osmand.plus.mine.map.SheetHand.Held {

		@NonNull
		@Override
		public net.osmand.plus.mine.map.SheetStops getStops() {
			int states = getSupportedMenuStates();
			int full = getFullScreenTopPosY();
			Integer half = (states & MenuState.HALF_SCREEN) == 0 ? null : (Integer) getMenuStatePosY(MenuState.HALF_SCREEN);
			Integer low = (states & MenuState.HEADER_ONLY) == 0 ? null : (Integer) getHeaderOnlyTopY();
			int bar = getViewY() < full ? modesLayoutToolbar.getBottom() : 0;
			return new net.osmand.plus.mine.map.SheetStops(full, half, low, getMinY(), viewHeight,
					bar > 0 ? bar : getViewY() + getTopView().getBottom(), bar, getCurrentMenuState() == MenuState.FULL_SCREEN, isHideable());
		}

		@Override
		public void moveTo(int y) {
			setViewY(y, false, false);
		}

		@Override
		public void letGo(int y) {
			changeMenuState(y, false, false, true);
		}

		@Override
		public void throwAway() {
			int state = getCurrentMenuState();
			applyPosY(viewHeight, true, false, state, state, 0, true);
		}

		@Override
		public void onHeadTapped() {
			int state = getCurrentMenuState();
			if (state == MenuState.HALF_SCREEN || state == MenuState.FULL_SCREEN && getViewY() < getFullScreenTopPosY()) {
				openMenuFullScreen();
			} else {
				openMenuHalfScreen();
			}
		}

		@Override
		public void onRest() {
			hasNewState = true;
			onNewState();
		}
	}

	/** Mapsand: while a trip is planned a swipe leaves the sheet low, as in Google Maps. OsmAnd closes the directions then */
	@Override
	protected boolean isHideable() {
		RoutingHelper routingHelper = app.getRoutingHelper();
		return menu == null || !menu.hasModeTabs() || !routingHelper.isRoutePlanningMode() || routingHelper.isFollowingMode()
				|| app.getTargetPointsHelper().getPointToNavigate() == null;
	}

	@Override
	protected int applyPosY(int currentY, boolean needCloseMenu, boolean needMapAdjust, int previousMenuState, int newMenuState, int dZoom, boolean animated) {
		if (hand != null) {
			// Mapsand: a place in the page is kept, whichever height the sheet comes from
			hasNewState |= previousMenuState != newMenuState;
			previousMenuState = newMenuState;
			hand.stopRun();
		}
		if (glide != null && (hand == null || !animated)) {
			glide.stop();
		}
		int y = super.applyPosY(currentY, needCloseMenu, needMapAdjust, previousMenuState, newMenuState, dZoom, animated);
		if (hand != null && (!animated || getViewY() == y)) {
			// It is there already
			hand.onArrival();
			onNewState();
		}
		if (needMapAdjust) {
			adjustMapPosition(y);
		}
		return y;
	}

	@Override
	public int getStatusBarColorId() {
		View view = getView();
		if (view != null) {
			boolean nightMode = isNightMode();
			if (getViewY() <= getFullScreenTopPosY() || !isPortrait()) {
				if (!nightMode) {
					AndroidUiHelper.setStatusBarContentColor(view, true);
				}
				if (menu != null && menu.hasModeTabs()) {
					// Mapsand: the sheet goes on up to the edge of the screen, see applyDayNightMode
					return ColorUtilities.getCardAndListBackgroundColorId(nightMode);
				}
				return ColorUtilities.getDividerColorId(nightMode);
			} else if (!nightMode) {
				AndroidUiHelper.setStatusBarContentColor(view, false);
			}
		}
		return -1;
	}

	public boolean getContentStatusBarNightMode() {
		return isNightMode();
	}

	private void updateToolbar() {
		MapActivity mapActivity = getMapActivity();
		if (menu == null || mapActivity == null) {
			return;
		}
		int y = getViewY();
		if (hand != null) {
			// Mapsand: not at each step of a finger
			int place = Integer.compare(y, getFullScreenTopPosY()) * 8 + getCurrentMenuState() + (isNightMode() ? 32 : 0);
			if (place == toolbarPlace) {
				return;
			}
			toolbarPlace = place;
		}
		ViewGroup parent = (ViewGroup) modesLayout.getParent();
		if (y < getFullScreenTopPosY()) {
			if (parent != null && parent != modesLayoutToolbarContainer) {
				parent.removeView(modesLayout);
				((ViewGroup) modesLayoutToolbarContainer).addView(modesLayout);
			}
			modesLayoutToolbar.setVisibility(View.VISIBLE);
		} else {
			if (parent != null && parent != modesLayoutListContainer) {
				parent.removeView(modesLayout);
				((ViewGroup) modesLayoutListContainer).addView(modesLayout);
			}
			modesLayoutToolbar.setVisibility(View.GONE);
		}
		mapActivity.updateStatusBarColor();
		menu.updateApplicationModesOptions();
	}

	@Override
	protected void calculateLayout(View view, boolean initLayout) {
		menuTitleHeight = view.findViewById(R.id.route_menu_top_shadow_all).getHeight()
				+ view.findViewById(R.id.control_buttons).getHeight()
				- view.findViewById(R.id.buttons_shadow).getHeight();
		LinearLayout cardsContainer = getCardsContainer();
		if (menu != null && cardsContainer != null && cardsContainer.getChildCount() > 0 && menu.isRouteSelected()) {
			View topRouteCard = cardsContainer.getChildAt(0);
			View badgesView = topRouteCard.findViewById(R.id.routes_badges);
			View badgesPaddingView = topRouteCard.findViewById(R.id.badges_padding);
			int paddingHeight = badgesPaddingView != null ? badgesPaddingView.getHeight() : 0;
			menuTitleHeight += badgesView != null ? badgesView.getBottom() + paddingHeight : 0;
		}
		super.calculateLayout(view, initLayout);
		if (hand != null && isMoving()) {
			// Mapsand: more can be on the page by now, and the finger takes it up to there
			updateMainViewLayout(getViewY());
		}
	}

	/**
	 * Fits the route into the map part above the menu in the state the menu is in or is moving to, the same
	 * way as when the user moves the menu.
	 *
	 * @return false when there is no route to fit
	 */
	public boolean fitRouteToMap() {
		// Mapsand: a sheet that is all the way up leaves no map to fit it into. It is there once the sheet comes down
		int state = getCurrentMenuState() == MenuState.FULL_SCREEN && isPortrait() ? MenuState.HALF_SCREEN : getCurrentMenuState();
		return adjustMapPosition(getMenuStatePosY(state));
	}

	/** Mapsand */
	@Nullable
	private net.osmand.plus.mine.map.MapScreenPlugin getMapScreen() {
		return net.osmand.plus.plugins.PluginsHelper.getActivePlugin(net.osmand.plus.mine.map.MapScreenPlugin.class);
	}

	/** Mapsand: the card with the start and the destination lies over the top of the map, see RoutePoints */
	private int getCoveredTopPx() {
		net.osmand.plus.mine.map.MapScreenPlugin mine = getMapScreen();
		return mine != null ? mine.directionsTop() : 0;
	}

	/** Mapsand: without the rows of that card the sheet has room for the ways to go at half the screen */
	@Override
	public float getMiddleStateKoef() {
		return getCoveredTopPx() > 0 ? .5f : super.getMiddleStateKoef();
	}

	private boolean adjustMapPosition(int y) {
		MapActivity mapActivity = getMapActivity();
		if (menu == null || menu.isSelectFromMap() || mapActivity == null || mapActivity.getMapView().getView() == null) {
			return false;
		}

		RoutingHelper rh = app.getRoutingHelper();
		if (rh.isRoutePlanningMode()) {
			QuadRect r = menu.getRouteRect(mapActivity);
			RotatedTileBox tb = mapActivity.getMapView().getRotatedTileBox();
			int tileBoxWidthPx = 0;
			int tileBoxHeightPx = 0;
			int coveredTopPx = 0;

			if (!isPortrait()) {
				tileBoxWidthPx = tb.getPixWidth() - getWidth();
			} else {
				// The map down to the menu card, which is drawn below the top shadow of the menu view
				int[] menuParent = new int[2];
				int[] map = new int[2];
				((View) getMainView().getParent()).getLocationOnScreen(menuParent);
				mapActivity.getMapView().getView().getLocationOnScreen(map);
				tileBoxHeightPx = menuParent[1] + y + getShadowHeight() - map[1];
				coveredTopPx = Math.min(getCoveredTopPx(), Math.max(tileBoxHeightPx / 2, 0));
				tileBoxHeightPx -= coveredTopPx;
			}
			if (r.left != 0 && r.right != 0) {
				net.osmand.plus.mine.map.MapScreenPlugin mine = getMapScreen();
				if (mine != null && mine.isFitted(mapActivity, r, tileBoxWidthPx, tileBoxHeightPx, coveredTopPx)) {
					return true; // Mapsand: a second movement to the same place would break off the first
				}
				mapActivity.getMapView().fitRectToMap(r.left, r.right, r.top, r.bottom, tileBoxWidthPx, tileBoxHeightPx,
						coveredTopPx, menu.getRoutePoints(mapActivity));
				return true;
			}
		}
		return false;
	}

	public void setBottomShadowVisible(boolean visible) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null && bottomContainer != null) {
			if (visible) {
				AndroidUtils.setForeground(mapActivity, bottomContainer, isNightMode(),
						R.drawable.bg_contextmenu_shadow, R.drawable.bg_contextmenu_shadow);
			} else {
				bottomContainer.setForeground(null);
			}
		}
	}

	public void updateInfo() {
		updateInfo(getView());
	}

	public void updateInfo(View view) {
		if (menu != null && view != null) {
			menu.updateInfo(view);
			applyDayNightMode();
			if (!isMoving()) {
				runLayoutListener();
			}
		}
	}

	public void updateLayout() {
		if (menu != null) {
			runLayoutListener();
		}
	}

	public void updateFromIcon() {
		View mainView = getMainView();
		if (menu != null && mainView != null) {
			menu.updateFromIcon(mainView);
		}
	}

	private boolean isPublicTransportMode() {
		return app.getRoutingHelper().isPublicTransportMode();
	}

	private boolean isOsmandRouting() {
		return app.getRoutingHelper().isOsmandRouting();
	}

	public void updateRouteCalculationProgress(int progress) {
		MapActivity mapActivity = getMapActivity();
		View mainView = getMainView();
		View view = getView();
		if (mapActivity == null || mainView == null || view == null) {
			return;
		}
		if (menu != null && menu.hasModeTabs()) {
			return; // Mapsand: a line under the tabs tells it, once it takes a while (mine.directions.DirectionsSheet)
		}
		boolean indeterminate = isPublicTransportMode() || !isOsmandRouting();
		ProgressBar progressBar = mainView.findViewById(R.id.progress_bar);
		if (progressBar != null) {
			if (progress == 0) {
				progressBar.setIndeterminate(indeterminate);
			}
			if (progressBar.getVisibility() != View.VISIBLE) {
				progressBar.setVisibility(View.VISIBLE);
			}
			progressBar.setProgress(progress);
		}
		ProgressBar progressBarButton = view.findViewById(R.id.progress_bar_button);
		if (progressBarButton != null) {
			if (progressBarButton.getVisibility() != View.VISIBLE) {
				progressBarButton.setVisibility(View.VISIBLE);
			}
			progressBarButton.setProgress(indeterminate ? 0 : progress);
		}
		TextViewExProgress textViewExProgress = view.findViewById(R.id.start_button_descr);
		textViewExProgress.percent = indeterminate ? 0 : progress / 100f;
		textViewExProgress.invalidate();
	}

	public void hideRouteCalculationProgressBar() {
		MapActivity mapActivity = getMapActivity();
		View mainView = getMainView();
		View view = getView();
		if (mapActivity == null || mainView == null || view == null) {
			return;
		}

		View progressBar = mainView.findViewById(R.id.progress_bar);
		if (progressBar != null) {
			progressBar.setVisibility(View.GONE);
		}
		ProgressBar progressBarButton = view.findViewById(R.id.progress_bar_button);
		if (progressBarButton != null) {
			progressBarButton.setProgress(0);
		}
		TextViewExProgress textViewExProgress = view.findViewById(R.id.start_button_descr);
		textViewExProgress.percent = 0;
	}

	public void show(@NonNull MapActivity mapActivity) {
		FragmentManager fragmentManager = mapActivity.getSupportFragmentManager();
		if (AndroidUtils.isFragmentCanBeAdded(fragmentManager, TAG)) {
			int slideInAnim = 0;
			int slideOutAnim = 0;
			if (!mapActivity.getSettings().DO_NOT_USE_ANIMATIONS.get()) {
				slideInAnim = R.anim.slide_in_bottom;
				slideOutAnim = R.anim.slide_out_bottom;
			}
			fragmentManager.beginTransaction()
					.setCustomAnimations(slideInAnim, slideOutAnim, slideInAnim, slideOutAnim)
					.add(R.id.routeMenuContainer, this, TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss();
		}
	}

	public void applyDayNightMode() {
		MapActivity ctx = getMapActivity();
		View mainView = getMainView();
		View view = getView();
		if (ctx == null || mainView == null || view == null) {
			return;
		}
		updateNightMode();

		int dividerColorId = ColorUtilities.getDividerColorId(isNightMode());
		AndroidUtils.setBackground(ctx, mainView.findViewById(R.id.dividerFromDropDown), dividerColorId);
		AndroidUtils.setBackground(ctx, mainView.findViewById(R.id.toLayoutDivider), dividerColorId);
		AndroidUtils.setBackground(ctx, mainView.findViewById(R.id.dividerButtons), dividerColorId);
		AndroidUtils.setBackground(ctx, view.findViewById(R.id.controls_divider), dividerColorId);
		AndroidUtils.setBackground(ctx, view.findViewById(R.id.app_modes_options_container), isNightMode(),
				R.drawable.route_info_trans_gradient_light, R.drawable.route_info_trans_gradient_dark);
		AndroidUtils.setBackground(ctx, view.findViewById(R.id.app_modes_fold_container), isNightMode(),
				R.drawable.route_info_trans_gradient_left_light, R.drawable.route_info_trans_gradient_left_dark);
		// Mapsand: one sheet down to the buttons, not cards on grey
		int sheetColorId = ColorUtilities.getCardAndListBackgroundColorId(isNightMode());
		AndroidUtils.setBackground(ctx, view.findViewById(R.id.modes_layout_toolbar_container), sheetColorId);
		AndroidUtils.setBackground(ctx, getBottomScrollView(), sheetColorId);
		AndroidUtils.setBackground(ctx, getCardsContainer(), sheetColorId);

		if (getTopView() != null) {
			View topView = getTopView();
			AndroidUtils.setBackground(ctx, topView, isNightMode() ? R.drawable.mine_sheet_dark : R.drawable.mine_sheet_light);
		}

		int activeColor = ContextCompat.getColor(ctx, ColorUtilities.getActiveColorId(isNightMode()));
		((TextView) view.findViewById(R.id.cancel_button_descr)).setTextColor(activeColor);
		((TextView) mainView.findViewById(R.id.from_button_description)).setTextColor(activeColor);
		((TextView) mainView.findViewById(R.id.via_button_description)).setTextColor(activeColor);
		((TextView) mainView.findViewById(R.id.to_button_description)).setTextColor(activeColor);
		((TextView) mainView.findViewById(R.id.map_options_route_button_title)).setTextColor(activeColor);

		int mainFontColor = ColorUtilities.getPrimaryTextColor(ctx, isNightMode());
		((TextView) mainView.findViewById(R.id.fromText)).setTextColor(mainFontColor);
		((TextView) mainView.findViewById(R.id.ViaView)).setTextColor(mainFontColor);
		((TextView) mainView.findViewById(R.id.toText)).setTextColor(mainFontColor);

		int descriptionColor = ContextCompat.getColor(ctx, R.color.text_color_secondary_light);
		((TextView) mainView.findViewById(R.id.fromTitle)).setTextColor(descriptionColor);
		((TextView) mainView.findViewById(R.id.ViaSubView)).setTextColor(descriptionColor);
		((TextView) mainView.findViewById(R.id.toTitle)).setTextColor(descriptionColor);

		if (menu != null) {
			menu.setupRouteCalculationProgressBar();
		}
	}

	public static boolean showInstance(@NonNull MapActivity mapActivity, int initialMenuState) {
		FragmentManager fragmentManager = mapActivity.getSupportFragmentManager();
		if (AndroidUtils.isFragmentCanBeAdded(fragmentManager, TAG)) {
			boolean portrait = AndroidUiHelper.isOrientationPortrait(mapActivity);
			int slideInAnim = 0;
			int slideOutAnim = 0;
			if (!mapActivity.getSettings().DO_NOT_USE_ANIMATIONS.get()) {
				if (portrait) {
					slideInAnim = R.anim.slide_in_bottom;
					slideOutAnim = R.anim.slide_out_bottom;
				} else {
					boolean isLayoutRtl = AndroidUtils.isLayoutRtl(mapActivity);
					slideInAnim = isLayoutRtl ? R.anim.slide_in_right : R.anim.slide_in_left;
					slideOutAnim = isLayoutRtl ? R.anim.slide_out_right : R.anim.slide_out_left;
				}
			}
			// Mapsand: it takes the place of the sheet before it, or rises from the foot of the screen (mine.map.SheetSwap)
			net.osmand.plus.mine.map.MapScreenPlugin mine =
					net.osmand.plus.plugins.PluginsHelper.getActivePlugin(net.osmand.plus.mine.map.MapScreenPlugin.class);
			if (mine != null && mine.isSheetComing(mapActivity)) {
				slideInAnim = 0;
			}
			mapActivity.getContextMenu().hideMenus();

			Bundle args = new Bundle();
			args.putInt(MENU_STATE_KEY, initialMenuState);
			MapRouteInfoMenuFragment fragment = new MapRouteInfoMenuFragment();
			fragment.setArguments(args);
			fragmentManager.beginTransaction()
					.setCustomAnimations(slideInAnim, slideOutAnim, slideInAnim, slideOutAnim)
					.add(R.id.routeMenuContainer, fragment, TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss();
			return true;
		}
		return false;
	}

	@Override
	public void onSegmentSelect(@NonNull GpxFile gpxFile, int selectedSegment) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			mapActivity.getMapActions().startNavigationForSegment(gpxFile, selectedSegment, mapActivity);
			dismiss();
		}
	}

	@Override
	public void onRouteSelected(@NonNull GpxFile gpxFile, int selectedRoute) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			mapActivity.getMapActions().startNavigationForRoute(gpxFile, selectedRoute, mapActivity);
			dismiss();
		}
	}

	@Override
	public void onUpdatedIndexesList() {
		if (menu != null) {
			menu.onUpdatedIndexesList();
		}
	}

	@Override
	public void downloadInProgress() {
		if (menu != null) {
			menu.downloadInProgress();
		}
	}

	@Override
	public void downloadHasFinished() {
		if (menu != null) {
			menu.downloadHasFinished();
		}
	}

	@Override
	public String getAnalyticsScreen() {
		return "map_route_info_menu";
	}
}