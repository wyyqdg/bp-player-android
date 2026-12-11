package com.yamada.embypocket;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Executable contracts for unchanged production classes, never an emulated backup implementation. */
public final class BackupHostContract {
    private static final String SECRET = "synthetic-roundtrip-42-\u6d4b\u8bd5";
    private static final String[] FORMATS = {"Hills", "CapyPlayer", "Yamby"};
    private static final String[] PREFS = {"player_prefs", "mpv_prefs", "resume_hidden"};
    private static final JSONArray RESULTS = new JSONArray();
    private static final JSONArray OBSERVATIONS = new JSONArray();
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static Path output;
    private static int failed;
    private interface Action { void run() throws Exception; }

    @SuppressWarnings("removal")
    public static void main(String[] args) throws Exception {
        output = Paths.get(args[0]);
        // A fail-fast second boundary: even accidental new URL/socket code is offline.
        System.setSecurityManager(new SecurityManager() {
            public void checkPermission(java.security.Permission permission) {}
            public void checkConnect(String host, int port) { throw new SecurityException("Host contract forbids network"); }
            public void checkListen(int port) { throw new SecurityException("Host contract forbids listeners"); }
            public void checkAccept(String host, int port) { throw new SecurityException("Host contract forbids inbound connections"); }
        });
        test("host.json-api-semantics", BackupHostContract::jsonBridge);
        test("local.server-and-line-json", BackupHostContract::serverJson);
        test("local.plain-full-state-persistence", () -> local(false));
        test("local.encrypted-full-state-persistence", () -> local(true));
        test("crypto.random-salt-and-nonce", BackupHostContract::randomEnvelope);
        test("crypto.wrong-secret-no-mutation", BackupHostContract::wrongSecret);
        test("crypto.corrupt-ciphertext-no-mutation", () -> corrupted("data"));
        test("crypto.corrupt-salt-no-mutation", () -> corrupted("salt"));
        test("crypto.corrupt-nonce-no-mutation", () -> corrupted("nonce"));
        test("crypto.truncated-and-invalid-base64", BackupHostContract::badBase64);
        test("crypto.detect-4096-byte-head", BackupHostContract::detectHead);
        test("crypto.error-message-survives-import", BackupHostContract::errorMessage);
        test("crypto.version-header-tamper-rejected", () -> headerTamper("version", 999));
        test("crypto.kdf-header-tamper-rejected", () -> headerTamper("kdf", "unsupported-kdf"));
        test("local.future-version-no-mutation", BackupHostContract::futureVersion);
        test("container.gzip-plain", () -> container("gzip", false));
        test("container.zip-plain", () -> container("zip", false));
        test("container.gzip-encrypted", () -> container("gzip", true));
        test("container.zip-encrypted", () -> container("zip", true));
        test("container.invalid-input-no-mutation", BackupHostContract::invalidContainers);
        for (String format : FORMATS) {
            test(format + ".endpoint-user-roundtrip-and-reimport", () -> foreignRoundtrip(format));
            test(format + ".split-url-path-observation", () -> splitObservation(format));
            test(format + ".active-route-effective-root", () -> activeRoute(format));
            test(format + ".alternate-route-root-set", () -> routeSet(format));
        }
        test("Hills.hash-collision-keeps-both-accounts", BackupHostContract::hillsCollision);
        test("CapyPlayer.legacy-plaintext-records", BackupHostContract::capyPlain);
        test("CapyPlayer.joined-nonce-envelope", BackupHostContract::capyJoined);
        test("CapyPlayer.authenticated-corruption", BackupHostContract::capyCorrupt);
        for (String from : FORMATS) for (String to : FORMATS) {
            test("interop." + from + "-via-BP-to-" + to, () -> pair(from, to));
        }
        JSONObject report = new JSONObject().put("passed", RESULTS.length() - failed).put("failed", failed)
                .put("cases", RESULTS).put("observations", OBSERVATIONS)
                .put("scope", "Current production serializers, codecs, dispatcher and Store on host adapters; synthetic data only")
                .put("not_exercised", "Android SAF/UI, SharedPreferences durability, Android AtomicFile crash recovery, real login, third-party apps")
                .put("network", "No-network EmbyApi stub plus JVM SecurityManager denying connect/listen/accept");
        Files.write(output.resolve("results.json"), report.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("TOTAL " + RESULTS.length() + "; PASS " + (RESULTS.length() - failed) + "; FAIL " + failed);
        if (failed != 0) System.exit(1);
    }

    private static void test(String name, Action action) throws Exception {
        long start = System.nanoTime();
        JSONObject row = new JSONObject().put("name", name);
        try {
            action.run();
            row.put("status", "PASS");
            System.out.println("PASS " + name);
        } catch (Throwable error) {
            failed++;
            String detail = error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage());
            row.put("status", "FAIL").put("detail", detail);
            System.out.println("FAIL " + name + " :: " + detail);
        } finally { BackupManager.pendingPassword = null; }
        row.put("elapsed_ms", (System.nanoTime() - start) / 1000000);
        RESULTS.put(row);
    }

