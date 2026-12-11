package com.yamada.embypocket;

import android.content.Context;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Host-only DAV contract: all sockets bind loopback and all preference writes stay in memory. */
public final class WebDavHostContract {
    private static int checks;
    private static void check(boolean ok, String label) {
        checks++;
        if (!ok) throw new AssertionError(label);
    }
    private static Object call(Class<?> owner, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(null, args);
    }
    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }
    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
    private static String multistatus(String parent, String child, boolean collection) {
        return "<?xml version=\"1.0\"?><z:multistatus xmlns:z=\"DAV:\"><z:response><z:href>" + parent
                + "</z:href><z:propstat><z:prop><z:resourcetype>"
                + (collection ? "<z:collection/>" : "")
                + "</z:resourcetype></z:prop><z:status>HTTP/1.1 200 OK</z:status></z:propstat></z:response>"
                + (child == null ? "" : "<z:response><z:href>" + child
                + "</z:href><z:propstat><z:prop><z:resourcetype/><z:getlastmodified>"
                + "Sun, 06 Dec 2026 10:00:00 GMT</z:getlastmodified></z:prop>"
                + "<z:status>HTTP/1.1 200 OK</z:status></z:propstat></z:response>")
                + "</z:multistatus>";
    }
    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/xml; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) { output.write(bytes); }
    }

    public static void main(String[] args) throws Exception {
        String joined = (String) call(WebDav.class, "joinUrl", new Class<?>[]{String.class, String.class},
                "https://example.test/dav/", "/BP PLAYER/备份 #1/");
        check(joined.equals("https://example.test/dav/BP%20PLAYER/%E5%A4%87%E4%BB%BD%20%231/"),
                "service base + raw directory uses UTF-8 segment escaping");
        String child = (String) call(WebDav.class, "childPath", new Class<?>[]{String.class, String.class},
                "/BP-PLAYER/", "backup one.json");
        check(child.equals("/BP-PLAYER/backup one.json"), "folder and filename use one separator");

        String prefixed = "<?xml version=\"1.0\"?><x:multistatus xmlns:x=\"DAV:\"><x:response>"
                + "<x:href>/dav/BP-PLAYER/</x:href><x:propstat><x:prop><x:resourcetype><x:collection/>"
                + "</x:resourcetype><x:getlastmodified>Sun, 06 Dec 2026 10:00:00 GMT</x:getlastmodified>"
                + "</x:prop><x:status>HTTP/1.1 200 OK</x:status></x:propstat></x:response></x:multistatus>";
        List<?> parsed = (List<?>) call(WebDav.class, "parse", new Class<?>[]{byte[].class}, prefixed.getBytes(StandardCharsets.UTF_8));
        check(parsed.size() == 1, "alternate DAV namespace prefix parsed");
        check("/dav/BP-PLAYER/".equals(field(parsed.get(0), "href")), "href extracted");
        check((Boolean) call(parsed.get(0), "collection", new Class<?>[]{}), "collection property parsed");
        String defaultNamespace = "<multistatus xmlns=\"DAV:\"><response><href>/folder/a.bpbackup</href>"
                + "<propstat><prop><resourcetype/></prop><status>HTTP/1.1 200 OK</status>"
                + "</propstat></response></multistatus>";
        List<?> defaultParsed = (List<?>) call(WebDav.class, "parse", new Class<?>[]{byte[].class}, defaultNamespace.getBytes(StandardCharsets.UTF_8));
        check(defaultParsed.size() == 1, "default DAV namespace parsed");
        String responseStatus="<d:multistatus xmlns:d=\"DAV:\"><d:response><d:href>/single.json</d:href><d:status>HTTP/1.1 200 OK</d:status></d:response></d:multistatus>";
        List<?> directStatus=(List<?>)call(WebDav.class,"parse",new Class<?>[]{byte[].class},responseStatus.getBytes(StandardCharsets.UTF_8));
        check((Boolean)call(directStatus.get(0),"successful",new Class<?>[]{}),"response-level DAV status parsed");
        String doctype = "<!DOCTYPE x [<!ENTITY ext SYSTEM \"file:///no-such-local-secret\">]>"
                + "<d:multistatus xmlns:d=\"DAV:\"><d:response><d:href>&ext;</d:href></d:response></d:multistatus>";
        boolean dtdRejected = false;
        try { call(WebDav.class, "parse", new Class<?>[]{byte[].class}, doctype.getBytes(StandardCharsets.UTF_8)); }
        catch (InvocationTargetException expected) { dtdRejected = expected.getCause() instanceof IOException; }
        check(dtdRejected, "DOCTYPE and external entity input rejected");

        AtomicInteger sameRequests = new AtomicInteger(), sameAuth = new AtomicInteger(), sameMethod = new AtomicInteger();
        HttpServer sameOrigin = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        sameOrigin.createContext("/start", exchange -> {
            sameRequests.incrementAndGet();
            if ("Basic dTpw".equals(exchange.getRequestHeaders().getFirst("Authorization"))) sameAuth.incrementAndGet();
            if ("PROPFIND".equals(exchange.getRequestMethod())) sameMethod.incrementAndGet();
            exchange.getResponseHeaders().set("Location", "/final");
            reply(exchange, 307, "");
        });
        sameOrigin.createContext("/final", exchange -> {
            sameRequests.incrementAndGet();
            if ("Basic dTpw".equals(exchange.getRequestHeaders().getFirst("Authorization"))) sameAuth.incrementAndGet();
            if ("PROPFIND".equals(exchange.getRequestMethod())) sameMethod.incrementAndGet();
            reply(exchange, 207, "ok");
        });
        sameOrigin.start();
        try {
            DavClient.Response result = DavClient.request("http://127.0.0.1:" + sameOrigin.getAddress().getPort() + "/start",
                    "PROPFIND", "u", "p", Collections.singletonMap("Depth", "1"), new byte[]{1});
            check(result.status == 207 && result.url.endsWith("/final"), "same-origin redirect returns effective URL");
            check(sameRequests.get() == 2 && sameAuth.get() == 2 && sameMethod.get() == 2,
                    "same-origin DAV redirect preserves method and credentials");
        } finally { sameOrigin.stop(0); }

        AtomicInteger crossOriginRequests = new AtomicInteger();
        HttpServer destination = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        destination.createContext("/", exchange -> { crossOriginRequests.incrementAndGet(); reply(exchange, 200, "bad"); });
        destination.start();
        HttpServer source = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        source.createContext("/", exchange -> {
            exchange.getResponseHeaders().set("Location", "http://127.0.0.1:" + destination.getAddress().getPort() + "/stolen");
            reply(exchange, 302, "");
        });
        source.start();
        try {
            boolean blocked = false;
            try { DavClient.request("http://127.0.0.1:" + source.getAddress().getPort() + "/", "GET", "u", "p", null, null); }
            catch (IOException expected) { blocked = true; }
            check(blocked && crossOriginRequests.get() == 0, "cross-origin redirect blocked before credential forwarding");
        } finally { source.stop(0); destination.stop(0); }
        boolean downgradeBlocked = false;
        try { DavClient.redirectTarget(new URI("https://example.test/dav"), "http://example.test/clear"); }
        catch (IOException expected) { downgradeBlocked = true; }
        check(downgradeBlocked, "HTTPS downgrade rejected");

        AtomicInteger mkcol = new AtomicInteger(), propfind = new AtomicInteger(), put = new AtomicInteger();
        List<String> paths = Collections.synchronizedList(new ArrayList<String>());
        HttpServer dav = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        dav.createContext("/dav/", exchange -> {
            String method = exchange.getRequestMethod(), path = exchange.getRequestURI().getRawPath();
            paths.add(method + " " + path);
            if ("MKCOL".equals(method)) { mkcol.incrementAndGet(); reply(exchange, path.endsWith("/BP%20PLAYER/") ? 405 : 500, ""); }
            else if ("PROPFIND".equals(method)) {
                propfind.incrementAndGet();
                String body = multistatus("/dav/BP%20PLAYER/", "/dav/BP%20PLAYER/backup%20one.json", true);
                reply(exchange, 207, body);
            } else if ("PUT".equals(method)) { put.incrementAndGet(); reply(exchange, 201, ""); }
            else reply(exchange, 405, "");
        });
        dav.start();
        try {
            Context context = new Context();
            String base = "http://127.0.0.1:" + dav.getAddress().getPort() + "/dav";
            WebDav.save(context, base, "u", "p", "/BP PLAYER/");
            List<String> backups = WebDav.list(null, "/BP PLAYER/", base, "u", "p");
            check(backups.size() == 1 && "backup one.json".equals(backups.get(0)), "PROPFIND parses direct backup child");
            WebDav.ensureFolder(context, "/BP PLAYER/");
            check(mkcol.get() == 1 && propfind.get() >= 2, "MKCOL 405 accepted after read-only depth-0 verification");
            WebDav.upload(context, "/BP PLAYER/", "backup #1.json", new byte[]{1, 2, 3});
            check(put.get() == 1 && paths.contains("PUT /dav/BP%20PLAYER/backup%20%231.json"),
                    "upload URL preserves service base and escapes file segment");
            check(paths.contains("PROPFIND /dav/BP%20PLAYER/"), "listing URL joins base and configured directory");
        } finally { dav.stop(0); }

        AtomicInteger conflictMkcol=new AtomicInteger(), conflictProbe=new AtomicInteger();
        HttpServer alreadyExists=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        alreadyExists.createContext("/",exchange->{
            if("MKCOL".equals(exchange.getRequestMethod())){conflictMkcol.incrementAndGet();reply(exchange,409,"");}
            else if("PROPFIND".equals(exchange.getRequestMethod())){
                conflictProbe.incrementAndGet();reply(exchange,207,multistatus("/existing/",null,true));
            } else reply(exchange,405,"");
        });
        alreadyExists.start();
        try{
            Context context=new Context();WebDav.save(context,"http://127.0.0.1:"+alreadyExists.getAddress().getPort(),"u","p","/existing/");
            WebDav.ensureFolder(context,"/existing/");
            check(conflictMkcol.get()==1&&conflictProbe.get()==1,"MKCOL 409 accepted only after existing collection is confirmed");
        }finally{alreadyExists.stop(0);}

        HttpServer denied=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        denied.createContext("/",exchange->reply(exchange,"MKCOL".equals(exchange.getRequestMethod())?500:403,""));
        denied.start();
        try{
            Context context=new Context();WebDav.save(context,"http://127.0.0.1:"+denied.getAddress().getPort(),"u","p","/failed/");
            boolean surfaced=false;
            try{WebDav.ensureFolder(context,"/failed/");}
            catch(WebDav.HttpStatusException failure){surfaced=failure.status==500;}
            check(surfaced,"unexpected MKCOL server error is surfaced");
        }finally{denied.stop(0);}

        System.out.println("WebDAV host contract: " + checks + " checks passed (127.0.0.1 only)");
    }
}
