package app.uniwill.mobile;

import android.app.AlertDialog;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import static app.uniwill.mobile.MainActivity.*;

final class DeviceControls {
    private static final String[][] SWITCHES = {
            {"winkey_lock", "Windows key lock"}, {"fn_lock", "Fn lock"},
            {"usb_charger", "USB power in sleep"}, {"touchpad_enabled", "Touchpad"},
            {"touchpad_toggle", "Touchpad toggle gesture"}, {"ac_recovery", "Power on when plugged in"},
            {"dgpu_direct", "NVIDIA discrete GPU mode"}, {"wifi", "Wi-Fi"}, {"bluetooth", "Bluetooth"},
            {"osd", "On-screen notifications"}, {"history_record", "Record sensor history"},
            {"profile_autoapply", "Apply profile edits automatically"}, {"flydigi_automation", "Flydigi automation"}
    };
    private final MainActivity ui;
    private final JSONObject state;

    DeviceControls(MainActivity ui, JSONObject state) {
        this.ui = ui;
        this.state = state;
    }

    static String signature(JSONObject state) {
        JSONObject afterburner = obj(state, "afterburner");
        return obj(state, "capabilities") + "|" + obj(state, "settings") + "|" + obj(state, "automation")
                + "|" + obj(state, "battery") + "|" + obj(state, "keyboard") + "|" + state.opt("modules")
                + "|" + afterburner.opt("profiles") + "|" + afterburner.opt("default") + "|" + afterburner.opt("last_slot")
                + "|" + afterburner.opt("enabled") + "|" + afterburner.opt("launch")
                + "|" + obj(state, "power").opt("slots") + "|" + obj(state, "sysprofile").opt("available")
                + "|" + coolingSignature(state);
    }

    static String coolingSignature(JSONObject state) {
        JSONObject liquid = obj(state, "liquid"), flydigi = obj(state, "flydigi");
        JSONObject caps = obj(state, "capabilities");
        return obj(caps, "liquid_cooler") + "|" + obj(caps, "flydigi_cooler")
                + "|" + liquid.opt("connected") + "|" + liquid.opt("name") + "|" + liquid.opt("status")
                + "|" + liquid.opt("priming") + "|" + liquid.opt("ec_support")
                + "|" + liquid.opt("pump_levels")
                + "|" + liquid.opt("scan") + "|" + liquid.opt("profiles") + "|" + liquid.opt("profile") + "|" + liquid.opt("config")
                + "|" + flydigi.opt("connected") + "|" + flydigi.opt("model") + "|" + flydigi.opt("config")
                + "|" + flydigi.opt("max_gear") + "|" + flydigi.opt("rpm_max") + "|" + flydigi.opt("ble_available");
    }

    void render() {
        battery();
        lighting();
        switches();
        liquid(false);
        flydigi(false);
        afterburner();
        modules();
        LinearLayout limits = ui.card("Remote access");
        hint(limits, "Use Control Center on your laptop to edit performance profiles and fan curves, update the software, or change controller settings.");
    }

    void renderCoolingOverview() {
        liquid(true);
        flydigi(true);
    }

    private void battery() {
        JSONObject battery = obj(state, "battery");
        if (!ui.has("battery_modes") && !ui.has("battery_limits") && !battery.optBoolean("typec_priority_support")) return;
        LinearLayout card = ui.card("Charging");
        if (ui.has("battery_modes")) {
            String[] labels = {"Full capacity", "Balanced", "Stationary"};
            choose(card, "Battery mode", labels, battery.optInt("health_mode", -1),
                    index -> ui.send("battery", json("health_mode", index)));
        }
        if (ui.has("battery_limits")) {
            int lower = battery.optInt("limit_down", 80), upper = battery.optInt("limit_up", 100);
            ui.action(card, "Charge limits  " + lower + "–" + upper + "%", false, () -> {
                LinearLayout form = form();
                EditText low = number(form, "Resume charging (%)", lower);
                EditText high = number(form, "Stop charging (%)", upper);
                edit("Charge limits", form, () -> {
                    int start = integer(low, 40, 95), end = integer(high, 50, 100);
                    if (start >= end) throw new IllegalArgumentException("The lower limit must be below the upper limit.");
                    ui.send("battery", json("limit_up", end, "limit_down", start));
                });
            });
        }
        if (battery.optBoolean("typec_priority_support")) {
            toggle(card, "USB-C priority", battery.optBoolean("typec_priority"),
                    value -> ui.send("battery", json("typec_priority", value)));
        }
    }

