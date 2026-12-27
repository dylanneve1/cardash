package ie.claudius.cardash.remote;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ie.claudius.cardash.vehicle.SimVehicle;

/**
 * The phone settings page (issue #1): everything except the socket.
 *
 * Android-free on purpose so test.sh can run the whole request flow on
 * the JVM: request parsing, pairing, the value whitelist, and the HTML.
 * {@link RemoteServer} only accepts connections and hands each request
 * to {@link Session#handle}.
 *
 * Security model, for a page that lives on a phone hotspot shared with
 * passengers: a 6-digit code shown only on the head unit pairs a browser
 * (cookie, SameSite=Strict so other sites can't post to it); five wrong
 * codes lock the server until it is switched off and on (new code); the
 * Host header must be a bare IP so a DNS-rebinding page can't reach it;
 * and only values from the fixed sets below can ever be written. The one
 * upload, a wallpaper picture, is only read from a paired browser, is
 * capped in size and time, and is deleted once it has been decoded.
 */
public final class RemoteForm {

    private RemoteForm() {}

    /** Max request (headers + body). The form is a few hundred bytes. */
    static final int MAX_REQUEST = 16 * 1024;
    static final int MAX_FAILURES = 5;
    static final int MAX_SESSIONS = 4;

    // ---- the settings the page may change ----------------------------------

    /** One segmented setting. Keys and values mirror Prefs / SettingsActivity. */
    public static final class Option {
        final String key, def, title;
        final String[] values, labels;
        /** A widget option: hand-tuning it clears the preset, as on the unit. */
        final boolean widget;

        Option(String key, String def, String title, boolean widget, String... pairs) {
            this.key = key;
            this.def = def;
            this.title = title;
            this.widget = widget;
            values = new String[pairs.length / 2];
            labels = new String[pairs.length / 2];
            for (int i = 0; i < values.length; i++) {
                values[i] = pairs[2 * i];
                labels[i] = pairs[2 * i + 1];
            }
        }

        boolean allows(String v) {
            for (String s : values) if (s.equals(v)) return true;
            return false;
        }
    }

    // Literal keys rather than Prefs.* so this compiles without android.jar.
    public static final Option[] OPTIONS = {
            new Option("scrim", "balanced", "Background", false,
                    "glass", "Glass", "balanced", "Balanced", "solid", "Solid"),
            new Option("layout", "hero", "Layout", true, "hero", "Hero", "grid", "Grid"),
            new Option("motion", "expressive", "Motion", true,
                    "expressive", "Expressive", "calm", "Calm"),
            new Option("gauge", "arc", "Speedometer", true, "arc", "Arc", "digits", "Digits"),
            new Option("scale", "auto", "Gauge scale", true,
                    "city", "City", "auto", "Auto", "fast", "Fast"),
            new Option("date", "full", "Date", true,
                    "full", "Full", "short", "Short", "hide", "Hide"),
            new Option("media", "full", "Now playing", true,
                    "full", "Full", "compact", "Compact", "hide", "Hide"),
            new Option("vehicle", "auto", "Vehicle data", true,
                    "auto", "Auto", "obd", "OBD", "can", "CAN", "off", "Off"),
            new Option("car_theme", "modern", "Car page style", false,
                    "modern", "Modern", "classic", "Classic VW"),
            new Option("car_body", "auto", "Car body", false,
                    "auto", "Auto", "3door", "3-door", "5door", "5-door", "estate", "Estate", "saloon", "Saloon"),
            new Option("door_overlay", "on", "Door pop-up", false, "on", "On", "off", "Off"),
            new Option("unplug", "on", "Unplug reminder", false, "on", "On", "off", "Off"),
            new Option("speed_unit", "kmh", "Speed", false, "kmh", "km/h", "mph", "mph"),
            new Option("temp_unit", "c", "Temperature", false, "c", "°C", "f", "°F"),
            new Option("clock", "system", "Clock", false,
                    "system", "System", "12", "12 h", "24", "24 h"),
            new Option("hint", "show", "Tips", false, "show", "Show", "hide", "Hide"),
    };

