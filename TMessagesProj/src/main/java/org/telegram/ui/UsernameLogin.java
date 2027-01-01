package org.telegram.ui;

import android.app.AlertDialog;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SRPHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;

final class UsernameLogin {
    interface Success { void accept(TLRPC.TL_auth_authorization result, boolean created); }
    private final LoginActivity page;
    private final boolean inviteOnly;
    private final Success success;
    private EditText name, password, invite;
    private TextView message;
    private AlertDialog dialog;
    private boolean busy;

    UsernameLogin(LoginActivity page, boolean inviteOnly, Success success) {
        this.page = page;
        this.inviteOnly = inviteOnly;
        this.success = success;
    }

    private EditText field(LinearLayout layout, String label) {
        EditText input = new EditText(layout.getContext());
        input.setHint(label);
        input.setSingleLine();
        input.setSaveEnabled(false);
        layout.addView(input);
        return input;
    }

    void show() {
        LinearLayout form = new LinearLayout(page.getParentActivity());
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(20);
        form.setPadding(pad, pad, pad, 0);
        name = field(form, "Username");
        password = field(form, "Password");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        invite = field(form, "Invitation code");
        invite.setVisibility(View.GONE);
        message = new TextView(form.getContext());
        form.addView(message);
        dialog = new AlertDialog.Builder(form.getContext()).setTitle("OperaGram")
                .setView(form).setPositiveButton("Sign in", null).setNegativeButton("Register", null)
                .setNeutralButton("Existing phone", null).setCancelable(false).create();
        if (page.showDialog(dialog, true, d -> password.setText("")) == null) return;
        dialog.setCanceledOnTouchOutside(false);
        dialog.setCancelable(false);
        dialog.getButton(-1).setOnClickListener(v -> submit(false));
        dialog.getButton(-2).setOnClickListener(v -> submit(true));
    }

    private void fail(String reason) {
        busy = false;
        name.setEnabled(true);
        password.setEnabled(true);
        invite.setEnabled(true);
        dialog.getButton(-3).setEnabled(true);
        message.setText(reason);
    }

    private void submit(boolean create) {
        if (busy) return;
        String user = name.getText().toString().trim().replaceFirst("^@", "");
        if (!user.matches("[a-zA-Z][a-zA-Z0-9_]{4,31}") || password.length() < (create ? 8 : 1)) {
            fail(create ? "Use a valid username and at least 8 password characters." : "Enter your username and password.");
            return;
        }
        String code = invite.getText().toString().trim();
        if (create && inviteOnly && code.isEmpty()) {
            invite.setVisibility(View.VISIBLE);
            invite.requestFocus();
            fail("Enter your invitation and tap Register again.");
            return;
        }
        busy = true;
        message.setText("…");
        dialog.getButton(-3).setEnabled(false);
        name.setEnabled(false);
        password.setEnabled(false);
        invite.setEnabled(false);
        if (create) {
            parameters(user, code, true);
        } else {
            TLRPC.TL_auth_signIn req = new TLRPC.TL_auth_signIn();
            req.phone_number = "@" + user;
            req.phone_code_hash = "";
            send(req, (response, error) -> {
                if (error != null && "SESSION_PASSWORD_NEEDED".equals(error.text)) parameters(user, "", false);
                else fail("Sign-in failed. Check your credentials or try again later.");
            });
        }
    }

    private void send(TLObject req, org.telegram.tgnet.RequestDelegate callback) {
        page.getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (dialog.isShowing() && page.getParentActivity() != null) callback.run(response, error);
        }), ConnectionsManager.RequestFlagWithoutLogin | ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private void parameters(String user, String code, boolean create) {
        send(new TL_account.getPassword(), (response, error) -> {
            if (!(response instanceof TL_account.Password)) { fail("Could not load password settings."); return; }
            TL_account.Password params = (TL_account.Password) response;
            byte[] secret = password.getText().toString().getBytes(StandardCharsets.UTF_8);
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    TLObject request;
                    TLRPC.TL_passwordKdfAlgoSHA256SHA256PBKDF2HMACSHA512iter100000SHA256ModPow algo =
                            (TLRPC.TL_passwordKdfAlgoSHA256SHA256PBKDF2HMACSHA512iter100000SHA256ModPow)
                                    (create ? params.new_algo : params.current_algo);
                    if (create) {
                        byte[] payload = new byte[288];
                        Utilities.random.nextBytes(payload);
                        int size = algo.salt1.length;
                        algo.salt1 = Arrays.copyOf(algo.salt1, size + 32);
                        System.arraycopy(payload, 0, algo.salt1, size, 32);
                        byte[] verifier = SRPHelper.getVBytes(secret, algo);
                        if (verifier == null || verifier.length != 256) throw new IllegalArgumentException();
                        System.arraycopy(verifier, 0, payload, 32, 256);
                        TLRPC.TL_auth_signUp signup = new TLRPC.TL_auth_signUp();
                        signup.phone_number = "@" + user;
                        signup.first_name = user;
                        signup.last_name = "";
                        signup.phone_code_hash = Base64.encodeToString(payload, Base64.NO_WRAP) + ":" + code;
                        request = signup;
                    } else {
                        TLRPC.TL_auth_checkPassword check = new TLRPC.TL_auth_checkPassword();
                        check.password = SRPHelper.startCheck(SRPHelper.getX(secret, algo), params.srp_id, params.srp_B, algo);
                        if (check.password == null) throw new IllegalArgumentException();
                        request = check;
                    }
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!dialog.isShowing() || page.getParentActivity() == null) return;
                        send(request, (result, err) -> {
                            if (result instanceof TLRPC.TL_auth_authorization) {
                                dialog.dismiss();
                                success.accept((TLRPC.TL_auth_authorization) result, create);
                            } else fail(err == null ? "Try again." : err.text);
                        });
                    });
                } catch (RuntimeException e) {
                    AndroidUtilities.runOnUIThread(() -> fail("Invalid password settings."));
                } finally {
                    Arrays.fill(secret, (byte) 0);
                }
            });
        });
    }
}
