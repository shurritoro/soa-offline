package soaoffline;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.File;
import java.util.List;

/** First screen: checks GitHub for new data, downloads it if needed, then starts the game. */
public final class StartActivity extends Activity implements DataUpdater.Listener {
    private static final String MANIFEST = "https://raw.githubusercontent.com/shurritoro/soa-offline/main/data/latest.json";
    private static final String GAME = "com.square_enix.android_googleplay.StarOceanj.SOAActivity";

    /** Oldest data this app version can use. */
    private static final int MIN_REVISION = 4;
    /** With data installed, never keep the player waiting longer than this for the update check. */
    private static final long MAX_WAIT_MS = 10000;

    private DataUpdater updater;
    private TextView status, detail;
    private ProgressBar bar;
    private Button button, playButton;
    private int checkNumber;
    private volatile boolean closed;
    private long lastUi;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        File root = getExternalFilesDir(null);
        if (root == null) {
            status.setText("The phone's storage is not available. Please restart the phone and try again.");
            return;
        }
        updater = new DataUpdater(root, true);
        check();
    }

    @Override protected void onDestroy() {
        closed = true;
        super.onDestroy();
    }

    private void buildUi() {
        int d = (int) getResources().getDisplayMetrics().density;
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(32 * d, 32 * d, 32 * d, 32 * d);
        v.setBackgroundColor(Color.rgb(10, 16, 34));
        TextView title = text(24, Color.WHITE);
        title.setText("Star Ocean: Anamnesis Offline");
        TextView sub = text(13, Color.rgb(150, 165, 200));
        sub.setText("Unofficial fan project");
        status = text(17, Color.WHITE);
        status.setPadding(0, 40 * d, 0, 12 * d);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(View.INVISIBLE);
        detail = text(13, Color.rgb(150, 165, 200));
        detail.setPadding(0, 8 * d, 0, 24 * d);
        button = new Button(this);
        button.setVisibility(View.INVISIBLE);
        playButton = new Button(this);
        playButton.setText("Play without updating");
        playButton.setVisibility(View.INVISIBLE);
        playButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View w) { startGame(); }
        });
        v.addView(title);
        v.addView(sub);
        v.addView(status);
        v.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        v.addView(detail);
        v.addView(button);
        v.addView(playButton);
        setContentView(v);
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void check() {
        status.setText("Checking for updates...");
        detail.setText("");
        bar.setVisibility(View.INVISIBLE);
        hideButtons();
        final int number = ++checkNumber;
        new Thread() {
            @Override public void run() {
                DataUpdater.Manifest m = null;
                try {
                    m = updater.fetchManifest(MANIFEST);
                } catch (Exception e) {
                    // no internet, or nothing published yet
                }
                if (m != null && m.revision < MIN_REVISION) m = null;
                if (m == null) {
                    m = updater.localManifest();
                    // hand-copied files only count when they are newer than what is installed
                    if (m != null && (m.revision < MIN_REVISION
                            || (canPlay() && m.revision <= updater.installedRevision()))) m = null;
                }
                final DataUpdater.Manifest found = m;
                ui(new Runnable() { public void run() {
                    if (number != checkNumber) return;   // the game was already started
                    checkNumber++;
                    decide(found);
                } });
            }
        }.start();
        if (canPlay()) {
            status.postDelayed(new Runnable() { public void run() {
                if (!closed && number == checkNumber) {
                    checkNumber++;
                    startGame();
                }
            } }, MAX_WAIT_MS);
        }
    }

    /** A complete set of data is installed, so the game works without internet. */
    private boolean canPlay() {
        return updater.isReady() && updater.installedRevision() >= MIN_REVISION;
    }

    private void hideButtons() {
        button.setVisibility(View.INVISIBLE);
        playButton.setVisibility(View.INVISIBLE);
    }

    private void decide(final DataUpdater.Manifest m) {
        if (m == null) {
            if (canPlay()) startGame();
            else ask("The game data has to be downloaded once. Connect to the internet and try again.", "Try again",
                    new Runnable() { public void run() { check(); } });
            return;
        }
        int mine = versionCode();
        if (mine < m.appVersionCode && m.appPage.startsWith("https://")) {
            final boolean must = mine < m.minAppVersionCode;
            AlertDialog.Builder a = new AlertDialog.Builder(this)
                    .setTitle("New app version " + m.appVersionName)
                    .setMessage(must ? "This version is needed for the newest data. Install it over this one to keep your save."
                                     : "Install it over this one to keep your save.")
                    .setCancelable(false)
                    .setPositiveButton("Open download page", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface x, int w) {
                            try {
                                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(m.appPage)));
                            } catch (android.content.ActivityNotFoundException e) {
                                detail.setText(m.appPage);
                            }
                            finish();
                        }
                    });
            if (!must || canPlay()) {
                a.setNegativeButton("Later", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface x, int w) { if (must) startGame(); else data(m); }
                });
            }
            a.show();
            return;
        }
        data(m);
    }

    private void data(final DataUpdater.Manifest m) {
        final List<DataUpdater.Pack> need = updater.needed(m);
        if (need.isEmpty()) {
            startGame();
            return;
        }
        long n = updater.bytesToDownload(need);
        final Runnable go = new Runnable() { public void run() { install(need, m.revision); } };
        if (n < (30L << 20)) go.run();
        else ask("Game data to download: " + mb(n) + ".\nWi-Fi is recommended. If it stops, open the app again and it continues.",
                "Download", go);
    }

    private void install(final List<DataUpdater.Pack> need, final int revision) {
        hideButtons();
        bar.setVisibility(View.VISIBLE);
        new Thread() {
            @Override public void run() {
                try {
                    updater.install(need, revision, StartActivity.this);
                    ui(new Runnable() { public void run() { startGame(); } });
                } catch (final Exception e) {
                    ui(new Runnable() { public void run() {
                        bar.setVisibility(View.INVISIBLE);
                        ask(e.getMessage() == null ? e.toString() : e.getMessage(), "Try again",
                                new Runnable() { public void run() { check(); } });
                    } });
                }
            }
        }.start();
    }

    @Override public void onProgress(final String what, final long done, final long total) {
        long now = System.currentTimeMillis();
        if (now - lastUi < 150 && done < total) return;
        lastUi = now;
        ui(new Runnable() { public void run() {
            status.setText(what);
            bar.setProgress((int) (total > 0 ? done * 1000 / total : 0));
            detail.setText(mb(done) + " / " + mb(total));
        } });
    }

    @Override public boolean isCancelled() { return closed; }

    private void ask(String message, String label, final Runnable action) {
        status.setText(message);
        detail.setText("");
        button.setText(label);
        button.setVisibility(View.VISIBLE);
        playButton.setVisibility(canPlay() ? View.VISIBLE : View.INVISIBLE);
        button.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { action.run(); }
        });
    }

    private void startGame() {
        startActivity(new Intent().setClassName(getPackageName(), GAME));
        finish();
    }

    private int versionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return Integer.MAX_VALUE;
        }
    }

    private void ui(final Runnable r) {
        runOnUiThread(new Runnable() { public void run() { if (!closed) r.run(); } });
    }

    private static String mb(long n) { return (n + (1 << 20) - 1 >> 20) + " MB"; }
}
