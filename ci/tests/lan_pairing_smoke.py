#!/usr/bin/env python3
"""Standard-library smoke checks for a live BP PLAYER LAN pairing session.

Run on a Python 3 host; Android 6 compatibility belongs to the tested app.
Open a fresh TV pairing page for the selected mode before each invocation.
This script deliberately submits invalid forms and never submits real credentials.

Examples (the environment value is supplied by the operator, never stored here):
    python ci/tests/lan_pairing_smoke.py --mode server
    python ci/tests/lan_pairing_smoke.py --mode danmaku
    python ci/tests/lan_pairing_smoke.py --mode line --route-path /emby
    python ci/tests/lan_pairing_smoke.py --mode webdav
    python ci/tests/lan_pairing_smoke.py --mode search
    python ci/tests/lan_pairing_smoke.py --mode search --consume-search
    python ci/tests/lan_pairing_smoke.py --self-test --java-home JAVA_HOME

Inputs: LAN_PAIRING_URL, LAN_PAIRING_MODE, LAN_PAIRING_ROUTE_URL,
LAN_PAIRING_ROUTE_PATH, LAN_PAIRING_SERVER_ID, LAN_PAIRING_ORIGIN, or CLI options.
The line target is already bound to the TV session; server-id is local context,
not an invented HTTP field. Requests omit Origin by default; --origin can send
the TV's real Origin when the pairing URL uses an ADB-forwarded connection.
A separate POST always sends an incorrect Origin. Token-free and wrong-token
GET error pages must omit the real token, as must the Origin error page.
A config run makes seven requests; search validation makes nine. The optional
--consume-search makes eleven, submits a fixed harmless query and checks that
its session closes. --expect-closed checks a QR cancelled on the TV without
opening another one. --self-test runs a Java host harness against selected real
server methods and actual HTML fragments with local stubs; it does not open
sockets or claim a full socket test. Redirects and environment proxies are disabled.

Output contains only fixed check labels, status codes and counts. URLs, tokens,
input fields, response bodies and exception messages are never printed.
Exit codes: 0 = all checks passed, 1 = smoke failure, 2 = input error.
"""

import argparse
import base64
import html
import math
import os
import pathlib
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from html.parser import HTMLParser


class SmokeError(Exception):
    """Carries a fixed, non-sensitive diagnostic code only."""


class RedactedParser(argparse.ArgumentParser):
    def error(self, message):
        self.exit(2, "FAIL arguments: invalid or incomplete input (values redacted)\n")


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class FormParser(HTMLParser):
    """Read actual form action, hidden mode and named inputs, including unquoted HTML."""

    def __init__(self):
        HTMLParser.__init__(self, convert_charrefs=True)
        self.forms = []
        self.current = None
        self.malformed = False

    def handle_starttag(self, tag, attrs):
        attributes = dict(attrs)
        if tag == "form":
            if self.current is not None:
                self.malformed = True
            self.current = {
                "action": attributes.get("action", ""),
                "method": (attributes.get("method") or "get").lower(),
                "inputs": {},
            }
            self.forms.append(self.current)
        elif tag == "input" and self.current is not None:
            name = attributes.get("name")
            if not name or "disabled" in attributes:
                return
            if name in self.current["inputs"]:
                self.malformed = True
            self.current["inputs"][name] = {
                "type": (attributes.get("type") or "text").lower(),
                "value": attributes.get("value") or "",
                "checked": "checked" in attributes,
                "maxlength": attributes.get("maxlength", ""),
                "autocomplete": attributes.get("autocomplete", ""),
                "required": "required" in attributes,
            }

    def handle_endtag(self, tag):
        if tag == "form":
            self.current = None


def origin_key(parsed):
    try:
        return parsed.scheme.lower(), parsed.hostname.lower(), parsed.port or (
            443 if parsed.scheme.lower() == "https" else 80)
    except (AttributeError, ValueError):
        raise SmokeError("invalid HTTP address") from None


def http_address(value):
    if not value or any(character.isspace() or ord(character) < 32 for character in value):
        raise SmokeError("invalid HTTP address")
    try:
        parsed = urllib.parse.urlsplit(value)
        if (parsed.scheme.lower() not in ("http", "https") or not parsed.netloc
                or not parsed.hostname or parsed.username is not None
                or "@" in parsed.netloc or parsed.fragment):
            raise SmokeError("invalid HTTP address")
        origin_key(parsed)
        return parsed
    except (ValueError, UnicodeError):
        raise SmokeError("invalid HTTP address") from None


