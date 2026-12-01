package com.nareshjagriya.tvtown;

import android.app.Activity;
import android.os.Bundle;
import com.mizan.launcher.ui.IptvActivity;

/** Existing shortcuts open the active profile's IPTV watchlist. */
public class MustWatchActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivity(IptvActivity.Companion.intent(this, IptvActivity.TAB_FAVORITES, 0L));
        finish();
    }
}
