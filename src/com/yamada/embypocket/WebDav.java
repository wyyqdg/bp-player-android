package com.yamada.embypocket;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;

/** Minimal, dependency-free WebDAV backup client. */
final class WebDav {
    private static final String PREFS = "webdav";
    private static final String K_URL = "url";
    private static final String K_USER = "user";
    private static final String K_PASS = "pass";
    private static final String K_DIR = "dir";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    private static final byte[] PROPS = ("<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop>"
            + "<d:resourcetype/><d:getlastmodified/></d:prop></d:propfind>").getBytes(UTF8);

    private WebDav() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    static String url(Context c) { return prefs(c).getString(K_URL, ""); }
    static String user(Context c) { return prefs(c).getString(K_USER, ""); }
    static String pass(Context c) { return prefs(c).getString(K_PASS, ""); }
    static String dir(Context c) {
        String d = prefs(c).getString(K_DIR, "/BP-PLAYER");
        if (!d.startsWith("/")) d = "/" + d;
        if (!d.endsWith("/")) d += "/";
        return d;
    }

    static void save(Context c, String url, String user, String pass, String dir) {
        editor(c, url, user, pass, dir).apply();
    }

    /** Durable commit for the one-shot LAN pairing transaction. */
    static boolean saveChecked(Context c, String url, String user, String pass, String dir) {
        return editor(c, url, user, pass, dir).commit();
    }

    private static SharedPreferences.Editor editor(Context c, String url, String user, String pass, String dir) {
        return prefs(c).edit().putString(K_URL, url == null ? "" : url.trim())
                .putString(K_USER, user == null ? "" : user).putString(K_PASS, pass == null ? "" : pass)
                .putString(K_DIR, dir == null ? "" : dir);
    }

    static boolean configured(Context c) { return !url(c).isEmpty(); }

    private static DavClient.Response call(Context c, String path, String method,
                                           Map<String, String> headers, byte[] body) throws Exception {
        return call(url(c), user(c), pass(c), path, method, headers, body);
    }

    private static DavClient.Response call(String serviceUrl, String username, String pass, String path,
                                           String method, Map<String, String> headers, byte[] body) throws Exception {
        return DavClient.request(joinUrl(serviceUrl, path), method, username, pass, headers, body);
    }

    /** Service paths are already URI-encoded; folder and file inputs are raw user text. */
    private static String joinUrl(String serviceUrl, String rawPath) throws IOException {
        URI base = DavClient.httpUri(serviceUrl == null ? "" : serviceUrl.trim());
        if (base.getRawQuery() != null || base.getRawFragment() != null) {
            throw new IOException("WebDAV 服务地址应为目录 URL");
        }
        String path = base.getRawPath() == null ? "" : base.getRawPath();
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        String raw = rawPath == null ? "/" : rawPath;
        for (String segment : raw.split("/")) {
            if (segment.isEmpty()) continue;
            checkSegment(segment);
            path += "/" + encodeSegment(segment);
        }
        if (path.isEmpty() || raw.endsWith("/")) path += "/";
        return base.getScheme() + "://" + base.getRawAuthority() + path;
    }

    private static void checkSegment(String segment) throws IOException {
        if (".".equals(segment) || "..".equals(segment) || segment.indexOf('/') >= 0
                || segment.indexOf((char) 92) >= 0) throw new IOException("WebDAV 路径段无效");
        for (int i = 0; i < segment.length(); i++) {
            char ch = segment.charAt(i);
            if (ch < 32 || ch == 127) throw new IOException("WebDAV 路径包含控制字符");
        }
    }