    public static final String DASH = "dash";
    static final String DASH_DEFAULT = "speedo,weather";
    static final String[] DASH_ALL = { "speedo", "trip", "weather" };
    static final String[] DASH_LABELS = { "Speed", "Trip", "Weather" };
    public static final String PRESET = "preset";

    /** Where the page reads and writes settings: Prefs on the unit, a map in tests. */
    public interface Store {
        String get(String key, String def);

        /** Write all of these at once, then tell the dash. */
        void apply(Map<String, String> changes);

        /** Launchable apps as {package, label}, sorted by label: the only
         *  values a tile may be set to (besides empty). */
        List<String[]> apps();

        /** The simulated vehicle's values while it is on (switched on in Diagnostics), else null. */
        Map<String, String> sim();

        /** Change the simulated vehicle. */
        void simApply(Map<String, String> changes);

        /** Where to put an uploaded picture for a moment, or null if this unit can't set a wallpaper. */
        File wallpaperFile();

        /** Make the picture in the file the wallpaper; false if it isn't one the unit can read. */
        boolean setWallpaper(File picture);
    }

    // ---- tiles -------------------------------------------------------------------

    /** Same keys as Apps.tile(): tile_0 .. tile_11. */
    static final String TILE = "tile_";
    static final int TILES = 12;

    /**
     * How many tiles the home screen shows, mirroring HomeActivity.spans:
     * four rows, two columns beside the dash or three without it, and in
     * the hero layout the top row is one wide tile.
     */
    public static int visibleTiles(boolean dash, boolean hero) {
        int columns = dash ? 2 : 3, rows = 4;
        return Math.min(TILES, hero ? 1 + columns * (rows - 1) : columns * rows);
    }

    /**
     * The validated subset of a submitted form that differs from what is
     * stored. Anything not in the whitelist is dropped silently.
     */
    static Map<String, String> changes(Store store, Map<String, String> form) {
        Map<String, String> out = new LinkedHashMap<>();
        boolean widget = false;
        for (Option o : OPTIONS) {
            String v = form.get(o.key);
            if (v == null || !o.allows(v) || v.equals(store.get(o.key, o.def))) continue;
            out.put(o.key, v);
            widget |= o.widget;
        }
        // Checkboxes send nothing when all are off, so the form carries a
        // marker saying the dash group was on the page at all.
        if (form.containsKey("dash_present")) {
            String raw = "," + (form.get(DASH) == null ? "" : form.get(DASH)) + ",";
            StringBuilder sb = new StringBuilder();
            for (String w : DASH_ALL) if (raw.contains("," + w + ",")) sb.append(w).append(',');
            String now = normaliseDash(store.get(DASH, DASH_DEFAULT));
            if (!sb.toString().equals(now)) {
                out.put(DASH, sb.toString());
                widget = true;
            }
        }
        if (widget) out.put(PRESET, "");
        // Tiles: a package must be one the unit can launch right now, or
        // empty. Anything else (a typo, a package that isn't installed, a
        // crafted value) is dropped, so the page can't plant an arbitrary
        // string the launcher would later try to start.
        List<String[]> apps = null;
        for (int i = 0; i < TILES; i++) {
            String v = form.get(TILE + i);
            if (v == null) continue;
            if (!v.isEmpty()) {
                if (apps == null) apps = store.apps();
                boolean ok = false;
                for (String[] a : apps) ok |= a[0].equals(v);
                if (!ok) continue;
            }
            String cur = store.get(TILE + i, null);
            if (v.equals(cur == null ? "" : cur)) continue;
            out.put(TILE + i, v);
        }
        return out;
    }

    static String normaliseDash(String raw) {
        StringBuilder sb = new StringBuilder();
        for (String w : DASH_ALL) {
            if (("," + raw + ",").contains("," + w + ",")) sb.append(w).append(',');
        }
        return sb.toString();
    }

