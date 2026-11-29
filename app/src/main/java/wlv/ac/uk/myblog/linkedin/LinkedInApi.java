package wlv.ac.uk.myblog.linkedin;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import wlv.ac.uk.myblog.BuildConfig;

/**
 * Talks to LinkedIn's online REST API using plain HttpURLConnection (no extra libraries).
 * All methods block while waiting for the network, so they must be called
 * from a background thread, never from the main (UI) thread.
 */
public class LinkedInApi {

    // OAuth 2.0 login
    private static final String AUTH_URL = "https://www.linkedin.com/oauth/v2/authorization";
    private static final String TOKEN_URL = "https://www.linkedin.com/oauth/v2/accessToken";
    public static final String REDIRECT_URI = "https://localhost/myblog/callback";
    // openid + profile: find out who the member is; w_member_social: create posts for them
    private static final String SCOPES = "openid profile w_member_social";

    // REST API
    private static final String USERINFO_URL = "https://api.linkedin.com/v2/userinfo";
    private static final String POSTS_URL = "https://api.linkedin.com/rest/posts";
    private static final String IMAGES_URL = "https://api.linkedin.com/rest/images?action=initializeUpload";
    // LinkedIn's versioned API needs the version (year + month) in every request
    private static final String API_VERSION = "202611";

    private static final int TIMEOUT_MS = 15000;

    /** Result of logging in: the access token and how long it lasts. */
    public static class Token {
        public final String accessToken;
        public final long expiresInSeconds;

        Token(String accessToken, long expiresInSeconds) {
            this.accessToken = accessToken;
            this.expiresInSeconds = expiresInSeconds;
        }
    }

    /** The logged-in member: their id (used as the post author) and display name. */
    public static class Profile {
        public final String id;
        public final String name;

