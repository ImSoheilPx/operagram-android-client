package org.telegram.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.SlideView;
import org.telegram.ui.Components.OutlineTextContainerView;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import static org.telegram.messenger.AndroidUtilities.dp;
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

final class UsernameLogin extends SlideView {
    interface Success { void accept(TLRPC.TL_auth_authorization result, boolean created); }
    private final LoginActivity page;
    private final boolean inviteOnly;
    private final Success success;
    private EditText name, password, invite;
    private final TextView title, message, register, fallback;
    private final OutlineTextContainerView inviteBox;
    private boolean busy;
    private final boolean fa = "fa".equals(LocaleController.getInstance().getCurrentLocale().getLanguage());

    UsernameLogin(Context context, LoginActivity page, boolean inviteOnly, Success success, Runnable phone) {
        super(context);
        this.page = page;
        this.inviteOnly = inviteOnly;
        this.success = success;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        title = text("OperaGram", 21);
        title.setTypeface(AndroidUtilities.bold());
        name = field(LocaleController.getString(R.string.Username), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password = field(LocaleController.getString(R.string.LoginPassword), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        invite = field(fa ? "کد دعوت" : "Invitation code", InputType.TYPE_CLASS_TEXT);
        inviteBox = (OutlineTextContainerView) invite.getParent();
        inviteBox.setVisibility(GONE);
        message = text("", 14);
        message.setMinHeight(dp(32));
        register = text(fa ? "ساخت حساب" : "Create account", 16);
        register.setOnClickListener(v -> {
            if (busy) return;
            if (isInviting()) setInvitationStep(false);
            else submit(true);
        });
        fallback = text(fa ? "ورود با شمارهٔ حساب قبلی" : "Existing account by phone", 14);
        fallback.setOnClickListener(v -> { if (!busy) { clearSecrets(); phone.run(); } });
        name.setOnEditorActionListener((v, action, event) -> {password.requestFocus(); return true;});
        password.setImeOptions(EditorInfo.IME_ACTION_DONE);
        password.setOnEditorActionListener((v, action, event) -> {onNextPressed(null); return true;});
        invite.setImeOptions(EditorInfo.IME_ACTION_DONE);
        invite.setOnEditorActionListener((v, action, event) -> {submit(true); return true;});
        updateColors();
    }

    private TextView text(String label, int size) {
        TextView view = new TextView(getContext());
        view.setText(label);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(8), dp(10), dp(8), dp(10));
        addView(view, LayoutHelper.createLinear(-1, -2));
        return view;
    }

    private EditText field(String label, int type) {
        OutlineTextContainerView box = new OutlineTextContainerView(getContext());
        box.setText(label);
        EditTextBoldCursor input = new EditTextBoldCursor(getContext());
        input.setContentDescription(label);
        input.setSingleLine();
        input.setInputType(type);
        input.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        input.setSaveEnabled(false);
        input.setTextSize(17);
        input.setBackground(null);
        input.setPadding(dp(16), dp(16), dp(16), dp(16));
        input.setOnFocusChangeListener((v, focused) -> box.animateSelection(focused ? 1f : 0f));
        box.attachEditText(input);
        box.addView(input, LayoutHelper.createFrame(-1, -2, Gravity.TOP));
        addView(box, LayoutHelper.createLinear(-1, 58, 16, 14, 16, 0));
        return input;
    }

    @Override public void updateColors() {
        int text = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        title.setTextColor(text);
        for (EditText input : new EditText[]{name,password,invite}) input.setTextColor(text);
        register.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4));
        fallback.setTextColor(register.getCurrentTextColor());
        message.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
    }

    boolean isInviting() { return inviteBox.getVisibility() == VISIBLE; }

    void setInvitationStep(boolean show) {
        if (busy) return;
        message.setText("");
        title.setText(show ? (fa ? "ساخت حساب" : "Create account") : "OperaGram");
        ((View) name.getParent()).setVisibility(show ? GONE : VISIBLE);
        ((View) password.getParent()).setVisibility(show ? GONE : VISIBLE);
        inviteBox.setVisibility(show ? VISIBLE : GONE);
        fallback.setVisibility(show ? GONE : VISIBLE);
        register.setText(show ? (fa ? "ویرایش اطلاعات ورود" : "Edit credentials")
                              : (fa ? "ساخت حساب" : "Create account"));
        if (!show) invite.setText("");
        EditText focus = show ? invite : name;
        focus.requestFocus();
        focus.post(() -> { if (active() && focus.hasFocus()) AndroidUtilities.showKeyboard(focus); });
    }

    @Override public void onNextPressed(String code) { submit(inviteBox.getVisibility() == VISIBLE); }
    @Override public void onShow() {
        if (!hasFocus()) name.requestFocus();
        post(() -> { if (active() && findFocus() != null) AndroidUtilities.showKeyboard(findFocus()); });
    }
    private boolean active() { return isAttachedToWindow() && !page.isFinished && getVisibility() == VISIBLE; }
    private void clearSecrets() { password.setText(""); invite.setText(""); inviteBox.setVisibility(GONE); message.setText(""); }
    @Override public void onDestroyActivity() { clearSecrets(); }

    private void fail(String reason) {
        busy = false;
        name.setEnabled(true);
        password.setEnabled(true);
        invite.setEnabled(true);
        fallback.setEnabled(true);
        message.setText(reason);
    }

    private void submit(boolean create) {
        if (busy) return;
        String user = name.getText().toString().trim().replaceFirst("^@", "");
        if (!user.matches("[a-zA-Z][a-zA-Z0-9_]{4,31}") || password.length() < (create ? 8 : 1)) {
            fail(fa ? "نام کاربری و رمز عبور را بررسی کنید. رمز جدید باید دست‌کم ۸ نویسه داشته باشد." : create ? "Use a valid username and at least 8 password characters." : "Enter your username and password.");
            return;
        }
        String code = invite.getText().toString().trim();
        if (create && inviteOnly && code.isEmpty()) {
            if (!isInviting()) { setInvitationStep(true); return; }
            fail(fa ? "کد دعوت را وارد کنید." : "Enter your invitation code to continue.");
            return;
        }
        busy = true;
        message.setText("…");
        fallback.setEnabled(false);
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
            if (active() && page.getParentActivity() != null) callback.run(response, error);
        }), ConnectionsManager.RequestFlagWithoutLogin | ConnectionsManager.RequestFlagEnableUnauthorized | ConnectionsManager.RequestFlagFailOnServerErrors);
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
                        if (!active() || page.getParentActivity() == null) return;
                        send(request, (result, err) -> {
                            if (result instanceof TLRPC.TL_auth_authorization) {
                                clearSecrets();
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
