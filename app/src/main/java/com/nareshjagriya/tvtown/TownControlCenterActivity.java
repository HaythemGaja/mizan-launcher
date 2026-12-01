package com.nareshjagriya.tvtown;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

import com.mizan.launcher.R;

import java.util.List;

/**
 * tvtown-merge Phase 1: a minimal host for the Control Center card. Upstream the card
 * floats over TV Town's own Home (HomeView), which the merge does not open in Phase 1;
 * the card itself (ControlCenter.open) is a self-contained overlay view, so this
 * activity only gives it a window and answers its five Actions with the merged app's
 * equivalents — nothing of the card is rewritten:
 * - sound: upstream opens its Bluetooth-speakers page; here, the TV's sound settings.
 * - inputs: upstream draws its own list inside Home; here the same Inputs.list data
 *   drives a plain system picker dialog.
 * - sports: the town SportsActivity, as upstream.
 * - setUpHome: Android's accessibility screen, where the home helper is switched on
 *   (the helper stays OFF in the merge until a later phase decides otherwise).
 * - stockHome: the helper's mode set to "stock" and the TV's HOME intent, as upstream.
 * Back closes the card (its own key handling), which finishes this activity.
 */
public class TownControlCenterActivity extends Activity {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));   // the language chosen in Customize
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ControlCenter.open(this, this::finish, new ControlCenter.Actions() {
            @Override
            public void sound() {
                openSystem(new Intent(Settings.ACTION_SOUND_SETTINGS));
            }

            @Override
            public void inputs() {
                List<Inputs.Source> sources = Inputs.list(TownControlCenterActivity.this);
                if (sources.isEmpty()) {
                    Toast.makeText(TownControlCenterActivity.this, R.string.no_inputs, Toast.LENGTH_LONG).show();
                    return;
                }
                String[] labels = new String[sources.size()];
                for (int i = 0; i < sources.size(); i++) labels[i] = sources.get(i).label;
                new AlertDialog.Builder(TownControlCenterActivity.this)
                        .setItems(labels, (d, which) -> {
                            try {
                                startActivity(sources.get(which).intent);
                            } catch (RuntimeException e) {
                                Toast.makeText(TownControlCenterActivity.this, R.string.not_available, Toast.LENGTH_LONG).show();
                            }
                        })
                        .show();
            }

            @Override
            public void sports() {
                startActivity(new Intent(TownControlCenterActivity.this, SportsActivity.class));
            }

            @Override
            public void setUpHome() {
                openSystem(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }

            @Override
            public void stockHome() {
                HomeKeyService.setMode(TownControlCenterActivity.this, HomeKeyService.STOCK);
                startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                finish();
            }
        });
    }

    private void openSystem(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        ControlCenter.closeIfOpen();
        super.onDestroy();
    }
}
