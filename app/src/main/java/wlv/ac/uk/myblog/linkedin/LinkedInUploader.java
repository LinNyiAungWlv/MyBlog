package wlv.ac.uk.myblog.linkedin;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

import wlv.ac.uk.myblog.model.Message;

/**
 * Turns a MyBlog message into a LinkedIn post (text, plus the image if it has one).
 * Used for both single and group uploads. Must be called from a background thread.
 */
public class LinkedInUploader {

    private final LinkedInSession session;

    public LinkedInUploader(Context context) {
        session = new LinkedInSession(context);
    }

    /**
     * Posts one message to the logged-in member's LinkedIn profile.
     *
     * @return the id of the new LinkedIn post
     */
    public String upload(Message message) throws IOException {
        String token = session.getAccessToken();
        String memberId = session.getMemberId();

        String imageUrn = null;
        if (message.hasImage()) {
            File imageFile = new File(message.getImagePath());
            if (imageFile.exists()) {
                imageUrn = LinkedInApi.uploadImage(token, memberId, readFile(imageFile));
            }
        }

        String text = message.getTitle() + "\n\n" + message.getBody();
        return LinkedInApi.createPost(token, memberId, text, imageUrn);
    }

    /** Reads a whole file into memory (images are already shrunk to about 1600px, so they are small). */
    private static byte[] readFile(File file) throws IOException {
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                out.write(chunk, 0, read);
            }
            return out.toByteArray();
        }
    }

    /** True if the device currently has a working internet connection. */
    public static boolean isOnline(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
}