    // ---- HTTP ------------------------------------------------------------------

    public static final class Request {
        public String method = "", path = "/", host = "";
        public final Map<String, String> query = new LinkedHashMap<>();
        public final Map<String, String> cookies = new LinkedHashMap<>();
        public final Map<String, String> form = new LinkedHashMap<>();
        /** For {@link #WALLPAPER_PATH} only: the body, still unread, and what the headers say about it. */
        InputStream body;
        long length;
        String type;
    }

    static final String WALLPAPER_PATH = "/wallpaper";

    /** Reads one HTTP/1.x request; null if it is malformed or too big. */
    public static Request read(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int last4 = 0; // the last four bytes read, newest in the low byte
        while ((last4 & 0xFFFF) != 0x0A0A && last4 != 0x0D0A0D0A) {
            int b = in.read();
            if (b < 0) return null;
            head.write(b);
            if (head.size() > MAX_REQUEST) return null;
            last4 = (last4 << 8) | b;
        }
        String[] lines = new String(head.toByteArray(), StandardCharsets.ISO_8859_1).split("\r?\n");
        if (lines.length == 0) return null;
        String[] first = lines[0].split(" ");
        if (first.length < 2) return null;
        Request r = new Request();
        r.method = first[0];
        String target = first[1];
        int q = target.indexOf('?');
        r.path = q < 0 ? target : target.substring(0, q);
        if (q >= 0) decode(target.substring(q + 1), r.query);

        long length = 0;
        for (int i = 1; i < lines.length; i++) {
            int c = lines[i].indexOf(':');
            if (c < 0) continue;
            String name = lines[i].substring(0, c).trim().toLowerCase(java.util.Locale.ROOT);
            String value = lines[i].substring(c + 1).trim();
            if (name.equals("host")) r.host = value;
            else if (name.equals("cookie")) {
                for (String part : value.split(";")) {
                    int e = part.indexOf('=');
                    if (e > 0) r.cookies.put(part.substring(0, e).trim(), part.substring(e + 1).trim());
                }
            } else if (name.equals("content-length")) {
                try {
                    length = Long.parseLong(value);
                } catch (NumberFormatException ex) {
                    return null;
                }
            } else if (name.equals("content-type")) r.type = value;
        }
        if (length < 0) return null;
        if (r.method.equals("POST") && r.path.equals(WALLPAPER_PATH)) {
            // Megabytes, so not read until we know who is asking.
            r.body = in;
            r.length = length;
            return r;
        }
        if (length > MAX_REQUEST - head.size()) return null;
        byte[] body = new byte[(int) length];
        int got = 0;
        while (got < length) {
            int n = in.read(body, got, body.length - got);
            if (n < 0) return null;
            got += n;
        }
        decode(new String(body, StandardCharsets.ISO_8859_1), r.form);
        return r;
    }

    /** application/x-www-form-urlencoded; repeated names are joined with ','. */
    static void decode(String s, Map<String, String> into) {
        for (String pair : s.split("&")) {
            if (pair.isEmpty()) continue;
            int e = pair.indexOf('=');
            String k = unescape(e < 0 ? pair : pair.substring(0, e));
            String v = unescape(e < 0 ? "" : pair.substring(e + 1));
            String prev = into.get(k);
            into.put(k, prev == null ? v : prev + "," + v);
        }
    }

