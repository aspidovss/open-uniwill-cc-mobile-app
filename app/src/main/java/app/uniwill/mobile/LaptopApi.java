package app.uniwill.mobile;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

final class LaptopApi {
    static final int DEFAULT_PORT = 47322;

    static class Problem extends IOException {
        final int messageResource;
        final Object[] arguments;

        Problem(int messageResource, Object... arguments) {
            this.messageResource = messageResource;
            this.arguments = arguments;
        }
    }

    static final class AccessException extends Problem {
        final int status;

        AccessException(int status, int messageResource) {
            super(messageResource);
            this.status = status;
        }
    }

    static final class InvalidSettings extends IllegalArgumentException {
        final int messageResource;

        InvalidSettings(int messageResource) {
            this.messageResource = messageResource;
        }
    }

    static final class Connection {
        final String address, token, fingerprint;

        Connection(String address, String token, String fingerprint) throws Exception {
            this.address = normalizeAddress(address);
            this.token = token.trim();
            this.fingerprint = normalizeFingerprint(fingerprint);
            if (!this.token.matches("uwx_[A-Za-z0-9_-]+")) {
                throw new InvalidSettings(R.string.invalid_key);
            }
            if (https(this.address) && this.fingerprint.isEmpty()) {
                throw new InvalidSettings(R.string.trust_before_connecting);
            }
        }
    }

    static boolean https(String address) { return address.startsWith("https://"); }

