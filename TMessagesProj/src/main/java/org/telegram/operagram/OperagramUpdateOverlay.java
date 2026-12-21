package org.telegram.operagram;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsActivity;

/**
 * The in-app part of the OperaGram updater, styled and placed like Telegram
 * beta's update bar: a full-width blue strip at the very bottom of the window,
 * directly above the system navigation bar. While the APK streams in it reads
 * "Downloading... N%" with a round white cancel button at the end; once the
 * file is complete (or after a cancel) it turns into a full-width "Update"
 * button that installs the APK, or restarts the download when the file is gone.
 *
 * The bar is only shown while the app is on its main screen ({@link MainTabsActivity}
 * or {@link DialogsActivity} on top of the fragment stack); inside a chat or any
 * other fragment it is completely gone. While it is visible, {@link MainTabsActivity}
 * moves its floating bottom tab bar up by the bar's height so the tabs sit above
 * the bar instead of being covered by it.
 *
 * It lives on {@link LaunchActivity}'s root container so it stays in place
 * while fragments change, and re-attaches itself to {@link OperagramUpdateDownloader}
 * on every activity creation.
 */
public class OperagramUpdateOverlay extends FrameLayout implements OperagramUpdateDownloader.Listener {

    private static final int BAR_HEIGHT_DP = 44;
    private static final int CANCEL_TOUCH_DP = 40;
    private static final int CANCEL_CIRCLE_DP = 26;

    private final Activity activity;
    private final FrameLayout updateBar;
    private final TextView barText;
    private final FrameLayout cancelButton;
    private int bottomInset;
    private boolean listening;

    public static OperagramUpdateOverlay attach(Activity activity, ViewGroup parent) {
        if (activity == null || parent == null) {
            return null;
        }
        final OperagramUpdateOverlay overlay = new OperagramUpdateOverlay(activity);
        parent.addView(overlay, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        OperagramUpdateDownloader.addListener(overlay);
        overlay.listening = true;
        overlay.refresh();
        return overlay;
    }

    private OperagramUpdateOverlay(Activity activity) {
        super(activity);
        this.activity = activity;
        setClipChildren(false);
        setClipToPadding(false);
        setClickable(false);
        setWillNotDraw(true);

        final int blue = Theme.getColor(Theme.key_featuredStickers_addButton);
        final int textColor = Theme.getColor(Theme.key_featuredStickers_buttonText);

        // full-width strip above the navigation bar: "Downloading... N%" + cancel,
        // or the full-width "Update" button once the APK is ready
        updateBar = new FrameLayout(activity);
        final GradientDrawable barBackground = new GradientDrawable();
        barBackground.setColor(blue);
        updateBar.setBackground(barBackground);
        updateBar.setVisibility(GONE);
        updateBar.setClickable(true);
        updateBar.setFocusable(true);
        updateBar.setOnClickListener(v -> onUpdateBarClick());
        addView(updateBar, createBarLayoutParams());

        barText = new TextView(activity);
        barText.setTextColor(textColor);
        barText.setTypeface(AndroidUtilities.bold());
        barText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        barText.setGravity(Gravity.CENTER);
        barText.setSingleLine(true);
        barText.setEllipsize(TextUtils.TruncateAt.END);
        // symmetric padding keeps the text centred while clearing the cancel button at either end
        barText.setPadding(AndroidUtilities.dp(CANCEL_TOUCH_DP + 6), 0, AndroidUtilities.dp(CANCEL_TOUCH_DP + 6), 0);
        updateBar.addView(barText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));

        // round white cancel button with a blue X, at the end side of the bar
        cancelButton = new FrameLayout(activity);
        cancelButton.setBackground(Theme.createSelectorDrawable(0x40ffffff, Theme.RIPPLE_MASK_CIRCLE_20DP));
        cancelButton.setContentDescription(LocaleController.getString(R.string.OperagramUpdateCancel));
        cancelButton.setClickable(true);
        cancelButton.setFocusable(true);
        cancelButton.setOnClickListener(v -> OperagramUpdateDownloader.cancel());

        final TextView cancelGlyph = new TextView(activity);
        cancelGlyph.setText("\u2715");
        cancelGlyph.setTextColor(blue);
        cancelGlyph.setTypeface(AndroidUtilities.bold());
        cancelGlyph.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        cancelGlyph.setGravity(Gravity.CENTER);
        final GradientDrawable circleBackground = new GradientDrawable();
        circleBackground.setShape(GradientDrawable.OVAL);
        circleBackground.setColor(0xffffffff);
        cancelGlyph.setBackground(circleBackground);
        cancelButton.addView(cancelGlyph, LayoutHelper.createFrame(CANCEL_CIRCLE_DP, CANCEL_CIRCLE_DP, Gravity.CENTER));

        final FrameLayout.LayoutParams cancelParams = new FrameLayout.LayoutParams(
                AndroidUtilities.dp(CANCEL_TOUCH_DP), AndroidUtilities.dp(CANCEL_TOUCH_DP),
                (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL);
        cancelParams.leftMargin = AndroidUtilities.dp(2);
        cancelParams.rightMargin = AndroidUtilities.dp(2);
        updateBar.addView(cancelButton, cancelParams);

        setOnApplyWindowInsetsListener((v, insets) -> {
            final int bottom = insets.getSystemWindowInsetBottom();
            if (bottomInset != bottom) {
                bottomInset = bottom;
                applyInsets();
            }
            return insets;
        });
    }

    private FrameLayout.LayoutParams createBarLayoutParams() {
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, AndroidUtilities.dp(BAR_HEIGHT_DP), Gravity.BOTTOM);
        params.bottomMargin = bottomInset;
        return params;
    }