    private void lighting() {
        JSONObject keyboard = obj(state, "keyboard"), effect = obj(keyboard, "effect");
        if (ui.has("keyboard_backlight") || ui.has("keyboard_rgb")) {
            LinearLayout card = ui.card("Keyboard lighting");
            toggle(card, "Lighting", keyboard.optBoolean("power"), value -> ui.send("keyboard/power", json("on", value)));
            if ("rgb".equals(keyboard.optString("kind"))) {
                int light = effect.optInt("light", 4), speed = effect.optInt("speed", 2);
                ui.action(card, "Color, brightness and effect", false, () -> {
                    LinearLayout form = form();
                    JSONObject effects = obj(keyboard, "effects");
                    JSONArray unsupported = keyboard.optJSONArray("unsupported_effects");
                    JSONArray unchecked = keyboard.optJSONArray("untested_effects");
                    List<Integer> ids = new ArrayList<>();
                    List<String> names = new ArrayList<>();
                    for (int id = 0; id < 100; id++) {
                        String key = String.valueOf(id);
                        if (!effects.has(key) || contains(unsupported, id) || contains(unchecked, id)) continue;
                        ids.add(id);
                        names.add(effects.optString(key));
                    }
                    if (ids.isEmpty()) {
                        ids.add(0);
                        names.add("Static");
                    }
                    android.widget.Spinner spinner = new android.widget.Spinner(ui);
                    android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(ui,
                            android.R.layout.simple_spinner_dropdown_item, names);
                    spinner.setAdapter(adapter);
                    spinner.setSelection(Math.max(0, ids.indexOf(effect.optInt("idx", 0))));
                    form.addView(spinner);
                    EditText brightness = number(form, "Brightness (0–4)", light);
                    EditText rate = number(form, "Speed (0–4)", speed);
                    EditText color = color(form, effect.optJSONArray("colors"));
                    edit("Keyboard lighting", form, () -> ui.send("keyboard/effect",
                            json("effect", ids.get(spinner.getSelectedItemPosition()), "light", integer(brightness, 0, 4),
                                    "speed", integer(rate, 0, 4), "direction", effect.optInt("direction"),
                                    "circular", effect.optBoolean("circular"), "colors", colors(color))));
                });
                payload(card, "Advanced effect settings", "keyboard/effect",
                        json("effect", effect.optInt("idx"), "light", light, "speed", speed,
                                "direction", effect.optInt("direction"), "colors", effect.opt("colors")));
            } else {
                int max = keyboard.optInt("max_level", 4);
                numeric(card, "Brightness", keyboard.optInt("level", 0), 0, max,
                        value -> ui.send("keyboard/level", json("level", value)));
                if (ui.has("keyboard_rgb")) {
                    ui.action(card, "Keyboard color", false, () -> {
                        LinearLayout form = form();
                        EditText color = color(form, new JSONArray().put(keyboard.opt("colour")));
                        edit("Keyboard color", form, () ->
                                ui.send("keyboard/colour", json("colour", colors(color).optJSONArray(0))));
                    });
                }
            }
        }
        JSONObject bar = obj(keyboard, "lightbar"), zones = obj(bar, "zones");
        if (!ui.has("lightbar") || zones.length() == 0) return;
        LinearLayout card = ui.card("Light bar");
        Iterator<String> names = zones.keys();
        while (names.hasNext()) {
            String name = names.next();
            JSONObject zone = obj(zones, name);
            String label = "hinge".equals(name) ? "Light strip" : "logo".equals(name) ? "Logo" : name;
            toggle(card, label, zone.optBoolean("power"),
                    value -> ui.send("lightbar", json("zone", name, "power", value)));
            ui.action(card, label + " · Effect", false, () -> {
                LinearLayout form = form();
                JSONArray list = bar.optJSONArray("effects");
                String[] effects = strings(list);
                if (effects.length == 0) effects = new String[]{"static"};
                String[] options = effects;
                android.widget.Spinner spinner = new android.widget.Spinner(ui);
                spinner.setAdapter(new android.widget.ArrayAdapter<>(ui, android.R.layout.simple_spinner_dropdown_item, options));
                spinner.setSelection(Math.max(0, java.util.Arrays.asList(options).indexOf(zone.optString("effect"))));
                form.addView(spinner);
                EditText brightness = number(form, "Brightness (0–4)", zone.optInt("light", 2));
                EditText speed = number(form, "Speed (0–4)", zone.optInt("speed", 2));
                EditText color = color(form, zone.optJSONArray("colors"));
                edit(label, form, () -> ui.send("lightbar", json("zone", name, "effect", spinner.getSelectedItem().toString(),
                        "light", integer(brightness, 0, 4), "speed", integer(speed, 0, 4), "colors", colors(color))));
            });
        }
    }