        Profile(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** Thrown when LinkedIn replies with an error (e.g. 401 when the login has expired). */
    public static class LinkedInException extends IOException {
        public final int httpCode;

        LinkedInException(int httpCode, String message) {
            super(message);
            this.httpCode = httpCode;
        }
    }

    /**
     * Builds the address of LinkedIn's login page.
     * "state" is a random value we check again later, to make sure the reply really
     * belongs to the login we started (protection against forged requests).
     */
    public static String buildAuthUrl(String state) {
        return Uri.parse(AUTH_URL).buildUpon()
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("client_id", BuildConfig.LINKEDIN_CLIENT_ID)
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("state", state)
                .appendQueryParameter("scope", SCOPES)
                .build()
                .toString();
    }

    /** Step 2 of login: swaps the one-time code from the login page for an access token. */
    public static Token exchangeCodeForToken(String code) throws IOException {
        String form = "grant_type=authorization_code"
                + "&code=" + encode(code)
                + "&redirect_uri=" + encode(REDIRECT_URI)
                + "&client_id=" + encode(BuildConfig.LINKEDIN_CLIENT_ID)
                + "&client_secret=" + encode(BuildConfig.LINKEDIN_CLIENT_SECRET);

        HttpURLConnection conn = open(TOKEN_URL, "POST");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        writeBody(conn, form.getBytes(StandardCharsets.UTF_8));

        JSONObject json = readJson(conn);
        try {
            return new Token(json.getString("access_token"), json.optLong("expires_in", 0));
        } catch (JSONException e) {
            throw new IOException("Unexpected reply from LinkedIn", e);
        }
    }

    /** Asks LinkedIn who the logged-in member is. */
    public static Profile getProfile(String accessToken) throws IOException {
        HttpURLConnection conn = open(USERINFO_URL, "GET");
        conn.setRequestProperty("Authorization", "Bearer " + accessToken);

        JSONObject json = readJson(conn);
        try {
            return new Profile(json.getString("sub"), json.optString("name", ""));
        } catch (JSONException e) {
            throw new IOException("Unexpected reply from LinkedIn", e);
        }
    }

    /**
     * Uploads an image to LinkedIn in two steps and returns its id (e.g. "urn:li:image:C4E...").
     * 1. Ask LinkedIn for an upload address.
     * 2. Send the image bytes to that address.
     */
    public static String uploadImage(String accessToken, String memberId, byte[] imageBytes) throws IOException {
        // Step 1: initialise the upload
        HttpURLConnection conn = openRest(IMAGES_URL, "POST", accessToken);
        conn.setRequestProperty("Content-Type", "application/json");
        String uploadUrl;
        String imageUrn;
        try {
            JSONObject request = new JSONObject()
                    .put("initializeUploadRequest", new JSONObject()
                            .put("owner", "urn:li:person:" + memberId));
            writeBody(conn, request.toString().getBytes(StandardCharsets.UTF_8));

            JSONObject value = readJson(conn).getJSONObject("value");
            uploadUrl = value.getString("uploadUrl");
            imageUrn = value.getString("image");
        } catch (JSONException e) {
            throw new IOException("Unexpected reply from LinkedIn", e);
        }

        // Step 2: send the image itself
        HttpURLConnection upload = open(uploadUrl, "PUT");
        upload.setRequestProperty("Authorization", "Bearer " + accessToken);
        upload.setRequestProperty("Content-Type", "application/octet-stream");
        writeBody(upload, imageBytes);
        try {
            int code = upload.getResponseCode();
            if (code >= 400) {
                throw new LinkedInException(code, "Image upload failed (" + code + ")");
            }
        } finally {
            upload.disconnect();
        }
        return imageUrn;
    }

    /**
     * Creates a public post on the member's LinkedIn profile.
     *
     * @param imageUrn id from uploadImage(), or null for a text-only post
     * @return the id of the new post, as given in LinkedIn's "x-restli-id" reply header
     */
    public static String createPost(String accessToken, String memberId, String text, String imageUrn)
            throws IOException {
        HttpURLConnection conn = openRest(POSTS_URL, "POST", accessToken);
        conn.setRequestProperty("Content-Type", "application/json");
        try {
            JSONObject post = new JSONObject()
                    .put("author", "urn:li:person:" + memberId)
                    .put("commentary", escapeLittleText(text))
                    .put("visibility", "PUBLIC")
                    .put("distribution", new JSONObject()
                            .put("feedDistribution", "MAIN_FEED")
                            .put("targetEntities", new JSONArray())
                            .put("thirdPartyDistributionChannels", new JSONArray()))
                    .put("lifecycleState", "PUBLISHED")
                    .put("isReshareDisabledByAuthor", false);
            if (imageUrn != null) {
                post.put("content", new JSONObject()
                        .put("media", new JSONObject().put("id", imageUrn)));
            }
            writeBody(conn, post.toString().getBytes(StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException("Could not build the post", e);
        }

        try {
            int code = conn.getResponseCode();
            if (code >= 400) {
                String body = readText(conn.getErrorStream());
                throw new LinkedInException(code, "LinkedIn error " + code + ": " + body);
            }
            return conn.getHeaderField("x-restli-id");
        } finally {
            conn.disconnect();
        }
    }

    /**
     * LinkedIn reads post text in its "little text format", where characters like ( ) # @ * _
     * have special meanings. A backslash in front makes them appear as normal text.
     */
    static String escapeLittleText(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            if ("\\|{}@[]()<>#*_~".indexOf(c) >= 0) {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }

    // ----- small helpers for HTTP -----

    /** Opens a request to LinkedIn's versioned REST API with the headers it requires. */
    private static HttpURLConnection openRest(String url, String method, String accessToken) throws IOException {
        HttpURLConnection conn = open(url, method);
        conn.setRequestProperty("Authorization", "Bearer " + accessToken);
        conn.setRequestProperty("LinkedIn-Version", API_VERSION);
        conn.setRequestProperty("X-Restli-Protocol-Version", "2.0.0");
        return conn;
    }

    private static HttpURLConnection open(String url, String method) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        return conn;
    }

    private static void writeBody(HttpURLConnection conn, byte[] body) throws IOException {
        conn.setDoOutput(true);
        try (OutputStream out = conn.getOutputStream()) {
            out.write(body);
        }
    }

    /** Reads the reply as JSON, or throws LinkedInException if LinkedIn returned an error code. */
    private static JSONObject readJson(HttpURLConnection conn) throws IOException {
        try {
            int code = conn.getResponseCode();
            String body = readText(code < 400 ? conn.getInputStream() : conn.getErrorStream());
            if (code >= 400) {
                throw new LinkedInException(code, "LinkedIn error " + code + ": " + body);
            }
            return new JSONObject(body);
        } catch (JSONException e) {
            throw new IOException("Unexpected reply from LinkedIn", e);
        } finally {
            conn.disconnect();
        }
    }

    private static String readText(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        try (InputStream input = in) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = input.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toString("UTF-8");
        }
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, "UTF-8");
    }
}
