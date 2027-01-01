package org.telegram.ui;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.UserConfig;
import org.telegram.operagram.OperagramServer;
import org.telegram.operagram.OperagramServers;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

/** Select the built-in endpoint and read login policy before exposing credentials. */
public class ServerSelectFragment extends BaseFragment {
    private final int loginAccount;
    private boolean started, usernameMode, inviteOnly;
    private android.widget.Button retry;
    private int generation;

    public ServerSelectFragment() {
        this(-1);
    }

    public ServerSelectFragment(int account) {
        loginAccount = account;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(org.telegram.messenger.R.drawable.ic_ab_back);
        actionBar.setTitle("OperaGram");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        FrameLayout frame = new FrameLayout(context);
        frame.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = frame;

        retry = new android.widget.Button(context);
        retry.setText(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.Retry));
        retry.setOnClickListener(v -> connectOperaGram());
        frame.addView(retry, new FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER));
        return fragmentView;
    }

    @Override
    public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        if (!started) connectOperaGram();
    }

    private void connectOperaGram() {
        int account = loginAccount >= 0 ? loginAccount : currentAccount;
        OperagramServer server = OperagramServers.operagramServer();
        if (!started) {
            OperagramServers.setServerForAccount(server.id, account);
            OperagramServers.applyServerToAccount(server, account);
            started = true;
        }
        ConnectionsManager manager = ConnectionsManager.getInstance(account);
        manager.resumeNetworkMaybe();
        retry.setEnabled(false);
        retry.setText("…");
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
            showRetry();
            goToLogin(email);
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

    private void goToLogin(boolean emailSignupEnabled) {
        if (isFinished) return;
        // Parameterless LoginActivity for first login (target == selected account):
        // LoginActivity(n) sets newAccount=true and later calls switchToAccount(n),
        // which early-returns when n == selectedAccount, leaving an empty stack.
        LoginActivity login = (loginAccount >= 0 && loginAccount != UserConfig.selectedAccount)
                ? new LoginActivity(loginAccount)
                : new LoginActivity();
        login.setEmailSignupEnabled(!usernameMode && emailSignupEnabled);
        if (usernameMode) login.useUsernameLogin(inviteOnly);
        presentFragment(login, true);

    }

}