    private static String encodeSegment(String segment) {
        StringBuilder out = new StringBuilder();
        for (byte value : segment.getBytes(UTF8)) {
            int b = value & 255;
            if ((b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z') || (b >= '0' && b <= '9')
                    || b == '-' || b == '.' || b == '_' || b == '~') out.append((char) b);
            else out.append('%').append(HEX[b >>> 4]).append(HEX[b & 15]);
        }
        return out.toString();
    }

    private static String childPath(String folder, String name) throws IOException {
        if (name == null || name.isEmpty()) throw new IOException("WebDAV 文件名为空");
        checkSegment(name);
        String parent = folder == null || folder.isEmpty() ? "/" : folder;
        while (parent.length() > 1 && parent.endsWith("/")) parent = parent.substring(0, parent.length() - 1);
        return (parent.endsWith("/") ? parent : parent + "/") + name;
    }

    static void ensureFolder(Context c) throws Exception { ensureFolder(c, dir(c)); }

    /** Some services return 405/409 for an existing collection; verify it before continuing. */
    static void ensureFolder(Context c, String folder) throws Exception {
        String target = folder == null ? dir(c) : folder;
        // Validate the complete path before any collection is created.
        joinUrl(url(c), target);
        StringBuilder path = new StringBuilder();
        for (String part : target.split("/")) {
            if (part.isEmpty()) continue;
            path.append('/').append(part);
            String collection = path.toString() + "/";
            DavClient.Response r = call(c, collection, "MKCOL", null, null);
            if (r.status / 100 == 2) continue;
            if ((r.status == 405 || r.status == 409) && collectionExists(c, collection)) continue;
            throw new HttpStatusException(r.status, "创建 WebDAV 目录失败");
        }
    }

    private static boolean collectionExists(Context c, String folder) throws Exception {
        DavClient.Response r = propfind(url(c), user(c), pass(c), folder, "0");
        if (r.status / 100 != 2) throw new HttpStatusException(r.status, "检查 WebDAV 目录失败");
        URI requested = new URI(r.url);
        String wanted = collectionPath(decodedPath(requested));
        for (DavResource resource : parse(r.body)) {
            URI href = resourceUri(requested, resource.href);
            if (href != null && resource.successful() && resource.collection()
                    && wanted.equals(collectionPath(decodedPath(href)))) return true;
        }
        return false;
    }

    static void upload(Context c, String name, byte[] data) throws Exception { upload(c, dir(c), name, data); }

    static void upload(Context c, String folder, String name, byte[] data) throws Exception {
        String parent = folder == null ? dir(c) : folder;
        String target = childPath(parent, name);
        joinUrl(url(c), target);
        ensureFolder(c, parent);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        DavClient.Response r = call(c, target, "PUT", headers, data);
        if (r.status / 100 != 2) throw new HttpStatusException(r.status, "上传失败");
    }

    static byte[] download(Context c, String name) throws Exception { return download(c, dir(c), name); }

    static byte[] download(Context c, String folder, String name) throws Exception {
        DavClient.Response r = call(c, childPath(folder == null ? dir(c) : folder, name), "GET", null, null);
        if (r.status / 100 != 2) throw new HttpStatusException(r.status, "下载失败");
        return r.body;
    }

    static final class HttpStatusException extends IOException {
        final int status;
        HttpStatusException(int status, String operation) { super(operation + " HTTP " + status); this.status = status; }
    }

    static final class ProbeResult {
        final boolean directoryExists;
        final int itemCount;
        ProbeResult(boolean exists, int count) { directoryExists = exists; itemCount = count; }
    }

    /** Read-only endpoint and target-folder check; never issues MKCOL or PUT. */
    static ProbeResult probe(Context c, String folder, String serviceUrl, String username, String pass) throws Exception {
        try { return new ProbeResult(true, list(c, folder, serviceUrl, username, pass).size()); }
        catch (HttpStatusException e) {
            if (e.status != 404 && e.status != 405) throw e;
            return new ProbeResult(false, list(c, "/", serviceUrl, username, pass).size());
        }
    }

    /** Names of direct-child backup files, oldest first (unknown dates precede known dates). */
    static List<String> list(Context c) throws Exception { return list(c, dir(c)); }
    static List<String> list(Context c, String folder) throws Exception {
        return list(c, folder, url(c), user(c), pass(c));
    }

    /** Read-only listing for an uncommitted TV form; this method never saves its inputs. */
    static List<String> list(Context c, String folder, String serviceUrl, String username, String pass) throws Exception {
        DavClient.Response r = propfind(serviceUrl, username, pass, folder, "1");
        if (r.status / 100 != 2) throw new HttpStatusException(r.status, "列目录失败");
        URI requested = new URI(r.url);
        String parent = collectionPath(decodedPath(requested));
        Map<String, BackupRow> unique = new LinkedHashMap<>();
        for (DavResource resource : parse(r.body)) {
            URI href = resourceUri(requested, resource.href);
            if (href == null || !resource.successful() || resource.collection()) continue;
            String path;
            try { path = decodedPath(href); } catch (IOException invalidPath) { continue; }
            if (!path.startsWith(parent) || path.endsWith("/")) continue;
            String name = path.substring(parent.length());
            if (name.isEmpty() || name.indexOf('/') >= 0) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (!(lower.endsWith(".bpbackup") || lower.endsWith(".json") || lower.endsWith(".bak")
                    || lower.endsWith(".backup") || lower.endsWith(".hills") || lower.endsWith(".yamby"))) continue;
            long modified = modifiedTime(resource.modified());
            BackupRow previous = unique.get(name);
            if (previous == null || modified > previous.modified) unique.put(name, new BackupRow(name, modified));
        }
        List<BackupRow> rows = new ArrayList<>(unique.values());
        Collections.sort(rows, (a, b) -> a.modified == b.modified ? a.name.compareTo(b.name)
                : (a.modified < b.modified ? -1 : 1));
        List<String> names = new ArrayList<>(rows.size());
        for (BackupRow row : rows) names.add(row.name);
        return names;
    }

    private static DavClient.Response propfind(String url, String user, String pass, String folder, String depth) throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Depth", depth);
        headers.put("Content-Type", "application/xml; charset=utf-8");
        return call(url, user, pass, folder, "PROPFIND", headers, PROPS);
    }

