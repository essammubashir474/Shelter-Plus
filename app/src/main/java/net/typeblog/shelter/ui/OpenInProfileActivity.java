package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Patterns;
import android.widget.Toast;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import java.util.regex.Matcher;

// "Open in work profile" / "Open in personal profile" for web links: offered when a link is
// tapped (if the user has switched it on) and in the share menu. Sends the address to the
// Shelter of the other profile, which opens it in a browser there.
public class OpenInProfileActivity extends Activity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String url = null;
        Intent intent = getIntent();
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            url = intent.getData().toString();
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (text != null) {
                Matcher matcher = Patterns.WEB_URL.matcher(text);
                while (matcher.find()) {
                    String candidate = matcher.group();
                    if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
                        url = candidate;
                        break;
                    }
                }
            }
        }

        if (url == null) {
            Toast.makeText(this, R.string.open_link_none, Toast.LENGTH_LONG).show();
        } else {
            String scheme = Uri.parse(url).getScheme();
            if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                try {
                    Intent forward = new Intent(TransferReceiverActivity.openLinkAction(this));
                    Utility.transferIntentToProfile(this, forward);
                    forward.putExtra("url", url);
                    startActivity(forward);
                } catch (RuntimeException e) {
                    DebugLog.e("Open in profile: the other profile cannot be reached", e);
                    Toast.makeText(this, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
                }
            }
        }
        finish();
    }
}