    static String fromIp(String ip, boolean https) {
        String[] parts = ip.trim().split("\\.", -1);
        if (parts.length != 4) throw new InvalidSettings(R.string.invalid_ipv4);
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].matches("[0-9]{1,3}") || Integer.parseInt(parts[i]) > 255) {
                throw new InvalidSettings(R.string.invalid_ipv4);
            }
            parts[i] = Integer.toString(Integer.parseInt(parts[i]));
        }
        return (https ? "https://" : "http://") + parts[0] + "." + parts[1] + "." + parts[2] + "." + parts[3]
                + ":" + DEFAULT_PORT;
    }

    static String normalizeAddress(String address) throws Exception {
        // Do not echo invalid URLs from a QR code. They may contain credentials.
        try {
            URI uri = new URI(address.trim());
            String scheme = uri.getScheme();
            if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || !(uri.getPath().isEmpty() || "/".equals(uri.getPath()))
                    || uri.getPort() == 0 || uri.getPort() > 65535) {
                throw new IllegalArgumentException();
            }
            int port = uri.getPort() == -1 ? DEFAULT_PORT : uri.getPort();
            return new URI(scheme.toLowerCase(java.util.Locale.ROOT), null, uri.getHost().toLowerCase(java.util.Locale.ROOT),
                    port, null, null, null).toString();
        } catch (IllegalArgumentException | java.net.URISyntaxException error) {
            throw new InvalidSettings(R.string.invalid_address);
        }
    }

    static String normalizeFingerprint(String fingerprint) {
        String value = fingerprint.trim().replaceAll("[:\\s]", "").toUpperCase(java.util.Locale.ROOT);
        if (!value.isEmpty() && !value.matches("[A-F0-9]{64}")) {
            throw new InvalidSettings(R.string.invalid_fingerprint);
        }
        return value;
    }

    static String discoverFingerprint(String address) throws Exception {
        URI uri = new URI(address);
        if (!https(address)) throw new IllegalArgumentException("Certificate discovery requires HTTPS.");
        SSLSocketFactory factory = tlsFactory(null);
        try (Socket socket = new Socket(Proxy.NO_PROXY)) {
            socket.connect(new InetSocketAddress(uri.getHost(), uri.getPort()), 4500);
            try (SSLSocket tls = (SSLSocket) factory.createSocket(socket, uri.getHost(), uri.getPort(), true)) {
                tls.setSoTimeout(6500);
                tls.startHandshake();
                byte[] digest = digest(tls.getSession().getPeerCertificates()[0]);
                StringBuilder hex = new StringBuilder(64);
                for (byte item : digest) hex.append(String.format(java.util.Locale.ROOT, "%02X", item & 255));
                return hex.toString();
            }
        }
    }

    private final Connection config;
    private final SSLSocketFactory socketFactory;
    private final byte[] expected;

    LaptopApi(Connection config) throws Exception {
        this.config = config;
        expected = https(config.address) ? new byte[32] : null;
        if (expected == null) {
            socketFactory = null;
            return;
        }
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (byte) Integer.parseInt(config.fingerprint.substring(i * 2, i * 2 + 2), 16);
        }
        socketFactory = tlsFactory(expected);
    }

    // A null pin is used exclusively for a TLS probe that sends no HTTP request or credentials.
    private static SSLSocketFactory tlsFactory(byte[] pin) throws Exception {
        X509TrustManager pinned = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                throw new CertificateException("Client certificate unsupported");
            }

            @Override public void checkServerTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                if (chain == null || chain.length == 0) throw new CertificateException("The server certificate is missing.");
                chain[0].checkValidity();
                if (pin != null && !matchesPin(pin, chain[0])) {
                    throw new CertificateException("The server certificate fingerprint does not match.");
                }
            }

            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[]{pinned}, null);
        return context.getSocketFactory();
    }

    JSONObject state() throws Exception {
        JSONObject state = (JSONObject) request("/api/state", null);
        if (state.getJSONObject("api").getInt("version") != 1) {
            throw new Problem(R.string.unsupported_api);
        }
        return state;
    }

    JSONObject monitor() throws Exception { return (JSONObject) request("/api/monitor", null); }
    JSONArray history(int seconds) throws Exception { return (JSONArray) request("/api/history?range=" + seconds, null); }
    JSONObject command(String path, JSONObject body) throws Exception { return (JSONObject) request("/api/" + path, body); }

    void restartLaptop() throws Exception {
        requestSystemPower("reboot", R.string.restart_not_accepted);
    }

    void shutdownLaptop() throws Exception {
        requestSystemPower("shutdown", R.string.shutdown_not_accepted);
    }

    private void requestSystemPower(String action, int failureMessage) throws Exception {
        if (!https(config.address)) throw new Problem(R.string.restart_setup);
        JSONObject reply = command("system/power", new JSONObject().put("action", action).put("confirmed", true));
        if (!reply.optBoolean("accepted")) throw new Problem(failureMessage);
    }

    private static byte[] digest(java.security.cert.Certificate certificate) throws java.security.GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
    }

    private static boolean matchesPin(byte[] expected, java.security.cert.Certificate certificate) {
        try {
            return MessageDigest.isEqual(expected, digest(certificate));
        } catch (java.security.GeneralSecurityException error) {
            return false;
        }
    }

    private Object request(String path, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(config.address + path).openConnection(Proxy.NO_PROXY);
        if (connection instanceof HttpsURLConnection) {
            HttpsURLConnection secure = (HttpsURLConnection) connection;
            secure.setSSLSocketFactory(socketFactory);
            // The pin identifies the certificate independently of the laptop's LAN address.
            secure.setHostnameVerifier((hostname, session) -> {
                try {
                    java.security.cert.Certificate[] chain = session.getPeerCertificates();
                    return chain.length > 0 && matchesPin(expected, chain[0]);
                } catch (javax.net.ssl.SSLPeerUnverifiedException error) {
                    return false;
                }
            });
        }
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(4500);
        connection.setReadTimeout(body == null ? 6500 : 35000);
        connection.setRequestProperty("Authorization", "Bearer " + config.token);
        connection.setRequestProperty("Accept", "application/json");
        try {
            if (body != null) {
                byte[] json = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(json.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(json); }
            }
            int status = connection.getResponseCode();
            if (status == 401) throw new AccessException(status, R.string.key_rejected);
            if (status == 403) throw new AccessException(status, body == null
                    ? R.string.access_denied : "/api/system/power".equals(path) ? R.string.restart_setup : R.string.command_denied);
            if (status == 429) throw new AccessException(status, R.string.too_many_attempts);
            boolean success = status >= 200 && status < 300;
            String response = read(success ? connection.getInputStream() : connection.getErrorStream());
            if (!success) {
                String detail = "";
                try { detail = new JSONObject(response).optString("error"); }
                catch (org.json.JSONException ignored) { }
                if ("busy".equals(detail)) throw new Problem(R.string.api_busy);
                if (detail.isEmpty()) throw new Problem(R.string.api_error, status);
                throw new Problem(R.string.api_error_detail, status, detail);
            }
            return new JSONTokener(response).nextValue();
        } finally {
            connection.disconnect();
        }
    }

    private static String read(InputStream stream) throws IOException {
        if (stream == null) return "";
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int length;
            while ((length = in.read(buffer)) != -1) {
                if (out.size() + length > 8 * 1024 * 1024) throw new Problem(R.string.response_too_large);
                out.write(buffer, 0, length);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
