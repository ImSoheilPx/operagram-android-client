package org.telegram.ui;

import android.content.Context;
import android.view.View;
import android.widget.TextView;
import org.telegram.ui.Components.SlideView;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.operagram.OperagramServer;
import org.telegram.operagram.OperagramServers;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;

/** Resolve the sign-in method in the first slide of the login activity. */
public class ServerSelectFragment extends LoginActivity {
    private boolean started, usernameMode, inviteOnly;
    private TextView retry;
    private SlideView loading;
    private int generation;

    public ServerSelectFragment() { super(); }
    public ServerSelectFragment(int account) { super(account); }

    @Override
    protected SlideView initialLoginView(Context context) {
        loading = new SlideView(context);
        loading.setOrientation(android.widget.LinearLayout.VERTICAL);
        loading.setGravity(android.view.Gravity.CENTER);
        TextView title = new TextView(context);
        title.setText("OperaGram");
        title.setTextSize(22);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        loading.addView(title);
        retry = new TextView(context);
        int pad = AndroidUtilities.dp(16);
        retry.setPadding(pad, pad, pad, pad);
        retry.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4));
        retry.setOnClickListener(v -> connectOperaGram());
        loading.addView(retry);
        loading.post(this::connectOperaGram);
        return loading;
    }

    private void connectOperaGram() {
        if (isFinished || getParentActivity() == null) return;
        int account = currentAccount;
        OperagramServer server = OperagramServers.operagramServer();
        if (!started) {
            OperagramServers.setServerForAccount(server.id, account);
            OperagramServers.applyServerToAccount(server, account);
            started = true;
        }
        ConnectionsManager manager = ConnectionsManager.getInstance(account);
        manager.resumeNetworkMaybe();
        retry.setEnabled(false);
        retry.setText(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.Connecting));
        int token = ++generation;
        TLRPC.TL_help_getAppConfig req = new TLRPC.TL_help_getAppConfig();
        int id = manager.sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (token != generation || isFinished || getParentActivity() == null) return;
            if (!(response instanceof TLRPC.TL_help_appConfig)) {
                showRetry();
                return;
            }
            TLRPC.JSONValue config = ((TLRPC.TL_help_appConfig) response).config;
            if (!(config instanceof TLRPC.TL_jsonObject)) {
                showRetry();
                return;
            }
            boolean email = false;
            for (TLRPC.TL_jsonObjectValue item : ((TLRPC.TL_jsonObject) config).value) {
                if (!(item.value instanceof TLRPC.TL_jsonBool)) continue;
                boolean value = ((TLRPC.TL_jsonBool) item.value).value;
                if ("email_signup_enabled".equals(item.key)) email = value;
                if ("username_signup_enabled".equals(item.key)) usernameMode = value;
                if ("invite_only".equals(item.key)) inviteOnly = value;
            }
            OperagramServers.setCachedEmailSignup(server, email);
            generation++;
            applyLoginPolicy(loading, usernameMode, inviteOnly, email);
        }), ConnectionsManager.RequestFlagWithoutLogin | ConnectionsManager.RequestFlagEnableUnauthorized | ConnectionsManager.RequestFlagFailOnServerErrors);
        AndroidUtilities.runOnUIThread(() -> {
            if (token == generation && !isFinished) {
                manager.cancelRequest(id, true);
                showRetry();
            }
        }, 20000);
    }

    private void showRetry() {
        generation++;
        retry.setEnabled(true);
        retry.setText(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.Retry));
    }

}
