package wlv.ac.uk.myblog.linkedin;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Remembers the LinkedIn login on the device (in SharedPreferences),
 * so the user only has to log in once. A LinkedIn token lasts about 2 months.
 */
public class LinkedInSession {

    private static final String PREFS_NAME = "linkedin";
    private static final String KEY_TOKEN = "access_token";
    private static final String KEY_EXPIRES_AT = "expires_at";
    private static final String KEY_MEMBER_ID = "member_id";
    private static final String KEY_NAME = "name";

    private final SharedPreferences prefs;

    public LinkedInSession(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Saves the login after a successful sign-in. */
    public void save(LinkedInApi.Token token, LinkedInApi.Profile profile) {
        long expiresAt = System.currentTimeMillis() + token.expiresInSeconds * 1000L;
        prefs.edit()
                .putString(KEY_TOKEN, token.accessToken)
                .putLong(KEY_EXPIRES_AT, expiresAt)
                .putString(KEY_MEMBER_ID, profile.id)
                .putString(KEY_NAME, profile.name)
                .apply();
    }

    /** True if there is a saved token that has not expired yet. */
    public boolean isLoggedIn() {
        return getAccessToken() != null && System.currentTimeMillis() < prefs.getLong(KEY_EXPIRES_AT, 0);
    }

    public String getAccessToken() {
        return prefs.getString(KEY_TOKEN, null);
    }

    public String getMemberId() {
        return prefs.getString(KEY_MEMBER_ID, null);
    }

    public String getName() {
        return prefs.getString(KEY_NAME, "");
    }

    /** Forgets the login (log out, or when LinkedIn says the token is no longer valid). */
    public void clear() {
        prefs.edit().clear().apply();
    }
}
