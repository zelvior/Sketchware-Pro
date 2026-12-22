package pro.sketchware.github;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * GitHub authentication for Sketchware Pro.
 *
 * Primary flow: OAuth device flow (github.com/login/device) — the user approves a
 * short code in their browser and the app polls for the token. The flow needs only
 * an OAuth App CLIENT ID (public, user-configurable in Settings); NO client secret
 * is ever stored or transmitted, so reverse-engineering the APK reveals no
 * credentials. A manually pasted Personal Access Token is supported as fallback.
 *
 * The resulting token is user-supplied/authorized and kept in the app's private
 * preferences only (MODE_PRIVATE, never exported).
 */
public class GitHubAuth {

    public static final String SCOPE_DEFAULT = "repo,gist,read:org";

    /**
     * Built-in shared OAuth App client id (device flow). Public identifier —
     * NOT a credential; the app never holds a client secret. Users can
     * override per-device via {@link #setOAuthClientId(String)} (e.g. when the
     * shared app's rate limit is exhausted), or skip OAuth entirely by pasting
     * a Personal Access Token.
     */
    private static final String DEFAULT_OAUTH_CLIENT_ID = "Ov23likka48JNwEAYoZx";

    private static final String PREFS = "github_auth";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_LOGIN = "login";
    private static final String KEY_CLIENT_ID = "oauth_client_id";

    /** Result of one device-code poll attempt. */
    public static class PollResult {
        /** one of: ok, pending, slow_down, expired, denied, error */
        public String status = "error";
        public String token;
        public String message;
    }

    private final SharedPreferences prefs;

    public GitHubAuth(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- token

    public boolean hasToken() {
        return getToken() != null;
    }

    public String getToken() {
        String encoded = prefs.getString(KEY_TOKEN, null);
        if (encoded == null || encoded.isEmpty()) return null;
        try {
            return new String(Base64.decode(encoded, Base64.NO_WRAP), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public void setToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            prefs.edit().remove(KEY_TOKEN).remove(KEY_LOGIN).apply();
            return;
        }
        String encoded = Base64.encodeToString(token.trim().getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
        prefs.edit().putString(KEY_TOKEN, encoded).apply();
    }

    public void clear() {
        prefs.edit().remove(KEY_TOKEN).remove(KEY_LOGIN).apply();
    }

    /** Cached GitHub username from the last successful /user call. */
    public String getLogin() {
        return prefs.getString(KEY_LOGIN, "");
    }

    public void setLogin(String login) {
        prefs.edit().putString(KEY_LOGIN, login == null ? "" : login).apply();
    }

    // ------------------------------------------------------------ client id

    public String getOAuthClientId() {
        String stored = prefs.getString(KEY_CLIENT_ID, "");
        return stored.isEmpty() ? DEFAULT_OAUTH_CLIENT_ID : stored;
    }

    public void setOAuthClientId(String clientId) {
        prefs.edit().putString(KEY_CLIENT_ID, clientId == null ? "" : clientId.trim()).apply();
    }

    // ---------------------------------------------------------- device flow

    /**
     * Step 1 of the OAuth device flow. Returns
     * {device_code, user_code, verification_uri, verification_uri_complete,
     * expires_in, interval} on success.
     */
    public JSONObject requestDeviceCode(String clientId, String scope) throws IOException {
        String body = "client_id=" + urlEncode(clientId)
                + "&scope=" + urlEncode(scope == null || scope.isEmpty() ? SCOPE_DEFAULT : scope);
        String response = postForm("https://github.com/login/device/code", body);
        JSONObject json;
        try {
            json = new JSONObject(response);
        } catch (JSONException e) {
            throw new IOException("Invalid device flow response: " + response, e);
        }
        if (!json.has("device_code")) {
            throw new IOException("Device flow unavailable: " + response);
        }
        return json;
    }

    /**
     * Step 2 of the OAuth device flow: one poll. NEVER blocks between polls —
     * the caller (UI thread scheduler) honours the returned interval.
     */
    public PollResult pollDeviceToken(String clientId, String deviceCode) {
        PollResult result = new PollResult();
        String body = "client_id=" + urlEncode(clientId)
                + "&device_code=" + urlEncode(deviceCode)
                + "&grant_type=urn:ietf:params:oauth:grant-type:device_code";
        try {
            String response = postForm("https://github.com/login/oauth/access_token", body);
            JSONObject json = new JSONObject(response);
            if (json.has("access_token")) {
                result.status = "ok";
                result.token = json.getString("access_token");
            } else {
                String error = json.optString("error", "error");
                if ("authorization_pending".equals(error)) {
                    result.status = "pending";
                } else if ("slow_down".equals(error)) {
                    result.status = "slow_down";
                } else if ("expired_token".equals(error)) {
                    result.status = "expired";
                } else if ("access_denied".equals(error)) {
                    result.status = "denied";
                } else {
                    result.status = "error";
                    result.message = json.optString("error_description", error);
                }
            }
        } catch (Exception e) {
            result.status = "error";
            result.message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return result;
    }

    private static String postForm(String urlString, String formBody) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlString).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setDoOutput(true);
            OutputStream out = conn.getOutputStream();
            out.write(formBody.getBytes(StandardCharsets.UTF_8));
            out.close();
            int status = conn.getResponseCode();
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    status >= 400 ? conn.getErrorStream() : conn.getInputStream(),
                    StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line).append('\n');
            reader.close();
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static String urlEncode(String value) {
        try {
            return java.net.URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
