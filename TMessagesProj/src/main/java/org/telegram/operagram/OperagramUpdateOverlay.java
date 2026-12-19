package org.telegram.operagram;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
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
 * The in-app part of the OperaGram updater: a blue download bar pinned above
 * the navigation bar while the APK streams in, which turns into a floating
 * "Update" pill on the chats screen once the file is complete. Tapping the pill
 * installs the APK, or restarts the download when the file is gone.
 *
 * It lives on {@link LaunchActivity}'s root container so it stays in place
 * while fragments change, and re-attaches itself to {@link OperagramUpdateDownloader}
 * on every activity creation.
 */
public class OperagramUpdateOverlay extends FrameLayout implements OperagramUpdateDownloader.Listener {

    private static final int BAR_HEIGHT_DP = 44;
    private static final int BUTTON_HEIGHT_DP = 44;
    private static final int BUTTON_MARGIN_DP = 16;
    private static final int BUTTON_MARGIN_BOTTOM_DP = 16;

    private final Activity activity;
    private final FrameLayout downloadBar;
    private final TextView downloadText;
    private final TextView updateButton;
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

        // blue strip above the navigation bar: "Downloading... N%" plus a cancel X
        downloadBar = new FrameLayout(activity);
        final GradientDrawable barBackground = new GradientDrawable();
        barBackground.setColor(blue);
        downloadBar.setBackground(barBackground);
        downloadBar.setVisibility(GONE);
        downloadBar.setElevation(AndroidUtilities.dp(6));
        downloadBar.setClickable(true);
        addView(downloadBar, createBarLayoutParams());

        downloadText = new TextView(activity);
        downloadText.setTextColor(textColor);
        downloadText.setTypeface(AndroidUtilities.bold());
        downloadText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        downloadText.setGravity(Gravity.CENTER);
        downloadText.setSingleLine(true);
        downloadText.setEllipsize(TextUtils.TruncateAt.END);
        // symmetric padding keeps the percentage centred while clearing the cancel button
        downloadText.setPadding(AndroidUtilities.dp(BAR_HEIGHT_DP), 0, AndroidUtilities.dp(BAR_HEIGHT_DP), 0);
        downloadBar.addView(downloadText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));

        final TextView cancelButton = new TextView(activity);
        cancelButton.setText("\u2715");
        cancelButton.setTextColor(textColor);
        cancelButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        cancelButton.setGravity(Gravity.CENTER);
        cancelButton.setContentDescription(LocaleController.getString(R.string.OperagramUpdateCancel));
        cancelButton.setBackground(Theme.createSelectorDrawable(0x40ffffff, Theme.RIPPLE_MASK_CIRCLE_20DP));
        cancelButton.setOnClickListener(v -> OperagramUpdateDownloader.cancel());
        downloadBar.addView(cancelButton, LayoutHelper.createFrame(BAR_HEIGHT_DP, BAR_HEIGHT_DP, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 2, 0));

        // floating pill at the bottom right of the chats screen: "Update"
        updateButton = new TextView(activity);
        updateButton.setText(LocaleController.getString(R.string.OperagramUpdateAction));
        updateButton.setTextColor(textColor);
        updateButton.setTypeface(AndroidUtilities.bold());
        updateButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        updateButton.setGravity(Gravity.CENTER);
        updateButton.setSingleLine(true);
        updateButton.setPadding(AndroidUtilities.dp(20), 0, AndroidUtilities.dp(20), 0);
        final GradientDrawable buttonBackground = new GradientDrawable();
        buttonBackground.setColor(blue);
        buttonBackground.setCornerRadius(AndroidUtilities.dp(BUTTON_HEIGHT_DP / 2f));
        updateButton.setBackground(buttonBackground);
        updateButton.setElevation(AndroidUtilities.dp(4));
        updateButton.setClickable(true);
        updateButton.setFocusable(true);
        updateButton.setOnClickListener(v -> onUpdateButtonClick());
        updateButton.setVisibility(GONE);
        addView(updateButton, createButtonLayoutParams());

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
                LayoutParams.MATCH_PARENT, AndroidUtilities.dp(BAR_HEIGHT_DP), Gravity.BOTTOM | Gravity.RIGHT);
        params.bottomMargin = bottomInset;
        return params;
    }

    private FrameLayout.LayoutParams createButtonLayoutParams() {
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, AndroidUtilities.dp(BUTTON_HEIGHT_DP), Gravity.BOTTOM | Gravity.RIGHT);
        params.rightMargin = AndroidUtilities.dp(BUTTON_MARGIN_DP);
        params.bottomMargin = bottomInset + AndroidUtilities.dp(BUTTON_MARGIN_BOTTOM_DP);
        return params;
    }

    private void applyInsets() {
        final ViewGroup.LayoutParams barParams = downloadBar.getLayoutParams();
        if (barParams instanceof FrameLayout.LayoutParams) {
            final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) barParams;
            if (params.bottomMargin != bottomInset) {
                params.bottomMargin = bottomInset;
                downloadBar.setLayoutParams(params);
            }
        }
        final ViewGroup.LayoutParams buttonParams = updateButton.getLayoutParams();
        if (buttonParams instanceof FrameLayout.LayoutParams) {
            final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) buttonParams;
            final int bottom = bottomInset + AndroidUtilities.dp(BUTTON_MARGIN_BOTTOM_DP);
            if (params.bottomMargin != bottom) {
                params.bottomMargin = bottom;
                updateButton.setLayoutParams(params);
            }
        }
    }

    /** Re-reads the download state and shows the bar, the pill or nothing. */
    public void refresh() {
        if (!listening) {
            return;
        }
        final boolean active = OperagramUpdater.enabled() && OperagramUpdateDownloader.hasAcceptedUpdate();
        final int state = OperagramUpdateDownloader.getState();
        if (active && state == OperagramUpdateDownloader.STATE_DOWNLOADING) {
            updateButton.setVisibility(GONE);
            downloadBar.setVisibility(VISIBLE);
            downloadText.setText(LocaleController.formatString(
                    "OperagramUpdateDownloading", R.string.OperagramUpdateDownloading, OperagramUpdateDownloader.getPercent()));
            return;
        }
        downloadBar.setVisibility(GONE);
        // the pill shows once the APK is complete, and again after a cancel or restart
        // so there is always a way back into the download
        final boolean showPill = active
                && (state == OperagramUpdateDownloader.STATE_DOWNLOADED || state == OperagramUpdateDownloader.STATE_IDLE)
                && isMainScreen();
        updateButton.setVisibility(showPill ? VISIBLE : GONE);
    }

    private boolean isMainScreen() {
        final BaseFragment fragment = LaunchActivity.getLastFragment();
        return fragment instanceof MainTabsActivity || fragment instanceof DialogsActivity;
    }

    private void onUpdateButtonClick() {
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
    }
}
