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
                + "|" + state.optBoolean("mobile_system_power") + "|" + coolingSignature(state);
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
        if (state.optBoolean("mobile_system_power")) {
            LinearLayout card = ui.card(ui.getString(R.string.pc_power));
            powerAction(card, "shutdown", R.string.pc_shutdown, R.string.pc_shutdown_confirm);
            powerAction(card, "reboot", R.string.pc_restart, R.string.pc_restart_confirm);
        }
        LinearLayout limits = ui.card(ui.getString(R.string.remote_access));
        hint(limits, ui.getString(R.string.desktop_controls));
    }

    private void powerAction(LinearLayout card, String action, int label, int question) {
        ui.action(card, ui.getString(label), false, () -> new AlertDialog.Builder(ui)
                .setMessage(question)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(label, (dialog, which) ->
                        ui.send("system/power", json("action", action, "confirmed", true)))
                .show());
    }

    void renderCoolingOverview() {
        liquid(true);
        flydigi(true);
    }

    private void battery() {
        JSONObject battery = obj(state, "battery");
        if (!ui.has("battery_modes") && !ui.has("battery_limits") && !battery.optBoolean("typec_priority_support")) return;
        LinearLayout card = ui.card(ui.getString(R.string.charging));
        if (ui.has("battery_modes")) {
            String[] labels = {ui.getString(R.string.full_capacity), ui.getString(R.string.balanced), ui.getString(R.string.stationary)};
            choose(card, ui.getString(R.string.battery_mode), labels, battery.optInt("health_mode", -1),
                    index -> ui.send("battery", json("health_mode", index)));
        }
        if (ui.has("battery_limits")) {
            int lower = battery.optInt("limit_down", 80), upper = battery.optInt("limit_up", 100);
            ui.action(card, ui.getString(R.string.charge_limit_range, lower, upper), false, () -> {
                LinearLayout form = form();
                EditText low = number(form, ui.getString(R.string.resume_charging), lower);
                EditText high = number(form, ui.getString(R.string.stop_charging), upper);
                edit(ui.getString(R.string.charge_limits), form, () -> {
                    int start = integer(low, 40, 95), end = integer(high, 50, 100);
                    if (start >= end) throw new IllegalArgumentException(ui.getString(R.string.invalid_charge_limits));
                    ui.send("battery", json("limit_up", end, "limit_down", start));
                });
            });
        }
        if (battery.optBoolean("typec_priority_support")) {
            toggle(card, ui.getString(R.string.usbc_priority), battery.optBoolean("typec_priority"),
                    value -> ui.send("battery", json("typec_priority", value)));
        }
    }

    private void lighting() {
        JSONObject keyboard = obj(state, "keyboard"), effect = obj(keyboard, "effect");
        if (ui.has("keyboard_backlight") || ui.has("keyboard_rgb")) {
            LinearLayout card = ui.card(ui.getString(R.string.keyboard_lighting));
            toggle(card, ui.getString(R.string.lighting), keyboard.optBoolean("power"), value -> ui.send("keyboard/power", json("on", value)));
            if ("rgb".equals(keyboard.optString("kind"))) {
                int light = effect.optInt("light", 4), speed = effect.optInt("speed", 2);
                ui.action(card, ui.getString(R.string.color_brightness_effect), false, () -> {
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
                        names.add(effectLabel(effects.optString(key)));
                    }
                    if (ids.isEmpty()) {
                        ids.add(0);
                        names.add(ui.getString(R.string.static_effect));
                    }
                    android.widget.Spinner spinner = new android.widget.Spinner(ui);
                    android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(ui,
                            android.R.layout.simple_spinner_dropdown_item, names);
                    spinner.setAdapter(adapter);
                    spinner.setSelection(Math.max(0, ids.indexOf(effect.optInt("idx", 0))));
                    form.addView(spinner);
                    EditText brightness = number(form, ui.getString(R.string.brightness_range), light);
                    EditText rate = number(form, ui.getString(R.string.speed_range), speed);
                    EditText color = color(form, effect.optJSONArray("colors"));
                    edit(ui.getString(R.string.keyboard_lighting), form, () -> ui.send("keyboard/effect",
                            json("effect", ids.get(spinner.getSelectedItemPosition()), "light", integer(brightness, 0, 4),
                                    "speed", integer(rate, 0, 4), "direction", effect.optInt("direction"),
                                    "circular", effect.optBoolean("circular"), "colors", colors(color))));
                });
                payload(card, ui.getString(R.string.advanced_effect_settings), "keyboard/effect",
                        json("effect", effect.optInt("idx"), "light", light, "speed", speed,
                                "direction", effect.optInt("direction"), "colors", effect.opt("colors")));
            } else {
                int max = keyboard.optInt("max_level", 4);
                numeric(card, ui.getString(R.string.brightness), keyboard.optInt("level", 0), 0, max,
                        value -> ui.send("keyboard/level", json("level", value)));
                if (ui.has("keyboard_rgb")) {
                    ui.action(card, ui.getString(R.string.keyboard_color), false, () -> {
                        LinearLayout form = form();
                        EditText color = color(form, new JSONArray().put(keyboard.opt("colour")));
                        edit(ui.getString(R.string.keyboard_color), form, () ->
                                ui.send("keyboard/colour", json("colour", colors(color).optJSONArray(0))));
                    });
                }
            }
        }
        JSONObject bar = obj(keyboard, "lightbar"), zones = obj(bar, "zones");
        if (!ui.has("lightbar") || zones.length() == 0) return;
        LinearLayout card = ui.card(ui.getString(R.string.light_bar));
        Iterator<String> names = zones.keys();
        while (names.hasNext()) {
            String name = names.next();
            JSONObject zone = obj(zones, name);
            String label = lightZoneName(name);
            toggle(card, label, zone.optBoolean("power"),
                    value -> ui.send("lightbar", json("zone", name, "power", value)));
            ui.action(card, ui.getString(R.string.zone_effect, label), false, () -> {
                LinearLayout form = form();
                JSONArray list = bar.optJSONArray("effects");
                String[] effects = strings(list);
                if (effects.length == 0) effects = new String[]{"static"};
                String[] options = effects;
                String[] labels = new String[options.length];
                for (int i = 0; i < options.length; i++) labels[i] = effectLabel(options[i]);
                android.widget.Spinner spinner = new android.widget.Spinner(ui);
                spinner.setAdapter(new android.widget.ArrayAdapter<>(ui, android.R.layout.simple_spinner_dropdown_item, labels));
                spinner.setSelection(Math.max(0, java.util.Arrays.asList(options).indexOf(zone.optString("effect"))));
                form.addView(spinner);
                EditText brightness = number(form, ui.getString(R.string.brightness_range), zone.optInt("light", 2));
                EditText speed = number(form, ui.getString(R.string.speed_range), zone.optInt("speed", 2));
                EditText color = color(form, zone.optJSONArray("colors"));
                edit(label, form, () -> ui.send("lightbar", json("zone", name, "effect", options[spinner.getSelectedItemPosition()],
                        "light", integer(brightness, 0, 4), "speed", integer(speed, 0, 4), "colors", colors(color))));
            });
        }
    }

    private void switches() {
        JSONObject settings = obj(state, "settings"), automation = obj(state, "automation");
        LinearLayout card = ui.card(ui.getString(R.string.switches));
        String[][] switches = {
                {"winkey_lock", ui.getString(R.string.windows_key_lock)}, {"fn_lock", ui.getString(R.string.fn_lock)},
                {"usb_charger", ui.getString(R.string.usb_power_in_sleep)}, {"touchpad_enabled", ui.getString(R.string.touchpad)},
                {"touchpad_toggle", ui.getString(R.string.touchpad_gesture)}, {"ac_recovery", ui.getString(R.string.power_on_plugged)},
                {"dgpu_direct", ui.getString(R.string.discrete_gpu)}, {"wifi", ui.getString(R.string.wifi)}, {"bluetooth", ui.getString(R.string.bluetooth)},
                {"osd", ui.getString(R.string.onscreen_notifications)}, {"history_record", ui.getString(R.string.record_sensor_history)},
                {"profile_autoapply", ui.getString(R.string.apply_profile_edits)}, {"flydigi_automation", ui.getString(R.string.flydigi_automation)}
        };
        for (String[] item : switches) {
            String key = item[0], title = item[1];
            if (!(settings.opt(key) instanceof Boolean) && !(settings.opt(key) instanceof Number)) continue;
            boolean current = settings.opt(key) instanceof Number ? settings.optInt(key) != 0 : settings.optBoolean(key);
            toggle(card, title, current, value -> {
                Runnable apply = () -> ui.send("setting", json("key", key, "value", value));
                if ("wifi".equals(key) && !value) confirm(ui.getString(R.string.turn_off_wifi), ui.getString(R.string.laptop_may_go_offline), apply);
                else if ("dgpu_direct".equals(key)) confirm(ui.getString(R.string.change_gpu_mode), ui.getString(R.string.after_laptop_restart), apply);
                else apply.run();
            });
        }
        if (!settings.isNull("kb_timeout")) numeric(card, ui.getString(R.string.backlight_timeout), settings.optInt("kb_timeout"), 0, 3600,
                value -> ui.send("setting", json("key", "kb_timeout", "value", value)));
        JSONObject keyboard = obj(state, "keyboard");
        if (keyboard.optBoolean("picture_modes_switch")) toggle(card, ui.getString(R.string.per_key_effects),
                !keyboard.optBoolean("picture_modes_blocked"),
                value -> ui.send("setting", json("key", "kb_picture_modes", "value", value)));
        if (ui.has("automation")) {
            LinearLayout rules = ui.card(ui.getString(R.string.automation));
            settingToggle(rules, ui.getString(R.string.temperature_alerts), "alerts", automation);
            settingToggle(rules, ui.getString(R.string.fan_boost_temperature), "overheat_boost", automation);
            settingToggle(rules, ui.getString(R.string.backlight_off_on_battery), "kb_off_on_battery", automation);
            for (String component : new String[]{"cpu", "gpu"}) {
                String key = component + "_alert";
                if (!automation.isNull(key)) numeric(rules, ui.getString(R.string.temperature_threshold, ui.getString("cpu".equals(component) ? R.string.cpu : R.string.gpu)),
                        automation.optInt(key), 60, 105, value -> ui.send("setting", json("key", key, "value", value)));
            }
            modeRule(rules, ui.getString(R.string.mode_on_ac), "mode_on_ac", automation);
            modeRule(rules, ui.getString(R.string.mode_on_battery), "mode_on_battery", automation);
            if (obj(state, "sysprofile").optBoolean("available")) {
                settingToggle(rules, ui.getString(R.string.sync_power_profile), "ppd_sync", automation);
                settingToggle(rules, ui.getString(R.string.follow_power_profile), "ppd_follow", automation);
                payload(rules, ui.getString(R.string.system_profile_mapping), "setting",
                        json("key", "ppd_modes", "value", obj(automation, "ppd_modes")), "ppd_modes");
            }
        }
    }

    private void modeRule(LinearLayout card, String title, String key, JSONObject state) {
        if (!state.has(key)) return;
        List<String> labels = new ArrayList<>(java.util.Arrays.asList(ui.getString(R.string.keep_current_mode), ui.getString(R.string.office), ui.getString(R.string.gaming)));
        List<Object> modes = new ArrayList<>(java.util.Arrays.asList("keep", 0, 1));
        if (ui.has("turbo_mode")) { labels.add(ui.getString(R.string.turbo)); modes.add(2); }
        if (ui.has("custom_mode")) { labels.add(ui.getString(R.string.custom)); modes.add(3); }
        if ("mode_on_ac".equals(key)) { labels.add(ui.getString(R.string.restore_previous_mode)); modes.add("previous"); }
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
        LinearLayout card = ui.card(ui.getString(R.string.liquid_cooling));
        boolean connected = lc.optBoolean("connected");
        hint(card, connected ? lc.optString("name", ui.getString(R.string.connected)) : ui.getString(R.string.not_connected));
        if (overview && connected) {
            android.widget.TextView reading = ui.label("", 14, MUTED, false);
            card.addView(reading);
            ui.coolingReading(0, reading);
        }
        if (!connected) {
            ui.action(card, ui.getString(R.string.find_liquid_cooler), false, () -> ui.send("lc/scan", json(), response -> {
                JSONArray devices = response.optJSONArray("devices");
                List<String> labels = new ArrayList<>(), addresses = new ArrayList<>();
                if (devices != null) for (int i = 0; i < devices.length(); i++) {
                    JSONObject device = devices.optJSONObject(i);
                    if (device == null || device.optString("address").isEmpty()) continue;
                    addresses.add(device.optString("address"));
                    labels.add(device.optString("name", device.optString("address")));
                }
                if (labels.isEmpty()) {
                    new AlertDialog.Builder(ui).setMessage(ui.getString(R.string.no_liquid_cooler)).setPositiveButton(ui.getString(R.string.ok), null).show();
                    return;
                }
                new AlertDialog.Builder(ui).setTitle(ui.getString(R.string.connect_liquid_cooler)).setItems(labels.toArray(new String[0]),
                        (dialog, index) -> ui.send("lc/connect", json("address", addresses.get(index)))).show();
            }));
        } else {
            ui.action(card, ui.getString(R.string.disconnect_cooler), false, () -> ui.send("lc/disconnect", json()));
            ui.action(card, lc.optBoolean("priming") ? ui.getString(R.string.stop_priming) : ui.getString(R.string.prime_coolant_loop), false,
                    () -> confirm(ui.getString(R.string.prime_coolant_loop), ui.getString(R.string.change_priming),
                            () -> ui.send("lc/prime", json("stop", lc.optBoolean("priming")))));
            if (!overview) ui.action(card, ui.getString(R.string.suspend_liquid_cooling), false,
                    () -> confirm(ui.getString(R.string.confirm_suspend_liquid), ui.getString(R.string.fallback_internal_cooling),
                            () -> ui.send("lc/suspend", json())));
        }
        JSONObject config = obj(lc, "config");
        List<String> modes = new ArrayList<>(java.util.Arrays.asList("auto", "laptop", "manual", "high", "medium", "low", "off"));
        List<String> labels = new ArrayList<>(java.util.Arrays.asList(ui.getString(R.string.auto_mode), ui.getString(R.string.follow_laptop_mode),
                ui.getString(R.string.manual_mode), ui.getString(R.string.high), ui.getString(R.string.medium), ui.getString(R.string.low), ui.getString(R.string.off)));
        if (lc.optBoolean("ec_support")) { modes.add("ec"); labels.add(ui.getString(R.string.controller)); }
        choose(card, ui.getString(R.string.cooling_mode), labels.toArray(new String[0]), modes.indexOf(config.optString("mode")),
                index -> ui.send("lc/config", json("mode", modes.get(index))));
        if ("manual".equals(config.optString("mode"))) {
            numeric(card, ui.getString(R.string.cooler_fan), config.optInt("fan"), 0, 100,
                    value -> ui.send("lc/config", json("mode", "manual", "fan", value)));
            choosePumpLevel(card, lc, config.optInt("pump", -1));
        }
        JSONObject rgb = obj(config, "rgb");
        if (rgb.length() > 0) toggle(card, ui.getString(R.string.cooler_lighting), rgb.optBoolean("on"),
                value -> ui.send("lc/config", json("rgb", json("on", value))));
        profiles(card, lc);
        if (!overview) {
            payload(card, ui.getString(R.string.cooling_settings), "lc/config", json("mode", config.optString("mode", "auto")));
            payload(card, ui.getString(R.string.manage_cooler_profiles), "lc/profile", json("action", "save"));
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
            labels.add(level == 0 ? ui.getString(R.string.off) : level + ui.getString(R.string.unit_volts));
        }
        choose(card, ui.getString(R.string.pump_voltage), labels.toArray(new String[0]), levels.indexOf(current), index -> {
            int level = levels.get(index);
            Runnable apply = () -> ui.send("lc/config", json("mode", "manual", "pump", level));
            if (level == 0) confirm(ui.getString(R.string.stop_pump), ui.getString(R.string.pump_flow_stopped), apply);
            else if (level == 12) confirm(ui.getString(R.string.use_twelve_volts), ui.getString(R.string.pump_lifespan), apply);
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
            names.add(coolerProfileName(item));
        }
        if (!ids.isEmpty()) choose(card, ui.getString(R.string.cooling_profile), names.toArray(new String[0]), ids.indexOf(lc.optString("profile")),
                index -> ui.send("lc/profile", json("action", "apply", "id", ids.get(index))));
    }

    private void flydigi(boolean overview) {
        if (!ui.has("flydigi_cooler")) return;
        JSONObject F = obj(state, "flydigi"), config = obj(F, "config");
        LinearLayout card = ui.card(ui.getString(R.string.flydigi_name));
        boolean connected = F.optBoolean("connected");
        hint(card, connected ? F.optString("model", ui.getString(R.string.connected)) : ui.getString(R.string.not_connected));
        if (overview && connected) {
            android.widget.TextView reading = ui.label("", 14, MUTED, false);
            card.addView(reading);
            ui.coolingReading(1, reading);
        }
        if (!connected && F.optBoolean("ble_available")) ui.action(card, ui.getString(R.string.find_bluetooth_cooler), false,
                () -> ui.send("flydigi/search", json()));
        if (!overview && !config.isNull("ble_address") && !config.optString("ble_address").isEmpty()) ui.action(card, ui.getString(R.string.forget_cooler), false,
                () -> confirm(ui.getString(R.string.confirm_forget_cooler), ui.getString(R.string.pair_cooler_again),
                        () -> ui.send("flydigi/forget", json())));
        if (!overview && connected) ui.action(card, ui.getString(R.string.refresh_device_settings), false, () -> ui.send("flydigi/refresh", json()));
        String[] modes = {"curve", "rpm", "gear", "stop", "device"};
        String selected = config.optString("mode");
        choose(card, ui.getString(R.string.cooler_mode), new String[]{ui.getString(R.string.temperature_curve), ui.getString(R.string.fixed_rpm), ui.getString(R.string.gear), ui.getString(R.string.stop), ui.getString(R.string.device_mode)},
                java.util.Arrays.asList(modes).indexOf(selected), index -> ui.send("flydigi/config", json("mode", modes[index])));
        int maxRpm = F.optInt("rpm_max", 5000);
        if ("rpm".equals(selected) && maxRpm > 0) numeric(card, ui.getString(R.string.cooler_speed), config.optInt("rpm"), 0, maxRpm,
                value -> ui.send("flydigi/config", json("mode", "rpm", "rpm", value)));
        if ("gear".equals(selected)) {
            choose(card, ui.getString(R.string.gear), new String[]{"1", "2", "3", "4"}, config.optInt("gear") - 1,
                    index -> ui.send("flydigi/config", json("mode", "gear", "gear", index + 1)));
            String[] levels = {"low", "mid", "high"};
            choose(card, ui.getString(R.string.gear_level), new String[]{ui.getString(R.string.low), ui.getString(R.string.medium), ui.getString(R.string.high)},
                    java.util.Arrays.asList(levels).indexOf(config.optString("level")),
                    index -> ui.send("flydigi/config", json("mode", "gear", "level", levels[index])));
        }
        if ("curve".equals(selected)) {
            int slots = Math.max(1, Math.min(5, F.optInt("curve_slots", 5)));
            String[] names = new String[slots];
            JSONArray stored = config.optJSONArray("curves");
            for (int i = 0; i < slots; i++) {
                JSONObject item = stored == null ? null : stored.optJSONObject(i);
                names[i] = item == null ? ui.getString(R.string.curve_number, i + 1) : item.optString("name", ui.getString(R.string.curve_number, i + 1));
            }
            choose(card, ui.getString(R.string.curve_preset), names, config.optInt("slot"), index ->
                    ui.send("flydigi/config", json("mode", "curve", "slot", index)));
        }
        if (!overview) {
            payload(card, ui.getString(R.string.advanced_flydigi_settings), "flydigi/config",
                    json("mode", config.optString("mode", "device"), "curve", config.opt("curve")));
            if (connected) payload(card, ui.getString(R.string.on_device_settings), "flydigi/device", json());
        }
    }

    private void afterburner() {
        if (!ui.has("afterburner")) return;
        JSONObject ab = obj(state, "afterburner");
        LinearLayout card = ui.card("MSI Afterburner");
        settingToggle(card, ui.getString(R.string.afterburner_sync), "afterburner", json("afterburner", ab.optBoolean("enabled")));
        settingToggle(card, ui.getString(R.string.afterburner_launch), "afterburner_launch", json("afterburner_launch", ab.optBoolean("launch")));
        String[] slots = {"1", "2", "3", "4", "5"};
        choose(card, ui.getString(R.string.apply_profile), slots, ab.optInt("last_slot", 0) - 1, index ->
                ui.send("afterburner", json("action", "apply", "slot", index + 1)));
        choose(card, ui.getString(R.string.default_profile), new String[]{ui.getString(R.string.none), "1", "2", "3", "4", "5"}, ab.optInt("default"),
                index -> ui.send("afterburner", json("action", "default", "slot", index == 0 ? JSONObject.NULL : index)));
        if (ab.optInt("default") > 0) ui.action(card, ui.getString(R.string.apply_default_profile), false,
                () -> ui.send("afterburner", json("action", "apply_default")));
        payload(card, ui.getString(R.string.laptop_mode_mapping), "afterburner", json("action", "profile", "mode", 0, "slot", 1));
    }

    private void modules() {
        JSONArray list = state.optJSONArray("modules");
        if (list == null) return;
        LinearLayout card = null;
        for (int i = 0; i < list.length(); i++) {
            JSONObject module = list.optJSONObject(i);
            if (module == null || !module.optBoolean("available")) continue;
            if (card == null) card = ui.card(ui.getString(R.string.service_modules));
            String name = module.optString("name");
            boolean live = module.optBoolean("live");
            toggle(card, moduleTitle(module, name), module.optBoolean("enabled"),
                    value -> {
                        Runnable apply = () -> ui.send("module", json("name", name, "enabled", value));
                        if (live) apply.run();
                        else confirm(ui.getString(R.string.change_module), ui.getString(R.string.after_service_restart), apply);
                    });
        }
    }

    private String moduleTitle(JSONObject module, String name) {
        switch (name) {
            case "liquid": return ui.getString(R.string.liquid_cooling);
            case "automation": return ui.getString(R.string.automation);
            case "lighting": return ui.getString(R.string.capability_lighting);
            case "flydigi": return ui.getString(R.string.flydigi_name);
            default: return module.optString("title", name);
        }
    }

    private String coolerProfileName(JSONObject profile) {
        String id = profile.optString("id");
        if (profile.optBoolean("builtin")) {
            switch (id) {
                case "default": return ui.getString(R.string.default_setting);
                case "quiet": return ui.getString(R.string.quiet_profile);
                case "balanced": return ui.getString(R.string.balanced);
                case "performance": return ui.getString(R.string.performance_mode);
            }
        }
        return profile.optString("name", id);
    }

    private String lightZoneName(String name) {
        switch (name) {
            case "hinge": return ui.getString(R.string.light_strip);
            case "base": return ui.getString(R.string.light_base);
            case "front": return ui.getString(R.string.light_front);
            case "logo": return ui.getString(R.string.logo);
            default: return name;
        }
    }

    private String effectLabel(String effect) {
        switch (effect) {
            case "Single": return ui.getString(R.string.effect_single);
            case "static": return ui.getString(R.string.static_effect);
            case "Breathing":
            case "breathing": return ui.getString(R.string.effect_breathing);
            case "breathing_multi": return ui.getString(R.string.effect_breathing_multi);
            case "Wave":
            case "wave": return ui.getString(R.string.effect_wave);
            case "Reactive": return ui.getString(R.string.effect_reactive);
            case "Rainbow":
            case "rainbow": return ui.getString(R.string.effect_rainbow);
            case "Ripple": return ui.getString(R.string.effect_ripple);
            case "Raindrop": return ui.getString(R.string.effect_raindrop);
            case "Neon": return ui.getString(R.string.effect_neon);
            case "Marquee": return ui.getString(R.string.effect_marquee);
            case "Stack": return ui.getString(R.string.effect_stack);
            case "Impact": return ui.getString(R.string.effect_impact);
            case "Spark": return ui.getString(R.string.effect_spark);
            case "Aurora": return ui.getString(R.string.effect_aurora);
            case "Music": return ui.getString(R.string.effect_music);
            case "UserMode": return ui.getString(R.string.effect_user);
            case "Gaming": return ui.getString(R.string.effect_gaming);
            case "Flash": return ui.getString(R.string.effect_flash);
            case "Mix": return ui.getString(R.string.effect_mix);
            case "RippleO": return ui.getString(R.string.effect_ripple_o);
            case "Alphabet": return ui.getString(R.string.effect_alphabet);
            case "StarHitting": return ui.getString(R.string.effect_star_hitting);
            case "StarSpark": return ui.getString(R.string.effect_star_spark);
            case "Thinking": return ui.getString(R.string.effect_pulse);
            case "ColorfulWave":
            case "colorwave": return ui.getString(R.string.effect_color_wave);
            case "cycle": return ui.getString(R.string.effect_color_cycle);
            case "colorbreath": return ui.getString(R.string.effect_color_breathing);
            default: return effect;
        }
    }

    private void hint(LinearLayout card, String text) {
        card.addView(ui.label(text, 14, MUTED, false));
    }

    private void choose(LinearLayout card, String title, String[] choices, int selected, Index change) {
        if (choices.length == 0) return;
        String caption = selected >= 0 && selected < choices.length ? ui.getString(R.string.label_value, title, choices[selected]) : title;
        ui.action(card, caption, false, () -> {
            AlertDialog dialog = new AlertDialog.Builder(ui).setTitle(title)
                    .setSingleChoiceItems(choices, selected, (picker, index) -> {
                        picker.dismiss();
                        change.apply(index);
                    }).setNegativeButton(ui.getString(R.string.cancel), null).create();
            dialog.show();
        });
    }

    private void toggle(LinearLayout card, String title, boolean current, Toggle change) {
        ui.action(card, ui.getString(R.string.label_value, title, ui.getString(current ? R.string.on : R.string.off)), current, () -> change.apply(!current));
    }

    private void confirm(String title, String detail, Runnable apply) {
        new AlertDialog.Builder(ui).setTitle(title).setMessage(detail).setNegativeButton(ui.getString(R.string.cancel), null)
                .setPositiveButton(ui.getString(R.string.confirm), (dialog, which) -> apply.run()).show();
    }

    private void numeric(LinearLayout card, String title, int value, int low, int high, Index change) {
        ui.action(card, ui.getString(R.string.label_value, title, Integer.toString(value)), false, () -> {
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
            form.addView(ui.label(ui.getString(R.string.json_parameters), 14, MUTED, false));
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
        throw new IllegalArgumentException(ui.getString(R.string.number_range, low, high));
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
        form.addView(ui.label(ui.getString(R.string.colors_hint), 14, MUTED, false));
        EditText field = ui.field("#FFFFFF", hex.isEmpty() ? "#FFFFFF" : android.text.TextUtils.join(", ", hex),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        form.addView(field);
        return field;
    }

    private JSONArray colors(EditText input) {
        String[] parts = input.getText().toString().split(",", -1);
        if (parts.length > 16) throw new IllegalArgumentException(ui.getString(R.string.colors_limit));
        JSONArray colors = new JSONArray();
        for (String item : parts) {
            String hex = item.trim();
            if (!hex.matches("#?[a-fA-F0-9]{6}")) throw new IllegalArgumentException(ui.getString(R.string.colors_format));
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
                .setNegativeButton(ui.getString(R.string.cancel), null).setPositiveButton(ui.getString(R.string.apply), null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                apply.run();
                dialog.dismiss();
            } catch (Exception error) {
                new AlertDialog.Builder(ui).setMessage(error instanceof org.json.JSONException
                        ? ui.getString(R.string.invalid_json) : error instanceof IllegalArgumentException && error.getMessage() != null
                        ? error.getMessage() : ui.getString(R.string.edit_failed)).setPositiveButton(ui.getString(R.string.ok), null).show();
            }
        }));
        dialog.show();
    }

    private interface Edit { void run() throws Exception; }
    private interface Index { void apply(int value); }
    private interface Toggle { void apply(boolean value); }
}
