package ie.claudius.cardash;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashSet;
import java.util.Set;

import ie.claudius.cardash.bt.BluetoothActivity;
import ie.claudius.cardash.car.CarProfile;
import ie.claudius.cardash.car.Vin;
import ie.claudius.cardash.dash.Trip;
import ie.claudius.cardash.diag.DiagnosticsActivity;
import ie.claudius.cardash.layout.HomeLayout;
import ie.claudius.cardash.perm.Access;
import ie.claudius.cardash.remote.QrView;
import ie.claudius.cardash.remote.RemoteServer;

/**
 * Settings, built the same way as everything else: in code, from the
 * current palette. Every option is a segmented row of pills; the theme
 * row is the one exception because a colour is best shown as a colour.
 *
 * Changing the theme or background rebuilds this screen in place so the
 * choice is visible immediately, not after backing out to home.
 */
public class SettingsActivity extends Activity {

    private float density;
    private M3 m3;
    private FrameLayout shell;
    private View page;
    private Object themeWatch;
    private int builtSeed;
    private DoorOverlay doors;
    private LinearLayout presetGroup;
    /** The permission states the page was built with; a change (back from system settings) rebuilds it. */
    private String accessBuilt;
    /** Needs whose runtime dialog was shown in this process: if still missing, the next tap opens system settings. */
    private static final Set<Integer> askedAccess = new HashSet<>();
    private static final int REQ_ACCESS = 52;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        density = getResources().getDisplayMetrics().density;
        doors = new DoorOverlay(this);
        shell = new FrameLayout(this);
        setContentView(shell);
        rebuild(true);
    }

    @Override
    protected void onStart() {
        super.onStart();
        themeWatch = ThemeWatch.start(this, new Runnable() {
            @Override
            public void run() {
                // A bundled wallpaper was applied and its colours have
                // just landed: show the resulting palette right here.
                if (Prefs.themeSeed(SettingsActivity.this) != builtSeed) rebuild(false);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        doors.resume();
        // Back from the system's notification-access or app page: show the new state.
        if (accessBuilt != null && !accessBuilt.equals(accessKey())) rebuild(false);
        // A phone on the LAN changed something: show it here too.
        RemoteServer.setListener(new Runnable() {
            @Override
            public void run() {
                rebuild(false);
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        doors.pause();
        RemoteServer.setListener(null);
    }

    @Override
    protected void onStop() {
        super.onStop();
        ThemeWatch.stop(this, themeWatch);
        themeWatch = null;
    }

    private void rebuild(boolean first) {
        Motion.setCalm(Prefs.calmMotion(this));
        builtSeed = Prefs.themeSeed(this);
        accessBuilt = accessKey();
        m3 = M3.fromSeed(builtSeed);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(M3.withAlpha(m3.surface(), Prefs.scrimAlpha(this)));
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        column.setPadding(pad, pad, pad, pad);
        scroll.addView(column);

        // ---- header ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), 0, dp(8), dp(16));

        TextView title = new TextView(this);
        title.setText(R.string.settings);
        title.setTypeface(Fonts.display(this));
        title.setTextColor(m3.onSurface());
        title.setTextSize(26);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView done = pill(getString(R.string.done), true);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        header.addView(done);
        column.addView(header);

        // ---- home screen layout ----
        LinearLayout card = card();
        card.addView(actionRow(R.string.s_home, R.string.s_home_caption, R.string.s_home_edit,
                new Runnable() {
                    @Override
                    public void run() {
                        Intent i = new Intent(SettingsActivity.this, HomeActivity.class);
                        i.putExtra(HomeActivity.EXTRA_EDIT, true);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        startActivity(i);
                        finish();
                    }
                }));
        card.addView(divider());
        card.addView(sideRow());
        card.addView(divider());
        card.addView(actionRow(R.string.s_home_reset, R.string.s_home_reset_caption, R.string.s_reset_action,
                new Runnable() {
                    @Override
                    public void run() {
                        LayoutStore.reset(SettingsActivity.this);
                    }
                }));
        column.addView(card, cardParams(0));

        // ---- appearance ----
        card = card();
        if (Wallpapers.supported(this)) {
            card.addView(wallpaperRow());
            card.addView(divider());
        }
        card.addView(themeRow());
        card.addView(divider());
        card.addView(row(R.string.s_scrim, R.string.s_scrim_caption, Prefs.SCRIM, "balanced",
                new String[] { "glass", "balanced", "solid" },
                new int[] { R.string.s_scrim_glass, R.string.s_scrim_balanced, R.string.s_scrim_solid },
                true));
        card.addView(divider());
        card.addView(row(R.string.s_layout, R.string.s_layout_caption, Prefs.LAYOUT, "hero",
                new String[] { "hero", "grid" },
                new int[] { R.string.s_layout_hero, R.string.s_layout_grid }, false));
        card.addView(divider());
        card.addView(row(R.string.s_motion, R.string.s_motion_caption, Prefs.MOTION, "expressive",
                new String[] { "expressive", "calm" },
                new int[] { R.string.s_motion_expressive, R.string.s_motion_calm }, false));
        column.addView(card, cardParams(dp(16)));

        // ---- widgets ----
        card = card();
        card.addView(presetRow());
        card.addView(divider());
        card.addView(dashRow());
        card.addView(divider());
        card.addView(row(R.string.s_gauge, R.string.s_gauge_caption, Prefs.GAUGE, "arc",
                new String[] { "arc", "digits" },
                new int[] { R.string.s_gauge_arc, R.string.s_gauge_digits }, false));
        card.addView(divider());
        card.addView(row(R.string.s_scale, R.string.s_scale_caption, Prefs.SCALE, "auto",
                new String[] { "city", "auto", "fast" },
                new int[] { R.string.s_scale_city, R.string.s_scale_auto, R.string.s_scale_fast },
                false));
        card.addView(divider());
        card.addView(row(R.string.s_date, R.string.s_date_caption, Prefs.DATE, "full",
                new String[] { "full", "short", "hide" },
                new int[] { R.string.s_date_full, R.string.s_date_short, R.string.s_date_hide },
                false));
        card.addView(divider());
        card.addView(row(R.string.s_media, R.string.s_media_caption, Prefs.MEDIA, "full",
                new String[] { "full", "compact", "hide" },
                new int[] { R.string.s_media_full, R.string.s_media_compact, R.string.s_media_hide },
                false));
        card.addView(divider());
        card.addView(row(R.string.s_vehicle, R.string.s_vehicle_caption, Prefs.VEHICLE, "auto",
                new String[] { "auto", "obd", "can", "off" },
                new int[] { R.string.s_vehicle_auto, R.string.s_vehicle_obd,
                        R.string.s_vehicle_can, R.string.s_vehicle_off }, false));
        card.addView(divider());
        card.addView(actionRow(R.string.s_trip_reset, R.string.s_trip_reset_caption,
                R.string.s_reset_action, new Runnable() {
                    @Override
                    public void run() {
                        new Trip(SettingsActivity.this).reset();
                    }
                }));
        column.addView(card, cardParams(dp(16)));

        // ---- the car ----
        card = card();
        card.addView(carThemeRow());
        card.addView(divider());
        card.addView(carRow(R.string.s_car_make, Prefs.CAR_MAKE));
        card.addView(divider());
        card.addView(carRow(R.string.s_car_model, Prefs.CAR_MODEL));
        card.addView(divider());
        card.addView(row(R.string.s_car_body, R.string.s_car_body_caption, Prefs.CAR_BODY, CarProfile.AUTO,
                CarProfile.BODIES, new int[] { R.string.s_vehicle_auto, R.string.s_car_3door,
                        R.string.s_car_5door, R.string.s_car_estate, R.string.s_car_saloon }, false));
        card.addView(divider());
        card.addView(row(R.string.s_door_overlay, R.string.s_door_overlay_caption, Prefs.DOOR_OVERLAY, "on",
                new String[] { "on", "off" }, new int[] { R.string.s_on, R.string.s_off }, false));
        card.addView(divider());
        card.addView(row(R.string.s_unplug, R.string.s_unplug_caption, Prefs.UNPLUG, "on",
                new String[] { "on", "off" }, new int[] { R.string.s_on, R.string.s_off }, false));
        column.addView(card, cardParams(dp(16)));

        // ---- units ----
        card = card();
        card.addView(row(R.string.s_speed, R.string.s_speed_caption, Prefs.SPEED, "kmh",
                new String[] { "kmh", "mph" },
                new int[] { R.string.s_speed_kmh, R.string.s_speed_mph }, false));
        card.addView(divider());
        card.addView(row(R.string.s_temp, R.string.s_temp_caption, Prefs.TEMP, "c",
                new String[] { "c", "f" },
                new int[] { R.string.s_temp_c, R.string.s_temp_f }, false));
        card.addView(divider());
        card.addView(row(R.string.s_clock, R.string.s_clock_caption, Prefs.CLOCK, "system",
                new String[] { "system", "12", "24" },
                new int[] { R.string.s_clock_system, R.string.s_clock_12, R.string.s_clock_24 },
                false));
        column.addView(card, cardParams(dp(16)));

        // ---- permissions ----
        card = card();
        for (int i = 0; i < Access.ALL.length; i++) {
            if (i > 0) card.addView(divider());
            card.addView(accessRow(Access.ALL[i]));
        }
        column.addView(card, cardParams(dp(16)));

        // ---- home ----
        card = card();
        card.addView(row(R.string.s_hint, R.string.s_hint_caption, Prefs.HINT, "show",
                new String[] { "show", "hide" },
                new int[] { R.string.s_hint_show, R.string.s_hint_hide }, false));
        card.addView(divider());
        card.addView(actionRow(R.string.s_reset, R.string.s_reset_caption,
                R.string.s_reset_action, new Runnable() {
                    @Override
                    public void run() {
                        Apps.reset(SettingsActivity.this);
                    }
                }));
        card.addView(divider());
        card.addView(remoteRow());
        card.addView(divider());
        card.addView(linkRow(R.string.s_bt, R.string.s_bt_caption, R.string.s_diag_open,
                new Intent(this, BluetoothActivity.class)));
        card.addView(divider());
        card.addView(linkRow(R.string.s_diag, R.string.s_diag_caption, R.string.s_diag_open,
                new Intent(this, DiagnosticsActivity.class)));
        column.addView(card, cardParams(dp(16)));

        View old = page;
        page = scroll;
        Motion.crossfade(shell, old, scroll);

        // Cards rise in one after another, the same way home's tiles do.
        for (int i = 1; i < column.getChildCount(); i++) {
            Motion.enter(column.getChildAt(i), first ? 40L * i : 0L, 0f, dp(20));
        }
    }

    // ---- permissions ------------------------------------------------------

    private static final int[] ACCESS_TITLES = {
            R.string.s_perm_location, R.string.s_perm_bt, R.string.s_perm_notif };
    private static final int[] ACCESS_CAPTIONS = {
            R.string.s_perm_location_caption, R.string.s_perm_bt_caption, R.string.s_perm_notif_caption };

    private boolean[] granted(int need) {
        if (Access.special(need)) {
            return new boolean[] { Access.listenerEnabled(Settings.Secure.getString(
                    getContentResolver(), "enabled_notification_listeners"), getPackageName()) };
        }
        String[] perms = Access.runtime(need, Build.VERSION.SDK_INT);
        boolean[] g = new boolean[perms.length];
        for (int i = 0; i < perms.length; i++) {
            g[i] = checkSelfPermission(perms[i]) == PackageManager.PERMISSION_GRANTED;
        }
        return g;
    }

    private int accessState(int need) {
        return Access.state(need, Build.VERSION.SDK_INT, granted(need));
    }

    private String accessKey() {
        StringBuilder b = new StringBuilder();
        for (int need : Access.ALL) b.append(accessState(need));
        return b.toString();
    }

    /** One permission: what it is for, and Allow / Allowed / Not needed. */
    private View accessRow(final int need) {
        LinearLayout row = rowShell(ACCESS_TITLES[need], ACCESS_CAPTIONS[need]);
        int state = accessState(need);
        TextView button;
        if (state == Access.ALLOWED) {
            button = pill(getString(R.string.s_perm_allowed), true);
        } else if (state == Access.NOT_NEEDED) {
            button = pill(getString(R.string.s_perm_not_needed), false);
            button.setAlpha(0.6f);
        } else {
            button = pill(getString(R.string.s_perm_allow), false);
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    askAccess(need);
                }
            });
        }
        row.addView(button);
        return row;
    }

    private void askAccess(int need) {
        if (Access.special(need)) {
            if (!open(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
                    && !openAppPage()) {
                Toast.makeText(this, R.string.s_perm_no_page, Toast.LENGTH_LONG).show();
            }
            return;
        }
        String[] perms = Access.runtime(need, Build.VERSION.SDK_INT);
        boolean rationale = false;
        for (String p : perms) rationale |= shouldShowRequestPermissionRationale(p);
        if (Access.openSystemPage(need, askedAccess.contains(need), rationale)) {
            if (!openAppPage()) Toast.makeText(this, R.string.s_perm_no_page, Toast.LENGTH_LONG).show();
            return;
        }
        askedAccess.add(need);
        requestPermissions(perms, REQ_ACCESS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (code == REQ_ACCESS) rebuild(false);
    }

    private boolean openAppPage() {
        return open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null)));
    }

    /** Head-unit ROMs strip system settings pages; a missing one is not a crash. */
    private boolean open(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    // ---- rows -------------------------------------------------------------

    private View row(int titleRes, int captionRes, final String key, final String def,
                     final String[] values, int[] labels, final boolean rethemes) {
        LinearLayout row = rowShell(titleRes, captionRes);

        final LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        final String current = Prefs.get(this, key, def);
        for (int i = 0; i < values.length; i++) {
            final String value = values[i];
            final TextView opt = pill(getString(labels[i]), value.equals(current));
            opt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (value.equals(Prefs.get(SettingsActivity.this, key, def))) return;
                    Prefs.set(SettingsActivity.this, key, value);
                    handTuned();
                    // The hero/grid tile shape is a property of the default layout: choosing it replaces a custom one.
                    if (Prefs.LAYOUT.equals(key)) LayoutStore.reset(SettingsActivity.this);
                    if (rethemes || Prefs.MOTION.equals(key)) {
                        rebuild(false);
                        return;
                    }
                    for (int j = 0; j < group.getChildCount(); j++) {
                        TextView o = (TextView) group.getChildAt(j);
                        style(o, o == opt);
                    }
                    Motion.pop(opt);
                }
            });
            group.addView(opt);
        }
        row.addView(group);
        return row;
    }

    /** Steering wheel side. Not a plain pref: switching mirrors the saved layout. */
    private View sideRow() {
        LinearLayout row = rowShell(R.string.s_side, R.string.s_side_caption);
        final LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        final boolean rhd = Prefs.rightHandDrive(this);
        int[] labels = { R.string.s_side_lhd, R.string.s_side_rhd };
        for (int i = 0; i < 2; i++) {
            final boolean right = i == 1;
            final TextView opt = pill(getString(labels[i]), right == rhd);
            opt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    LayoutStore.setSide(SettingsActivity.this, right);
                    for (int j = 0; j < group.getChildCount(); j++) {
                        TextView o = (TextView) group.getChildAt(j);
                        style(o, o == opt);
                    }
                    Motion.pop(opt);
                }
            });
            group.addView(opt);
        }
        row.addView(group);
        return row;
    }

    /** Any widget change un-highlights the preset; the presets are shapes, not modes. */
    private void handTuned() {
        Prefs.touched(this);
        if (presetGroup == null) return;
        for (int j = 0; j < presetGroup.getChildCount(); j++) {
            style((TextView) presetGroup.getChildAt(j), false);
        }
    }

    /** Curated layouts. Applying one rebuilds so every row reflects it. */
    private View presetRow() {
        LinearLayout row = rowShell(R.string.s_preset, R.string.s_preset_caption);
        presetGroup = new LinearLayout(this);
        presetGroup.setOrientation(LinearLayout.HORIZONTAL);
        String current = Prefs.preset(this);
        int[] labels = { R.string.s_preset_classic, R.string.s_preset_driver,
                R.string.s_preset_launcher, R.string.s_preset_minimal };
        for (int i = 0; i < Prefs.PRESETS.length; i++) {
            final String preset = Prefs.PRESETS[i];
            TextView opt = pill(getString(labels[i]), preset.equals(current));
            opt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.applyPreset(SettingsActivity.this, preset);
                    rebuild(false);
                }
            });
            presetGroup.addView(opt);
        }
        row.addView(presetGroup);
        return row;
    }

    /** Multi-select: each dash widget toggles independently. */
    private View dashRow() {
        LinearLayout row = rowShell(R.string.s_dash, R.string.s_dash_caption);
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        int[] labels = { R.string.s_dash_speedo, R.string.s_dash_trip, R.string.s_dash_weather };
        java.util.List<String> on = Prefs.dashWidgets(this);
        for (int i = 0; i < Prefs.DASH_ALL.length; i++) {
            final String widget = Prefs.DASH_ALL[i];
            final TextView opt = pill(getString(labels[i]), on.contains(widget));
            opt.setTag(on.contains(widget));
            opt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean now = !(Boolean) opt.getTag();
                    opt.setTag(now);
                    Prefs.setDashWidget(SettingsActivity.this, widget, now);
                    handTuned();
                    style(opt, now);
                    Motion.pop(opt);
                }
            });
            group.addView(opt);
        }
        row.addView(group);
        return row;
    }

    /**
     * "Phone settings": a LAN page for changing these from a phone (#1).
     * The caption becomes the address and pairing code while it is on,
     * with a QR code of the address under it so nobody types an IP.
     */
    private View remoteRow() {
        LinearLayout row = rowShell(R.string.s_remote, R.string.s_remote_caption);
        if (Prefs.remoteOn(this)) {
            TextView caption = (TextView) ((ViewGroup) row.getChildAt(0)).getChildAt(1);
            String url = RemoteServer.address();
            if (RemoteServer.locked()) {
                caption.setText(R.string.s_remote_locked);
            } else if (url == null) {
                caption.setText(R.string.s_remote_nolan);
            } else {
                caption.setText(getString(R.string.s_remote_where, url, RemoteServer.code()));
                caption.setTextColor(m3.onSurface());
                QrView qr = new QrView(this);
                if (qr.set(url, m3.surface(), m3.onSurface(), dp(12))) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(148), dp(148));
                    lp.topMargin = dp(12);
                    ((ViewGroup) row.getChildAt(0)).addView(qr, lp);
                }
            }
        }
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        String[] values = { "off", "on" };
        int[] labels = { R.string.s_remote_off, R.string.s_remote_on };
        String current = Prefs.get(this, Prefs.REMOTE, "off");
        for (int i = 0; i < values.length; i++) {
            final String value = values[i];
            TextView opt = pill(getString(labels[i]), value.equals(current));
            opt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (value.equals(Prefs.get(SettingsActivity.this, Prefs.REMOTE, "off"))) return;
                    Prefs.set(SettingsActivity.this, Prefs.REMOTE, value);
                    RemoteServer.sync(SettingsActivity.this);
                    rebuild(false);
                }
            });
            group.addView(opt);
        }
        row.addView(group);
        return row;
    }

    /**
     * Thumbnails of the bundled designs, drawn by the same code that
     * draws the full-size wallpaper so what you see is what you get.
     */
    private View wallpaperRow() {
        LinearLayout row = rowShell(R.string.s_wallpaper, R.string.s_wallpaper_caption);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setGravity(Gravity.CENTER_VERTICAL);
        hs.addView(group);

        String current = Prefs.get(this, Prefs.WALLPAPER, "");
        int tw = dp(88), th = dp(50), ring = dp(3);
        for (final Wallpapers.Design d : Wallpapers.ALL) {
            boolean selected = d.name.equals(current);

            ImageView thumb = new ImageView(this);
            thumb.setImageBitmap(Wallpapers.render(d, tw, th));
            thumb.setScaleType(ImageView.ScaleType.FIT_XY);
            thumb.setBackground(Shapes.round(density, m3.surfaceContainerHigh(), 12));
            thumb.setClipToOutline(true);
            thumb.setContentDescription(d.name);

            // The ring is a padded frame behind the thumbnail, so the
            // selected one grows a border without shifting its siblings.
            final FrameLayout frame = new FrameLayout(this);
            frame.setBackground(selected
                    ? Shapes.round(density, m3.onSurface(), 15) : null);
            frame.setPadding(ring, ring, ring, ring);
            frame.addView(thumb, new FrameLayout.LayoutParams(tw, th));
            frame.setClickable(true);
            Shapes.springy(frame);
            frame.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    frame.setAlpha(0.5f);
                    Wallpapers.apply(SettingsActivity.this, d, new Runnable() {
                        @Override
                        public void run() {
                            // Colours arrive via ThemeWatch; this only
                            // moves the ring.
                            rebuild(false);
                        }
                    });
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(4);
            lp.rightMargin = dp(4);
            group.addView(frame, lp);
        }
        row.addView(hs);
        return row;
    }

    /** Wallpaper pill followed by a swatch per preset seed. */
    private View themeRow() {
        LinearLayout row = rowShell(R.string.s_theme, R.string.s_theme_caption);

        // On a 30 cm screen this fits; on a narrower unit it scrolls.
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setGravity(Gravity.CENTER_VERTICAL);
        hs.addView(group);

        String current = Prefs.get(this, Prefs.SEED, "wallpaper");
        TextView auto = pill(getString(R.string.s_theme_wallpaper), "wallpaper".equals(current));
        auto.setOnClickListener(chooser(Prefs.SEED, "wallpaper"));
        group.addView(auto);

        for (int seed : Prefs.SEEDS) {
            String hex = String.format("%06X", seed & 0xFFFFFF);
            boolean selected = hex.equalsIgnoreCase(current);
            View dot = new View(this);
            // Show the seed's own primary tone, so the swatch is honest
            // about the palette it would produce.
            dot.setBackground(Shapes.dot(density, M3.fromSeed(seed).primary(),
                    selected ? m3.onSurface() : 0, selected ? 3 : 0));
            dot.setClickable(true);
            Shapes.springy(dot);
            dot.setOnClickListener(chooser(Prefs.SEED, hex));
            int sz = dp(40);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            lp.leftMargin = dp(6);
            lp.rightMargin = dp(6);
            group.addView(dot, lp);
        }
        row.addView(hs);
        return row;
    }

    /** Not a plain pref: choosing also brings a saved layout's car pages back in line. */
    private View carThemeRow() {
        LinearLayout row = rowShell(R.string.s_car_theme, R.string.s_car_theme_caption);
        final LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        final String[] values = { HomeLayout.MODERN, HomeLayout.CLASSIC };
        int[] labels = { R.string.s_car_theme_modern, R.string.s_car_theme_classic };
        for (int i = 0; i < values.length; i++) {
            final String value = values[i];
            final TextView opt = pill(getString(labels[i]), value.equals(Prefs.carTheme(this)));
            opt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    LayoutStore.setCarTheme(SettingsActivity.this, value);
                    for (int j = 0; j < group.getChildCount(); j++) {
                        TextView o = (TextView) group.getChildAt(j);
                        style(o, o == opt);
                    }
                    Motion.pop(opt);
                }
            });
            group.addView(opt);
        }
        row.addView(group);
        return row;
    }

    /** Make or model: from the VIN unless chosen here. */
    private View carRow(final int titleRes, final String key) {
        final boolean isMake = Prefs.CAR_MAKE.equals(key);
        LinearLayout row = rowShell(titleRes, R.string.s_car_unknown);
        TextView caption = (TextView) ((ViewGroup) row.getChildAt(0)).getChildAt(1);
        final CarProfile car = Prefs.carProfile(this);
        String shown = isMake ? car.make : car.model;
        if (shown != null) {
            caption.setText(getString(Prefs.get(this, key, "").isEmpty()
                    ? R.string.s_car_from_vin : R.string.s_car_chosen, shown));
        }
        TextView button = pill(getString(R.string.s_car_choose), false);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Pop pop = new Pop(SettingsActivity.this, m3, getString(titleRes));
                pop.row(getString(R.string.s_car_auto), chooseCar(key, ""));
                for (String s : isMake ? Vin.makes() : Vin.modelsOf(car.make)) pop.row(s, chooseCar(key, s));
                pop.button(getString(android.R.string.cancel), null, false).show();
            }
        });
        row.addView(button);
        return row;
    }

    private Runnable chooseCar(final String key, final String value) {
        return new Runnable() {
            @Override
            public void run() {
                Prefs.set(SettingsActivity.this, key, value);
                // A model belongs to a make.
                if (Prefs.CAR_MAKE.equals(key)) Prefs.set(SettingsActivity.this, Prefs.CAR_MODEL, "");
                rebuild(false);
            }
        };
    }

    /** A row whose button opens another screen. */
    private View linkRow(int titleRes, int captionRes, int actionRes, final Intent target) {
        LinearLayout row = rowShell(titleRes, captionRes);
        TextView button = pill(getString(actionRes), false);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(target);
            }
        });
        row.addView(button);
        return row;
    }

    /** A one-shot button that confirms itself by turning into a tick. */
    private View actionRow(int titleRes, int captionRes, int actionRes, final Runnable action) {
        LinearLayout row = rowShell(titleRes, captionRes);
        final TextView button = pill(getString(actionRes), false);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
                button.setText(R.string.s_reset_done);
                style(button, true);
                Motion.pop(button);
            }
        });
        row.addView(button);
        return row;
    }

    private View.OnClickListener chooser(final String key, final String value) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (value.equals(Prefs.get(SettingsActivity.this, key, ""))) return;
                Prefs.set(SettingsActivity.this, key, value);
                rebuild(false);
            }
        };
    }

    // ---- pieces -------------------------------------------------------------

    private LinearLayout rowShell(int titleRes, int captionRes) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText(titleRes);
        title.setTypeface(Fonts.display(this));
        title.setTextColor(m3.onSurface());
        title.setTextSize(18);
        text.addView(title);

        TextView caption = new TextView(this);
        caption.setText(captionRes);
        caption.setTypeface(Fonts.body(this));
        caption.setTextColor(m3.onSurfaceVariant());
        caption.setTextSize(13);
        caption.setPadding(0, dp(2), 0, 0);
        text.addView(caption);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(16);
        row.addView(text, lp);
        return row;
    }

    private TextView pill(String text, boolean selected) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTypeface(Fonts.display(this));
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), dp(10), dp(18), dp(10));
        t.setClickable(true);
        Shapes.springy(t);
        style(t, selected);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        t.setLayoutParams(lp);
        return t;
    }

    private void style(TextView t, boolean selected) {
        int fill = selected ? m3.primaryContainer() : m3.surfaceContainerHigh();
        int on = selected ? m3.onPrimaryContainer() : m3.onSurfaceVariant();
        t.setTextColor(on);
        t.setBackground(Shapes.pill(density, fill, M3.withAlpha(on, 0x40)));
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Shapes.round(density, m3.surfaceContainer(), 28));
        card.setPadding(dp(24), dp(8), dp(24), dp(8));
        return card;
    }

    private LinearLayout.LayoutParams cardParams(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = top;
        return lp;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(M3.withAlpha(m3.outline(), 0x33));
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return v;
    }

    private int dp(int v) {
        return Math.round(v * density);
    }
}