    private static Context fresh() throws Exception {
        Path files = output.resolve("synthetic-stores").resolve("store-" + SEQUENCE.incrementAndGet());
        Files.createDirectories(files);
        JSONObject asset = new JSONObject().put("app_locale", "zh").put("danmaku_apis", "[]")
                .put("webdav_url", "").put("webdav_username", "").put("webdav_password", "")
                .put("webdav_path", "/Synthetic/").put("webdav_enabled", false)
                .put("webdav_auto_sync_enabled", false).put("webdav_auto_sync_interval", 5)
                .put("webdav_local_data_timestamp", 0).put("player_settings", "{}")
                .put("home_pages_v3", "[]").put("synthetic_fixture", true);
        Context context = new Context(files.toFile(), asset.toString());
        PocketApp.install(new Store(context));
        return context;
    }

    private static Server account(String id, String origin, String path) {
        Server server = new Server();
        server.id = id;
        server.name = "Synthetic " + id + " \u7535\u89c6";
        server.url = origin;
        server.path = path;
        server.username = "user+" + id + "_\u6d4b\u8bd5";
        server.password = "fixture-secret-" + id;
        server.passwordStored = true;
        server.userId = "uid-" + id;
        server.token = "fixture-token-" + id;
        server.serverId = "sid-" + id;
        server.tokenAt = 1234567890123L;
        server.notes = "Synthetic note \"quoted\"\nline two";
        server.deviceId = "host-device-" + id;
        server.userAgent = "Synthetic-Agent/1";
        server.vault = true;
        server.insecure = true;
        server.isAdmin = true;
        server.proxyToPlayer = false;
        server.autoFailover = true;
        server.lastVisitedAt = 1234567890000L;
        server.lastPlayedAt = 1234567890500L;
        server.movieCount = 7;
        server.seriesCount = 9;
        return server;
    }

    private static Server.Line line(String id, String url, String path, boolean reverseProxy) {
        Server.Line line = new Server.Line();
        line.id = id; line.name = "Synthetic " + id; line.url = url; line.path = path;
        line.reverseProxy = reverseProxy; line.latencyMs = 41;
        return line;
    }

    private static List<Server> corpus() {
        return Arrays.asList(
                account("a-http", "http://one.backup.invalid:8096", "emby"),
                account("b-https", "https://two.backup.invalid:8443", "/media%20folder/%E4%B8%AD/"),
                account("c-default", "https://three.backup.invalid", ""),
                account("d-ipv6", "http://[2001:db8::7]:8096", "proxy/library"),
                account("e-proxy", "https://five.backup.invalid", "https://upstream.backup.invalid:8920/emby"),
                account("f-http80", "http://six.backup.invalid", "\u5a92\u4f53"));
    }

