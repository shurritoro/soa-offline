import com.sun.net.httpserver.*;
import java.io.*; import java.net.InetSocketAddress; import java.nio.file.*; import java.security.*; import java.util.*; import java.util.zip.*;
import soaoffline.DataUpdater;

/** Runs the updater on a PC against a local server that cuts connections. */
public class UpdaterTest {
    static Map<String, byte[]> files = new HashMap<>(); static int cuts, hits;
    static void check(boolean ok, String what) { System.out.println((ok ? "ok    " : "FAIL  ") + what); if (!ok) System.exitValue = 1; }
    static class System { static int exitValue; static PrintStream out = java.lang.System.out; }
    static byte[] zip(String... kv) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); ZipOutputStream z = new ZipOutputStream(o);
        for (int i = 0; i < kv.length; i += 2) { z.putNextEntry(new ZipEntry(kv[i])); z.write(kv[i + 1].getBytes()); z.closeEntry(); }
        z.close(); return o.toByteArray();
    }
    static String sha(byte[] b) throws Exception { StringBuilder s = new StringBuilder(); for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format("%02x", x & 255)); return s.toString(); }
    static String pack(String id, boolean overlay, String strip) throws Exception {
        byte[] b = files.get("/" + id);
        return "{\"id\":\"" + id + "\",\"url\":\"" + base + "/" + id + "\",\"size\":" + b.length + ",\"sha256\":\"" + sha(b) + "\",\"strip\":\"" + strip + "\",\"overlay\":" + overlay + "}";
    }
    static String base; static String read(File r, String p) throws Exception { return new String(Files.readAllBytes(new File(r, p).toPath())); }
    public static void main(String[] a) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); base = "http://127.0.0.1:" + s.getAddress().getPort();
        s.createContext("/", x -> { hits++;
            byte[] b = files.get(x.getRequestURI().getPath()); if (b == null) { x.sendResponseHeaders(404, -1); x.close(); return; }
            int from = 0; String r = x.getRequestHeaders().getFirst("Range"); if (r != null) from = Integer.parseInt(r.substring(6, r.length() - 1));
            x.sendResponseHeaders(r == null ? 200 : 206, b.length - from);
            int n = b.length - from; if (cuts > 0 && n > 300000) { cuts--; n = 300000; }
            try { x.getResponseBody().write(b, from, n); x.getResponseBody().flush(); } catch (IOException e) { } x.close(); });
        s.start();
        char[] c = new char[900000]; Random rnd = new Random(1); for (int i = 0; i < c.length; i++) c[i] = (char) (32 + rnd.nextInt(90)); String big = new String(c);
        files.put("/base", zip("assets/assetpack/Scenario/A.msgp", "jp", "assets/assetpack/big.bin", big, "AndroidManifest.xml", "no"));
        files.put("/sound", zip("assets/assetpack/Sound/x.aac", "snd")); files.put("/en", zip("assetpack/Scenario/A.msgp", "en1"));
        File root = Files.createTempDirectory("upd").toFile();
        DataUpdater u = new DataUpdater(root, false); DataUpdater.Listener l = new DataUpdater.Listener() { public void onProgress(String w, long d, long t) { } public boolean isCancelled() { return false; } };
        java.util.function.Function<String, String> man = p -> "{\"schema\":1,\"revision\":1,\"packs\":[" + p + "]}";
        String b1 = pack("base", false, "assets/"), s1 = pack("sound", false, "assets/"), e1 = pack("en", true, "");
        files.put("/latest", man.apply(b1 + "," + s1 + "," + e1).getBytes());
        check(!u.isReady(), "not ready before install");
        cuts = 2; DataUpdater.Manifest m = u.fetchManifest(base + "/latest"); u.install(u.needed(m), 7, l);
        check(cuts == 0 && read(root, "assetpack/big.bin").equals(big), "resumes after cut connections");
        check(read(root, "assetpack/Scenario/A.msgp").equals("en1"), "English goes over the original"); check(!new File(root, "AndroidManifest.xml").exists(), "other zip entries ignored");
        check(u.isReady() && u.needed(m).isEmpty() && u.installedRevision() == 7, "ready, nothing left to do");
        files.put("/en", zip("assetpack/Scenario/A.msgp", "en2")); m = DataUpdater.parse(man.apply(b1 + "," + s1 + "," + pack("en", true, "")));
        check(u.needed(m).size() == 1, "text fix downloads only the small pack"); hits = 0; u.install(u.needed(m), 7, l);
        check(hits == 1 && read(root, "assetpack/Scenario/A.msgp").equals("en2"), "text fix applied");
        files.put("/sound", zip("assets/assetpack/Sound/x.aac", "snd2")); m = DataUpdater.parse(man.apply(b1 + "," + pack("sound", false, "assets/") + "," + pack("en", true, "")));
        check(u.needed(m).size() == 2, "English is reapplied after a data pack changes"); u.install(u.needed(m), 7, l);
        byte[] good = files.get("/sound"); String sp = pack("en", true, ""); byte[] bad = files.get("/en").clone(); String wrong = sp.replaceAll("sha256\":\"....", "sha256\":\"0000");
        try { u.install(DataUpdater.parse(man.apply(wrong)).packs, 7, l); check(false, "damaged file refused"); } catch (IOException e) { check(u.isReady() && read(root, "assetpack/Scenario/A.msgp").equals("en2"), "damaged file refused, old data kept"); }
        files.put("/evil", zip("assetpack/../../evil.txt", "x")); try { u.install(DataUpdater.parse(man.apply(pack("evil", false, ""))).packs, 7, l); check(false, "path escape"); } catch (IOException e) { check(!new File(root.getParentFile(), "evil.txt").exists(), "path escape refused"); }
        check(!u.isReady(), "not ready after a failed unpack"); 
        File r2 = Files.createTempDirectory("upd").toFile(); new File(r2, "updates").mkdirs(); for (String n : new String[]{"base", "sound", "en"}) Files.write(new File(r2, "updates/" + n + ".zip").toPath(), files.get("/" + n));
        Files.write(new File(r2, "updates/latest.json").toPath(), man.apply(b1 + "," + pack("sound", false, "assets/") + "," + pack("en", true, "")).getBytes()); DataUpdater v = new DataUpdater(r2, true); hits = 0; m = v.localManifest(); v.install(v.needed(m), 7, l);
        check(v.isReady() && hits == 0, "hand-copied files work without internet");
        try { v.fetchManifest(base + "/latest"); check(false, "https only"); } catch (IOException e) { check(true, "plain http refused"); }
        s.stop(0); java.lang.System.exit(System.exitValue);
    }
}