    private void switches() {
        JSONObject settings = obj(state, "settings"), automation = obj(state, "automation");
        LinearLayout card = ui.card("Switches");
        for (String[] item : SWITCHES) {
            String key = item[0], title = item[1];
            if (!(settings.opt(key) instanceof Boolean) && !(settings.opt(key) instanceof Number)) continue;
            boolean current = settings.opt(key) instanceof Number ? settings.optInt(key) != 0 : settings.optBoolean(key);
            toggle(card, title, current, value -> {
                Runnable apply = () -> ui.send("setting", json("key", key, "value", value));
                if ("wifi".equals(key) && !value) confirm("Turn off Wi-Fi?", "The laptop may go offline.", apply);
                else if ("dgpu_direct".equals(key)) confirm("Change NVIDIA GPU mode?", "This change takes effect after you restart the laptop.", apply);
                else apply.run();
            });
        }
        if (!settings.isNull("kb_timeout")) numeric(card, "Backlight timeout (seconds)", settings.optInt("kb_timeout"), 0, 3600,
                value -> ui.send("setting", json("key", "kb_timeout", "value", value)));
        JSONObject keyboard = obj(state, "keyboard");
        if (keyboard.optBoolean("picture_modes_switch")) toggle(card, "Per-key effects",
                !keyboard.optBoolean("picture_modes_blocked"),
                value -> ui.send("setting", json("key", "kb_picture_modes", "value", value)));
        if (ui.has("automation")) {
            LinearLayout rules = ui.card("Automation");
            settingToggle(rules, "Temperature alerts", "alerts", automation);
            settingToggle(rules, "Fan Boost on high temperature", "overheat_boost", automation);
            settingToggle(rules, "Turn off keyboard lighting on battery", "kb_off_on_battery", automation);
            for (String component : new String[]{"cpu", "gpu"}) {
                String key = component + "_alert";
                if (!automation.isNull(key)) numeric(rules, "Alert threshold for " + component.toUpperCase(java.util.Locale.ROOT) + ", °C",
                        automation.optInt(key), 60, 105, value -> ui.send("setting", json("key", key, "value", value)));
            }
            modeRule(rules, "Mode on AC power", "mode_on_ac", automation);
            modeRule(rules, "Mode on battery", "mode_on_battery", automation);
            if (obj(state, "sysprofile").optBoolean("available")) {
                settingToggle(rules, "Sync system power profile", "ppd_sync", automation);
                settingToggle(rules, "Follow system power profile", "ppd_follow", automation);
                payload(rules, "System profile mapping", "setting",
                        json("key", "ppd_modes", "value", obj(automation, "ppd_modes")), "ppd_modes");
            }
        }
    }

