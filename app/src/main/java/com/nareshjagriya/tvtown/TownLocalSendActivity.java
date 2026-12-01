package com.nareshjagriya.tvtown;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * tvtown-merge Phase 1: a minimal host for LocalSend receiving. Upstream the receive
 * screen is a section of TV Town's Customize sheet (HomeView), which the merge does
 * not open in Phase 1; the receiving itself is the self-contained LocalSend engine
 * (announce + HTTP serve + save to the drive), so this activity only shows the same
 * words that section shows — the TV's LocalSend name, the how-to notes and the live
 * status line — and runs the engine while it is open. Nothing of LocalSend is
 * rewritten. Back leaves, and leaving stops the engine (it also stops itself after
 * ten minutes, upstream's cap).
 */
public class TownLocalSendActivity extends Activity {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));   // the language chosen in Customize
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        float density = getResources().getDisplayMetrics().density;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setBackgroundColor(0xFF050506);
        int pad = Math.round(64 * density);
        page.setPadding(pad, pad, pad, pad);

        page.addView(line(L10n.t("Receive files (LocalSend)"), 34, Color.WHITE, true));
        page.addView(line(LocalSend.alias(), 24, 0xFFB4B4B4, false));
        page.addView(line(L10n.t("On your phone: open LocalSend, tap Send, pick songs or videos, then choose this TV"), 22, 0xFFB4B4B4, false));
        TextView status = line(L10n.t("Waiting for files…"), 26, Color.WHITE, false);
        page.addView(status);
        page.addView(line(L10n.t("Findable only while this is open. LocalSend is free in your phone's app store"), 20, 0xFF8A8A8A, false));

        FrameLayout root = new FrameLayout(this);
        root.addView(page);
        setContentView(root);
        page.setFocusable(true);
        page.requestFocus();

        LocalSend.start(this, status::setText);
    }

    private TextView line(String text, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER);
        if (bold) v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, Math.round(18 * getResources().getDisplayMetrics().density));
        v.setLayoutParams(lp);
        return v;
    }

    @Override
    protected void onDestroy() {
        LocalSend.stop();   // not findable any more once this closes (upstream's rule)
        super.onDestroy();
    }
}
