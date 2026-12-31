package soaoffline;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Downloads, checks and unpacks the game data. Plain Java (no Android classes) so it can be tested on a PC.
 *
 * Folder layout under root (Android/data/PACKAGE/files):
 *   assetpack/...        game data, read directly by the game
 *   installed.json       which packs are installed
 *   downloads/ID.zip     download in progress (resumable)
 *   updates/             optional: latest.json and ID.zip copied by hand, used instead of downloading
 */
public final class DataUpdater {
    public interface Listener {
        void onProgress(String what, long done, long total);
        boolean isCancelled();
    }

    public static final class Pack {
        public String id, url, sha256, strip;
        public long size, unpackedSize;
        public boolean overlay;
    }

    public static final class Manifest {
        public int revision, appVersionCode, minAppVersionCode;
        public String appVersionName = "", appPage = "";
        public final List<Pack> packs = new ArrayList<Pack>();
    }

    private static final String DATA_DIR = "assetpack";
    private final File root;
    private final boolean httpsOnly;

    public DataUpdater(File root, boolean httpsOnly) {
        this.root = root;
        this.httpsOnly = httpsOnly;
    }

    // ---------------------------------------------------------------- manifest

    public static Manifest parse(String text) throws JSONException {
        JSONObject o = new JSONObject(text);
        if (o.getInt("schema") != 1) throw new JSONException("Unknown schema");
        Manifest m = new Manifest();
        m.revision = o.getInt("revision");
        m.minAppVersionCode = o.optInt("minAppVersionCode", 0);
        JSONObject app = o.optJSONObject("app");
        if (app != null) {
            m.appVersionCode = app.optInt("versionCode", 0);
            m.appVersionName = app.optString("versionName", "");
            m.appPage = app.optString("page", "");
        }
        JSONArray a = o.getJSONArray("packs");
        for (int i = 0; i < a.length(); i++) {
            JSONObject p = a.getJSONObject(i);
            Pack k = new Pack();
            k.id = p.getString("id");
            if (!k.id.matches("[A-Za-z0-9_-]+")) throw new JSONException("Bad pack id");
            k.url = p.getString("url");
            k.sha256 = p.getString("sha256").toLowerCase();
            k.size = p.getLong("size");
            k.unpackedSize = p.optLong("unpackedSize", k.size);
            k.strip = p.optString("strip", "");
            k.overlay = p.optBoolean("overlay", false);
            m.packs.add(k);
        }
        return m;
    }

    public Manifest fetchManifest(String url) throws IOException, JSONException {
        HttpURLConnection c = open(url, 0);
        c.setReadTimeout(8000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            return parse(readText(c.getInputStream()));
        } finally {
            c.disconnect();
        }
    }

