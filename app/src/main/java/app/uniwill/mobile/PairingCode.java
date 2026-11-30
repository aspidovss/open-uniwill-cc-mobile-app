package app.uniwill.mobile;

import org.json.JSONObject;

final class PairingCode {
    final String address, token, fingerprint, mac;

    private PairingCode(String address, String token, String fingerprint, String mac) {
        this.address = address;
        this.token = token;
        this.fingerprint = fingerprint;
        this.mac = mac;
    }

    static PairingCode manual(String address) {
        return new PairingCode(address, "", "", "");
    }

    static PairingCode parse(String contents) {
        try {
            if (contents.length() > 2048) throw new IllegalArgumentException();
            JSONObject json = new JSONObject(contents);
            if (!"open-uniwill-cc".equals(json.getString("type")) || json.getInt("version") != 1) {
                throw new IllegalArgumentException();
            }
            String address = LaptopApi.normalizeAddress(json.getString("address"));
            String token = json.optString("token", "").trim();
            String fingerprint = LaptopApi.normalizeFingerprint(json.optString("fingerprint", ""));
            if ((!token.isEmpty() && !token.matches("uwx_[A-Za-z0-9_-]+"))
                    || (!LaptopApi.https(address) && !fingerprint.isEmpty())) {
                throw new IllegalArgumentException();
            }
            String mac = "";
            if (!json.isNull("mac")) {
                Object value = json.get("mac");
                if (!(value instanceof String)) throw new IllegalArgumentException();
                String text = ((String) value).trim();
                if (!text.isEmpty()) mac = WakeOnLan.normalizeMac(text);
            }
            return new PairingCode(address, token, fingerprint, mac);
        } catch (Exception error) {
            throw new IllegalArgumentException("This QR code does not contain valid Control Center connection settings.");
        }
    }
}