def extract_form(body, pairing_url, mode):
    try:
        document = body.decode("utf-8")
        parser = FormParser()
        parser.feed(document)
        parser.close()
    except (UnicodeError, ValueError):
        raise SmokeError("invalid pairing HTML") from None
    if parser.malformed or len(parser.forms) != 1:
        raise SmokeError("pairing form structure mismatch")
    form = parser.forms[0]
    hidden = form["inputs"].get("mode", {})
    if form["method"] != "post" or hidden.get("type") != "hidden" or hidden.get("value") != mode:
        raise SmokeError("pairing form mode or method mismatch")
    required = {"mode", "query"} if mode == "search" else {"mode", "url"}
    if mode == "search":
        query = form["inputs"].get("query", {})
        if (set(form["inputs"]) != required or query.get("value")
                or query.get("maxlength") != "80" or not query.get("required")
                or query.get("autocomplete") != "off"):
            raise SmokeError("search form fields mismatch")
    if mode == "server":required.update({"name","username"})
    elif mode == "danmaku":
        required = {"mode", "batch", "version", "enabled"}
        required.update(prefix + str(index) for index in range(5) for prefix in ("name", "url"))
        fields = form["inputs"]
        if (set(fields) != required or fields["batch"]["type"] != "hidden"
                or fields["batch"]["value"] != "1" or fields["version"]["type"] != "hidden"
                or not fields["version"]["value"] or fields["enabled"]["type"] != "checkbox"
                or fields["enabled"]["value"] != "1"):
            raise SmokeError("danmaku batch form fields mismatch")
        for index in range(5):
            name, url = fields["name" + str(index)], fields["url" + str(index)]
            if (name["maxlength"] != "96" or url["maxlength"] != "2048"
                    or name["required"] or url["required"] or url["type"] != "url"):
                raise SmokeError("danmaku optional source fields mismatch")
    elif mode == "line":required.update({"path","reverseProxy"})
    elif mode == "webdav":required.update({"username","password","directory"})
    if not required.issubset(form["inputs"]):
        raise SmokeError("pairing form fields mismatch")
    base = http_address(pairing_url)
    action = urllib.parse.urljoin(pairing_url, form["action"])
    parsed_action = http_address(action)
    token = base.path[len("/pair/"):]
    if (origin_key(parsed_action) != origin_key(base) or parsed_action.query
            or parsed_action.path != "/api/" + token):
        raise SmokeError("pairing API action mismatch")
    return action, form["inputs"]


class Client:
    def __init__(self, timeout, body_limit, origin=""):
        self.timeout = timeout
        self.body_limit = body_limit
        self.origin = origin
        self.opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())

    def request(self, url, payload=None, wrong_origin=False):
        headers = {"Accept": "text/html", "Accept-Encoding": "identity", "User-Agent": "BP-LAN-Smoke/1"}
        if self.origin:
            headers["Origin"] = self.origin
        data = None
        if payload is not None:
            data = urllib.parse.urlencode(payload).encode("utf-8")
            if len(data) > 16384:
                raise SmokeError("test form exceeds request bound")
            headers["Content-Type"] = "application/x-www-form-urlencoded; charset=utf-8"
        if wrong_origin:
            headers["Origin"] = "http://lan-smoke-invalid-origin.invalid"
        response = None
        try:
            started = time.monotonic()
            request = urllib.request.Request(url, data=data, headers=headers,
                                             method="POST" if data is not None else "GET")
            try:
                response = self.opener.open(request, timeout=self.timeout)
            except urllib.error.HTTPError as error:
                response = error
            length = response.headers.get("Content-Length")
            if length is not None:
                try:
                    declared = int(length)
                except ValueError:
                    raise SmokeError("invalid response length") from None
                if declared < 0 or declared > self.body_limit:
                    raise SmokeError("response body bound exceeded")
            if response.headers.get("Content-Encoding", "identity").lower() != "identity":
                raise SmokeError("unexpected encoded response")
            chunks = []
            received = 0
            reader = getattr(response, "read1", response.read)
            while True:
                if time.monotonic() - started >= self.timeout:
                    raise SmokeError("request deadline exceeded")
                chunk = reader(min(4096, self.body_limit - received + 1))
                if not chunk:
                    break
                received += len(chunk)
                if received > self.body_limit:
                    raise SmokeError("response body bound exceeded")
                chunks.append(chunk)
            return response.code, b"".join(chunks)
        except SmokeError:
            raise
        except (OSError, ValueError, urllib.error.URLError):
            raise SmokeError("request transport failure") from None
        finally:
            if response is not None:
                response.close()


class Report:
    def __init__(self):
        self.passed = 0
        self.failed = 0

    def check(self, result, label, status=None):
        if result:
            self.passed += 1
        else:
            self.failed += 1
        suffix = " (HTTP %d)" % status if isinstance(status, int) else ""
        print(("PASS " if result else "FAIL ") + label + suffix)
        return result

    def finish(self):
        print("RESULT %s: %d passed, %d failed" % (
            "PASS" if not self.failed else "FAIL", self.passed, self.failed))
        return 1 if self.failed else 0