    private void applyInsets() {
        final ViewGroup.LayoutParams barParams = updateBar.getLayoutParams();
        if (barParams instanceof FrameLayout.LayoutParams) {
            final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) barParams;
            if (params.bottomMargin != bottomInset) {
                params.bottomMargin = bottomInset;
                updateBar.setLayoutParams(params);
            }
        }
    }

    /** Re-reads the download state and shows the bar or nothing. */
    public void refresh() {
        if (!listening) {
            return;
        }
        final boolean active = OperagramUpdater.enabled() && OperagramUpdateDownloader.hasAcceptedUpdate();
        final boolean mainScreen = isMainScreen();
        final int state = OperagramUpdateDownloader.getState();
        final boolean downloading = active && mainScreen && state == OperagramUpdateDownloader.STATE_DOWNLOADING;
        final boolean ready = active && mainScreen
                && (state == OperagramUpdateDownloader.STATE_DOWNLOADED || state == OperagramUpdateDownloader.STATE_IDLE);
        final boolean visible = downloading || ready;
        if (downloading) {
            barText.setText(LocaleController.formatString(
                    "OperagramUpdateDownloading", R.string.OperagramUpdateDownloading, OperagramUpdateDownloader.getPercent()));
        } else if (ready) {
            barText.setText(LocaleController.getString(R.string.OperagramUpdateAction));
        }
        final int barVisibility = visible ? VISIBLE : GONE;
        if (updateBar.getVisibility() != barVisibility) {
            updateBar.setVisibility(barVisibility);
        }
        final int cancelVisibility = downloading ? VISIBLE : GONE;
        if (cancelButton.getVisibility() != cancelVisibility) {
            cancelButton.setVisibility(cancelVisibility);
        }
        syncTabsOffset(visible);
    }

    /** Moves the floating main tabs above the bar while it is shown, and restores them when it hides. */
    private void syncTabsOffset(boolean visible) {
        MainTabsActivity.setExternalUpdateBarHeight(visible ? AndroidUtilities.dp(BAR_HEIGHT_DP) : 0);
    }

    private boolean isMainScreen() {
        // look at the main fragment stack so sheets shown in their own window
        // (BottomSheet fragments) do not make the bar flicker away
        final LaunchActivity launchActivity = LaunchActivity.instance;
        BaseFragment fragment = null;
        if (launchActivity != null && launchActivity.actionBarLayout != null) {
            try {
                fragment = launchActivity.actionBarLayout.getLastFragment();
            } catch (Exception ignore) {
                // the overlay is attached in LaunchActivity.onCreate, while
                // ActionBarLayout has not initialized its stack yet
                fragment = null;
            }
        }
        if (fragment == null) {
            try {
                fragment = LaunchActivity.getLastFragment();
            } catch (Exception ignore) {
                fragment = null;
            }
        }
        return fragment instanceof MainTabsActivity || fragment instanceof DialogsActivity;
    }

    private void onUpdateBarClick() {
        if (!OperagramUpdateDownloader.hasAcceptedUpdate()) {
            refresh();
            return;
        }
        final int state = OperagramUpdateDownloader.getState();
        if (state == OperagramUpdateDownloader.STATE_DOWNLOADED) {
            // install() falls back to a new download when the file is no longer on disk
            OperagramUpdateDownloader.install(activity);
        } else if (state == OperagramUpdateDownloader.STATE_IDLE) {
            OperagramUpdateDownloader.startAccepted();
        }
        refresh();
    }

    @Override
    public void onUpdateDownloadStateChanged() {
        refresh();
        final String error = OperagramUpdateDownloader.takeLastError();
        if (error != null) {
            try {
                BulletinFactory.global()
                        .createErrorBulletin(LocaleController.getString(R.string.OperagramUpdateFailed))
                        .show();
            } catch (Exception ignore) {
            }
        }
    }

    /** Called from LaunchActivity.onResume: resumes an install that waited for the settings toggle. */
    public void onResume() {
        OperagramUpdateDownloader.onActivityResumed(activity);
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (listening) {
            listening = false;
            OperagramUpdateDownloader.removeListener(this);
        }
        syncTabsOffset(false);
    }
}