    private static URI resourceUri(URI requested, String href) {
        if (href == null || href.isEmpty()) return null;
        try {
            URI resource = new URL(requested.toURL(), href).toURI();
            if (resource.getRawUserInfo() != null || resource.getRawQuery() != null || resource.getRawFragment() != null
                    || !DavClient.sameOrigin(requested, resource)) return null;
            return resource;
        } catch (Exception invalidHref) { return null; }
    }

    private static String decodedPath(URI uri) throws IOException {
        String raw = uri.getRawPath() == null ? "/" : uri.getRawPath();
        StringBuilder path = new StringBuilder();
        try {
            for (String part : raw.split("/", -1)) {
                if (part.isEmpty()) continue;
                // URI paths keep '+' literal. Only percent escapes are decoded, exactly once.
                String decoded = URLDecoder.decode(part.replace("+", "%2B"), "UTF-8");
                checkSegment(decoded);
                path.append('/').append(decoded);
            }
        } catch (IllegalArgumentException malformedEscape) { throw new IOException("WebDAV href 编码无效"); }
        if (path.length() == 0 || raw.endsWith("/")) path.append('/');
        return path.toString();
    }

    private static String collectionPath(String path) { return path.endsWith("/") ? path : path + "/"; }

    private static long modifiedTime(String value) {
        if (value == null) return Long.MIN_VALUE;
        for (String pattern : new String[]{"EEE, dd MMM yyyy HH:mm:ss zzz", "EEEE, dd-MMM-yy HH:mm:ss zzz", "EEE MMM d HH:mm:ss yyyy"}) {
            SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
            format.setLenient(false);
            format.setTimeZone(TimeZone.getTimeZone("GMT"));
            ParsePosition at = new ParsePosition(0);
            Date date = format.parse(value, at);
            if (date != null && at.getIndex() == value.length()) return date.getTime();
        }
        return Long.MIN_VALUE;
    }

    private static final class BackupRow {
        final String name;
        final long modified;
        BackupRow(String name, long modified) { this.name = name; this.modified = modified; }
    }

