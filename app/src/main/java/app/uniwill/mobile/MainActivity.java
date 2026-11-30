package app.uniwill.mobile;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLException;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;

public final class MainActivity extends ComponentActivity {
    private enum PowerAction {
        WAKE(R.string.power_on, R.string.confirm_power_on, R.string.wake_confirm_detail, R.string.wake_sent),
        RESTART(R.string.restart_laptop, R.string.confirm_restart, R.string.restart_confirm_detail, R.string.restart_sent),
        SHUTDOWN(R.string.shutdown_laptop, R.string.confirm_shutdown, R.string.shutdown_confirm_detail, R.string.shutdown_sent);

        final int label, title, detail, accepted;

        PowerAction(int label, int title, int detail, int accepted) {
            this.label = label;
            this.title = title;
            this.detail = detail;
            this.accepted = accepted;
        }
    }

    interface Reply { void show(JSONObject response); }
    static final int BACK = Color.rgb(17, 24, 32), PANEL = Color.rgb(24, 37, 46),
            LINE = Color.rgb(48, 68, 81), TEXT = Color.rgb(236, 244, 246),
            MUTED = Color.rgb(166, 188, 201), ACCENT = Color.rgb(120, 225, 192),
            AMBER = Color.rgb(255, 193, 121);
    private static final String[] MODE_KEYS = {"office", "gaming", "turbo", "custom"};
    private static final int[] MODE_NAMES = {R.string.office, R.string.gaming, R.string.turbo, R.string.custom};
    private static final int[] PROFILE_PREFIX = {2, 1, 3, 4};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable poller = this::poll;
    private ConnectionStore store;
    private AppUpdates appUpdates;
    private LaptopApi api;
    private LaptopApi.Connection connection;
    private JSONObject state = new JSONObject();
    private JSONObject sample = new JSONObject();
    private boolean polling, pending, online, foreground, pausedForAuth, destroyed;
    private String status = "", actionStatus = "";
    private long nextState;
    private int tab, historyRange = 300;
    private long dashboardRevision;
    private String renderedSignature;
    private ScrollView scroll;
    private LinearLayout content, tabs;
    private TextView subtitle, statusView, actionView;
    private Button languageButton, updateButton;
    private AlertDialog powerDialog;
    private final SharedPreferences.OnSharedPreferenceChangeListener updateListener = (preferences, key) -> renderAppUpdate();
    private final TextView[] readings = new TextView[6];
    private final TextView[] coolingReadings = new TextView[2];
    private final ActivityResultLauncher<ScanOptions> scanner = registerForActivityResult(new ScanContract(), scan -> {
        if (scan != null && scan.getContents() != null) showPairingCode(scan.getContents());
    });

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AppLanguage.wrap(base));
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new ConnectionStore(this);
        appUpdates = new AppUpdates(this);
        if (saved != null) {
            tab = saved.getInt("tab");
            historyRange = saved.getInt("historyRange", historyRange);
        }
        try {
            connection = store.load();
            if (connection != null) api = new LaptopApi(connection);
        } catch (Exception error) {
            status = getString(R.string.connection_reset);
        }
        LinearLayout root = column();
        root.setBackgroundColor(BACK);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets area = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(area.left, area.top, area.right, area.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(root);
        LinearLayout header = row();
        header.setPadding(dp(20), dp(4), dp(12), dp(4));
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBox = column();
        titleBox.addView(label(getString(R.string.app_name), 22, TEXT, true));
        subtitle = label("Open Uniwill CC", 13, MUTED, false);
        titleBox.addView(subtitle);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button(getString(R.string.connection), false, this::connectionDialog));
        languageButton = button(getString(R.string.language_short), false, this::languageDialog);
        languageButton.setMinWidth(dp(48));
        languageButton.setContentDescription(getString(R.string.language));
        header.addView(languageButton);
        root.addView(header);
        tabs = row();
        tabs.setPadding(dp(14), 0, dp(14), dp(4));
        root.addView(tabs);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        content = column();
        content.setPadding(dp(18), dp(4), dp(18), dp(16));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        actionView = label("", 14, TEXT, false);
        actionView.setPadding(dp(20), dp(8), dp(20), dp(10));
        actionView.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(actionView);
        render();
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
        appUpdates.addListener(updateListener);
        renderAppUpdate();
        appUpdates.checkIfDue();
        schedule(0);
    }

    @Override protected void onStop() {
        foreground = false;
        appUpdates.removeListener(updateListener);
        if (powerDialog != null) powerDialog.dismiss();
        main.removeCallbacks(poller);
        super.onStop();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("tab", tab);
        out.putInt("historyRange", historyRange);
        super.onSaveInstanceState(out);
    }

    private void languageDialog() {
        if (pending) return;
        int selected = AppLanguage.selected(this);
        new AlertDialog.Builder(this).setTitle(R.string.language)
                .setSingleChoiceItems(AppLanguage.NAMES, selected, (dialog, index) -> {
                    dialog.dismiss();
                    if (index != selected && !pending) {
                        AppLanguage.select(this, index);
                        recreate();
                    }
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void appSettingsDialog() {
        LinearLayout fields = column();
        fields.setPadding(dp(22), 0, dp(22), dp(8));
        Switch updateSwitch = new Switch(this);
        updateSwitch.setText(R.string.app_update_switch);
        updateSwitch.setMinHeight(dp(48));
        updateSwitch.setChecked(appUpdates.enabled());
        updateSwitch.setOnCheckedChangeListener((view, checked) -> appUpdates.setEnabled(checked));
        fields.addView(updateSwitch, new LinearLayout.LayoutParams(-1, -2));
        fields.addView(label(getString(R.string.app_update_schedule), 14, MUTED, false));
        TextView installed = label(getString(R.string.app_installed_version, appUpdates.installedVersion()), 14, TEXT, false);
        installed.setPadding(0, dp(12), 0, 0);
        fields.addView(installed);
        new AlertDialog.Builder(this).setTitle(R.string.app_settings).setView(fields)
                .setPositiveButton(R.string.ok, null).show();
    }

    private void renderAppUpdate() {
        if (updateButton == null) return;
        String tag = appUpdates.availableTag();
        updateButton.setVisibility(tag.isEmpty() ? View.GONE : View.VISIBLE);
        if (!tag.isEmpty()) updateButton.setText(getString(R.string.app_update_available, tag));
    }

    private void openAppRelease() {
        String tag = appUpdates.availableTag();
        if (tag.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(appUpdates.releaseUrl(tag))));
        } catch (ActivityNotFoundException error) {
            showError(getString(R.string.app_update_no_browser));
        }
    }

    private void showPairingCode(String contents) {
        if (pending) return;
        try {
            PairingCode pairing = PairingCode.parse(contents);
            new AlertDialog.Builder(this).setTitle(getString(R.string.import_connection))
                    .setMessage(pairing.mac.isEmpty() ? pairing.address
                            : getString(R.string.pairing_with_wake_mac, pairing.address, pairing.mac))
                    .setNegativeButton(getString(R.string.cancel), null)
                    .setPositiveButton(getString(R.string.continue_action), (dialog, which) ->
                            pair(pairing)).show();
        } catch (IllegalArgumentException error) {
            showError(getString(R.string.invalid_qr));
        }
    }

    private void schedule(long ms) {
        main.removeCallbacks(poller);
        if (foreground && api != null && !pausedForAuth && !pending) main.postDelayed(poller, ms);
    }

    private void poll() {
        if (polling || pending || api == null) return;
        polling = true;
        LaptopApi client = api;
        boolean full = SystemClock.elapsedRealtime() >= nextState;
        worker.execute(() -> {
            JSONObject updated = null, reading = null;
            Exception failure = null;
            try {
                if (full) updated = client.state();
                reading = client.monitor();
            } catch (Exception error) {
                failure = error;
            }
            JSONObject next = updated, point = reading;
            Exception result = failure;
            main.post(() -> {
                if (destroyed) return;
                polling = false;
                if (client == api) {
                    if (next != null) {
                        state = next;
                        nextState = SystemClock.elapsedRealtime() + 6000;
                    }
                    if (point != null) sample = point;
                    online = result == null;
                    status = result == null ? "" : explain(result);
                    pausedForAuth = result instanceof LaptopApi.AccessException || result instanceof SSLException;
                    render();
                }
                schedule(online ? 1800 : 4500);
            });
        });
    }

    private void connectionDialog() {
        if (pending) return;
        LinearLayout fields = column();
        fields.setPadding(dp(22), 0, dp(22), dp(8));
        fields.addView(label(getString(R.string.connection_instructions), 14, MUTED, false));
        String savedIp = connection == null ? "" : java.net.URI.create(connection.address).getHost();
        EditText ip = field(getString(R.string.laptop_ip), savedIp,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        fields.addView(ip);
        RadioGroup protocols = new RadioGroup(this);
        protocols.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton https = new RadioButton(this);
        https.setId(View.generateViewId());
        https.setText(R.string.https);
        RadioButton http = new RadioButton(this);
        http.setId(View.generateViewId());
        http.setText(R.string.http);
        protocols.addView(https);
        protocols.addView(http);
        protocols.check(connection == null || LaptopApi.https(connection.address) ? https.getId() : http.getId());
        fields.addView(protocols);
        TextView preview = label("", 14, MUTED, false);
        fields.addView(preview);
        Runnable updatePreview = () -> {
            try {
                preview.setText(manualAddress(ip.getText().toString(), https.isChecked()));
            } catch (IllegalArgumentException error) {
                preview.setText(LaptopApi.fromIp("192.168.1.5", https.isChecked()));
            }
        };
        protocols.setOnCheckedChangeListener((group, selected) -> updatePreview.run());
        ip.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { updatePreview.run(); }
            @Override public void afterTextChanged(Editable text) { }
        });
        updatePreview.run();
        ScrollView form = new ScrollView(this);
        form.addView(fields);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(getString(R.string.connect_to_laptop))
                .setView(form).setNegativeButton(getString(R.string.cancel), null).setPositiveButton(getString(R.string.continue_action), null);
        if (connection != null) builder.setNeutralButton(getString(R.string.forget), (dialog, which) -> disconnect());
        AlertDialog dialog = builder.create();
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            fields.addView(button(getString(R.string.scan_qr), false, () -> {
                dialog.dismiss();
                scanner.launch(new ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setCaptureActivity(PairingScannerActivity.class)
                        .setPrompt(getString(R.string.scan_qr_prompt)).setBeepEnabled(false));
            }));
        }
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                String address = manualAddress(ip.getText().toString(), https.isChecked());
                dialog.dismiss();
                pair(PairingCode.manual(address));
            } catch (IllegalArgumentException error) {
                ip.setError(getString(R.string.invalid_ipv4));
            }
        }));
        dialog.show();
    }

    private String manualAddress(String ip, boolean https) {
        String address = LaptopApi.fromIp(ip, https);
        if (connection == null) return address;
        java.net.URI saved = java.net.URI.create(connection.address), entered = java.net.URI.create(address);
        return entered.getHost().equals(saved.getHost()) && entered.getScheme().equals(saved.getScheme())
                ? connection.address : address;
    }

    private void pair(PairingCode pairing) {
        String address = pairing.address;
        if (!LaptopApi.https(address)) {
            new AlertDialog.Builder(this).setTitle(getString(R.string.use_unencrypted_http))
                    .setMessage(getString(R.string.http_warning, address))
                    .setNegativeButton(getString(R.string.cancel), null).setPositiveButton(getString(R.string.use_http), (dialog, which) ->
                            finishPairing(pairing, "")).show();
            return;
        }
        pending = true;
        schedule(0);
        actionStatus = getString(R.string.checking_certificate);
        render();
        worker.execute(() -> {
            try {
                String fingerprint = LaptopApi.discoverFingerprint(address);
                main.post(() -> {
                    if (destroyed) return;
                    endConnectionCheck("");
                    if (!pairing.fingerprint.isEmpty() && !pairing.fingerprint.equals(fingerprint)) {
                        showError(getString(R.string.qr_certificate_mismatch));
                        return;
                    }
                    if (sameConnection(address, fingerprint)) {
                        finishPairing(pairing, fingerprint);
                        return;
                    }
                    boolean changed = connection != null && connection.address.equals(address);
                    String grouped = fingerprint.substring(0, 32).replaceAll("(.{8})(?!$)", "$1 ") + "\n"
                            + fingerprint.substring(32).replaceAll("(.{8})(?!$)", "$1 ");
                    new AlertDialog.Builder(this).setTitle(changed ? getString(R.string.trust_new_certificate) : getString(R.string.trust_this_certificate))
                            .setMessage(getString(R.string.certificate_details, address, grouped))
                            .setNegativeButton(getString(R.string.cancel), null).setPositiveButton(getString(R.string.trust_certificate), (dialog, which) ->
                                    finishPairing(pairing, fingerprint)).show();
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (!destroyed) endConnectionCheck(explain(error));
                });
            }
        });
    }

    private void endConnectionCheck(String message) {
        pending = false;
        actionStatus = message;
        render();
        schedule(0);
    }

    private boolean sameConnection(String address, String fingerprint) {
        return connection != null && connection.address.equals(address) && connection.fingerprint.equals(fingerprint);
    }

    private void finishPairing(PairingCode pairing, String fingerprint) {
        String key = pairing.token.isEmpty() && sameConnection(pairing.address, fingerprint) ? connection.token : pairing.token;
        if (key.isEmpty()) {
            keyDialog(pairing, fingerprint, false);
        } else {
            try {
                connect(pairing, fingerprint, key);
            } catch (Exception error) {
                showError(explain(error));
            }
        }
    }

    private void keyDialog(PairingCode pairing, String fingerprint, boolean rejected) {
        LinearLayout fields = column();
        fields.setPadding(dp(22), 0, dp(22), dp(8));
        if (rejected) fields.addView(label(getString(R.string.key_rejected), 14, AMBER, false));
        fields.addView(label(getString(R.string.key_instructions), 14, MUTED, false));
        EditText key = field(getString(R.string.external_key_hint), "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fields.addView(key);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.external_key)).setView(fields)
                .setNegativeButton(getString(R.string.cancel), null).setPositiveButton(getString(R.string.connect_action), null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                connect(pairing, fingerprint, key.getText().toString());
                dialog.dismiss();
            } catch (Exception failure) {
                key.setError(explain(failure));
            }
        }));
        dialog.show();
    }

    private void showError(String message) {
        new AlertDialog.Builder(this).setMessage(message).setPositiveButton(getString(R.string.ok), null).show();
    }

    private void connect(PairingCode pairing, String fingerprint, String key) throws Exception {
        LaptopApi.Connection candidate = new LaptopApi.Connection(pairing.address, key, fingerprint);
        LaptopApi client = new LaptopApi(candidate);
        pending = true;
        schedule(0);
        actionStatus = getString(R.string.checking_connection);
        render();
        worker.execute(() -> {
            JSONObject initial = null;
            Exception failure = null;
            try {
                initial = client.state();
                store.save(candidate, pairing.mac);
            } catch (Exception error) {
                failure = error;
            }
            JSONObject confirmed = initial;
            Exception result = failure;
            main.post(() -> {
                if (destroyed) return;
                pending = false;
                if (result == null) {
                    api = client;
                    connection = candidate;
                    state = confirmed;
                    sample = new JSONObject();
                    online = true;
                    pausedForAuth = false;
                    status = "";
                    nextState = SystemClock.elapsedRealtime() + 6000;
                    tab = 0;
                    scroll.scrollTo(0, 0);
                    actionStatus = "";
                } else {
                    actionStatus = getString(R.string.connection_not_saved, explain(result));
                }
                renderedSignature = null;
                render();
                schedule(0);
                if (foreground && result instanceof LaptopApi.AccessException
                        && ((LaptopApi.AccessException) result).status == 401) {
                    keyDialog(pairing, fingerprint, true);
                }
            });
        });
    }

    private void disconnect() {
        store.clear();
        api = null;
        connection = null;
        online = false;
        pausedForAuth = false;
        state = new JSONObject();
        sample = new JSONObject();
        status = "";
        actionStatus = "";
        renderedSignature = null;
        schedule(0);
        render();
    }

    void send(String path, JSONObject body) {
        send(path, body, null);
    }

    void send(String path, JSONObject body, Reply display) {
        if (!canWrite()) return;
        LaptopApi client = api;
        pending = true;
        schedule(0);
        actionStatus = getString(R.string.running_command);
        render();
        worker.execute(() -> {
            JSONObject response = null, updated = null;
            Exception failure = null, refreshFailure = null;
            try {
                response = client.command(path, body);
            } catch (Exception error) {
                failure = error;
            }
            try {
                updated = client.state();
            } catch (Exception error) {
                refreshFailure = error;
            }
            JSONObject confirmed = updated, reply = response;
            Exception result = failure, refresh = refreshFailure;
            main.post(() -> {
                if (destroyed || client != api) return;
                pending = false;
                online = refresh == null;
                status = refresh == null ? "" : explain(refresh);
                pausedForAuth = refresh instanceof LaptopApi.AccessException || refresh instanceof SSLException;
                if (confirmed != null) {
                    state = confirmed;
                    nextState = SystemClock.elapsedRealtime() + 6000;
                }
                actionStatus = result != null ? explain(result) : refresh == null
                        ? getString(R.string.command_accepted) : getString(R.string.command_accepted_reconnect);
                render();
                if (result == null && display != null && foreground) display.show(reply);
                schedule(0);
            });
        });
    }

    private String explain(Exception error) {
        if (error instanceof LaptopApi.InvalidSettings) {
            return getString(((LaptopApi.InvalidSettings) error).messageResource);
        }
        if (error instanceof LaptopApi.Problem) {
            LaptopApi.Problem problem = (LaptopApi.Problem) error;
            return getString(problem.messageResource, problem.arguments);
        }
        if (error instanceof SSLException) {
            return getString(R.string.https_failed);
        }
        if (error instanceof SocketTimeoutException || error instanceof java.net.SocketException
                || error instanceof UnknownHostException) {
            return getString(R.string.laptop_unavailable);
        }
        return getString(R.string.control_center_unavailable);
    }

    private boolean canControlSystemPower() {
        return canWrite() && connection != null && LaptopApi.https(connection.address)
                && state.optBoolean("mobile_system_power");
    }

    private void powerControls() {
        LinearLayout box = card(getString(R.string.laptop_power));
        LinearLayout buttons = row();
        box.addView(buttons);
        String mac = store.wakeMac();
        for (PowerAction action : PowerAction.values()) {
            Button control = button(getString(action.label), false, () -> confirmPower(action));
            control.setEnabled(action == PowerAction.WAKE ? !pending && !mac.isEmpty() : canControlSystemPower());
            buttons.addView(control, weighted());
        }

        Button configure = button(getString(R.string.wake_settings), false, this::wakeSettings);
        configure.setEnabled(!pending);
        box.addView(configure, new LinearLayout.LayoutParams(-1, -2));
        if (!state.optBoolean("mobile_system_power")) {
            box.addView(label(getString(R.string.restart_setup), 13, MUTED, false));
        }
    }

    private void wakeSettings() {
        if (connection == null || pending) return;
        LinearLayout fields = column();
        fields.setPadding(dp(22), 0, dp(22), dp(8));
        fields.addView(label(getString(R.string.wake_instructions), 14, MUTED, false));
        EditText input = field(getString(R.string.wake_mac), store.wakeMac(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        fields.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.wake_settings).setView(fields)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.save_action, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                String text = input.getText().toString().trim();
                store.saveWakeMac(text.isEmpty() ? "" : WakeOnLan.normalizeMac(text));
                dialog.dismiss();
                render();
            } catch (IllegalArgumentException error) {
                input.setError(getString(R.string.wake_invalid_mac));
            }
        }));
        dialog.show();
    }

    private void confirmPower(PowerAction action) {
        if (powerDialog != null || pending || connection == null
                || (action == PowerAction.WAKE ? store.wakeMac().isEmpty() : !canControlSystemPower())) return;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(action.title).setMessage(action.detail)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.confirm, null).create();
        powerDialog = dialog;
        dialog.setOnShowListener(ignored -> {
            Button confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            long deadline = SystemClock.elapsedRealtime() + 5000;
            confirm.setEnabled(false);
            confirm.setText(getString(R.string.confirm_countdown, 5));
            CountDownTimer timer = new CountDownTimer(5000, 1000) {
                @Override public void onTick(long millis) {
                    confirm.setText(getString(R.string.confirm_countdown, (millis + 999) / 1000));
                }

                @Override public void onFinish() {
                    confirm.setText(R.string.confirm);
                    confirm.setEnabled(true);
                }
            };
            dialog.setOnDismissListener(closed -> {
                timer.cancel();
                powerDialog = null;
            });
            confirm.setOnClickListener(view -> {
                if (SystemClock.elapsedRealtime() < deadline || !foreground) return;
                dialog.dismiss();
                runPowerAction(action);
            });
            timer.start();
        });
        dialog.show();
    }

    private void runPowerAction(PowerAction action) {
        boolean systemPower = action != PowerAction.WAKE;
        if (!foreground || pending || connection == null || (systemPower && !canControlSystemPower())) return;
        LaptopApi client = api;
        String address = connection.address;
        String mac = store.wakeMac();
        if (!systemPower && mac.isEmpty()) return;
        pending = true;
        schedule(0);
        actionStatus = getString(R.string.running_command);
        render();
        worker.execute(() -> {
            Exception failure = null;
            try {
                switch (action) {
                    case WAKE: WakeOnLan.send(this, address, mac); break;
                    case RESTART: client.restartLaptop(); break;
                    case SHUTDOWN: client.shutdownLaptop(); break;
                }
            } catch (Exception error) {
                failure = error;
            }
            Exception result = failure;
            main.post(() -> {
                if (destroyed || client != api) return;
                pending = false;
                if (result == null && systemPower) {
                    online = false;
                    status = getString(action == PowerAction.RESTART ? R.string.restarting : R.string.shutting_down);
                    nextState = 0;
                }
                actionStatus = result == null ? getString(action.accepted) : explain(result);
                render();
                schedule(result == null && systemPower ? 4000 : 0);
            });
        });
    }

    boolean canWrite() { return online && !pending; }
    boolean has(String capability) {
        return obj(obj(state, "capabilities"), capability).optBoolean("available");
    }

    private void render() {
        JSONObject platform = obj(state, "platform");
        String device = platform.optString("display_name", platform.optString("project_name", "Open Uniwill CC"));
        subtitle.setText(device);
        languageButton.setEnabled(!pending);
        actionView.setText(actionStatus);
        actionView.setVisibility(actionStatus.isEmpty() ? View.GONE : View.VISIBLE);
        String signature = tab + "|" + (api != null) + "|" + online + "|" + pending
                + "|" + state.optBoolean("mobile_system_power")
                + "|" + (tab == 0 ? profileSignature() + "|" + DeviceControls.coolingSignature(state) + "|" + store.wakeMac()
                : tab == 2 ? DeviceControls.signature(state) : "");
        if (!signature.equals(renderedSignature)) {
            boolean tabChanged = renderedSignature == null || !renderedSignature.startsWith(tab + "|");
            int position = tabChanged ? 0 : scroll.getScrollY();
            renderedSignature = signature;
            dashboardRevision++;
            tabs.removeAllViews();
            String[] names = {getString(R.string.overview), getString(R.string.history), getString(R.string.controls)};
            for (int i = 0; i < names.length; i++) {
                int page = i;
                Button item = button(names[i], tab == i, () -> { tab = page; render(); });
                item.setSelected(tab == i);
                tabs.addView(item, weighted());
            }
            content.removeAllViews();
            statusView = null;
            updateButton = null;
            if (tab == 0) {
                statusView = label("", 13, ACCENT, true);
                statusView.setPadding(dp(4), 0, dp(4), dp(8));
                content.addView(statusView, new LinearLayout.LayoutParams(-1, -2));
                updateButton = button("", true, this::openAppRelease);
                content.addView(updateButton, new LinearLayout.LayoutParams(-1, -2));
                renderAppUpdate();
            }
            if (api == null || state.length() == 0) {
                LinearLayout box = card(getString(R.string.your_laptop));
                box.addView(label(getString(R.string.welcome_connection),
                        16, MUTED, false));
                box.addView(button(getString(R.string.setup_connection), true, this::connectionDialog));
            } else if (tab == 0) {
                overview();
            } else if (tab == 1) {
                history();
            } else {
                new DeviceControls(this, state).render();
            }
            if (tab == 0) {
                if (connection != null) powerControls();
                content.addView(button(getString(R.string.app_settings), false, this::appSettingsDialog),
                        new LinearLayout.LayoutParams(-1, -2));
            }
            scroll.post(() -> scroll.scrollTo(0, position));
        }
        if (tab == 0) {
            statusView.setTextColor(online ? ACCENT : AMBER);
            statusView.setText(online ? (sample.isNull("ac")
                    ? getString(R.string.online) : sample.optBoolean("ac") ? getString(R.string.online_ac) : getString(R.string.online_battery))
                    : status.isEmpty() ? api == null ? getString(R.string.connection_not_configured) : getString(R.string.connecting) : status);
            updateReadings();
        }
    }

    private String profileSignature() {
        JSONObject power = obj(state, "power");
        StringBuilder columns = new StringBuilder();
        for (int i = 0; i < 5; i++) columns.append(profileLabel(3, i)).append('|');
        return columns + obj(state, "alt").toString() + "|" + has("modes") + "|" + has("fan_boost")
                + "|" + power.opt("mode") + "|" + power.opt("manager") + "|" + power.opt("current_profile")
                + "|" + power.opt("current_table") + "|" + power.opt("profile_index") + "|" + power.opt("slots")
                + "|" + power.opt("custom_support") + "|" + power.opt("turbo_support") + "|" + power.opt("fan_boost");
    }

    private void overview() {
        java.util.Arrays.fill(coolingReadings, null);
        LinearLayout profile = card(getString(R.string.mode_and_profile));
        JSONObject power = obj(state, "power");
        JSONObject alternate = obj(state, "alt");
        if (alternate.length() > 0) {
            JSONArray modes = alternate.optJSONArray("modes");
            if (modes != null) for (int i = 0; i < modes.length(); i++) {
                JSONObject mode = modes.optJSONObject(i);
                if (mode == null) continue;
                int id = mode.optInt("index", -1);
                if (id < 0) continue;
                action(profile, alternateModeName(mode.optString("id")), alternate.optInt("mode", -1) == id,
                        () -> send("mode", json("mode", id))).setEnabled(canWrite() && alternate.optBoolean("writes"));
            }
        } else if (has("modes")) {
            int current = power.optInt("mode", -1);
            LinearLayout grid = row();
            profile.addView(grid);
            for (int mode = 0; mode < MODE_NAMES.length; mode++) {
                int target = mode;
                if (mode == 2 && !power.optBoolean("turbo_support") || mode == 3 && !power.optBoolean("custom_support")) continue;
                if (mode == 2) {
                    grid = row();
                    profile.addView(grid);
                }
                Button item = action(grid, getString(MODE_NAMES[mode]), mode == current,
                        () -> send("mode", json("mode", target)));
                item.setLayoutParams(weighted());
                if (mode == current) item.setEnabled(false);
            }
            if (current >= 0 && current < MODE_KEYS.length) {
                String key = MODE_KEYS[current];
                int fallback = "std".equals(power.optString("manager")) || current > 1 ? 0 : 3;
                int slots = Math.min(10, obj(power, "slots").optInt(key, fallback));
                int selected = obj(power, "profile_index").optInt(key, -1);
                if (slots > 0) {
                    profile.addView(label(getString(R.string.profiles), 13, MUTED, true));
                    LinearLayout slotsRow = null;
                    for (int index = 0; index < slots; index++) {
                        if (index % 2 == 0) {
                            slotsRow = row();
                            profile.addView(slotsRow);
                        }
                        int target = index;
                        Button item = action(slotsRow, profileLabel(current, index), index == selected,
                                () -> send("profile", json("mode", current, "index", target)));
                        item.setLayoutParams(weighted());
                        if (index == selected) item.setEnabled(false);
                    }
                }
                if (!power.isNull("current_table")) {
                    profile.addView(label(getString(R.string.fan_curve, power.optString("current_table")), 13, MUTED, false));
                }
            }
        } else {
            profile.addView(label(getString(R.string.modes_unavailable), 15, MUTED, false));
        }
        if (has("fan_boost")) {
            boolean boost = power.optBoolean("fan_boost");
            action(profile, boost ? getString(R.string.disable_fan_boost) : getString(R.string.enable_fan_boost), boost,
                    () -> send("fanboost", json("on", !boost)));
        }
        LinearLayout sensors = card(getString(R.string.live_monitoring));
        String[] titles = {getString(R.string.cpu), getString(R.string.gpu), getString(R.string.fans), getString(R.string.memory), getString(R.string.battery), getString(R.string.network)};
        LinearLayout group = null;
        for (int i = 0; i < titles.length; i++) {
            if (i % 2 == 0) {
                group = row();
                sensors.addView(group);
            }
            LinearLayout cell = column();
            cell.setPadding(0, dp(10), dp(8), dp(10));
            cell.addView(label(titles[i], 13, MUTED, true));
            readings[i] = label("—", 15, TEXT, false);
            cell.addView(readings[i]);
            group.addView(cell, weighted());
        }
        new DeviceControls(this, state).renderCoolingOverview();
    }

    void coolingReading(int index, TextView view) { coolingReadings[index] = view; }

    private String alternateModeName(String mode) {
        switch (mode) {
            case "quiet": return getString(R.string.clevo_office);
            case "entertainment": return getString(R.string.clevo_balance);
            case "powersave": return getString(R.string.clevo_power_saving);
            case "performance": return getString(R.string.performance_mode);
            case "office": return getString(R.string.office);
            case "gaming": return getString(R.string.gaming);
            default: return mode;
        }
    }

    private String profileLabel(int mode, int index) {
        JSONObject item = obj(obj(state, "profiles"), "Mode" + PROFILE_PREFIX[mode] + "_Profile" + (index + 1));
        String name = item.isNull("CustomizeName") ? "" : item.optString("CustomizeName").trim();
        return mode == 3 && !name.isEmpty() && !name.matches("[0-9]+") ? name : getString(R.string.profile_number, index + 1);
    }

    private void updateReadings() {
        if (readings[0] == null || api == null || state.length() == 0) return;
        JSONObject cpu = obj(sample, "cpu"), gpu = obj(sample, "gpu"), fan = obj(sample, "fans");
        JSONObject mem = obj(sample, "memory"), battery = obj(sample, "battery"), net = obj(sample, "net");
        readings[0].setText(getString(R.string.chip_readings, reading(cpu, "temp", " °C"), reading(cpu, "usage", "%"),
                reading(cpu, "power_w", getString(R.string.unit_watts)), reading(cpu, "mhz", getString(R.string.unit_megahertz))));
        readings[1].setText(getString(R.string.chip_readings, reading(gpu, "temp", " °C"), reading(gpu, "usage", "%"),
                reading(gpu, "power_w", getString(R.string.unit_watts)), reading(gpu, "core_mhz", getString(R.string.unit_megahertz))));
        readings[2].setText(getString(R.string.fan_readings, reading(fan, "cpu_rpm", getString(R.string.unit_rpm)), reading(fan, "gpu_rpm", getString(R.string.unit_rpm))));
        readings[3].setText(getString(R.string.memory_readings, reading(mem, "usage", "%"), gib(mem, "used_mb"), gib(mem, "total_mb")));
        readings[4].setText(getString(R.string.battery_readings, reading(battery, "percent", "%"), reading(battery, "health", "%")));
        readings[5].setText(getString(R.string.network_readings, reading(net, "down_kbs", getString(R.string.unit_kilobytes_per_second)), reading(net, "up_kbs", getString(R.string.unit_kilobytes_per_second))));
        for (TextView item : readings) item.setTextColor(online ? TEXT : MUTED);
        JSONObject liquid = obj(state, "liquid"), flydigi = obj(state, "flydigi");
        if (coolingReadings[0] != null) {
            coolingReadings[0].setText(getString(R.string.liquid_readings, reading(liquid, "fan", "%"),
                    reading(liquid, "pump", getString(R.string.unit_volts)), reading(liquid, "temp", " °C")));
        }
        if (coolingReadings[1] != null) {
            coolingReadings[1].setText(getString(R.string.flydigi_readings, reading(flydigi, "current_rpm", getString(R.string.unit_rpm)),
                    reading(flydigi, "target_rpm", getString(R.string.unit_rpm))));
        }
    }

    private void history() {
        LinearLayout box = card(getString(R.string.temperature_history));
        LinearLayout ranges = row();
        box.addView(ranges);
        TextView hint = label("", 14, MUTED, false);
        HistoryChart chart = new HistoryChart(this);
        int[] times = {60, 300, 900, 3600, 86400};
        for (int i = 0; i < times.length; i++) {
            int range = times[i];
            ranges.addView(button(timeRange(this, range), historyRange == range, () -> {
                historyRange = range;
                renderedSignature = null;
                render();
            }), weighted());
        }
        box.addView(chart, new LinearLayout.LayoutParams(-1, dp(205)));
        box.addView(label(getString(R.string.cpu), 14, ACCENT, true));
        box.addView(label(getString(R.string.gpu), 14, AMBER, true));
        box.addView(hint);
        box.addView(button(getString(R.string.refresh_history), false, () -> fetchHistory(chart, hint)));
        fetchHistory(chart, hint);
    }

    static String timeRange(Context context, int seconds) {
        return seconds >= 3600 ? context.getString(R.string.range_hours, seconds / 3600)
                : context.getString(R.string.range_minutes, seconds / 60);
    }

    private void fetchHistory(HistoryChart chart, TextView hint) {
        if (api == null || getString(R.string.loading).contentEquals(hint.getText())) return;
        hint.setText(R.string.loading);
        LaptopApi client = api;
        int range = historyRange;
        long version = dashboardRevision;
        worker.execute(() -> {
            JSONArray values = null;
            Exception failure = null;
            try {
                values = client.history(range);
            } catch (Exception error) {
                failure = error;
            }
            JSONArray result = values;
            Exception error = failure;
            main.post(() -> {
                if (destroyed || api != client || dashboardRevision != version) return;
                if (result == null) {
                    hint.setText(explain(error));
                } else {
                    boolean plotted = chart.update(result, range);
                    hint.setText(plotted ? getString(R.string.history_samples, result.length()) : getString(R.string.no_temperature_history));
                }
            });
        });
    }

    int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
    LinearLayout column() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    LinearLayout row() { return new LinearLayout(this); }
    LinearLayout.LayoutParams weighted() { return new LinearLayout.LayoutParams(0, -2, 1); }

    TextView label(String text, int size, int color, boolean strong) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (strong) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    LinearLayout card(String name) {
        LinearLayout card = column();
        card.setBackground(shape(PANEL, 18, LINE));
        card.setPadding(dp(15), dp(13), dp(15), dp(10));
        TextView title = label(name, 20, TEXT, true);
        title.setPadding(0, 0, 0, dp(7));
        card.addView(title);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(12);
        content.addView(card, params);
        return card;
    }

    EditText field(String hint, String value, int input) {
        EditText view = new EditText(this);
        view.setTextColor(TEXT);
        view.setHintTextColor(MUTED);
        view.setTextSize(15);
        view.setHint(hint);
        view.setSingleLine((input & InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0);
        view.setInputType(input);
        view.setText(value);
        return view;
    }

    Button action(LinearLayout parent, String title, boolean active, Runnable click) {
        Button view = button(title, active, click);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        view.setEnabled(canWrite());
        return view;
    }

    Button button(String title, boolean active, Runnable click) {
        Button view = new Button(this);
        view.setText(title);
        view.setTextSize(13);
        view.setAllCaps(false);
        view.setMinimumHeight(dp(48));
        view.setMinHeight(dp(48));
        view.setMinimumWidth(0);
        view.setMinWidth(0);
        view.setPadding(dp(4), dp(6), dp(4), dp(6));
        view.setTextColor(active ? BACK : TEXT);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3078E1C0),
                new android.graphics.drawable.InsetDrawable(shape(active ? ACCENT : PANEL, 11, LINE), dp(2), dp(3), dp(2), dp(3)), null));
        view.setOnClickListener(ignored -> click.run());
        return view;
    }

    private GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    static JSONObject obj(JSONObject root, String key) {
        JSONObject value = root.optJSONObject(key);
        return value == null ? new JSONObject() : value;
    }

    private String reading(JSONObject root, String key, String units) {
        double number = root.optDouble(key);
        return Double.isNaN(number) ? "—" : String.format(locale(), number == Math.rint(number) ? "%.0f" : "%.1f", number) + units;
    }

    private String gib(JSONObject root, String key) {
        double number = root.optDouble(key);
        return Double.isNaN(number) ? "—" : String.format(locale(), "%.1f", number / 1024);
    }

    private Locale locale() {
        return getResources().getConfiguration().getLocales().get(0);
    }

    static JSONObject json(Object... entries) {
        JSONObject item = new JSONObject();
        try {
            for (int i = 0; i < entries.length; i += 2) item.put((String) entries[i], entries[i + 1]);
        } catch (org.json.JSONException error) {
            throw new IllegalArgumentException(error);
        }
        return item;
    }
}