    private void modeRule(LinearLayout card, String title, String key, JSONObject state) {
        if (!state.has(key)) return;
        List<String> labels = new ArrayList<>(java.util.Arrays.asList("Keep current mode", "Office", "Gaming"));
        List<Object> modes = new ArrayList<>(java.util.Arrays.asList("keep", 0, 1));
        if (ui.has("turbo_mode")) { labels.add("Turbo"); modes.add(2); }
        if (ui.has("custom_mode")) { labels.add("Custom"); modes.add(3); }
        if ("mode_on_ac".equals(key)) { labels.add("Restore previous mode"); modes.add("previous"); }
        choose(card, title, labels.toArray(new String[0]), modes.indexOf(state.opt(key)),
                index -> ui.send("setting", json("key", key, "value", modes.get(index))));
    }

    private void settingToggle(LinearLayout card, String title, String key, JSONObject state) {
        if (!state.isNull(key)) toggle(card, title, state.optBoolean(key),
                value -> ui.send("setting", json("key", key, "value", value)));
    }

    private void liquid(boolean overview) {
        if (!ui.has("liquid_cooler")) return;
        JSONObject lc = obj(state, "liquid");
        LinearLayout card = ui.card("Liquid cooling");
        boolean connected = lc.optBoolean("connected");
        hint(card, connected ? lc.optString("name", "Connected") : "Not connected");
        if (overview && connected) {
            android.widget.TextView reading = ui.label("", 14, MUTED, false);
            card.addView(reading);
            ui.coolingReading(0, reading);
        }
        if (!connected) {
            ui.action(card, "Find liquid cooler", false, () -> ui.send("lc/scan", json(), response -> {
                JSONArray devices = response.optJSONArray("devices");
                List<String> labels = new ArrayList<>(), addresses = new ArrayList<>();
                if (devices != null) for (int i = 0; i < devices.length(); i++) {
                    JSONObject device = devices.optJSONObject(i);
                    if (device == null || device.optString("address").isEmpty()) continue;
                    addresses.add(device.optString("address"));
                    labels.add(device.optString("name", device.optString("address")));
                }
                if (labels.isEmpty()) {
                    new AlertDialog.Builder(ui).setMessage("No liquid cooler found.").setPositiveButton("OK", null).show();
                    return;
                }
                new AlertDialog.Builder(ui).setTitle("Connect liquid cooler").setItems(labels.toArray(new String[0]),
                        (dialog, index) -> ui.send("lc/connect", json("address", addresses.get(index)))).show();
            }));
        } else {
            ui.action(card, "Disconnect cooler", false, () -> ui.send("lc/disconnect", json()));
            ui.action(card, lc.optBoolean("priming") ? "Stop priming" : "Prime coolant loop", false,
                    () -> confirm("Prime coolant loop", "Change the current priming state?",
                            () -> ui.send("lc/prime", json("stop", lc.optBoolean("priming")))));
            if (!overview) ui.action(card, "Suspend liquid cooling", false,
                    () -> confirm("Suspend liquid cooling?", "The laptop will switch to its internal cooling.",
                            () -> ui.send("lc/suspend", json())));
        }
        JSONObject config = obj(lc, "config");
        List<String> modes = new ArrayList<>(java.util.Arrays.asList("auto", "laptop", "manual", "high", "medium", "low", "off"));
        List<String> labels = new ArrayList<>(java.util.Arrays.asList("Auto", "Follow laptop mode",
                "Manual", "High", "Medium", "Low", "Off"));
        if (lc.optBoolean("ec_support")) { modes.add("ec"); labels.add("Controller"); }
        choose(card, "Cooling mode", labels.toArray(new String[0]), modes.indexOf(config.optString("mode")),
                index -> ui.send("lc/config", json("mode", modes.get(index))));
        if ("manual".equals(config.optString("mode"))) {
            numeric(card, "Cooler fan (%)", config.optInt("fan"), 0, 100,
                    value -> ui.send("lc/config", json("mode", "manual", "fan", value)));
            choosePumpLevel(card, lc, config.optInt("pump", -1));
        }
        JSONObject rgb = obj(config, "rgb");
        if (rgb.length() > 0) toggle(card, "Cooler lighting", rgb.optBoolean("on"),
                value -> ui.send("lc/config", json("rgb", json("on", value))));
        profiles(card, lc);
        if (!overview) {
            payload(card, "Cooling settings", "lc/config", json("mode", config.optString("mode", "auto")));
            payload(card, "Manage cooler profiles", "lc/profile", json("action", "save"));
        }
    }