    private static void seed(List<Server> accounts) { for (Server server : accounts) PocketApp.store().putServer(server); }
    private static byte[] localBytes(Context context, String secret) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BackupManager.write(context, out, secret);
        return out.toByteArray();
    }
    private static String text(byte[] bytes) { return new String(bytes, StandardCharsets.UTF_8); }
    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
    private static JSONObject envelope(String plain) throws Exception { return new JSONObject(BackupCrypto.seal(plain, SECRET)); }
    private static void yes(boolean predicate, String detail) { if (!predicate) throw new AssertionError(detail); }
    private static void same(Object expected, Object actual, String label) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(label + " expected=" + expected + " actual=" + actual);
    }
    private static Throwable failure(Action action, String detail) throws Exception {
        try { action.run(); } catch (Exception expected) { return expected; }
        throw new AssertionError(detail);
    }
    private static Object canonical(Object value) throws Exception {
        if (value instanceof JSONObject) {
            Map<String, Object> map = new java.util.TreeMap<>();
            JSONObject obj = (JSONObject) value;
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) { String key = keys.next(); map.put(key, canonical(obj.opt(key))); }
            return map;
        }
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value; List<Object> list = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) list.add(canonical(array.opt(i)));
            return list;
        }
        if (value instanceof Number) return new java.math.BigDecimal(value.toString()).stripTrailingZeros();
        return value == JSONObject.NULL ? null : value;
    }
    private static void jsonSame(JSONObject expected, JSONObject actual, String label) throws Exception {
        yes(canonical(expected).equals(canonical(actual)), label + " structured JSON changed");
    }
    private static void jsonBridge() throws Exception {
        JSONObject object = new JSONObject("{\"null\":null,\"bool\":\"true\",\"int\":\"8096\",\"a\":[{\"v\":\"quote\\\"\\n\u4e2d\"}],\"n\":1234567890123}");
        same("null", object.optString("null", "fallback"), "Android NULL string coercion");
        same("fallback", object.optString("missing", "fallback"), "missing fallback");
        yes(object.optBoolean("bool"), "boolean string coercion");
        same(8096, object.optInt("int"), "number string coercion");
        same(1234567890123L, object.optLong("n"), "long precision");
        jsonSame(object, new JSONObject(object.toString()), "JSON escapes and nesting");
        failure(() -> new JSONObject("{broken"), "malformed JSON accepted");
    }
    private static void serverJson() throws Exception {
        Server source = account("all-fields", "https://one.backup.invalid", "main");
        source.password = ""; source.passwordStored = true;
        source.lines.add(line("alternate", "https://alt.backup.invalid", "own-path", true));
        source.activeLineId = "alternate";
        Server restored = Server.fromJson(new JSONObject(source.toJson().toString()));
        jsonSame(source.toJson(), restored.toJson(), "all Server and Line fields");
        same(source.root(), restored.root(), "active route root");
    }
    private static void local(boolean encrypted) throws Exception {
        Context source = fresh();
        List<Server> accounts = corpus();
        accounts.get(0).lines.add(line("selected", "https://selected.backup.invalid", "selected-path", true));
        accounts.get(0).activeLineId = "selected";
        accounts.get(1).password = "";
        seed(accounts);
        JSONObject settings = new JSONObject().put("fixture_setting", "\u4e2d\nvalue").put("fixture_number", 17);
        PocketApp.store().mergeSettings(settings);
        for (String name : PREFS) source.getSharedPreferences(name, 0).edit()
                .putBoolean("b", true).putInt("i", 7).putLong("l", 9876543210123L)
                .putFloat("f", 1.25f).putString("s", "\"escaped\"\n\u4e2d")
                .putStringSet("set", new HashSet<>(Arrays.asList("alpha", "\u4e2d"))).apply();
        byte[] payload = localBytes(source, encrypted ? SECRET : null);
        if (encrypted) {
            yes(BackupManager.needsPassword(text(payload)), "encrypted marker not detected");
            yes(!text(payload).contains("fixture-token-"), "token leaked into encrypted envelope");
        } else yes(!BackupManager.needsPassword(text(payload)), "plain backup asks for secret");
        Context destination = fresh();
        destination.getSharedPreferences("player_prefs", 0).edit().putInt("unrelated", 9).apply();
        BackupManager.pendingPassword = encrypted ? SECRET : null;
        BackupManager.importAnyBytes(destination, payload, "synthetic.bpbackup");
        same(accounts.size(), PocketApp.store().servers().size(), "local count");
        for (Server expected : accounts) jsonSame(expected.toJson(), PocketApp.store().server(expected.id).toJson(), "local " + expected.id);
        for (String name : PREFS) {
            Map<String, ?> got = destination.getSharedPreferences(name, 0).getAll();
            for (Map.Entry<String, ?> item : source.getSharedPreferences(name, 0).getAll().entrySet()) {
                same(item.getValue(), got.get(item.getKey()), name + " typed " + item.getKey());
                same(item.getValue().getClass(), got.get(item.getKey()).getClass(), name + " type " + item.getKey());
            }
        }
        same(9, destination.getSharedPreferences("player_prefs", 0).getAll().get("unrelated"), "preference merge");
        same("\u4e2d\nvalue", PocketApp.store().setting("fixture_setting", ""), "settings merge");
        Store reloaded = new Store(destination);
        for (Server expected : accounts) jsonSame(expected.toJson(), reloaded.server(expected.id).toJson(), "disk reload " + expected.id);
        BackupManager.importAnyBytes(destination, payload, "synthetic.bpbackup");
        same(accounts.size(), PocketApp.store().servers().size(), "repeat local import duplicates");
    }
    private static void randomEnvelope() throws Exception {
        JSONObject a = envelope("{\"format\":\"bp-player-backup\"}"), b = envelope("{\"format\":\"bp-player-backup\"}");
        same(16, BackupCrypto.B64.decode(a.optString("salt")).length, "salt bytes");
        same(12, BackupCrypto.B64.decode(a.optString("nonce")).length, "nonce bytes");
        same(210000, a.optInt("iter"), "PBKDF2 rounds");
        yes(!a.optString("salt").equals(b.optString("salt")), "salt reused");
        yes(!a.optString("nonce").equals(b.optString("nonce")), "nonce reused");
        same("{\"format\":\"bp-player-backup\"}", BackupCrypto.open(a, SECRET), "decrypted plaintext");
    }
    private static void assertImportErrorNoMutation(JSONObject env, String secret) throws Exception {
        Context context = fresh(); seed(Arrays.asList(account("sentinel", "https://sentinel.backup.invalid", "")));
        String before = PocketApp.store().dump(); BackupManager.pendingPassword = secret;
        failure(() -> BackupManager.importAnyBytes(context, bytes(env.toString()), "synthetic.bpbackup"), "invalid encrypted import accepted");
        same(before, PocketApp.store().dump(), "failed encrypted import mutated store");
    }
    private static void wrongSecret() throws Exception {
        JSONObject env = envelope("{\"format\":\"bp-player-backup\",\"version\":1}");
        Throwable error = failure(() -> BackupCrypto.open(env, "fixture-wrong-secret"), "wrong secret accepted by codec");
        yes(error.getMessage().contains("\u5bc6\u7801"), "codec lost secret error");
        assertImportErrorNoMutation(env, "fixture-wrong-secret");
        assertImportErrorNoMutation(env, null);
    }
    private static void corrupted(String field) throws Exception {
        JSONObject env = envelope("{\"format\":\"bp-player-backup\",\"version\":1}");
        byte[] value = BackupCrypto.B64.decode(env.optString(field)); value[value.length - 1] ^= 1;
        env.put(field, BackupCrypto.B64.encode(value));
        failure(() -> BackupCrypto.open(env, SECRET), "changed " + field + " accepted by codec");
        assertImportErrorNoMutation(env, SECRET);
    }
    private static void badBase64() throws Exception {
        JSONObject env = envelope("{}"); env.put("salt", "%%%not-base64%%%");
        final JSONObject invalidBase64 = env;
        failure(() -> BackupCrypto.open(invalidBase64, SECRET), "invalid base64 accepted");
        env = envelope("{}"); env.remove("nonce"); final JSONObject missing = env;
        failure(() -> BackupCrypto.open(missing, SECRET), "missing nonce accepted");
    }
    private static void detectHead() throws Exception {
        JSONObject env = envelope("{\"padding\":\"" + new String(new char[5000]).replace('\0', 'a') + "\"}");
        yes(BackupManager.needsPassword(env.toString().substring(0, 4096)), "truncated encrypted head not detected");
    }
    private static void errorMessage() throws Exception {
        Context context = fresh(); JSONObject env = envelope("{\"format\":\"bp-player-backup\",\"version\":1}");
        BackupManager.pendingPassword = "fixture-wrong-secret";
        Throwable error = failure(() -> BackupManager.importAnyBytes(context, bytes(env.toString()), "fixture"), "wrong secret accepted");
        yes(error.getMessage().contains("\u5bc6\u7801"), "dispatcher replaced wrong-secret diagnostic with format error");
    }
    private static void headerTamper(String field, Object value) throws Exception {
        JSONObject env = envelope("{\"format\":\"bp-player-backup\",\"version\":1}"); env.put(field, value);
        failure(() -> BackupCrypto.open(env, SECRET), "modified " + field + " header accepted with original ciphertext");
    }
    private static void futureVersion() throws Exception {
        Context context = fresh(); seed(corpus()); JSONObject document = BackupManager.build(context).put("version", 999);
        Context destination = fresh(); seed(Arrays.asList(account("sentinel", "https://sentinel.backup.invalid", "")));
        String before = PocketApp.store().dump();
        failure(() -> BackupManager.importAnyBytes(destination, bytes(document.toString()), "future.bpbackup"), "future native backup imported through foreign fallback");
        same(before, PocketApp.store().dump(), "future-version failure mutated store");
    }
    private static byte[] wrap(byte[] payload, String container) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if ("gzip".equals(container)) { try (GZIPOutputStream zip = new GZIPOutputStream(out)) { zip.write(payload); } }
        else try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("folder/")); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("ignored.txt")); zip.write(bytes("synthetic")); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("folder/backup.json")); zip.write(payload); zip.closeEntry();
        }
        return out.toByteArray();
    }
    private static void container(String type, boolean encrypted) throws Exception {
        Context source = fresh(); List<Server> accounts = corpus(); seed(accounts);
        byte[] payload = wrap(localBytes(source, encrypted ? SECRET : null), type);
        Context destination = fresh(); BackupManager.pendingPassword = encrypted ? SECRET : null;
        BackupManager.importAnyBytes(destination, payload, "synthetic." + type);
        for (Server expected : accounts) jsonSame(expected.toJson(), PocketApp.store().server(expected.id).toJson(), type + " full state");
    }
    private static void invalidContainers() throws Exception {
        Context context = fresh(); seed(Arrays.asList(account("sentinel", "https://sentinel.backup.invalid", "")));
        String before = PocketApp.store().dump();
        for (byte[] payload : new byte[][] {new byte[0], bytes("not-json"), bytes("{broken"), new byte[]{0x1f, (byte) 0x8b, 0}}) {
            failure(() -> BackupManager.importAnyBytes(context, payload, "invalid"), "invalid container accepted");
            same(before, PocketApp.store().dump(), "invalid container mutated store");
        }
    }
    private static String export(String format, Context context) throws Exception {
        if ("Hills".equals(format)) return HillsBackup.write(context);
        if ("CapyPlayer".equals(format)) return CapyBackup.write(context);
        return YambyBackup.write(context);
    }
    private static JSONArray decode(String format, String payload) throws Exception {
        JSONObject env = new JSONObject(payload);
        if ("Hills".equals(format)) { yes(HillsBackup.matches(env), "Hills envelope marker"); return HillsBackup.servers(env); }
        if ("CapyPlayer".equals(format)) { yes(CapyBackup.matches(env), "Capy envelope marker"); return CapyBackup.servers(env); }
        yes(YambyBackup.matches(env), "Yamby envelope marker"); return YambyBackup.servers(env);
    }
    private static Server byUser(String user) {
        for (Server value : PocketApp.store().servers()) if (user.equals(value.username)) return value;
        throw new AssertionError("synthetic account missing: " + user);
    }
    private static Context importPayload(String payload) throws Exception {
        Context destination = fresh(); BackupManager.importAnyBytes(destination, bytes(payload), "synthetic.json"); return destination;
    }
    private static void effectiveAccounts(List<Server> expected) throws Exception {
        same(expected.size(), PocketApp.store().servers().size(), "account count");
        for (Server source : expected) {
            Server got = byUser(source.username);
            same(source.root(), got.root(), source.id + " effective URL/path");
            same(source.name, got.name, source.id + " display name");
            same(source.userId, got.userId, source.id + " userId");
        }
    }
    private static void foreignRoundtrip(String format) throws Exception {
        Context source = fresh(); List<Server> accounts = corpus(); seed(accounts);
        String payload = export(format, source);
        same(accounts.size(), decode(format, payload).length(), format + " exported rows");
        Context destination = importPayload(payload); effectiveAccounts(accounts);
        for (Server expected : accounts) {
            Server got = byUser(expected.username);
            if (!"Yamby".equals(format)) same(expected.password, got.password, format + " stored secret");
            if (!"CapyPlayer".equals(format)) {
                same(expected.token, got.token, format + " token");
                same(expected.serverId, got.serverId, format + " serverId");
            }
            if ("CapyPlayer".equals(format)) { same(expected.notes, got.notes, "Capy note"); same(expected.vault, got.vault, "Capy hidden"); }
        }
        BackupManager.importAnyBytes(destination, bytes(payload), "synthetic.json"); effectiveAccounts(accounts);
    }
    private static void splitObservation(String format) throws Exception {
        Context source = fresh(); Server original = account("split", "https://split.backup.invalid", "proxy/subpath"); seed(Arrays.asList(original));
        importPayload(export(format, source)); Server got = byUser(original.username);
        same(original.root(), got.root(), format + " split effective root");
        OBSERVATIONS.put(new JSONObject().put("case", format + ".url-path-representation")
                .put("effective_root_preserved", true).put("raw_url_preserved", original.url.equals(got.url))
                .put("raw_path_preserved", original.path.equals(got.path))
                .put("expected_url", original.url).put("expected_path", original.path).put("actual_url", got.url).put("actual_path", got.path));
    }
    private static Server withRoutes() {
        Server server = account("routes", "https://primary.backup.invalid", "primary-path");
        server.lines.add(line("active", "https://active.backup.invalid:8443", "line-path", true));
        server.lines.add(line("inherit", "http://inherit.backup.invalid:8096", "", false));
        server.lines.add(line("complete", "https://complete.backup.invalid/full/root", "", true));
        server.activeLineId = "active";
        return server;
    }
    private static void activeRoute(String format) throws Exception {
        Context source = fresh(); Server original = withRoutes(); seed(Arrays.asList(original));
        importPayload(export(format, source));
        same(original.root(), byUser(original.username).root(), format + " selected route root");
    }
    private static java.util.Set<String> allRoots(Server server) throws Exception {
        java.util.Set<String> roots = new java.util.TreeSet<>(); Server copy = Server.fromJson(server.toJson());
        copy.activeLineId = ""; roots.add(copy.root());
        for (Server.Line line : copy.lines) { copy.activeLineId = line.id; roots.add(copy.root()); }
        return roots;
    }
    private static void routeSet(String format) throws Exception {
        Context source = fresh(); Server original = withRoutes(); seed(Arrays.asList(original));
        importPayload(export(format, source));
        Server restored = byUser(original.username);
        if ("Yamby".equals(format)) {
            // The supported Yamby row has BaseUrl only; do not imply route-set support.
            same(original.root(), restored.root(), "Yamby selected BaseUrl remains effective");
            same(0, restored.lines.size(), "Yamby adapter does not claim alternate-route support");
            OBSERVATIONS.put(new JSONObject().put("case", "Yamby.alternate-route-root-set")
                    .put("supported", false).put("selected_root_preserved", true)
                    .put("alternate_roots_exported", false)
                    .put("reason", "Yamby rows expose BaseUrl only; no route field is mapped by the importer"));
            return;
        }
        same(allRoots(original), allRoots(restored), format + " primary and alternate roots");
    }
    private static void hillsCollision() throws Exception {
        Context source = fresh();
        seed(Arrays.asList(account("Aa", "https://one.backup.invalid", "a"), account("BB", "https://two.backup.invalid", "b")));
        yes("Aa".hashCode() == "BB".hashCode(), "fixture hash collision");
        importPayload(HillsBackup.write(source));
        same(2, PocketApp.store().servers().size(), "Hills distinct original IDs survive export/import");
    }
    private static void capyPlain() throws Exception {
        JSONObject row = new JSONObject().put("id", "legacy-capy").put("host", "legacy.backup.invalid").put("port", 8096)
                .put("https", 0).put("path", "/nested%20path").put("username", "legacy-user").put("user_id", "legacy-uid")
                .put("access_token", "fixture-legacy-token").put("backup_routes", "[{\"host\":\"legacy-alt.backup.invalid\",\"port\":8443,\"https\":true,\"path\":\"/alt\"}]");
        JSONObject plain = new JSONObject().put("tables", new JSONObject().put("media_server_resources", new JSONArray().put(row)));
        importPayload(plain.toString()); Server got = byUser("legacy-user");
        same("http://legacy.backup.invalid:8096/nested%20path", got.root(), "legacy split address");
        same("https://legacy-alt.backup.invalid:8443/alt", got.lines.get(0).url, "legacy stringified routes");
    }
    private static void capyJoined() throws Exception {
        Context source = fresh(); seed(corpus()); JSONObject env = new JSONObject(CapyBackup.write(source));
        String[] split = env.optString("encrypted_data").split(":");
        byte[] nonce = BackupCrypto.B64.decode(split[0]), body = BackupCrypto.B64.decode(split[1]);
        byte[] combined = new byte[nonce.length + body.length];
        System.arraycopy(nonce, 0, combined, 0, nonce.length); System.arraycopy(body, 0, combined, nonce.length, body.length);
        env.put("encrypted_data", BackupCrypto.B64.encode(combined));
        importPayload(env.toString()); effectiveAccounts(corpus());
    }
    private static void capyCorrupt() throws Exception {
        Context source = fresh(); seed(corpus()); JSONObject env = new JSONObject(CapyBackup.write(source));
        String[] split = env.optString("encrypted_data").split(":");
        byte[] body = BackupCrypto.B64.decode(split[1]); body[body.length - 1] ^= 1;
        env.put("encrypted_data", split[0] + ":" + BackupCrypto.B64.encode(body));
        failure(() -> CapyBackup.servers(env), "Capy altered GCM payload accepted");
    }
    private static void pair(String from, String to) throws Exception {
        Context first = fresh(); List<Server> accounts = corpus(); seed(accounts);
        Context second = importPayload(export(from, first)); effectiveAccounts(accounts);
        importPayload(export(to, second)); effectiveAccounts(accounts);
    }
}