    /** A latest.json copied by hand into updates/, or null. */
    public Manifest localManifest() {
        File f = new File(root, "updates/latest.json");
        if (!f.isFile()) return null;
        try {
            return parse(readText(new FileInputStream(f)));
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- state

    private File stateFile() { return new File(root, "installed.json"); }

    private JSONObject state() {
        try {
            return new JSONObject(readText(new FileInputStream(stateFile())));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void save(JSONObject s) throws IOException {
        File tmp = new File(root, "installed.json.tmp");
        FileOutputStream o = new FileOutputStream(tmp);
        try {
            o.write(s.toString().getBytes("UTF-8"));
            o.getFD().sync();
        } finally {
            o.close();
        }
        if (!tmp.renameTo(stateFile())) throw new IOException("Could not save installed.json");
    }

    /** True when a complete set of data is installed, so the game can start without internet. */
    public boolean isReady() { return state().optBoolean("ready", false); }

    /** The data revision that was installed last. */
    public int installedRevision() { return state().optInt("revision", 0); }

    /** Packs to install, in order. Overlays are applied again when a base pack before them is replaced. */
    public List<Pack> needed(Manifest m) {
        JSONObject s = state();
        List<Pack> out = new ArrayList<Pack>();
        boolean baseReplaced = false;
        for (Pack p : m.packs) {
            boolean same = p.sha256.equals(s.optString("pack:" + p.id));
            if (!same || (p.overlay && baseReplaced)) out.add(p);
            if (!same && !p.overlay) baseReplaced = true;
        }
        return out;
    }

    /** The hand-copied zip for a pack if it has the right size, or null. */
    public File localZip(Pack p) {
        File f = new File(root, "updates/" + p.id + ".zip");
        return f.isFile() && f.length() == p.size ? f : null;
    }

    public long bytesToDownload(List<Pack> packs) {
        long n = 0;
        for (Pack p : packs) {
            if (localZip(p) == null) n += Math.max(0, p.size - partFile(p).length());
        }
        return n;
    }

    // ---------------------------------------------------------------- install

    private File partFile(Pack p) { return new File(root, "downloads/" + p.id + ".zip"); }

    /** Downloads and checks everything first; the installed data is only touched after that. */
    public void install(List<Pack> packs, int revision, Listener l) throws IOException, JSONException {
        List<File> zips = new ArrayList<File>();
        long unpack = 0;
        for (Pack p : packs) unpack += p.unpackedSize;
        long need = bytesToDownload(packs) + (isReady() ? 0 : unpack) + (50L << 20);
        if (root.getUsableSpace() < need) {
            throw new IOException("Not enough free space. About " + (need >> 20) + " MB is needed.");
        }
        int i = 0;
        for (Pack p : packs) {
            i++;
            String n = " (" + i + " of " + packs.size() + ")";
            File z = localZip(p);
            if (z == null) z = download(p, n, l);
            if (!sha256(z, "Checking" + n, l).equals(p.sha256)) {
                z.delete();
                throw new IOException("A download was damaged and has been removed. Please try again.");
            }
            zips.add(z);
        }
        JSONObject s = state();
        s.put("ready", false);
        for (Pack p : packs) s.remove("pack:" + p.id);
        save(s);
        for (i = 0; i < packs.size(); i++) {
            Pack p = packs.get(i);
            unzip(p, zips.get(i), "Installing (" + (i + 1) + " of " + packs.size() + ")", l);
            s.put("pack:" + p.id, p.sha256);
            save(s);
            zips.get(i).delete();
        }
        s.put("ready", true);
        s.put("revision", revision);
        save(s);
    }

    private File download(Pack p, String n, Listener l) throws IOException {
        File f = partFile(p);
        f.getParentFile().mkdirs();
        if (f.length() > p.size) f.delete();
        int failures = 0;
        while (f.length() < p.size) {
            long before = f.length();
            try {
                downloadOnce(p, f, n, l);
            } catch (IOException e) {
                if (l.isCancelled()) throw e;
                failures = f.length() > before ? 1 : failures + 1;
                if (failures >= 4) throw e;
                try { Thread.sleep(1500L * failures); } catch (InterruptedException x) { throw e; }
            }
        }
        return f;
    }

    private void downloadOnce(Pack p, File f, String n, Listener l) throws IOException {
        long have = f.length();
        HttpURLConnection c = open(p.url, have);
        try {
            int code = c.getResponseCode();
            if (code == 416) { f.delete(); throw new IOException("Restarting the download"); }
            if (code != 200 && code != 206) throw new IOException("Download failed (HTTP " + code + ")");
            boolean append = code == 206;
            long done = append ? have : 0;
            InputStream in = c.getInputStream();
            FileOutputStream o = new FileOutputStream(f, append);
            try {
                byte[] b = new byte[1 << 16];
                int r;
                while ((r = in.read(b)) > 0) {
                    if (l.isCancelled()) throw new IOException("Cancelled");
                    if (done + r > p.size) { o.close(); f.delete(); throw new IOException("The download has the wrong size"); }
                    o.write(b, 0, r);
                    done += r;
                    l.onProgress("Downloading" + n, done, p.size);
                }
            } finally {
                o.close();
                in.close();
            }
            if (done < p.size) throw new IOException("The connection was interrupted");
        } finally {
            c.disconnect();
        }
    }

    private void unzip(Pack p, File zip, String what, Listener l) throws IOException {
        String base = new File(root, DATA_DIR).getCanonicalPath() + File.separator;
        ZipInputStream z = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip), 1 << 16));
        try {
            byte[] b = new byte[1 << 16];
            long done = 0;
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                String name = e.getName();
                if (e.isDirectory() || !name.startsWith(p.strip)) continue;
                name = name.substring(p.strip.length());
                if (!name.startsWith(DATA_DIR + "/")) continue;   // anything else in the zip is ignored
                File f = new File(root, name);
                if (!f.getCanonicalPath().startsWith(base)) throw new IOException("Bad path in " + p.id);
                File d = f.getParentFile();
                if (!d.isDirectory() && !d.mkdirs()) throw new IOException("Could not create " + d);
                if (f.exists() && !f.canWrite()) f.delete();   // copied in by hand, so it belongs to someone else
                FileOutputStream o = new FileOutputStream(f);
                try {
                    int r;
                    while ((r = z.read(b)) > 0) {
                        if (l.isCancelled()) throw new IOException("Cancelled");
                        o.write(b, 0, r);
                        done += r;
                    }
                } finally {
                    o.close();
                }
                l.onProgress(what, Math.min(done, p.unpackedSize), p.unpackedSize);
            }
        } finally {
            z.close();
        }
    }

    // ---------------------------------------------------------------- helpers

    private HttpURLConnection open(String url, long from) throws IOException {
        if (httpsOnly && !url.startsWith("https://")) throw new IOException("Only https downloads are allowed");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        c.setRequestProperty("Accept-Encoding", "identity");
        if (from > 0) c.setRequestProperty("Range", "bytes=" + from + "-");
        return c;
    }

    private static String readText(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int r;
            while ((r = in.read(b)) > 0) {
                o.write(b, 0, r);
                if (o.size() > (1 << 20)) throw new IOException("File too large");
            }
            return o.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    private static String sha256(File f, String what, Listener l) throws IOException {
        MessageDigest d;
        try {
            d = MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e.toString());
        }
        InputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[1 << 18];
            long done = 0;
            int r;
            while ((r = in.read(b)) > 0) {
                if (l.isCancelled()) throw new IOException("Cancelled");
                d.update(b, 0, r);
                done += r;
                l.onProgress(what, done, f.length());
            }
        } finally {
            in.close();
        }
        StringBuilder s = new StringBuilder();
        for (byte x : d.digest()) s.append(String.format("%02x", x & 0xff));
        return s.toString();
    }
}
