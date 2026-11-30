package app.uniwill.mobile;

import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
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
    interface Reply { void show(JSONObject response); }
    static final int BACK = Color.rgb(17, 24, 32), PANEL = Color.rgb(24, 37, 46),
            LINE = Color.rgb(48, 68, 81), TEXT = Color.rgb(236, 244, 246),
            MUTED = Color.rgb(166, 188, 201), ACCENT = Color.rgb(120, 225, 192),
            AMBER = Color.rgb(255, 193, 121);
    static final Locale EN = Locale.ENGLISH;
    private static final String[] MODE_KEYS = {"office", "gaming", "turbo", "custom"};
    private static final String[] MODE_NAMES = {"Office", "Gaming", "Turbo", "Custom"};
    private static final int[] PROFILE_PREFIX = {2, 1, 3, 4};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable poller = this::poll;
    private ConnectionStore store;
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
    private final TextView[] readings = new TextView[6];
    private final TextView[] coolingReadings = new TextView[2];
    private final ActivityResultLauncher<ScanOptions> scanner = registerForActivityResult(new ScanContract(), scan -> {
        if (scan != null && scan.getContents() != null) showPairingCode(scan.getContents());
    });

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new ConnectionStore(this);
        if (saved != null) tab = saved.getInt("tab");
        try {
            connection = store.load();
            if (connection != null) api = new LaptopApi(connection);
        } catch (Exception error) {
            status = "Set up the connection again.";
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
        header.setPadding(dp(20), dp(8), dp(12), dp(8));
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBox = column();
        titleBox.addView(label("Control Center", 24, TEXT, true));
        subtitle = label("Open Uniwill CC", 13, MUTED, false);
        titleBox.addView(subtitle);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("Connection", false, this::connectionDialog));
        root.addView(header);
        statusView = label("", 13, ACCENT, true);
        statusView.setPadding(dp(20), 0, dp(20), dp(7));
        root.addView(statusView, new LinearLayout.LayoutParams(-1, -2));
        tabs = row();
        tabs.setPadding(dp(14), 0, dp(14), dp(8));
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
        schedule(0);
    }

    @Override protected void onStop() {
        foreground = false;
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
        super.onSaveInstanceState(out);
    }

    private void showPairingCode(String contents) {
        if (pending) return;
        try {
            PairingCode pairing = PairingCode.parse(contents);
            new AlertDialog.Builder(this).setTitle("Import connection settings?")
                    .setMessage(pairing.address).setNegativeButton("Cancel", null)
                    .setPositiveButton("Continue", (dialog, which) ->
                            pair(pairing.address, pairing.token, pairing.fingerprint)).show();
        } catch (IllegalArgumentException error) {
            showError(error.getMessage());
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
        fields.addView(label("Enable external API and LAN access in Control Center → Settings → API.", 14, MUTED, false));
        String savedIp = connection == null ? "" : java.net.URI.create(connection.address).getHost();
        EditText ip = field("Laptop IPv4 address", savedIp,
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
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle("Connect to your laptop")
                .setView(form).setNegativeButton("Cancel", null).setPositiveButton("Continue", null);
        if (connection != null) builder.setNeutralButton("Forget", (dialog, which) -> disconnect());
        AlertDialog dialog = builder.create();
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            fields.addView(button("Scan pairing QR", false, () -> {
                dialog.dismiss();
                scanner.launch(new ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt("Scan the Control Center pairing QR").setBeepEnabled(false));
            }));
        }
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                String address = manualAddress(ip.getText().toString(), https.isChecked());
                dialog.dismiss();
                pair(address, "", "");
            } catch (IllegalArgumentException error) {
                ip.setError(error.getMessage());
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

    private void pair(String address, String key, String qrFingerprint) {
        if (!LaptopApi.https(address)) {
            new AlertDialog.Builder(this).setTitle("Use unencrypted HTTP?")
                    .setMessage("HTTP sends your API key and commands in plain text. Continue only on a trusted network.\n\n" + address)
                    .setNegativeButton("Cancel", null).setPositiveButton("Use HTTP", (dialog, which) ->
                            finishPairing(address, key, "")).show();
            return;
        }
        pending = true;
        schedule(0);
        actionStatus = "Checking the laptop certificate…";
        render();
        worker.execute(() -> {
            try {
                String fingerprint = LaptopApi.discoverFingerprint(address);
                main.post(() -> {
                    if (destroyed) return;
                    endConnectionCheck("");
                    if (!qrFingerprint.isEmpty() && !qrFingerprint.equals(fingerprint)) {
                        showError("The certificate does not match this QR code. Generate a new code using the current fingerprint.");
                        return;
                    }
                    if (sameConnection(address, fingerprint)) {
                        finishPairing(address, key, fingerprint);
                        return;
                    }
                    boolean changed = connection != null && connection.address.equals(address);
                    String grouped = fingerprint.substring(0, 32).replaceAll("(.{8})(?!$)", "$1 ") + "\n"
                            + fingerprint.substring(32).replaceAll("(.{8})(?!$)", "$1 ");
                    new AlertDialog.Builder(this).setTitle(changed ? "Trust the new certificate?" : "Trust this certificate?")
                            .setMessage(address + "\n\nSHA-256\n" + grouped
                                    + "\n\nCompare it with the fingerprint in Control Center → Settings → API.")
                            .setNegativeButton("Cancel", null).setPositiveButton("Trust certificate", (dialog, which) ->
                                    finishPairing(address, key, fingerprint)).show();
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

    private void finishPairing(String address, String providedKey, String fingerprint) {
        String key = providedKey.isEmpty() && sameConnection(address, fingerprint) ? connection.token : providedKey;
        if (key.isEmpty()) {
            keyDialog(address, fingerprint, "");
        } else {
            try {
                connect(new LaptopApi.Connection(address, key, fingerprint));
            } catch (Exception error) {
                showError(explain(error));
            }
        }
    }

    private void keyDialog(String address, String fingerprint, String error) {
        LinearLayout fields = column();
        fields.setPadding(dp(22), 0, dp(22), dp(8));
        fields.addView(label(error + "Get the external key from Control Center → Settings → API.", 14, MUTED, false));
        EditText key = field("External API key (uwx_…)", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fields.addView(key);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("External API key").setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Connect", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                connect(new LaptopApi.Connection(address, key.getText().toString(), fingerprint));
                dialog.dismiss();
            } catch (Exception failure) {
                key.setError(explain(failure));
            }
        }));
        dialog.show();
    }

    private void showError(String message) {
        new AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show();
    }

    private void connect(LaptopApi.Connection candidate) throws Exception {
        LaptopApi client = new LaptopApi(candidate);
        pending = true;
        schedule(0);
        actionStatus = "Checking connection…";
        render();
        worker.execute(() -> {
            JSONObject initial = null;
            Exception failure = null;
            try {
                initial = client.state();
                store.save(candidate);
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
                    actionStatus = "Connection not saved. " + explain(result);
                }
                renderedSignature = null;
                render();
                schedule(0);
                if (foreground && result instanceof LaptopApi.AccessException
                        && ((LaptopApi.AccessException) result).status == 401) {
                    keyDialog(candidate.address, candidate.fingerprint, "The API key was rejected. ");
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
        actionStatus = "Running command…";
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
                        ? "Command accepted." : "Command accepted. Device status will update after reconnecting.";
                render();
                if (result == null && display != null && foreground) display.show(reply);
                schedule(0);
            });
        });
    }

    private String explain(Exception error) {
        if (error instanceof SSLException) {
            return "HTTPS verification failed. Check the certificate and its expiry in Control Center.";
        }
        if (error instanceof SocketTimeoutException || error instanceof java.net.SocketException
                || error instanceof UnknownHostException) {
            return "Laptop unavailable. Check its address and network connection.";
        }
        String detail = error.getMessage();
        return detail == null || detail.isEmpty() ? "Could not reach Control Center." : detail;
    }

    boolean canWrite() { return online && !pending; }
    boolean has(String capability) {
        return obj(obj(state, "capabilities"), capability).optBoolean("available");
    }

    private void render() {
        JSONObject platform = obj(state, "platform");
        String device = platform.optString("display_name", platform.optString("project_name", "Open Uniwill CC"));
        subtitle.setText(device);
        statusView.setTextColor(online ? ACCENT : AMBER);
        statusView.setText(online ? (sample.isNull("ac")
                ? "Online" : sample.optBoolean("ac") ? "Online · AC power" : "Online · Battery power")
                : status.isEmpty() ? api == null ? "Connection not configured" : "Connecting…" : status);
        actionView.setText(actionStatus);
        actionView.setVisibility(actionStatus.isEmpty() ? View.GONE : View.VISIBLE);
        String signature = tab + "|" + (api != null) + "|" + online + "|" + pending
                + "|" + (tab == 0 ? profileSignature() + "|" + DeviceControls.coolingSignature(state)
                : tab == 2 ? DeviceControls.signature(state) : "");
        if (!signature.equals(renderedSignature)) {
            boolean tabChanged = renderedSignature == null || !renderedSignature.startsWith(tab + "|");
            int position = tabChanged ? 0 : scroll.getScrollY();
            renderedSignature = signature;
            dashboardRevision++;
            tabs.removeAllViews();
            String[] names = {"Overview", "History", "Controls"};
            for (int i = 0; i < names.length; i++) {
                int page = i;
                Button item = button(names[i], tab == i, () -> { tab = page; render(); });
                item.setSelected(tab == i);
                tabs.addView(item, weighted());
            }
            content.removeAllViews();
            if (api == null || state.length() == 0) {
                LinearLayout box = card("Your laptop");
                box.addView(label("Connect to open-uniwill-cc over your local network to monitor sensors and switch profiles.",
                        16, MUTED, false));
                box.addView(button("Set up connection", true, this::connectionDialog));
            } else if (tab == 0) {
                overview();
            } else if (tab == 1) {
                history();
            } else {
                new DeviceControls(this, state).render();
            }
            scroll.post(() -> scroll.scrollTo(0, position));
        }
        if (tab == 0) updateReadings();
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
        LinearLayout profile = card("Mode and profile");
        JSONObject power = obj(state, "power");
        JSONObject alternate = obj(state, "alt");
        if (alternate.length() > 0) {
            JSONArray modes = alternate.optJSONArray("modes");
            if (modes != null) for (int i = 0; i < modes.length(); i++) {
                JSONObject mode = modes.optJSONObject(i);
                if (mode == null) continue;
                int id = mode.optInt("index", -1);
                if (id < 0) continue;
                action(profile, mode.optString("id"), alternate.optInt("mode", -1) == id,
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
                Button item = action(grid, MODE_NAMES[mode], mode == current,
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
                    profile.addView(label("Profiles", 13, MUTED, true));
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
                    profile.addView(label("Fan curve  " + power.optString("current_table"), 13, MUTED, false));
                }
            }
        } else {
            profile.addView(label("Mode switching is unavailable on this laptop.", 15, MUTED, false));
        }
        if (has("fan_boost")) {
            boolean boost = power.optBoolean("fan_boost");
            action(profile, boost ? "Disable Fan Boost" : "Enable Fan Boost", boost,
                    () -> send("fanboost", json("on", !boost)));
        }
        LinearLayout sensors = card("Live monitoring");
        String[] titles = {"CPU", "GPU", "Fans", "Memory", "Battery", "Network"};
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

    private String profileLabel(int mode, int index) {
        JSONObject item = obj(obj(state, "profiles"), "Mode" + PROFILE_PREFIX[mode] + "_Profile" + (index + 1));
        String name = item.isNull("CustomizeName") ? "" : item.optString("CustomizeName").trim();
        return mode == 3 && !name.isEmpty() && !name.matches("[0-9]+") ? name : "Profile " + (index + 1);
    }

    private void updateReadings() {
        if (readings[0] == null || api == null || state.length() == 0) return;
        JSONObject cpu = obj(sample, "cpu"), gpu = obj(sample, "gpu"), fan = obj(sample, "fans");
        JSONObject mem = obj(sample, "memory"), battery = obj(sample, "battery"), net = obj(sample, "net");
        readings[0].setText(getString(R.string.chip_readings, reading(cpu, "temp", " °C"), reading(cpu, "usage", "%"),
                reading(cpu, "power_w", " W"), reading(cpu, "mhz", " MHz")));
        readings[1].setText(getString(R.string.chip_readings, reading(gpu, "temp", " °C"), reading(gpu, "usage", "%"),
                reading(gpu, "power_w", " W"), reading(gpu, "core_mhz", " MHz")));
        readings[2].setText(getString(R.string.fan_readings, reading(fan, "cpu_rpm", " rpm"), reading(fan, "gpu_rpm", " rpm")));
        readings[3].setText(getString(R.string.memory_readings, reading(mem, "usage", "%"), gib(mem, "used_mb"), gib(mem, "total_mb")));
        readings[4].setText(getString(R.string.battery_readings, reading(battery, "percent", "%"), reading(battery, "health", "%")));
        readings[5].setText(getString(R.string.network_readings, reading(net, "down_kbs", " KB/s"), reading(net, "up_kbs", " KB/s")));
        for (TextView item : readings) item.setTextColor(online ? TEXT : MUTED);
        JSONObject liquid = obj(state, "liquid"), flydigi = obj(state, "flydigi");
        if (coolingReadings[0] != null) {
            coolingReadings[0].setText(getString(R.string.liquid_readings, reading(liquid, "fan", "%"),
                    reading(liquid, "pump", " V"), reading(liquid, "temp", " °C")));
        }
        if (coolingReadings[1] != null) {
            coolingReadings[1].setText(getString(R.string.flydigi_readings, reading(flydigi, "current_rpm", " rpm"),
                    reading(flydigi, "target_rpm", " rpm")));
        }
    }

    private void history() {
        LinearLayout box = card("Temperature history");
        LinearLayout ranges = row();
        box.addView(ranges);
        TextView hint = label("", 14, MUTED, false);
        HistoryChart chart = new HistoryChart(this);
        int[] times = {60, 300, 900, 3600, 86400};
        String[] labels = {"1m", "5m", "15m", "1h", "24h"};
        for (int i = 0; i < times.length; i++) {
            int range = times[i];
            ranges.addView(button(labels[i], historyRange == range, () -> {
                historyRange = range;
                renderedSignature = null;
                render();
            }), weighted());
        }
        box.addView(chart, new LinearLayout.LayoutParams(-1, dp(205)));
        box.addView(label("CPU", 14, ACCENT, true));
        box.addView(label("GPU", 14, AMBER, true));
        box.addView(hint);
        box.addView(button("Refresh history", false, () -> fetchHistory(chart, hint)));
        fetchHistory(chart, hint);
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
                    hint.setText(plotted ? getString(R.string.history_samples, result.length()) : "No temperatures were recorded in this period.");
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

    static String reading(JSONObject root, String key, String units) {
        double number = root.optDouble(key);
        return Double.isNaN(number) ? "—" : String.format(EN, number == Math.rint(number) ? "%.0f" : "%.1f", number) + units;
    }

    private static String gib(JSONObject root, String key) {
        double number = root.optDouble(key);
        return Double.isNaN(number) ? "—" : String.format(EN, "%.1f", number / 1024);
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
