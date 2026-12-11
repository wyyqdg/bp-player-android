package com.yamada.embypocket;

import android.util.Base64;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** HTTP/1.1 transport for DAV verbs unsupported by HttpURLConnection on older Android. */
final class DavClient {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Charset ASCII = Charset.forName("ISO-8859-1");
    private static final int MAX_REDIRECTS = 4;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_LINE_BYTES = 8192;
    private static final int MAX_HEADERS_BYTES = 65536;
    private static final int MAX_RESPONSE_BYTES = 32 * 1024 * 1024;

    static final class Response {
        final int status;
        final Map<String, String> headers;
        final byte[] body;
        /** Effective URL after same-origin redirects; relative DAV hrefs resolve against it. */
        final String url;

        Response(int status, Map<String, String> headers, byte[] body) {
            this(status, headers, body, "");
        }

        Response(int status, Map<String, String> headers, byte[] body, String url) {
            this.status = status;
            this.headers = headers;
            this.body = body;
            this.url = url;
        }

        String text() { return new String(body, UTF8); }
    }

    private DavClient() {}

    static URI httpUri(String value) throws IOException {
        if (value == null || value.isEmpty()) throw new IOException("WebDAV 地址为空");
        final URI uri;
        try { uri = new URI(new URI(value).toASCIIString()); }
        catch (URISyntaxException malformed) { throw new IOException("WebDAV 地址无效"); }
        String scheme = uri.getScheme();
        int port = uri.getPort();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                || port == 0 || port < -1 || port > 65535 || uri.getRawAuthority().endsWith(":")) {
            throw new IOException("WebDAV 地址无效");
        }
        return uri;
    }

    static boolean sameOrigin(URI left, URI right) {
        if (left == null || right == null || left.getHost() == null || right.getHost() == null
                || left.getScheme() == null || right.getScheme() == null) return false;
        return port(left) == port(right) && left.getHost().equalsIgnoreCase(right.getHost())
                && left.getScheme().equalsIgnoreCase(right.getScheme());
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : defaultPort(uri.getScheme());
    }

    private static int defaultPort(String scheme) { return "https".equalsIgnoreCase(scheme) ? 443 : 80; }

    /** Validate before sending a second request; neither credentials nor backup bodies cross origins. */
    static URI redirectTarget(URI current, String location) throws IOException {
        final URI next;
        try { next = httpUri(current.resolve(new URI(location.trim())).toString()); }
        catch (URISyntaxException | IllegalArgumentException malformed) {
            throw new IOException("WebDAV 重定向地址无效");
        }
        if ("https".equalsIgnoreCase(current.getScheme()) && "http".equalsIgnoreCase(next.getScheme()))
            throw new IOException("WebDAV 重定向降低了连接协议");
        if (!sameOrigin(current, next)) throw new IOException("WebDAV 重定向改变了服务来源");
        return next;
    }

    static Response request(String url, String user, String pass,
                            Map<String, String> extraHeaders, byte[] body) throws IOException {
        return request(url, "GET", user, pass, extraHeaders, body);
    }

    static Response request(String url, String method, String user, String pass,
                            Map<String, String> extraHeaders, byte[] body) throws IOException {
        URI current = httpUri(url);
        if (!validHeaderToken(method)) throw new IOException("HTTP 方法无效");
        validateExtraHeaders(extraHeaders);
        for (int hop = 0; ; hop++) {
            Response response = once(current, method, user, pass, extraHeaders, body);
            if (!isRedirect(response.status)) return response;
            String location = response.headers.get("location");
            if (location == null || location.trim().isEmpty()) return response;
            if (hop >= MAX_REDIRECTS) throw new IOException("WebDAV 重定向过多");
            current = redirectTarget(current, location);
        }
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static void validateExtraHeaders(Map<String, String> headers) throws IOException {
        if (headers == null) return;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String key = entry.getKey(), value = entry.getValue();
            if (key == null || value == null) continue;
            String lower = key.toLowerCase(Locale.ROOT);
            if (!validHeaderToken(key) || hasCtl(value) || "authorization".equals(lower)
                    || "proxy-authorization".equals(lower) || "host".equals(lower)
                    || "content-length".equals(lower) || "transfer-encoding".equals(lower)
                    || "connection".equals(lower)) throw new IOException("HTTP 标头无效");
        }
    }

    private static Response once(URI uri, String method, String user, String pass,
                                  Map<String, String> extraHeaders, byte[] body) throws IOException {
        boolean tls = "https".equalsIgnoreCase(uri.getScheme());
        String host = uri.getHost();
        int port = port(uri);
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
        try (Socket socket = open(host, port, tls)) {
            socket.setSoTimeout(READ_TIMEOUT_MS);
            StringBuilder head = new StringBuilder();
            head.append(method).append(' ').append(path).append(" HTTP/1.1\r\nHost: ").append(formatHost(host));
            if (port != defaultPort(uri.getScheme())) head.append(':').append(port);
            head.append("\r\nUser-Agent: BP-PLAYER\r\nAccept: */*\r\nConnection: close\r\n");
            if (user != null && !user.isEmpty()) {
                String token = Base64.encodeToString((user + ":" + (pass == null ? "" : pass)).getBytes(UTF8), Base64.NO_WRAP);
                head.append("Authorization: Basic ").append(token).append("\r\n");
            }
            if (extraHeaders != null) {
                for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null)
                        head.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
                }
            }
            if (body != null) head.append("Content-Length: ").append(body.length).append("\r\n");
            else if ("PUT".equalsIgnoreCase(method) || "POST".equalsIgnoreCase(method)
                    || "PROPFIND".equalsIgnoreCase(method) || "MKCOL".equalsIgnoreCase(method))
                head.append("Content-Length: 0\r\n");
            head.append("\r\n");
            OutputStream out = socket.getOutputStream();
            out.write(head.toString().getBytes(ASCII));
            if (body != null) out.write(body);
            out.flush();

            InputStream in = new BufferedInputStream(socket.getInputStream());
            int interim = 0;
            while (true) {
                String statusLine = readLine(in);
                if (statusLine == null) throw new IOException("服务器没有响应");
                int status = parseStatus(statusLine);
                Map<String, String> headers = readHeaders(in);
                if (status >= 100 && status < 200 && status != 101) {
                    if (++interim > 4) throw new IOException("HTTP 临时响应过多");
                    continue;
                }
                if (status == 101) throw new IOException("WebDAV 服务返回了协议升级");
                boolean noBody = "HEAD".equalsIgnoreCase(method) || status == 204 || status == 304;
                byte[] payload = noBody ? new byte[0] : readBody(in, headers);
                return new Response(status, headers, payload, uri.toString());
            }
        }
    }

    private static Map<String, String> readHeaders(InputStream in) throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        int budget = MAX_HEADERS_BYTES;
        while (true) {
            String line = readLine(in);
            if (line == null) throw new IOException("HTTP 响应头截断");
            if ((budget -= line.length() + 2) < 0) throw new IOException("HTTP 响应头过长");
            if (line.isEmpty()) return headers;
            int colon = line.indexOf(':');
            if (colon <= 0) throw new IOException("HTTP 响应头无效");
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (!validHeaderToken(name) || hasCtl(value)) throw new IOException("HTTP 响应头无效");
            if (headers.containsKey(name)) {
                if ("content-length".equals(name) || "transfer-encoding".equals(name)
                        || "location".equals(name)) throw new IOException("HTTP 响应头重复");
                value = headers.get(name) + ", " + value;
            }
            headers.put(name, value);
        }
    }

    private static Socket open(String host, int port, boolean tls) throws IOException {
        Socket connection = new Socket();
        try {
            connection.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            connection.setSoTimeout(READ_TIMEOUT_MS);
            if (!tls) return connection;
            SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(connection, host, port, true);
            connection = ssl;
            SSLParameters params = ssl.getSSLParameters();
            boolean platformHostCheck = android.os.Build.VERSION.SDK_INT >= 24;
            if (platformHostCheck) params.setEndpointIdentificationAlgorithm("HTTPS");
            ssl.setSSLParameters(params);
            ssl.startHandshake();
            if (!platformHostCheck && !HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.getSession()))
                throw new IOException("TLS hostname verification failed");
            return ssl;
        } catch (IOException | RuntimeException failed) {
            try { connection.close(); } catch (IOException ignored) {}
            throw failed;
        }
    }

    private static String formatHost(String host) {
        return host.indexOf(':') >= 0 && host.charAt(0) != '[' ? "[" + host + "]" : host;
    }

    private static boolean validHeaderToken(String value) {
        if (value == null || value.isEmpty()) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 32 || c >= 127 || "()<>@,;:\"/[]?={}".indexOf(c) >= 0 || c == 92) return false;
        }
        return true;
    }

    private static boolean hasCtl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r' || c == '\n' || c == 0) return true;
        }
        return false;
    }

    private static int parseStatus(String line) throws IOException {
        String[] parts = line.trim().split("\\s+");
        if (parts.length < 2 || !parts[0].matches("HTTP/1\\.[01]") || !parts[1].matches("[1-5][0-9][0-9]"))
            throw new IOException("HTTP 响应无效");
        return Integer.parseInt(parts[1]);
    }

    private static byte[] readBody(InputStream in, Map<String, String> headers) throws IOException {
        String transfer = headers.get("transfer-encoding");
        String length = headers.get("content-length");
        if (transfer != null) {
            if (length != null || !"chunked".equalsIgnoreCase(transfer)) throw new IOException("HTTP 分帧无效");
            return readChunked(in);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (length != null) {
            final long count;
            try {
                if (!length.matches("[0-9]+")) throw new NumberFormatException();
                count = Long.parseLong(length);
            } catch (NumberFormatException malformed) { throw new IOException("HTTP 长度无效"); }
            if (count > MAX_RESPONSE_BYTES) throw new IOException("WebDAV 响应过大");
            copyExact(in, out, (int) count);
        } else {
            byte[] bytes = new byte[8192];
            int count;
            while ((count = in.read(bytes)) != -1) {
                if (out.size() > MAX_RESPONSE_BYTES - count) throw new IOException("WebDAV 响应过大");
                out.write(bytes, 0, count);
            }
        }
        return out.toByteArray();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            int value = in.read();
            if (value < 0) {
                if (out.size() == 0) return null;
                throw new IOException("HTTP 响应行截断");
            }
            if (value == '\n') return new String(out.toByteArray(), ASCII);
            if (value != '\r') out.write(value);
            if (out.size() > MAX_LINE_BYTES) throw new IOException("HTTP 响应行过长");
        }
    }

    private static void copyExact(InputStream in, ByteArrayOutputStream out, int size) throws IOException {
        byte[] bytes = new byte[Math.min(8192, Math.max(1, size))];
        int left = size;
        while (left > 0) {
            int count = in.read(bytes, 0, Math.min(bytes.length, left));
            if (count < 0) throw new IOException("HTTP 响应截断");
            out.write(bytes, 0, count);
            left -= count;
        }
    }

    private static byte[] readChunked(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            String line = readLine(in);
            if (line == null) throw new IOException("HTTP 分块响应截断");
            int semi = line.indexOf(';');
            String sizeText = (semi >= 0 ? line.substring(0, semi) : line).trim();
            final long size;
            try {
                if (!sizeText.matches("[0-9a-fA-F]+")) throw new NumberFormatException();
                size = Long.parseLong(sizeText, 16);
            } catch (NumberFormatException malformed) { throw new IOException("HTTP 分块长度无效"); }
            if (size > MAX_RESPONSE_BYTES - out.size()) throw new IOException("WebDAV 响应过大");
            if (size == 0) {
                readHeaders(in);
                return out.toByteArray();
            }
            copyExact(in, out, (int) size);
            if (in.read() != '\r' || in.read() != '\n') throw new IOException("HTTP 分块分隔符无效");
        }
    }
}