    private static List<DavResource> parse(byte[] xml) throws IOException {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setValidating(false);
            XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setFeature("http://xml.org/sax/features/external-general-entities", false);
            reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            // Android's Expat reader has no Apache feature switches; the lexical handler below
            // rejects every DTD before an entity can be used, on both Android and host JAXP.
            DavHandler handler = new DavHandler();
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler);
            reader.setEntityResolver(handler);
            reader.setContentHandler(handler);
            reader.setErrorHandler(handler);
            reader.parse(new InputSource(new ByteArrayInputStream(xml)));
            return handler.resources;
        } catch (Exception invalidXml) {
            // No parser diagnostics or server body text is copied into user-visible errors/logs.
            throw new IOException("WebDAV 目录 XML 无效");
        }
    }

    private static boolean successStatus(String status) {
        if (status == null) return false;
        String[] parts = status.trim().split("\\s+");
        return parts.length >= 2 && parts[0].startsWith("HTTP/") && parts[1].matches("2[0-9][0-9]");
    }

    private static final class DavProps {
        String status, modified;
        boolean collection;
    }

    private static final class DavResource {
        String href, status;
        final List<DavProps> props = new ArrayList<>();
        boolean successful() {
            boolean hasPropStatus=false;
            for (DavProps prop : props) {
                if(prop.status==null)continue;
                hasPropStatus=true;
                if(successStatus(prop.status))return true;
            }
            // RFC 4918 permits a response-level status when no propstat blocks are present.
            return !hasPropStatus&&successStatus(status);
        }
        boolean collection() {
            for (DavProps prop : props) if (successStatus(prop.status) && prop.collection) return true;
            return false;
        }
        String modified() {
            for (DavProps prop : props) if (successStatus(prop.status) && prop.modified != null) return prop.modified;
            return null;
        }
    }

    /** Only direct DAV:response/propstat/prop children contribute properties. */
    private static final class DavHandler extends DefaultHandler2 {
        final List<DavResource> resources = new ArrayList<>();
        int depth, propertyDepth, resourceTypeDepth, textDepth;
        String textKind;
        StringBuilder text;
        DavResource resource;
        DavProps prop;

        @Override public void startDTD(String name, String publicId, String systemId) throws SAXException {
            throw new SAXException("DTD disabled");
        }
        @Override public InputSource resolveEntity(String publicId, String systemId) throws SAXException {
            throw new SAXException("External entities disabled");
        }
        @Override public InputSource resolveEntity(String name, String publicId, String baseUri, String systemId) throws SAXException {
            throw new SAXException("External entities disabled");
        }
        @Override public void error(SAXParseException error) throws SAXException { throw error; }
        @Override public void fatalError(SAXParseException error) throws SAXException { throw error; }

        @Override public void startElement(String uri, String local, String qualified, Attributes attrs) throws SAXException {
            depth++;
            boolean dav = "DAV:".equals(uri);
            if (depth == 1 && (!dav || !"multistatus".equals(local))) throw new SAXException("Expected DAV multistatus");
            if (depth == 2 && dav && "response".equals(local)) resource = new DavResource();
            if (resource == null || !dav) return;
            if (depth == 3 && "propstat".equals(local)) prop = new DavProps();
            if (depth == 4 && prop != null && "prop".equals(local)) propertyDepth = depth;
            if (depth == 5 && propertyDepth > 0 && "resourcetype".equals(local)) resourceTypeDepth = depth;
            if (depth == 6 && resourceTypeDepth > 0 && "collection".equals(local)) prop.collection = true;
            if (depth == 3 && ("href".equals(local) || "status".equals(local))) capture(local);
            if (depth == 4 && prop != null && "status".equals(local)) capture("propStatus");
            if (depth == 5 && propertyDepth > 0 && "getlastmodified".equals(local)) capture("modified");
        }
        private void capture(String kind) { textKind = kind; textDepth = depth; text = new StringBuilder(); }
        @Override public void characters(char[] chars, int start, int length) {
            if (text != null) text.append(chars, start, length);
        }
        @Override public void endElement(String uri, String local, String qualified) {
            if (text != null && depth == textDepth) {
                String value = text.toString().trim();
                if ("href".equals(textKind)) resource.href = value;
                else if ("status".equals(textKind)) resource.status = value;
                else if ("propStatus".equals(textKind)) prop.status = value;
                else if ("modified".equals(textKind)) prop.modified = value;
                text = null;
            }
            if (depth == resourceTypeDepth) resourceTypeDepth = 0;
            if (depth == propertyDepth) propertyDepth = 0;
            if (depth == 3 && prop != null) { resource.props.add(prop); prop = null; }
            if (depth == 2 && resource != null) { resources.add(resource); resource = null; }
            depth--;
        }
    }
}