def invalid_payload(inputs, mode, route_url, route_path):
    payload = {}
    for name, field in inputs.items():
        kind = field["type"]
        if kind in ("button", "submit", "reset", "file"):
            continue
        if kind in ("checkbox", "radio") and not field["checked"]:
            continue
        payload[name] = field["value"]
    marker = "lan-smoke-" + secrets.token_hex(12)
    if mode == "search":
        payload.update({"mode": mode, "query": " \t\n\u3000 "})
        return payload, marker, "请填写搜索词"
    if mode == "danmaku":
        for index in range(5):
            payload["name" + str(index)] = ""
            payload["url" + str(index)] = ""
        payload["name0"] = marker
        return payload, marker, "请填写弹幕接口地址"
    payload.update({"mode": mode, "name": marker, "url": route_url})
    if mode == "webdav":
        parts = http_address(route_url)
        payload["url"] = urllib.parse.urlunsplit(("ftp", parts.netloc, parts.path, "", ""))
        expected = "WebDAV 地址必须是完整 HTTP(S) 服务地址，账号密码请填写在下方"
    elif mode == "server":
        # An empty required username fails before login or server-address resolution.
        payload["username"] = ""
        expected = "请填写用户名"
    else:
        # URL encoding preserves this literal URI-space after Java form decoding.
        payload["url"] = route_url.rstrip("/") + "/lan smoke"
        payload["path"] = route_path
        payload["reverseProxy"] = "0"
        expected = "地址格式无效（空格需编码，IPv6 需加方括号）"
    return payload, marker, expected


def no_value_echo(body, value):
    text = body.decode("utf-8", errors="replace")
    # Used for names and pairing tokens. Comparison stays local; values are never logged.
    for unused in range(3):
        if value in text:
            return False
        text = html.unescape(urllib.parse.unquote_plus(text))
    return value not in text


def page_open(client, url, mode, action, report, label):
    status, body = client.request(url)
    valid = status == 200
    if valid:
        try:
            reopened_action, unused_inputs = extract_form(body, url, mode)
            valid = reopened_action == action
        except SmokeError:
            valid = False
    report.check(valid, label, status)
    return valid


def check_closed(client, url, report, label):
    try:
        status, body = client.request(url)
    except SmokeError as error:
        if str(error) != "request transport failure":
            raise
        return report.check(True, label)
    return report.check(status in (404, 410), label, status)


def run(args, report):
    client = Client(args.timeout, args.max_body, args.origin)
    if args.expect_closed:
        check_closed(client, args.base_url, report, "cancelled pairing no longer accepts requests")
        return report.finish()
    status, body = client.request(args.base_url)
    if not report.check(status == 200, "pairing page opens", status):
        return report.finish()
    try:
        action, inputs = extract_form(body, args.base_url, args.mode)
    except SmokeError as error:
        report.check(False, str(error))
        return report.finish()
    report.check(True, "API action and hidden mode match the live form")
    parsed = http_address(args.base_url)
    token = parsed.path[len("/pair/"):]
    root_url = parsed._replace(path="/", query="", fragment="").geturl()
    status, body = client.request(root_url)
    report.check(status == 404, "token-free path returns not found", status)
    report.check(no_value_echo(body, token), "token-free error omits the pairing token")
    wrong_token = ("x" if token[0] != "x" else "y") + token[1:]
    wrong_url = parsed._replace(path="/pair/" + wrong_token, query="", fragment="").geturl()
    status, body = client.request(wrong_url)
    report.check(status == 404, "incorrect token returns not found", status)
    report.check(no_value_echo(body, token), "incorrect-token error omits the pairing token")
    payload, marker, expected = invalid_payload(inputs, args.mode, args.route_url, args.route_path)
    status, body = client.request(action, payload)
    report.check(status == 400, "invalid form returns the expected client error", status)
    report.check(expected in html.unescape(body.decode("utf-8", errors="replace")),
                 "error identifies the intended validation rule")
    report.check(no_value_echo(body, marker), "validation response omits the submitted name")
    if not page_open(client, args.base_url, args.mode, action, report,
                     "validation failure leaves the same pairing form open"):
        return report.finish()
    status, body = client.request(action, payload, wrong_origin=True)
    report.check(status == 403, "incorrect Origin returns forbidden", status)
    report.check(no_value_echo(body, marker), "Origin error omits the submitted name")
    report.check(no_value_echo(body, token), "Origin error omits the pairing token")
    if not page_open(client, args.base_url, args.mode, action, report,
                     "Origin failure leaves the same pairing form open"):
        return report.finish()
    if args.mode == "search":
        too_long = marker + "x" * (81 - len(marker))
        status, body = client.request(action, {"mode": "search", "query": too_long})
        report.check(status == 400, "overlong search returns a client error", status)
        report.check("搜索词最多 80 个字符" in body.decode("utf-8", errors="replace"),
                     "search length limit is enforced")
        report.check(no_value_echo(body, too_long), "search error omits the submitted query")
        if not page_open(client, args.base_url, args.mode, action, report,
                         "search validation keeps the unused QR open"):
            return report.finish()
        if args.consume_search:
            status, body = client.request(action, {"mode": "search", "query": "BP 搜索 smoke"})
            report.check(status == 200, "valid search is accepted", status)
            report.check("搜索词已发送到电视" in body.decode("utf-8", errors="replace"),
                         "phone receives the committed search result")
            report.check(no_value_echo(body, token), "success page omits the pairing token")
            check_closed(client, args.base_url, report, "consumed search QR stays closed")
    return report.finish()