    private static String unescape(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return "";
        }
    }

    static String response(int status, String reason, String extraHeaders, String html) {
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        return "HTTP/1.0 " + status + " " + reason + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "X-Frame-Options: DENY\r\n"
                + "Referrer-Policy: no-referrer\r\n"
                + "Connection: close\r\n"
                + extraHeaders + "\r\n" + html;
    }

    static String redirect(String to, String extraHeaders) {
        return response(303, "See Other", "Location: " + to + "\r\n" + extraHeaders, "");
    }

    /** True for "192.168.43.1" or "192.168.43.1:8466", false for any name. */
    static boolean ipHost(String host) {
        return host != null && host.matches("\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?");
    }

    // ---- pairing + routing -------------------------------------------------------

    /** One server lifetime: one code, its paired browsers, its failure count. */
    public static final class Session {
        private final SecureRandom random;
        private final String code;
        private final List<String> tokens = new ArrayList<>();
        private int failures;

        public Session(SecureRandom random) {
            this.random = random;
            code = String.format(java.util.Locale.ROOT, "%06d", random.nextInt(1000000));
        }

        public String code() {
            return code;
        }

        public synchronized boolean locked() {
            return failures >= MAX_FAILURES;
        }

        public String handle(Request r, Store store) throws IOException {
            String out = answer(r, store);
            // Outside the lock: the settings screen asks locked() on the
            // main thread, and a slow upload must not hold that up.
            return out != null ? out : redirect("/?wall=" + upload(r, store) + "#wallpaper", "");
        }

        /** The response, or null for a wallpaper upload from a paired browser. */
        private synchronized String answer(Request r, Store store) {
            if (!ipHost(r.host)) return response(400, "Bad Request", "", "");
            if (locked()) {
                return response(403, "Forbidden", "", page("Locked",
                        "<p class=err>Too many wrong codes. On the head unit, turn "
                                + "<b>Phone settings</b> off and on again for a new code.</p>"));
            }
            boolean paired = paired(r.cookies.get("cd"));
            if (r.path.equals("/pair") && r.method.equals("POST")) {
                if (equalsConstantTime(code, r.form.get("code"))) {
                    String t = token();
                    tokens.add(t);
                    while (tokens.size() > MAX_SESSIONS) tokens.remove(0);
                    return redirect("/", "Set-Cookie: cd=" + t
                            + "; Path=/; HttpOnly; SameSite=Strict\r\n");
                }
                failures++;
                return redirect("/?wrong=1", "");
            }
            if (r.path.equals("/sim") && r.method.equals("POST")) {
                if (!paired) return redirect("/", "");
                if (store.sim() != null) store.simApply(simChanges(r.form));
                return redirect("/?sim=1", "");
            }
            if (r.path.equals(WALLPAPER_PATH) && r.method.equals("POST")) {
                return paired ? null : redirect("/", "");
            }
            if (!r.path.equals("/")) return response(404, "Not Found", "", page("Not found", ""));
            if (!paired) return response(200, "OK", "", loginPage(r.query.containsKey("wrong")));
            if (r.method.equals("POST")) {
                Map<String, String> ch = changes(store, r.form);
                if (!ch.isEmpty()) store.apply(ch);
                return redirect("/?saved=1", "");
            }
            return response(200, "OK", "",
                    settingsPage(store, r.query.containsKey("saved"), r.query.containsKey("sim"),
                            r.query.get("wall")));
        }

        /** Takes the picture and sets it; returns which of the page's messages to show. */
        private static String upload(Request r, Store store) throws IOException {
            Upload up = new Upload(r.body, r.length);
            File file = store.wallpaperFile();
            String boundary = Upload.boundary(r.type);
            try {
                if (file == null || boundary == null) {
                    up.drain();
                    return "bad";
                }
                if (r.length > Upload.MAX_BYTES) {
                    up.drain();
                    return "big";
                }
                long size;
                try (OutputStream out = new FileOutputStream(file)) {
                    size = up.copyFirstPart(boundary, out);
                }
                up.drain();
                if (size == 0) return "none";
                return size > 0 && store.setWallpaper(file) ? "ok" : "bad";
            } finally {
                if (file != null) file.delete();
            }
        }

        private boolean paired(String t) {
            if (t == null) return false;
            for (String s : tokens) if (equalsConstantTime(s, t)) return true;
            return false;
        }

        private String token() {
            byte[] b = new byte[16];
            random.nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format(java.util.Locale.ROOT, "%02x", x));
            return sb.toString();
        }
    }

    static boolean equalsConstantTime(String a, String b) {
        if (a == null || b == null) return false;
        byte[] x = a.getBytes(StandardCharsets.UTF_8), y = b.trim().getBytes(StandardCharsets.UTF_8);
        int diff = x.length ^ y.length;
        for (int i = 0; i < x.length; i++) diff |= x[i] ^ (i < y.length ? y[i] : 0);
        return diff == 0;
    }

    // ---- pages ---------------------------------------------------------------------

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static final String CSS =
            "body{margin:0;background:#101318;color:#e2e2e9;font:17px/1.4 system-ui,sans-serif}"
            + "main{max-width:560px;margin:0 auto;padding:20px}"
            + "h1{font-weight:500;font-size:26px;margin:4px 0 16px}"
            + "section{background:#1d2024;border-radius:24px;padding:4px 18px;margin:0 0 16px}"
            + "fieldset{border:0;margin:0;padding:14px 0;border-top:1px solid #2e3136}"
            + "fieldset:first-child{border-top:0}"
            + "legend{padding:0 0 8px;font-size:18px}"
            + ".seg{display:flex;flex-wrap:wrap;gap:8px}"
            + ".seg input{position:absolute;opacity:0}"
            + ".seg label{min-height:48px;padding:0 18px;display:flex;align-items:center;"
            + "border-radius:24px;background:#2e3136;cursor:pointer}"
            + ".seg input:checked+label{background:#aac7ff;color:#0a305f}"
            + ".seg input:focus-visible+label{outline:2px solid #aac7ff;outline-offset:2px}"
            + "button{width:100%;min-height:56px;border:0;border-radius:28px;"
            + "background:#aac7ff;color:#0a305f;font:inherit;font-weight:600}"
            + "input.code{width:100%;box-sizing:border-box;min-height:56px;font-size:28px;"
            + "letter-spacing:8px;text-align:center;border-radius:16px;border:0;"
            + "background:#2e3136;color:#e2e2e9;margin:0 0 16px}"
            + "label.tile{display:block;margin:10px 0 6px;color:#c4c6d0}"
            + "select{width:100%;min-height:52px;border:0;border-radius:16px;padding:0 14px;"
            + "background:#2e3136;color:#e2e2e9;font:inherit;margin:0 0 4px}"
            + "input[type=range]{width:100%;min-height:40px;accent-color:#aac7ff}"
            + "form+form{margin-top:32px}"
            + "input[type=file]{width:100%;box-sizing:border-box;font:inherit;color:#c4c6d0}"
            + "input[type=file]::file-selector-button{min-height:48px;padding:0 18px;margin:0 12px 0 0;"
            + "border:0;border-radius:24px;background:#2e3136;color:#e2e2e9;font:inherit}"
            + "button[name=action]{margin:0 0 10px}"
            + "p{color:#c4c6d0}.ok{color:#9dd49a}.err{color:#ffb4ab}";

    static String page(String title, String body) {
        return "<!doctype html><html lang=en><head><meta charset=utf-8>"
                + "<meta name=viewport content=\"width=device-width,initial-scale=1\">"
                + "<meta name=color-scheme content=dark>"
                + "<title>CarDash · " + esc(title) + "</title><style>" + CSS + "</style></head>"
                + "<body><main><h1>" + esc(title) + "</h1>" + body + "</main></body></html>";
    }

    static String loginPage(boolean wrong) {
        return page("Pair with CarDash",
                "<p>Enter the 6-digit code shown under <b>Phone settings</b> in CarDash's "
                        + "settings on the head unit.</p>"
                        + (wrong ? "<p class=err>That code didn't match.</p>" : "")
                        + "<form method=post action=/pair><input class=code name=code "
                        + "inputmode=numeric autocomplete=one-time-code maxlength=6 "
                        + "pattern=\"[0-9]{6}\" required autofocus>"
                        + "<button>Pair</button></form>");
    }

    /** One dropdown per tile the home screen currently shows. */
    static void tiles(Store store, StringBuilder sb) {
        boolean dash = !normaliseDash(store.get(DASH, DASH_DEFAULT)).isEmpty();
        boolean hero = "hero".equals(store.get("layout", "hero"));
        int n = visibleTiles(dash, hero);
        List<String[]> apps = store.apps();
        sb.append("<section><fieldset><legend>Tiles</legend>")
                .append("<p>In order: left to right, top to bottom")
                .append(hero ? "; tile 1 is the wide one" : "")
                .append(". On the dash, long-press to edit, then the gear on a tile does the same.</p>");
        for (int i = 0; i < n; i++) {
            String cur = store.get(TILE + i, null);
            if (cur == null) cur = "";
            boolean known = cur.isEmpty();
            sb.append("<label class=tile for=t").append(i).append(">Tile ").append(i + 1)
                    .append("</label><select name=").append(TILE).append(i)
                    .append(" id=t").append(i).append("><option value=\"\"")
                    .append(cur.isEmpty() ? " selected" : "").append(">Empty</option>");
            for (String[] a : apps) {
                boolean sel = a[0].equals(cur);
                known |= sel;
                sb.append("<option value=\"").append(esc(a[0])).append('"')
                        .append(sel ? " selected" : "").append('>').append(esc(a[1]))
                        .append("</option>");
            }
            // An app that has since been uninstalled: keep it selected so
            // saving something else doesn't silently clear this tile.
            if (!known) {
                sb.append("<option value=\"").append(esc(cur)).append("\" selected>")
                        .append(esc(cur)).append(" (not installed)</option>");
            }
            sb.append("</select>");
        }
        sb.append("</fieldset></section>");
    }

    /** What the simulator form asks for: one of its buttons, or every slider and switch. */
    static Map<String, String> simChanges(Map<String, String> form) {
        Map<String, String> out = new LinkedHashMap<>();
        String action = form.get("action");
        if ("cycle".equals(action)) {
            out.put("cycle", "1");
        } else if ("stop".equals(action)) {
            out.put("cycle", "0");
        } else if ("reset".equals(action)) {
            out.put("reset", "1");
        } else if ("apply".equals(action)) {
            for (String[] n : SimVehicle.NUMBERS) if (form.get(n[0]) != null) out.put(n[0], form.get(n[0]));
            // An unticked checkbox sends nothing: on this form that means off.
            for (String[] s : SimVehicle.SWITCHES) out.put(s[0], form.get(s[0]) == null ? "0" : "1");
        }
        return out;
    }

    /** Sliders and switches for the simulated vehicle, shown only while it is on. */
    static void simulator(Map<String, String> now, StringBuilder sb) {
        sb.append("<form method=post action=/sim><section><fieldset><legend>Simulated vehicle</legend>")
                .append("<p>The dash is showing made-up data. Switch it off in Diagnostics on the head unit.</p>");
        for (String[] n : SimVehicle.NUMBERS) {
            String v = now.get(n[0]);
            if (v == null) v = n[5];
            sb.append("<label class=tile for=s_").append(n[0]).append('>').append(esc(n[1]))
                    .append(": <output>").append(esc(v)).append("</output></label>")
                    .append("<input type=range name=").append(n[0]).append(" id=s_").append(n[0])
                    .append(" min=").append(n[2]).append(" max=").append(n[3]).append(" step=").append(n[4])
                    .append(" value=\"").append(esc(v)).append("\" oninput=\"")
                    .append("this.previousElementSibling.firstElementChild.value=this.value\">");
        }
        sb.append("<div class=seg>");
        for (String[] s : SimVehicle.SWITCHES) {
            sb.append("<input type=checkbox name=").append(s[0]).append(" id=s_").append(s[0]).append(" value=1")
                    .append("1".equals(now.get(s[0])) ? " checked" : "")
                    .append("><label for=s_").append(s[0]).append('>').append(esc(s[1])).append("</label>");
        }
        sb.append("</div></fieldset></section>")
                .append("<button name=action value=apply>Apply</button>")
                .append("<button name=action value=cycle>Play drive cycle</button>")
                .append("<button name=action value=stop>Stop drive cycle</button>")
                .append("<button name=action value=reset>Reset values</button></form>");
    }

    /** Its own form: a picture needs multipart, and Save shouldn't resend it. */
    static void wallpaper(String result, StringBuilder sb) {
        sb.append("<form method=post action=").append(WALLPAPER_PATH)
                .append(" enctype=\"multipart/form-data\" id=wallpaper><section><fieldset>")
                .append("<legend>Wallpaper</legend>");
        if ("ok".equals(result)) {
            sb.append("<p class=ok>Wallpaper set.</p>");
        } else if ("none".equals(result)) {
            sb.append("<p class=err>Choose a picture first.</p>");
        } else if ("big".equals(result)) {
            sb.append("<p class=err>That picture is over ").append(Upload.MAX_BYTES / (1024 * 1024))
                    .append(" MB. Try a smaller one.</p>");
        } else if ("bad".equals(result)) {
            sb.append("<p class=err>The head unit couldn't use that picture. Try a JPEG or PNG.</p>");
        }
        // Naming the types makes iPhones convert HEIC, which older units can't read, to JPEG.
        sb.append("<p>Fills the screen, cropped from the middle. Landscape pictures fit best.</p>")
                .append("<input type=file name=picture aria-label=Picture required ")
                .append("accept=\"image/jpeg,image/png,image/webp\">")
                .append("</fieldset></section><button>Set wallpaper</button></form>");
    }

    static String settingsPage(Store store, boolean saved, boolean simmed, String wall) {
        StringBuilder sb = new StringBuilder();
        if (saved) sb.append("<p class=ok>Saved. The dash updates right away.</p>");
        Map<String, String> sim = store.sim();
        // At the top while simulating: it is what the page was opened for.
        if (sim != null) {
            if (simmed) sb.append("<p class=ok>Simulator updated.</p>");
            simulator(sim, sb);
        }
        sb.append("<form method=post action=/><section>");
        // Dash widgets first: they are what people want to change most.
        sb.append("<fieldset><legend>Dash</legend><div class=seg>")
                .append("<input type=hidden name=dash_present value=1>");
        String dash = normaliseDash(store.get(DASH, DASH_DEFAULT));
        for (int i = 0; i < DASH_ALL.length; i++) {
            String id = "dash_" + DASH_ALL[i];
            sb.append("<input type=checkbox name=dash id=").append(id)
                    .append(" value=").append(DASH_ALL[i])
                    .append(dash.contains(DASH_ALL[i] + ",") ? " checked" : "")
                    .append("><label for=").append(id).append('>')
                    .append(esc(DASH_LABELS[i])).append("</label>");
        }
        sb.append("</div></fieldset>");
        for (Option o : OPTIONS) {
            String cur = store.get(o.key, o.def);
            sb.append("<fieldset><legend>").append(esc(o.title)).append("</legend><div class=seg>");
            for (int i = 0; i < o.values.length; i++) {
                String id = o.key + "_" + o.values[i];
                sb.append("<input type=radio name=").append(o.key).append(" id=").append(id)
                        .append(" value=\"").append(esc(o.values[i])).append('"')
                        .append(o.values[i].equals(cur) ? " checked" : "")
                        .append("><label for=").append(id).append('>')
                        .append(esc(o.labels[i])).append("</label>");
            }
            sb.append("</div></fieldset>");
        }
        sb.append("</section>");
        tiles(store, sb);
        sb.append("<button>Save</button></form>");
        if (store.wallpaperFile() != null) wallpaper(wall, sb);
        return page("CarDash settings", sb.toString());
    }
}
