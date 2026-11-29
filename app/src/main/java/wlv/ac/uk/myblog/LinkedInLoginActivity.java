package wlv.ac.uk.myblog;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import wlv.ac.uk.myblog.linkedin.LinkedInApi;
import wlv.ac.uk.myblog.linkedin.LinkedInSession;

/**
 * Shows LinkedIn's login page inside the app (OAuth 2.0 "authorization code" flow):
 * 1. The user logs in and allows MyBlog to post for them.
 * 2. LinkedIn redirects to our REDIRECT_URI with a one-time code. We catch that
 *    address here instead of loading it.
 * 3. The code is swapped for an access token on a background thread, and the
 *    login is saved so the user doesn't need to log in again.
 * Returns RESULT_OK if the login worked.
 */
public class LinkedInLoginActivity extends AppCompatActivity {

    private static final String STATE_KEY = "oauth_state";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private String oauthState;   // random value used to check the reply is ours
    private View progress;
    private WebView webView;

    @SuppressLint("SetJavaScriptEnabled")   // LinkedIn's login page needs JavaScript
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_linkedin_login);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        progress = findViewById(R.id.progress);
        webView = findViewById(R.id.webView);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.setWebViewClient(new LoginWebViewClient());

        oauthState = savedInstanceState != null
                ? savedInstanceState.getString(STATE_KEY)
                : UUID.randomUUID().toString();

        if (savedInstanceState == null) {
            webView.loadUrl(LinkedInApi.buildAuthUrl(oauthState));
        } else {
            webView.restoreState(savedInstanceState);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_KEY, oauthState);
        webView.saveState(outState);
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();   // user cancelled the login
        return true;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdown();
    }

    /** Watches the pages the WebView opens, so we can catch the redirect back to us. */
    private class LoginWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (url.toString().startsWith(LinkedInApi.REDIRECT_URI)) {
                handleRedirect(url);
                return true;   // don't actually load https://localhost
            }
            return false;      // normal LinkedIn pages load as usual
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            progress.setVisibility(View.VISIBLE);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            progress.setVisibility(View.GONE);
        }
    }

    /** Reads the reply from LinkedIn's login page. */
    private void handleRedirect(Uri url) {
        String error = url.getQueryParameter("error");
        String code = url.getQueryParameter("code");
        String state = url.getQueryParameter("state");

        if (error != null) {
            // e.g. the user pressed "Cancel" on LinkedIn's page
            Toast.makeText(this, R.string.linkedin_login_cancelled, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (code == null || !oauthState.equals(state)) {
            // Missing code, or the reply is not for the login we started
            Toast.makeText(this, R.string.linkedin_login_failed, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        webView.setVisibility(View.INVISIBLE);
        progress.setVisibility(View.VISIBLE);

        // Network calls must not run on the main thread
        executor.execute(() -> {
            try {
                LinkedInApi.Token token = LinkedInApi.exchangeCodeForToken(code);
                LinkedInApi.Profile profile = LinkedInApi.getProfile(token.accessToken);
                new LinkedInSession(this).save(token, profile);

                runOnUiThread(() -> {
                    Toast.makeText(this, getString(R.string.linkedin_connected_as, profile.name),
                            Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(this, R.string.linkedin_login_failed, Toast.LENGTH_LONG).show();
                    finish();
                });
            }
        });
    }
}