def run_self_tests(args, report):
    """Compile only the query contract and selected real server methods; no sockets or Android build."""
    root = pathlib.Path(__file__).resolve().parents[2]
    java_source = root / "src/com/yamada/embypocket"
    source = (java_source / "LanConfigPairingServer.java").read_text(encoding="utf-8")

    def method(start, end):
        return source[source.index(start):source.index(end, source.index(start))]

    form = method("    private String formPage(){", "    private static String page(")
    submit = method("    private String submitSearch(", "    private String addServer(")
    danmaku = method("    private String addDanmaku(", "    private String addLine(")
    active = method("    private void requireActive()", "    private void handle(")
    serve = method("    private void serve(){", "    private void respondError(")
    close = method("    @Override public void close(){", "\n}")
    close_quiet = method("    private static void closeQuiet(", "    @Override public void close(")
    helpers = "\n".join(line for line in source.splitlines() if any(
        line.startswith("    private static String " + name + "(")
        for name in ("trim", "value", "safeText", "escape", "message")))
    constants = "\n".join(re.findall(r'    static final String MODE_[A-Z_]+="[^"]+";', source))
    java_home = pathlib.Path(args.java_home) if args.java_home else None
    suffix = ".exe" if os.name == "nt" else ""
    javac = str(java_home / "bin" / ("javac" + suffix)) if java_home else shutil.which("javac")
    java = str(java_home / "bin" / ("java" + suffix)) if java_home else shutil.which("java")
    if not javac or not java or not pathlib.Path(javac).is_file() or not pathlib.Path(java).is_file():
        raise SmokeError("offline self-test needs a local JDK via --java-home")
    constants += "\n" + re.search(r"    private static final long REQUEST_TIMEOUT_MS=[0-9]+L;", source).group()
    harness = r'''package com.yamada.embypocket;
import java.util.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.io.Closeable;
import java.net.InetAddress;
import java.net.URI;
public final class LanPairingHostTest implements Closeable {
    private String mode,serverId="",token="host-fixture-token",submittedSearch="";
    private boolean stopped,consumed;
    private final Object commitGate=new Object();
    private final Store store=new Store();
    private final Object app=new Object();
    private ServerSocket listenerSocket;
    private Socket activeClient;
    private Thread thread;
    private String pairUrl="",allowedOrigin="";
    private long requestDeadline;
    private int handled;
    private boolean listenerFailed;
    // Deterministic listener doubles exercise the extracted serve loop without sockets.
    private static final class Socket implements Closeable { public void close(){} }
    private static final class ServerSocket implements Closeable {
        private int waits;
        void setReuseAddress(boolean value){}
        void bind(java.net.SocketAddress address,int backlog){}
        void setSoTimeout(int timeout){}
        int getLocalPort(){return 8080;}
        Socket accept()throws IOException{
            if(waits++<96){
                SystemClock.advance(15L*60*1000);
                throw new java.net.SocketTimeoutException();
            }
            return new Socket();
        }
        public void close(){}
    }
    private InetAddress localIpv4()throws IOException{return InetAddress.getLoopbackAddress();}
    private String randomToken(){return "fixture-loop";}
    private void postReady(String url){}
    private void postStopped(String message){listenerFailed=true;}
    private void respondError(Socket client,String status,String message){listenerFailed=true;}
    private void handle(Socket client)throws IOException{
        requireActive();
        if(requestDeadline!=SystemClock.elapsedRealtime()+REQUEST_TIMEOUT_MS)
            throw new AssertionError("per-request deadline was not refreshed");
        if(++handled==1025){
            Map<String,String> fields=new HashMap<>();fields.put("query","loop fixture");
            submitSearch(fields);
        }
    }
    private final MainStub main=new MainStub();
    private static final class MainStub {
        boolean callbacksRemoved;
        void removeCallbacksAndMessages(Object unused){callbacksRemoved=true;}
    }
    private static final class SystemClock {
        static long now=100;
        static long elapsedRealtime(){return now;}
        static void advance(long millis){now+=millis;}
    }
    private static final class HttpProblem extends IOException {
        final String status;
        HttpProblem(String status,String message){super(message);this.status=status;}
    }
    private static final class DanmakuPrefs {
        static boolean enabled=true;
        static boolean enabled(Object app){return enabled;}
    }
    private static final class DanmakuSources {
        static final String VERSION="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        static int writes;
        static boolean persist=true,lastEnabled;
        static int fixtureCount=1;
        static List<Source> saved=new ArrayList<>();
        static final class Source {
            String url,name;
            Source(String url,String name){this.url=url;this.name=name;}
            Source(String url,String name,String id,String secret){this(url,name);}
            String host(){return "fixture.invalid";}
        }
        static List<Source> list(Object app){
            List<Source> fixture=new ArrayList<>();
            for(int i=0;i<fixtureCount;i++)fixture.add(new Source(
                    "https://fixture.invalid/api?left=1&right=%22",
                    "fixture & <source> \"quoted\" 'single'"));
            return fixture;
        }
        static String configurationVersion(Object app){return VERSION;}
        static boolean replaceChecked(Object app,List<Source> rows,boolean enabled,String version){
            if(!VERSION.equals(version))throw new IllegalStateException("fixture conflict");
            List<DanmakuSourceBatch.Entry> entries=new ArrayList<>();
            for(Source row:rows)entries.add(new DanmakuSourceBatch.Entry(row.url,row.name));
            List<DanmakuSourceBatch.Entry> valid=DanmakuSourceBatch.validate(entries);
            if(!persist)return false;
            saved.clear();
            for(DanmakuSourceBatch.Entry row:valid)saved.add(new Source(row.url,row.name));
            lastEnabled=enabled;writes++;return true;
        }
        static boolean addChecked(Object app,Source source){
            if(!persist)return false;
            saved= new ArrayList<>(Arrays.asList(source));writes++;return true;
        }
    }
    private static final class Store { Server server(String id){return new Server();} }
    private static final class Server { String label(){return "fixture & <line>";} }
    private interface Checked { void run()throws Exception; }
    private static void check(boolean result,String label){
        if(!result)throw new AssertionError(label);
        System.out.println("PASS "+label);
    }
    private static void invalid(Checked action)throws Exception{
        try{action.run();}catch(IllegalArgumentException expected){return;}
        throw new AssertionError("invalid query accepted");
    }
    private static void gone(Checked action)throws Exception{
        try{action.run();}catch(HttpProblem expected){
            if(!"410 Gone".equals(expected.status))throw new AssertionError("expected 410 Gone");
            return;
        }
        throw new AssertionError("closed session accepted");
    }
    private static void problem(Checked action,String status)throws Exception{
        try{action.run();}catch(HttpProblem expected){
            if(!status.equals(expected.status))throw new AssertionError("unexpected HTTP status");
            return;
        }
        throw new AssertionError("expected HTTP rejection");
    }
    private static Map<String,String> batch(){
        Map<String,String> fields=new HashMap<>();
        fields.put("mode","danmaku");fields.put("batch","1");
        fields.put("version",DanmakuSources.VERSION);fields.put("enabled","1");
        for(int i=0;i<5;i++){fields.put("name"+i,"");fields.put("url"+i,"");}
        fields.put("name0","fixture source");fields.put("url0","https://batch.invalid/api/v2");
        return fields;
    }
    private static String repeat(char value,int count){
        char[] chars=new char[count];Arrays.fill(chars,value);return new String(chars);
    }
    public static void main(String[] args)throws Exception{
        invalid(()->LanSearchPairing.query(null));
        invalid(()->LanSearchPairing.query(" \t\r\n\u3000 "));
        check("电影 演员".equals(LanSearchPairing.query(" \u3000电影\t  演员\n")),"Unicode whitespace normalizes");
        check(LanSearchPairing.query(repeat('q',80)).length()==80,"80-character query accepted");
        invalid(()->LanSearchPairing.query(repeat('q',81)));
        invalid(()->LanSearchPairing.query("a"+(char)0+"b"));
        invalid(()->LanSearchPairing.query(new String(new char[]{(char)0xd800})));
        String emoji=new String(Character.toChars(0x1f50e));
        check(emoji.equals(LanSearchPairing.query(emoji)),"supplementary characters preserved");
        check(true,"empty overlong control and malformed queries rejected");
        LanSearchPairing.Attempt attempt=new LanSearchPairing.Attempt();
        String first=attempt.begin();
        check(attempt.consume("other","ignored")==null&&attempt.pending(),"foreign result retains pending session");
        check("query".equals(attempt.consume(first," query "))&&!attempt.pending(),"matching result consumed once");
        check(attempt.consume(first,"duplicate")==null,"duplicate result ignored");
        String cancelled=attempt.begin();attempt.cancel();
        check(attempt.consume(cancelled,"ignored")==null&&!attempt.pending(),"cancelled result ignored");
        String stale=attempt.begin(),current=attempt.begin();
        check(!stale.equals(current)&&attempt.consume(stale,"stale")==null,"previous launch result ignored");
        invalid(()->attempt.consume(current," "));
        check(!attempt.pending(),"invalid matching result also consumes its attempt");
        LanPairingHostTest server=new LanPairingHostTest();
        Map<String,String> fields=new HashMap<>();fields.put("query"," ");
        invalid(()->server.submitSearch(fields));
        check(!server.consumed,"empty form leaves server session unused");
        fields.put("query",repeat('q',81));invalid(()->server.submitSearch(fields));
        check(!server.consumed,"overlong form leaves server session unused");
        server.requireActive();
        long openedAt=SystemClock.elapsedRealtime();
        SystemClock.advance(24L*60*60*1000);
        check(SystemClock.elapsedRealtime()-openedAt==86400000L,"host clock advances by one day");
        server.requireActive();
        check(!server.stopped&&!server.consumed,"unused uncancelled session remains active after one day");
        fields.put("query","  电影\t演员  ");server.submitSearch(fields);
        check(server.consumed&&"电影 演员".equals(server.submittedSearch),"valid search after one day consumes server session");
        gone(()->server.requireActive());
        gone(()->server.submitSearch(fields));
        check("电影 演员".equals(server.submittedSearch),"consumed session rejects active check and duplicate submission with 410");
        SystemClock.advance(86400000L);
        gone(()->server.requireActive());
        gone(()->server.submitSearch(fields));
        check(true,"elapsed time does not reopen a consumed session");
        LanPairingHostTest cancelledServer=new LanPairingHostTest();
        cancelledServer.requireActive();
        cancelledServer.close();
        gone(()->cancelledServer.requireActive());
        gone(()->cancelledServer.submitSearch(fields));
        check(cancelledServer.stopped&&!cancelledServer.consumed&&cancelledServer.submittedSearch.isEmpty()
                &&cancelledServer.token.isEmpty()&&cancelledServer.main.callbacksRemoved,
                "real close rejects active check and search submission with 410");
        SystemClock.advance(86400000L);
        gone(()->cancelledServer.requireActive());
        gone(()->cancelledServer.submitSearch(fields));
        check(true,"elapsed time does not reopen a cancelled session");
        LanPairingHostTest listenerServer=new LanPairingHostTest();
        long listeningAt=SystemClock.elapsedRealtime();
        listenerServer.serve();
        check(SystemClock.elapsedRealtime()-listeningAt==86400000L,
                "real serve loop survives one day of synthetic accept timeouts");
        check(!listenerServer.listenerFailed&&!listenerServer.stopped&&listenerServer.consumed
                &&listenerServer.handled==1025&&"loop fixture".equals(listenerServer.submittedSearch),
                "real serve loop handles 1025 synthetic requests until successful consumption");
        LanPairingHostTest batchServer=new LanPairingHostTest();
        Map<String,String> batchFields=batch();
        batchFields.put("version",repeat('b',64));
        problem(()->batchServer.addDanmaku(batchFields),"409 Conflict");
        check(!batchServer.consumed&&DanmakuSources.writes==0,
                "stale danmaku batch version rejects without consumption or write");
        batchFields.put("version","invalid");
        invalid(()->batchServer.addDanmaku(batchFields));
        batchFields.put("version",DanmakuSources.VERSION);
        batchFields.put("batch","2");invalid(()->batchServer.addDanmaku(batchFields));
        batchFields.put("batch","1");
        batchFields.put("enabled","0");invalid(()->batchServer.addDanmaku(batchFields));
        batchFields.put("enabled","1");
        check(!batchServer.consumed&&DanmakuSources.writes==0,
                "invalid version batch marker and enabled reject without write");
        batchFields.put("name5","overflow");
        invalid(()->batchServer.addDanmaku(batchFields));batchFields.remove("name5");
        batchFields.put("url5","https://overflow.invalid");
        invalid(()->batchServer.addDanmaku(batchFields));batchFields.remove("url5");
        check(!batchServer.consumed&&DanmakuSources.writes==0,
                "unknown name5 and url5 reject without consumption or write");
        batchFields.put("url0","");invalid(()->batchServer.addDanmaku(batchFields));
        check(!batchServer.consumed&&DanmakuSources.writes==0,
                "named empty danmaku URL rejects without consumption or write");
        batchFields.put("url0","https://batch.invalid/api/v2");
        DanmakuSources.persist=false;
        try{batchServer.addDanmaku(batchFields);throw new AssertionError("failed storage accepted");}
        catch(IOException expected){}
        check(!batchServer.consumed&&DanmakuSources.writes==0,
                "danmaku batch persistence failure leaves pairing unused");
        DanmakuSources.persist=true;
        batchServer.addDanmaku(batchFields);
        check(batchServer.consumed&&DanmakuSources.writes==1&&DanmakuSources.lastEnabled
                &&DanmakuSources.saved.size()==1
                &&"https://batch.invalid/api/v2".equals(DanmakuSources.saved.get(0).url),
                "valid danmaku batch saves configuration then consumes pairing");
        gone(()->batchServer.addDanmaku(batchFields));
        check(DanmakuSources.writes==1,"consumed danmaku batch cannot write twice");
        LanPairingHostTest emptyBatchServer=new LanPairingHostTest();
        Map<String,String> emptyBatch=batch();emptyBatch.put("name0","");emptyBatch.put("url0","");
        emptyBatch.remove("enabled");emptyBatchServer.addDanmaku(emptyBatch);
        check(emptyBatchServer.consumed&&!DanmakuSources.lastEnabled&&DanmakuSources.saved.isEmpty(),
                "empty disabled danmaku batch is a valid complete replacement");
        LanPairingHostTest legacyServer=new LanPairingHostTest();
        Map<String,String> legacyFields=new HashMap<>();
        legacyFields.put("name","legacy source");legacyFields.put("url","https://legacy.invalid");
        legacyServer.addDanmaku(legacyFields);
        check(legacyServer.consumed&&DanmakuSources.saved.size()==1
                &&"https://legacy.invalid".equals(DanmakuSources.saved.get(0).url),
                "legacy single-source danmaku POST remains compatible");
        LanPairingHostTest oversizedForm=new LanPairingHostTest();oversizedForm.mode="danmaku";
        DanmakuSources.fixtureCount=6;
        String blockedPage=oversizedForm.formPage();
        check(blockedPage.contains("<button type=submit disabled>")
                &&blockedPage.contains("不会被截断")&&!blockedPage.contains("name=name0"),
                "over-five saved sources block form submission instead of truncating configuration");
        DanmakuSources.fixtureCount=1;
        for(String name:new String[]{"server","danmaku","line","webdav","search"}){
            server.mode=name;
            String page=server.formPage();
            System.out.println("FORM "+name+" "+Base64.getEncoder().encodeToString(page.getBytes(StandardCharsets.UTF_8)));
        }
    }
'''
    harness += constants + "\n" + active + submit + danmaku + serve + close_quiet + close + form + helpers + "\n}\n"
    # Keep generated host sources under the checked-out workspace. Sandboxed Windows
    # agents may read the system temp root but have no write grant for its child folders.
    host_work = pathlib.Path(os.environ.get("BP_PAIRING_TEST_TMP", root / ".tmp" / "lan-pairing-host"))
    host_work.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="run-", dir=str(host_work)) as directory:
        target = pathlib.Path(directory) / "LanPairingHostTest.java"
        target.write_text(harness, encoding="utf-8")
        result = subprocess.run([javac, "--release", "8", "-encoding", "UTF-8", "-d", directory,
                                 str(java_source / "LanSearchPairing.java"),
                                 str(java_source / "DanmakuSourceBatch.java"), str(target)],
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=30)
        if not report.check(result.returncode == 0, "search contract and real form fragments compile"):
            return report.finish()
        result = subprocess.run([java, "-cp", directory, "com.yamada.embypocket.LanPairingHostTest"],
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=15)
        # The host fixture emits only fixed labels and known fixture HTML, never live values.
        output = result.stdout.decode("utf-8", errors="replace")
        for line in output.splitlines():
            if line.startswith("PASS "):
                report.check(True, line[5:])
        if not report.check(result.returncode == 0, "Java one-shot and validation contracts execute"):
            return report.finish()
        forms = {}
        for line in output.splitlines():
            if line.startswith("FORM "):
                unused, mode, encoded = line.split(" ", 2)
                forms[mode] = base64.b64decode(encoded)
        report.check(set(forms) == {"server", "danmaku", "line", "webdav", "search"},
                     "all five form modes rendered from real Java")
        for mode, body in forms.items():
            unused_action, inputs = extract_form(body, "http://127.0.0.1:8080/pair/host-fixture-token", mode)
            report.check(True, mode + " HTML has one valid token-bound form")
            if mode == "danmaku":
                report.check(inputs["name0"]["value"] == 'fixture & <source> "quoted" \'single\''
                             and inputs["url0"]["value"] == "https://fixture.invalid/api?left=1&right=%22"
                             and all(not inputs[prefix + str(index)]["value"]
                                     for index in range(1, 5) for prefix in ("name", "url")),
                             "danmaku prefill preserves escaped values and leaves four blank rows")
                report.check(b"&lt;source&gt;" in body and b"&amp;" in body
                             and b"&quot;quoted&quot;" in body,
                             "danmaku prefill escapes HTML attribute characters")
                payload, marker, expected = invalid_payload(inputs, mode, "http://validation.invalid", "")
                report.check(payload["name0"] == marker and not payload["url0"]
                             and all(not payload[prefix + str(index)]
                                     for index in range(1, 5) for prefix in ("name", "url"))
                             and payload["version"] == inputs["version"]["value"]
                             and payload["batch"] == "1" and "name" not in payload and "url" not in payload
                             and expected == "请填写弹幕接口地址",
                             "invalid danmaku payload clears prefill and targets the missing URL rule")
                report.check(inputs["enabled"]["checked"]
                             and inputs["version"]["value"] == "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                             "danmaku form carries fixture version and saved global enabled state")
                for extra in (b'<input name=name5>', b'<input name=url5>'):
                    try:
                        extract_form(body.replace(b"</form>", extra + b"</form>"),
                                     "http://127.0.0.1:8080/pair/host-fixture-token", mode)
                    except SmokeError:
                        report.check(True, "danmaku form parser rejects an out-of-range source field")
                    else:
                        report.check(False, "danmaku form parser rejects an out-of-range source field")
            if mode == "webdav":
                report.check(inputs["directory"]["value"] == "/BP-PLAYER" and b'\\"' not in body,
                             "WebDAV default directory has no escaped quote artifacts")
    return report.finish()


def parse_args():
    parser = RedactedParser(prog="lan_pairing_smoke.py", description=__doc__,
                            formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("pairing_url", nargs="?", metavar="PAIRING_URL",
                        help="base pairing URL; alternatively LAN_PAIRING_URL")
    parser.add_argument("--base-url", dest="base_url_option", metavar="PAIRING_URL")
    parser.add_argument("--mode", choices=("server", "danmaku", "line", "webdav", "search"),
                        default=os.environ.get("LAN_PAIRING_MODE"))
    parser.add_argument("--route-url", default=os.environ.get("LAN_PAIRING_ROUTE_URL", "http://validation.invalid:8096"),
                        metavar="HTTP_URL", help="syntactically valid address used to form the invalid test")
    parser.add_argument("--route-path", default=os.environ.get("LAN_PAIRING_ROUTE_PATH", ""), metavar="PATH")
    parser.add_argument("--server-id", default=os.environ.get("LAN_PAIRING_SERVER_ID", ""), metavar="ID",
                        help="optional operator context; the TV session already binds the line target")
    parser.add_argument("--origin", default=os.environ.get("LAN_PAIRING_ORIGIN", ""), metavar="ORIGIN",
                        help="optional TV Origin for a forwarded pairing connection")
    parser.add_argument("--consume-search", action="store_true",
                        help="submit a fixed smoke query and check one-use closure")
    parser.add_argument("--expect-closed", action="store_true",
                        help="check a previously cancelled TV QR without reopening it")
    parser.add_argument("--self-test", action="store_true", help="offline host checks only")
    parser.add_argument("--java-home", default=os.environ.get("JAVA_HOME", ""), metavar="PATH",
                        help="local JDK for offline self-test")
    parser.add_argument("--timeout", type=float, default=5.0, metavar="SECONDS")
    parser.add_argument("--max-body", type=int, default=65536, metavar="BYTES")
    args = parser.parse_args()
    if args.self_test:
        if args.consume_search or args.expect_closed:
            parser.error("offline and live test modes conflict")
        return args
    if args.consume_search and (args.mode != "search" or args.expect_closed):
        parser.error("consume-search requires an open search session")
    if args.pairing_url and args.base_url_option:
        parser.error("duplicate pairing URL")
    args.base_url = args.base_url_option or args.pairing_url or os.environ.get("LAN_PAIRING_URL", "")
    try:
        parsed = http_address(args.base_url)
        route = http_address(args.route_url)
        if args.origin:
            origin = http_address(args.origin)
            if origin.path not in ("", "/") or origin.query:
                raise SmokeError("invalid pairing input")
            args.origin = urllib.parse.urlunsplit((origin.scheme, origin.netloc, "", "", ""))
        if (not parsed.path.startswith("/pair/") or not parsed.path[len("/pair/"):]
                or "/" in parsed.path[len("/pair/"):] or parsed.query or route.query
                or len(args.route_url) > 1900 or len(args.route_path) > 2048):
            raise SmokeError("invalid pairing input")
    except SmokeError:
        parser.error("invalid pairing input")
    if (args.mode not in ("server", "danmaku", "line", "webdav", "search")
            or not math.isfinite(args.timeout) or not 0 < args.timeout <= 30
            or not 1024 <= args.max_body <= 1048576):
        parser.error("invalid test bounds")
    return args


def main():
    args = parse_args()
    report = Report()
    try:
        return run_self_tests(args, report) if args.self_test else run(args, report)
    except SmokeError as error:
        report.check(False, str(error))
    except KeyboardInterrupt:
        report.check(False, "interrupted")
    except Exception:
        # Intentionally suppress exception text/tracebacks: urllib may attach a token-bearing URL.
        report.check(False, "unexpected harness failure (details redacted)")
    return report.finish()


if __name__ == "__main__":
    sys.exit(main())