    private void choosePumpLevel(LinearLayout card, JSONObject liquid, int current) {
        JSONArray advertised = liquid.optJSONArray("pump_levels");
        if (advertised == null) return;
        List<Integer> levels = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < advertised.length(); i++) {
            int level = advertised.optInt(i, -1);
            if (level < 0) continue;
            levels.add(level);
            labels.add(level == 0 ? "Off" : level + " V");
        }
        choose(card, "Pump voltage", labels.toArray(new String[0]), levels.indexOf(current), index -> {
            int level = levels.get(index);
            Runnable apply = () -> ui.send("lc/config", json("mode", "manual", "pump", level));
            if (level == 0) confirm("Stop the pump?", "Coolant will stop circulating.", apply);
            else if (level == 12) confirm("Use 12 V?", "This voltage may shorten the pump's life.", apply);
            else apply.run();
        });
    }

    private void profiles(LinearLayout card, JSONObject lc) {
        JSONArray profiles = lc.optJSONArray("profiles");
        if (profiles == null) return;
        List<String> names = new ArrayList<>(), ids = new ArrayList<>();
        for (int i = 0; i < profiles.length(); i++) {
            JSONObject item = profiles.optJSONObject(i);
            if (item == null || item.optString("id").isEmpty()) continue;
            ids.add(item.optString("id"));
            names.add(item.optString("name", item.optString("id")));
        }
        if (!ids.isEmpty()) choose(card, "Cooling profile", names.toArray(new String[0]), ids.indexOf(lc.optString("profile")),
                index -> ui.send("lc/profile", json("action", "apply", "id", ids.get(index))));
    }

    private void flydigi(boolean overview) {
        if (!ui.has("flydigi_cooler")) return;
        JSONObject F = obj(state, "flydigi"), config = obj(F, "config");
        LinearLayout card = ui.card("Flydigi BS");
        boolean connected = F.optBoolean("connected");
        hint(card, connected ? F.optString("model", "Connected") : "Not connected");
        if (overview && connected) {
            android.widget.TextView reading = ui.label("", 14, MUTED, false);
            card.addView(reading);
            ui.coolingReading(1, reading);
        }
        if (!connected && F.optBoolean("ble_available")) ui.action(card, "Find Bluetooth cooler", false,
                () -> ui.send("flydigi/search", json()));
        if (!overview && !config.isNull("ble_address") && !config.optString("ble_address").isEmpty()) ui.action(card, "Forget cooler", false,
                () -> confirm("Forget this Bluetooth cooler?", "You can pair the cooler again later.",
                        () -> ui.send("flydigi/forget", json())));
        if (!overview && connected) ui.action(card, "Refresh device settings", false, () -> ui.send("flydigi/refresh", json()));
        String[] modes = {"curve", "rpm", "gear", "stop", "device"};
        String selected = config.optString("mode");
        choose(card, "Cooler mode", new String[]{"Temperature curve", "Fixed RPM", "Gear", "Stop", "Device mode"},
                java.util.Arrays.asList(modes).indexOf(selected), index -> ui.send("flydigi/config", json("mode", modes[index])));
        int maxRpm = F.optInt("rpm_max", 5000);
        if ("rpm".equals(selected) && maxRpm > 0) numeric(card, "Cooler speed (RPM)", config.optInt("rpm"), 0, maxRpm,
                value -> ui.send("flydigi/config", json("mode", "rpm", "rpm", value)));
        if ("gear".equals(selected)) {
            choose(card, "Gear", new String[]{"1", "2", "3", "4"}, config.optInt("gear") - 1,
                    index -> ui.send("flydigi/config", json("mode", "gear", "gear", index + 1)));
            String[] levels = {"low", "mid", "high"};
            choose(card, "Gear level", new String[]{"Low", "Medium", "High"},
                    java.util.Arrays.asList(levels).indexOf(config.optString("level")),
                    index -> ui.send("flydigi/config", json("mode", "gear", "level", levels[index])));
        }
        if ("curve".equals(selected)) {
            int slots = Math.max(1, Math.min(5, F.optInt("curve_slots", 5)));
            String[] names = new String[slots];
            JSONArray stored = config.optJSONArray("curves");
            for (int i = 0; i < slots; i++) {
                JSONObject item = stored == null ? null : stored.optJSONObject(i);
                names[i] = item == null ? "Curve " + (i + 1) : item.optString("name", "Curve " + (i + 1));
            }
            choose(card, "Curve preset", names, config.optInt("slot"), index ->
                    ui.send("flydigi/config", json("mode", "curve", "slot", index)));
        }
        if (!overview) {
            payload(card, "Advanced Flydigi settings", "flydigi/config",
                    json("mode", config.optString("mode", "device"), "curve", config.opt("curve")));
            if (connected) payload(card, "On-device settings", "flydigi/device", json());
        }
    }

    private void afterburner() {
        if (!ui.has("afterburner")) return;
        JSONObject ab = obj(state, "afterburner");
        LinearLayout card = ui.card("MSI Afterburner");
        settingToggle(card, "Switch profiles with laptop mode", "afterburner", json("afterburner", ab.optBoolean("enabled")));
        settingToggle(card, "Launch Afterburner automatically", "afterburner_launch", json("afterburner_launch", ab.optBoolean("launch")));
        String[] slots = {"1", "2", "3", "4", "5"};
        choose(card, "Apply profile", slots, ab.optInt("last_slot", 0) - 1, index ->
                ui.send("afterburner", json("action", "apply", "slot", index + 1)));
        choose(card, "Default profile", new String[]{"None", "1", "2", "3", "4", "5"}, ab.optInt("default"),
                index -> ui.send("afterburner", json("action", "default", "slot", index == 0 ? JSONObject.NULL : index)));
        if (ab.optInt("default") > 0) ui.action(card, "Apply default profile", false,
                () -> ui.send("afterburner", json("action", "apply_default")));
        payload(card, "Laptop mode mapping", "afterburner", json("action", "profile", "mode", 0, "slot", 1));
    }

    private void modules() {
        JSONArray list = state.optJSONArray("modules");
        if (list == null) return;
        LinearLayout card = null;
        for (int i = 0; i < list.length(); i++) {
            JSONObject module = list.optJSONObject(i);
            if (module == null || !module.optBoolean("available")) continue;
            if (card == null) card = ui.card("Service modules");
            String name = module.optString("name");
            boolean live = module.optBoolean("live");
            toggle(card, module.optString("title", name), module.optBoolean("enabled"),
                    value -> {
                        Runnable apply = () -> ui.send("module", json("name", name, "enabled", value));
                        if (live) apply.run();
                        else confirm("Change this module?", "This change takes effect after you restart the service.", apply);
                    });
        }
    }

    private void hint(LinearLayout card, String text) {
        card.addView(ui.label(text, 14, MUTED, false));
    }

    private void choose(LinearLayout card, String title, String[] choices, int selected, Index change) {
        if (choices.length == 0) return;
        String caption = selected >= 0 && selected < choices.length ? title + " · " + choices[selected] : title;
        ui.action(card, caption, false, () -> {
            AlertDialog dialog = new AlertDialog.Builder(ui).setTitle(title)
                    .setSingleChoiceItems(choices, selected, (picker, index) -> {
                        picker.dismiss();
                        change.apply(index);
                    }).setNegativeButton("Cancel", null).create();
            dialog.show();
        });
    }

    private void toggle(LinearLayout card, String title, boolean current, Toggle change) {
        ui.action(card, title + (current ? " · On" : " · Off"), current, () -> change.apply(!current));
    }

    private void confirm(String title, String detail, Runnable apply) {
        new AlertDialog.Builder(ui).setTitle(title).setMessage(detail).setNegativeButton("Cancel", null)
                .setPositiveButton("Confirm", (dialog, which) -> apply.run()).show();
    }

    private void numeric(LinearLayout card, String title, int value, int low, int high, Index change) {
        ui.action(card, title + " · " + value, false, () -> {
            LinearLayout form = form();
            EditText input = number(form, low + "–" + high, value);
            edit(title, form, () -> change.apply(integer(input, low, high)));
        });
    }

    private void payload(LinearLayout card, String title, String route, JSONObject initial) {
        payload(card, title, route, initial, null);
    }

    private void payload(LinearLayout card, String title, String route, JSONObject initial, String setting) {
        ui.action(card, title, false, () -> {
            LinearLayout form = form();
            form.addView(ui.label("Command parameters in JSON", 14, MUTED, false));
            EditText input = ui.field("{}", initial.toString(),
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setMinLines(3);
            form.addView(input);
            edit(title, form, () -> {
                JSONObject body = new JSONObject(input.getText().toString());
                if (setting != null) body.put("key", setting);
                ui.send(route, body);
            });
        });
    }

    private LinearLayout form() {
        LinearLayout form = ui.column();
        form.setPadding(ui.dp(22), ui.dp(5), ui.dp(22), ui.dp(8));
        return form;
    }

    private EditText number(LinearLayout form, String title, int initial) {
        form.addView(ui.label(title, 14, MUTED, false));
        EditText input = ui.field(title, String.valueOf(initial), InputType.TYPE_CLASS_NUMBER);
        form.addView(input);
        return input;
    }

    private int integer(EditText input, int low, int high) {
        try {
            int value = Integer.parseInt(input.getText().toString().trim());
            if (value >= low && value <= high) return value;
        } catch (NumberFormatException ignored) { }
        throw new IllegalArgumentException("Enter a number from " + low + " to " + high + ".");
    }

    private EditText color(LinearLayout form, JSONArray rgb) {
        List<String> hex = new ArrayList<>();
        if (rgb != null) for (int i = 0; i < rgb.length(); i++) {
            JSONArray triple = rgb.optJSONArray(i);
            if (triple != null && triple.length() == 3) {
                hex.add(String.format(java.util.Locale.ROOT, "#%02X%02X%02X",
                        triple.optInt(0), triple.optInt(1), triple.optInt(2)));
            }
        }
        form.addView(ui.label("Comma-separated colors (#RRGGBB)", 14, MUTED, false));
        EditText field = ui.field("#FFFFFF", hex.isEmpty() ? "#FFFFFF" : android.text.TextUtils.join(", ", hex),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        form.addView(field);
        return field;
    }

    private JSONArray colors(EditText input) {
        String[] parts = input.getText().toString().split(",", -1);
        if (parts.length > 16) throw new IllegalArgumentException("Enter up to 16 colors.");
        JSONArray colors = new JSONArray();
        for (String item : parts) {
            String hex = item.trim();
            if (!hex.matches("#?[a-fA-F0-9]{6}")) throw new IllegalArgumentException("Use the #RRGGBB format.");
            int rgb = Integer.parseInt(hex.replace("#", ""), 16);
            colors.put(new JSONArray().put((rgb >> 16) & 255).put((rgb >> 8) & 255).put(rgb & 255));
        }
        return colors;
    }

    private static String[] strings(JSONArray array) {
        if (array == null) return new String[0];
        String[] values = new String[array.length()];
        for (int i = 0; i < values.length; i++) values[i] = array.optString(i);
        return values;
    }

    private static boolean contains(JSONArray values, int target) {
        if (values == null) return false;
        for (int i = 0; i < values.length(); i++) if (values.optInt(i, -1) == target) return true;
        return false;
    }

    private void edit(String title, LinearLayout form, Edit apply) {
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(ui).setTitle(title).setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton("Apply", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                apply.run();
                dialog.dismiss();
            } catch (Exception error) {
                new AlertDialog.Builder(ui).setMessage(error.getMessage()).setPositiveButton("OK", null).show();
            }
        }));
        dialog.show();
    }

    private interface Edit { void run() throws Exception; }
    private interface Index { void apply(int value); }
    private interface Toggle { void apply(boolean value); }
}
