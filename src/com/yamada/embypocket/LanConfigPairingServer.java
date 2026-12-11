package com.yamada.embypocket;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Page-scoped, token-gated HTTP pairing server for the TV's local configuration page. */
final class LanConfigPairingServer implements Closeable {
    static final String MODE_SERVER="server";
    static final String MODE_DANMAKU="danmaku";
    static final String MODE_LINE="line";
    static final String MODE_WEBDAV="webdav";
    static final String MODE_SEARCH="search";

    interface Listener {
        void onReady(String url);
        void onResult(boolean ok,String message);
        void onSearch(String query);
        void onStopped(String message);
    }

    private static final int MAX_HEADER_BYTES=8192;
    private static final int MAX_BODY_BYTES=16384;
    private static final int MAX_DANMAKU_BODY_BYTES=65536;
    private static final long REQUEST_TIMEOUT_MS=12000L;

    /** A client error affects this request, never the listener's lifecycle. */
    private static final class HttpProblem extends IOException {
        final String status;
        HttpProblem(String status,String message){super(message);this.status=status;}
    }
    private static final class HeaderBudget { int remaining=MAX_HEADER_BYTES; }

    private final Context app;
    private final Store store;
    private final String mode;
    private final String serverId;
    private final Listener listener;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final SecureRandom random=new SecureRandom();
    // No network work runs under this gate. close() and the final storage commit share it.
    private final Object commitGate=new Object();
    private volatile boolean stopped,consumed;
    private volatile ServerSocket listenerSocket;
    private volatile Socket activeClient;
    private volatile Thread thread;
    private long requestDeadline;
    private volatile String token="",pairUrl="",allowedOrigin="";
    private String submittedSearch="";

    LanConfigPairingServer(Context context,Store store,String mode,String serverId,Listener listener){
        app=context.getApplicationContext();this.store=store;this.mode=mode;
        this.serverId=serverId==null?"":serverId;this.listener=listener;
    }

    void start(){
        synchronized(commitGate){
            if(thread!=null||stopped)return;
            thread=new Thread(this::serve,"lan-config-pairing");thread.setDaemon(true);thread.start();
        }
    }

    String pairUrl(){return pairUrl;}

    private void serve(){
        ServerSocket server=null;
        try{
            if(stopped)return;
            InetAddress address=localIpv4();
            if(address==null)throw new IOException("未找到已连接的局域网 IPv4 地址");
            server=new ServerSocket();server.setReuseAddress(true);
            // Keep the existing ADB forwarding path; advertise only the selected LAN address.
            server.bind(new java.net.InetSocketAddress(0),8);
            server.setSoTimeout(1000);
            synchronized(commitGate){
                if(stopped)return;
                listenerSocket=server;token=randomToken();
                allowedOrigin="http://"+address.getHostAddress()+":"+server.getLocalPort();
                pairUrl=allowedOrigin+"/pair/"+token;
            }
            postReady(pairUrl);
            boolean listenerFailed=false;
            while(!stopped&&!consumed){
                Socket client;
                try{client=server.accept();}
                catch(java.net.SocketTimeoutException ignored){continue;}
                catch(IOException e){if(!stopped){listenerFailed=true;postStopped("局域网监听已中断，请重新打开二维码");}break;}
                synchronized(commitGate){
                    if(stopped||consumed){closeQuiet(client);break;}
                    activeClient=client;
                    requestDeadline=SystemClock.elapsedRealtime()+REQUEST_TIMEOUT_MS;
                }
                try{handle(client);}
                catch(HttpProblem e){respondError(client,e.status,e.getMessage());}
                catch(java.net.SocketTimeoutException e){respondError(client,"408 Request Timeout","请求超时，请重新提交");}
                catch(IOException e){respondError(client,"400 Bad Request","请求未完整接收，请重新提交");}
                catch(Exception e){respondError(client,"500 Internal Server Error","电视配对服务处理失败，请重新提交");}
                finally{
                    synchronized(commitGate){if(activeClient==client)activeClient=null;}
                    closeQuiet(client);
                }
            }

        }catch(Exception e){
            postStopped(message(e,"无法启动局域网配对服务"));
        }finally{
            synchronized(commitGate){listenerSocket=null;activeClient=null;token="";pairUrl="";}
            closeQuiet(server);
        }
    }

    private void respondError(Socket client,String status,String message){
        // Error pages never disclose a bearer URL, even before path/origin authentication.
        if(stopped)return;
        try{write(client,status,page(message,""));}catch(IOException ignored){}
    }
    private void requireActive()throws HttpProblem{
        if(stopped||consumed)
            throw new HttpProblem("410 Gone","配对已完成或电视页面已关闭，请重新打开电视配对页");
    }

    private void handle(Socket socket)throws IOException{
        BufferedInputStream input=new BufferedInputStream(socket.getInputStream());
        HeaderBudget budget=new HeaderBudget();
        String request=readLine(input,budget,socket);
        if(request==null)return;
        String[] first=request.split(" ",-1);
        if(first.length!=3||first[0].isEmpty()||first[1].isEmpty()
                ||(!"HTTP/1.1".equals(first[2])&&!"HTTP/1.0".equals(first[2])))
            throw new HttpProblem("400 Bad Request","请求格式无效");
        String method=first[0],path=first[1];
        Map<String,String> headers=new HashMap<>();
        while(true){
            String line=readLine(input,budget,socket);
            if(line==null)throw new HttpProblem("400 Bad Request","HTTP 请求头不完整");
            if(line.isEmpty())break;
            int colon=line.indexOf(':');
            if(colon<=0)throw new HttpProblem("400 Bad Request","HTTP 请求头格式无效");
            String key=line.substring(0,colon).toLowerCase(Locale.ROOT);
            if(!key.matches("[!#$%&'*+.^_`|~0-9a-z-]+")||headers.containsKey(key))
                throw new HttpProblem("400 Bad Request","HTTP 请求头重复或无效");
            headers.put(key,line.substring(colon+1).trim());
        }
        boolean pairPath=("/pair/"+token).equals(path),apiPath=("/api/"+token).equals(path);
        if(!pairPath&&!apiPath)throw new HttpProblem("404 Not Found","配对地址无效，请扫描电视上的二维码");
        String origin=headers.get("origin");
        if(origin!=null&&!origin.equals(allowedOrigin))
            throw new HttpProblem("403 Forbidden","页面来源无效，请重新扫描电视上的二维码");
        requireActive();
        if("GET".equals(method)){ write(socket,"200 OK",formPage());return;}
        if(!apiPath||!"POST".equals(method))
            throw new HttpProblem("405 Method Not Allowed","此页面仅接受配置提交");
        if(headers.containsKey("transfer-encoding"))
            throw new HttpProblem("400 Bad Request","此接口使用 Content-Length，不接受分块请求");
        if(headers.containsKey("expect"))
            throw new HttpProblem("417 Expectation Failed","请直接提交完整表单");
        String type=headers.get("content-type");
        if(type==null||!"application/x-www-form-urlencoded".equalsIgnoreCase(type.split(";",2)[0].trim()))
            throw new HttpProblem("415 Unsupported Media Type","提交格式无效");
        String declared=headers.get("content-length");
        if(declared==null)throw new HttpProblem("411 Length Required","缺少提交内容长度");
        if(!declared.matches("[0-9]+"))throw new HttpProblem("400 Bad Request","提交内容长度无效");
        int length;
        try{length=Integer.parseInt(declared);}
        catch(NumberFormatException e){throw new HttpProblem("413 Payload Too Large","提交内容超出限制");}
        int bodyLimit=MODE_DANMAKU.equals(mode)?MAX_DANMAKU_BODY_BYTES:MAX_BODY_BYTES;
        if(length>bodyLimit)throw new HttpProblem("413 Payload Too Large","提交内容超出限制");
        Map<String,String> values=parseForm(decodeUtf8(readExact(input,length,socket)));
        if(!mode.equals(values.get("mode")))throw new HttpProblem("400 Bad Request","配置类型与当前配对页不一致");
        requireActive();
        final String result;
        try{result=apply(values);}
        catch(HttpProblem e){throw e;}
        catch(IllegalArgumentException e){
            String error=message(e,"请检查填写内容");postResult(false,error);
            throw new HttpProblem("400 Bad Request",error);
        }catch(Exception e){
            postResult(false,"配置保存失败，请检查内容后重试");
            throw new HttpProblem("500 Internal Server Error","配置保存失败，请检查内容后重试");
        }
        // Finish the HTTP reply before search closes this Activity and its client socket.
        // A committed result still reaches the TV if the phone disconnects while reading it.
        try{write(socket,"200 OK",page(result,""));}
        finally{
            if(MODE_SEARCH.equals(mode))postSearch(submittedSearch);
            else postResult(true,result);
        }
    }

    private String apply(Map<String,String> fields)throws Exception{
        if(MODE_SEARCH.equals(mode))return submitSearch(fields);
        if(MODE_SERVER.equals(mode))return addServer(fields);
        if(MODE_DANMAKU.equals(mode))return addDanmaku(fields);
        if(MODE_LINE.equals(mode))return addLine(fields);
        if(MODE_WEBDAV.equals(mode))return saveWebDav(fields);
        throw new IllegalArgumentException("不支持的配置类型");
    }

    private String submitSearch(Map<String,String> fields)throws HttpProblem{
        String query=LanSearchPairing.query(fields.get("query"));
        synchronized(commitGate){
            requireActive();
            submittedSearch=query;
            consumed=true;
        }
        return "搜索词已发送到电视，电视正在搜索。";
    }

    private String addServer(Map<String,String> fields)throws Exception{
        String name=trim(fields.get("name")),raw=trim(fields.get("url"));
        String username=trim(fields.get("username")),password=value(fields.get("password"));
        if(raw.isEmpty())throw new IllegalArgumentException("请填写服务器地址");
        if(username.isEmpty())throw new IllegalArgumentException("请填写用户名");
        if(raw.length()>2048||name.length()>96||username.length()>256||password.length()>1024)
            throw new IllegalArgumentException("字段长度超出限制");
        ServerAddress.Address address=ServerAddress.parse(raw,true);
        if(ServerBlock.blocked(address.origin()))throw new IllegalArgumentException(ServerBlock.message());
        Server target=new Server();target.id=UUID.randomUUID().toString().replace("-","");
        target.url=address.origin();target.path=address.path;target.name=name.isEmpty()?address.host:name;
        target.username=username;target.password=password;target.passwordStored=true;
        target.notes=trim(fields.get("notes"));target.autoFailover="1".equals(fields.get("autoFailover"));
        target.insecure="1".equals(fields.get("insecure"));target.userAgent=PlaybackUa.current();
        JSONObject login=EmbyApi.login(target,username,password);
        if(login==null||!login.optBoolean("ok",false))throw new IllegalArgumentException("登录失败，请检查服务器地址与账号密码");
        if(target.name==null||target.name.trim().isEmpty())target.name=target.label();
        synchronized(commitGate){
            requireActive();
            synchronized(store){
                requireActive();
                if(!store.putServerChecked(target,true))throw new IOException("server persistence failed");
                consumed=true;
            }
        }
        return "服务器“"+safeText(target.name)+"”已登录并保存到电视。";
    }

    private String addDanmaku(Map<String,String> fields)throws Exception{
        if(fields.containsKey("batch"))return replaceDanmaku(fields);
        String raw=trim(fields.get("url")),name=trim(fields.get("name"));
        if(raw.isEmpty())throw new IllegalArgumentException("请填写弹幕接口地址");
        if(raw.length()>2048||name.length()>96)throw new IllegalArgumentException("字段长度超出限制");
        URI uri;
        try{uri=new URI(raw);}catch(Exception e){throw new IllegalArgumentException("弹幕接口地址格式无效");}
        String scheme=uri.getScheme()==null?"":uri.getScheme().toLowerCase(Locale.ROOT);
        if((!"http".equals(scheme)&&!"https".equals(scheme))||uri.getHost()==null||uri.getUserInfo()!=null||uri.getFragment()!=null)
            throw new IllegalArgumentException("弹幕接口必须是完整 HTTP(S) 地址");
        String normalized=uri.toASCIIString();
        int port=uri.getPort();
        if(port==0||port>65535||port< -1||uri.getRawAuthority().endsWith(":"))
            throw new IllegalArgumentException("端口必须为 1–65535");
        DanmakuSources.Source source=new DanmakuSources.Source(normalized,name,"","");
        synchronized(commitGate){
            requireActive();
            synchronized(DanmakuSources.class){
                requireActive();
                if(!DanmakuSources.addChecked(app,source))throw new IOException("danmaku persistence failed");
                consumed=true;
            }
        }
        return "弹幕源“"+safeText(name.isEmpty()?source.host():name)+"”已保存。";
    }

    private String replaceDanmaku(Map<String,String> fields)throws Exception{
        if(!"1".equals(fields.get("batch")))throw new IllegalArgumentException("弹幕配置提交格式无效");
        for(String key:fields.keySet()){
            if("mode".equals(key)||"batch".equals(key)||"version".equals(key)||"enabled".equals(key))continue;
            if(!key.matches("(name|url)[0-4]"))throw new IllegalArgumentException("弹幕源最多 5 个，字段无效");
        }
        String version=trim(fields.get("version"));
        if(!version.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("配置版本无效，请重新扫描二维码");
        String enabled=fields.get("enabled");
        if(enabled!=null&&!"1".equals(enabled))throw new IllegalArgumentException("弹幕开关无效");
        List<DanmakuSources.Source> sources=new ArrayList<>();
        for(int i=0;i<5;i++){
            String name=trim(fields.get("name"+i)),url=trim(fields.get("url"+i));
            if(name.isEmpty()&&url.isEmpty())continue;
            if(url.isEmpty())throw new IllegalArgumentException("请填写弹幕接口地址");
            sources.add(new DanmakuSources.Source(url,name,"",""));
        }
        synchronized(commitGate){
            requireActive();
            try{
                if(!DanmakuSources.replaceChecked(app,sources,"1".equals(enabled),version))
                    throw new IOException("danmaku persistence failed");
            }catch(IllegalStateException conflict){
                throw new HttpProblem("409 Conflict","电视上的弹幕配置已更改，请刷新手机页面后重新填写");
            }
            consumed=true;
        }
        return "弹幕配置已同步到电视，共 "+sources.size()+" 个源，弹幕"+("1".equals(enabled)?"已启用":"已关闭")+"。";
    }

    private String addLine(Map<String,String> fields)throws Exception{
        String name=trim(fields.get("name")),raw=trim(fields.get("url")),path=trim(fields.get("path"));
        boolean reverse="1".equals(fields.get("reverseProxy"));
        if(raw.isEmpty())throw new IllegalArgumentException("请填写备用线路地址");
        if(raw.length()>2048||name.length()>96||path.length()>2048)throw new IllegalArgumentException("字段长度超出限制");
        ServerLineAddress address=ServerLineAddress.parse(raw,path,raw.toLowerCase(Locale.ROOT).startsWith("https://"));
        if(ServerBlock.blocked(address.origin)||ServerBlock.blocked(address.path))throw new IllegalArgumentException(ServerBlock.message());
        Server.Line line=new Server.Line();line.id=UUID.randomUUID().toString().replace("-","");
        line.name=name.isEmpty()?"备用线路":name;line.url=address.origin;line.path=address.path;
        line.reverseProxy=reverse;line.latencyMs=-1;
        synchronized(commitGate){
            requireActive();
            synchronized(store){
                requireActive();
                // Re-read only at commit: never restore a deleted account or stale credentials.
                Server live=store.server(serverId);
                if(live==null)throw new IllegalArgumentException("目标服务器已删除，请重新打开扫码配置");
                if(ServerBlock.blocked(live))throw new IllegalArgumentException(ServerBlock.message());
                if(live.lines==null)live.lines=new ArrayList<>();
                Server candidate=Server.fromJson(live.toJson());candidate.lines.add(line);candidate.activeLineId=line.id;
                String nextRoot=candidate.root();
                Server primary=Server.fromJson(live.toJson());primary.activeLineId="";
                if(nextRoot.equals(primary.root()))throw new IllegalArgumentException("备用线路与主线路重复");
                for(Server.Line existing:live.lines){
                    Server copy=Server.fromJson(live.toJson());copy.activeLineId=existing.id;
                    if(nextRoot.equals(copy.root()))throw new IllegalArgumentException("已有相同入口和路径的线路");
                }
                live.lines.add(line);
                if(!store.putServerChecked(live,false))throw new IOException("line persistence failed");
                consumed=true;
                return "已为“"+safeText(live.label())+"”添加备用线路“"+safeText(line.name)+"”。";
            }
        }
    }

    private String saveWebDav(Map<String,String> fields)throws Exception{
        String raw=trim(fields.get("url")),username=trim(fields.get("username"));
        String password=value(fields.get("password")),directory=trim(fields.get("directory"));
        if(raw.isEmpty())throw new IllegalArgumentException("请填写 WebDAV 地址");
        if(raw.length()>2048||username.length()>256||password.length()>1024||directory.length()>256)
            throw new IllegalArgumentException("字段长度超出限制");
        URI uri;
        try{uri=new URI(raw);}catch(Exception e){throw new IllegalArgumentException("WebDAV 地址格式无效");}
        String scheme=uri.getScheme()==null?"":uri.getScheme().toLowerCase(Locale.ROOT);
        if((!"http".equals(scheme)&&!"https".equals(scheme))||uri.getHost()==null
                ||uri.getUserInfo()!=null||uri.getFragment()!=null||uri.getQuery()!=null)
            throw new IllegalArgumentException("WebDAV 地址必须是完整 HTTP(S) 服务地址，账号密码请填写在下方");
        int port=uri.getPort();
        if(port==0||port>65535||port< -1||uri.getRawAuthority().endsWith(":"))
            throw new IllegalArgumentException("WebDAV 端口必须为 1–65535");
        if(directory.isEmpty())directory="/BP-PLAYER";
        if(!directory.startsWith("/"))directory="/"+directory;
        if(directory.indexOf((char)92)>=0||directory.indexOf((char)13)>=0||directory.indexOf((char)10)>=0)
            throw new IllegalArgumentException("WebDAV 目录路径无效");
        for(String component:directory.split("/"))
            if(".".equals(component)||"..".equals(component))throw new IllegalArgumentException("WebDAV 目录路径无效");
        synchronized(commitGate){
            requireActive();
            if(!WebDav.saveChecked(app,uri.toASCIIString(),username,password,directory))
                throw new IOException("WebDAV 配置未能持久保存");
            consumed=true;
        }
        return "WebDAV 配置已发送到电视。";
    }

    private String formPage(){
        String title,description,fields;
        boolean formBlocked=false;
        if(MODE_SEARCH.equals(mode)){
            title="手机扫码搜索";description="填写关键词后发送，电视会返回原搜索页并开始搜索。";
            fields="<fieldset><legend>搜索内容</legend><label for=query>搜索关键词<input id=query name=query maxlength=80 required autocomplete=off placeholder='电影、剧集或演员'></label></fieldset>";
        }else if(MODE_SERVER.equals(mode)){
            title="添加 Emby 服务器";description="服务器账号只提交给这台电视上的配对服务。登录成功后保存。";
            fields="<fieldset><legend>服务器信息</legend><label for=name>名称（可选）<input id=name name=name maxlength=96></label>"
                    +"<label for=url>服务器 HTTP(S) 地址<input id=url name=url type=url maxlength=2048 required placeholder=\"https://emby.example.com:8096/emby\"></label>"
                    +"<label for=username>用户名<input id=username name=username maxlength=256 required></label>"
                    +"<label for=password>密码<input id=password name=password type=password maxlength=1024></label>"
                    +"<label for=notes>备注（可选）<input id=notes name=notes maxlength=300></label></fieldset><fieldset><legend>连接选项</legend>"
                    +"<label class=check for=autoFailover><input id=autoFailover name=autoFailover type=checkbox value=1>线路故障时自动切换</label>"
                    +"<label class=check for=insecure><input id=insecure name=insecure type=checkbox value=1>跳过失效/自签名证书校验</label></fieldset>";
        }else if(MODE_DANMAKU.equals(mode)){
            title="弹幕配置";description="最多配置 5 个弹幕源。修改后点同步到电视；清空一组名称和地址即可移除该源。";
            synchronized(DanmakuSources.class){
                List<DanmakuSources.Source> sources=DanmakuSources.list(app);
                formBlocked=sources.size()>5;
                StringBuilder config=new StringBuilder("<input type=hidden name=batch value=1><input type=hidden name=version value=\"")
                        .append(escape(DanmakuSources.configurationVersion(app))).append("\">");
                config.append("<fieldset><legend>弹幕功能</legend><label class=check for=enabled><input id=enabled name=enabled type=checkbox value=1")
                        .append(DanmakuPrefs.enabled(app)?" checked":"").append(">启用弹幕功能</label></fieldset>");
                if(formBlocked){
                    config.append("<fieldset><legend>请先整理电视配置</legend><p>已保存的弹幕源超过 5 个，请先在电视源列表中整理后重新扫码。现有配置不会被截断。</p></fieldset>");
                }else for(int i=0;i<5;i++){
                    DanmakuSources.Source source=i<sources.size()?sources.get(i):null;
                    config.append("<fieldset><legend>弹幕源 ").append(i+1).append("</legend><label for=name").append(i)
                            .append(">名称（可选）<input id=name").append(i).append(" name=name").append(i)
                            .append(" maxlength=96 value=\"").append(escape(source==null?"":source.name)).append("\"></label>")
                            .append("<label for=url").append(i).append(">HTTP(S) 接口地址<input id=url").append(i)
                            .append(" name=url").append(i).append(" type=url maxlength=2048 placeholder=\"https://api.example.com\" value=\"")
                            .append(escape(source==null?"":source.url)).append("\"></label></fieldset>");
                }
                fields=config.toString();
            }
        }else if(MODE_WEBDAV.equals(mode)){
            title="配置 WebDAV";description="WebDAV 地址、账号和密码会保存到这台电视；二维码只用于本次局域网配对。";
            fields="<fieldset><legend>WebDAV 连接</legend><label for=url>WebDAV 地址<input id=url name=url type=url maxlength=2048 required placeholder='https://dav.example.com/dav'></label>"
                    +"<label for=username>账号（可留空）<input id=username name=username maxlength=256 autocomplete=username></label>"
                    +"<label for=password>密码（可留空）<input id=password name=password type=password maxlength=1024 autocomplete=current-password></label>"
                    +"<label for=directory>备份目录<input id=directory name=directory maxlength=256 value='/BP-PLAYER'></label></fieldset>";
        }else{
            Server live=store.server(serverId);title="添加备用线路";
            description="服务器："+escape(safeText(live==null?"（已删除）":live.label()))+"。线路与主账号共用登录状态。";
            fields="<fieldset><legend>备用线路</legend><label for=name>线路名称（可选）<input id=name name=name maxlength=96></label>"
                    +"<label for=url>线路 HTTP(S) 地址<input id=url name=url type=url maxlength=2048 required placeholder=\"https://mirror.example.com:8096\"></label>"
                    +"<label for=path>独立路径（可选）<input id=path name=path maxlength=2048 placeholder=\"留空时主线路路径\"></label>"
                    +"<label class=check for=reverseProxy><input id=reverseProxy name=reverseProxy type=checkbox value=1>反向代理入口</label></fieldset>";
        }
        return "<!doctype html><html lang=zh-CN><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1,viewport-fit=cover\">"
                +"<meta name=color-scheme content=light><title>"+title+"</title><style>"
                +"*{box-sizing:border-box}html{width:100%;max-width:100%;min-width:0;overflow-x:hidden;color-scheme:light}body{width:100%;max-width:100%;min-width:0;margin:0;overflow-x:hidden;background:#f4f2ee;color:#1b1c20;font:16px system-ui,-apple-system,sans-serif;-webkit-text-size-adjust:100%}"
                +"main{width:calc(100% - 32px);max-width:568px;min-width:0;margin:0 auto;padding:20px 0 28px;padding-bottom:max(28px,env(safe-area-inset-bottom))}header{min-width:0;padding:4px 2px 18px}.brand{margin:0 0 10px;color:#8c460a;font-size:12px;font-weight:750;letter-spacing:.1em}"
                +"h1{font-size:25px;line-height:1.3;margin:0 0 8px;font-weight:750}p{max-width:100%;margin:0;color:#5a564c;font-size:14px;line-height:1.6;overflow-wrap:anywhere}form{display:grid;grid-template-columns:minmax(0,1fr);width:100%;min-width:0;gap:14px}"
                +"fieldset{display:block;width:100%;max-width:100%;min-width:0;margin:0;padding:8px 16px 4px;border:1px solid #e6e1d8;border-radius:18px;background:#fff;box-shadow:0 3px 14px #32261006}legend{max-width:100%;padding:0 6px;color:#5a564c;font-size:13px;font-weight:700}"
                +"label{min-width:0;max-width:100%;display:block;margin:4px 0 14px;color:#37342e;font-size:14px;font-weight:650}input:not([type=checkbox]){display:block;width:100%;max-width:100%;min-width:0;height:48px;margin-top:7px;padding:0 12px;border:1px solid #ddd7cc;border-radius:11px;background:#faf8f4;color:#1b1c20;font:16px system-ui,-apple-system,sans-serif}"
                +"input::placeholder{color:#8b857a;opacity:1}input:focus-visible,button:focus-visible{outline:3px solid #e7ac6c;outline-offset:3px}input:not([type=checkbox]):focus{border-color:#ba651e;background:#fff}"
                +".check{display:flex;align-items:center;gap:12px;min-height:48px;margin:0;padding:8px 0;font-weight:500;line-height:1.5;cursor:pointer}.check+.check{border-top:1px solid #f0ece5}.check input{flex:0 0 auto;width:21px;height:21px;margin:0;accent-color:#a95415}"
                +"button{width:100%;min-height:50px;margin-top:2px;padding:12px 16px;border:0;border-radius:14px;background:#a95415;color:#fff;font:700 17px system-ui,-apple-system,sans-serif;cursor:pointer;touch-action:manipulation}button:active{background:#8c460a}"
                +"footer{margin-top:16px;padding:0 2px;color:#7d786c;font-size:12px;line-height:1.6}@media(min-width:600px){main{padding-top:32px}}"
                +"</style><main><header><div class=brand>BP PLAYER</div><h1>"+title+"</h1><p>"+description+"</p></header>"
                +"<form method=post action=\"/api/"+token+"\"><input type=hidden name=mode value=\""+mode+"\">"+fields
                +"<button type=submit"+(formBlocked?" disabled":"")+">同步到电视</button></form><footer>二维码在电视配对页保持开启期间持续有效；成功同步后失效。</footer></main></html>";
    }

    private static String page(String message,String retry){
        String link=retry==null||retry.isEmpty()?"":"<p><a href=\""+escape(retry)+"\">返回配置页面</a></p>";
        return "<!doctype html><html lang=zh-CN><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\"><title>BP PLAYER</title>"
                +"<style>body{font:18px system-ui;background:#f3efe8;color:#25211e;padding:24px}main{max-width:640px;margin:24px auto;padding:24px;background:white;border-radius:18px}</style>"
                +"<main><h2>BP PLAYER</h2><p>"+escape(message)+"</p>"+link+"</main></html>";
    }

    private void beforeRead(BufferedInputStream in,Socket socket)throws IOException{
        requireActive();
        long remaining=requestDeadline-SystemClock.elapsedRealtime();
        if(remaining<=0)throw new HttpProblem("408 Request Timeout","请求超时，请重新提交");
        if(in.available()==0)socket.setSoTimeout((int)Math.max(1,Math.min(REQUEST_TIMEOUT_MS,remaining)));
    }
    private String readLine(BufferedInputStream in,HeaderBudget budget,Socket socket)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();boolean cr=false;
        while(true){
            beforeRead(in,socket);int c=in.read();
            if(c<0){
                if(out.size()==0&&!cr)return null;
                throw new HttpProblem("400 Bad Request","HTTP 请求头不完整");
            }
            if(--budget.remaining<0)throw new HttpProblem("431 Request Header Fields Too Large","HTTP 请求头超出限制");
            if(c=='\n'){
                if(!cr)throw new HttpProblem("400 Bad Request","HTTP 请求头换行格式无效");
                return new String(out.toByteArray(),StandardCharsets.ISO_8859_1);
            }
            if(cr||(c<32&&c!='\t'&&c!='\r')||c==127)throw new HttpProblem("400 Bad Request","HTTP 请求头包含无效字符");
            if(c=='\r')cr=true;else out.write(c);
        }
    }
    private byte[] readExact(BufferedInputStream in,int length,Socket socket)throws IOException{
        byte[] bytes=new byte[length];int offset=0;
        while(offset<length){
            beforeRead(in,socket);int n=in.read(bytes,offset,length-offset);
            if(n<0)throw new HttpProblem("400 Bad Request","提交正文不完整");
            offset+=n;
        }
        return bytes;
    }
    private static Map<String,String> parseForm(String raw)throws IOException{
        Map<String,String> out=new HashMap<>();if(raw.isEmpty())return out;
        for(String pair:raw.split("&")){
            int cut=pair.indexOf('=');String key=decode(cut<0?pair:pair.substring(0,cut));
            String value=decode(cut<0?"":pair.substring(cut+1));
            if(out.containsKey(key))throw new HttpProblem("400 Bad Request","提交字段重复");out.put(key,value);
        }
        return out;
    }
    private static String decodeUtf8(byte[] bytes)throws IOException{
        try{return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString();}
        catch(java.nio.charset.CharacterCodingException e){throw new HttpProblem("400 Bad Request","提交内容的 UTF-8 编码无效");}
    }
    private static String decode(String value)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int i=0;i<value.length();i++){
            char c=value.charAt(i);
            if(c=='+')out.write(' ');
            else if(c=='%'){
                if(i+2>=value.length())throw new HttpProblem("400 Bad Request","提交字段编码无效");
                int high=Character.digit(value.charAt(i+1),16),low=Character.digit(value.charAt(i+2),16);
                if(high<0||low<0)throw new HttpProblem("400 Bad Request","提交字段编码无效");
                out.write((high<<4)|low);i+=2;
            }else{
                int count=Character.charCount(value.codePointAt(i));
                byte[] plain=value.substring(i,i+count).getBytes(StandardCharsets.UTF_8);
                out.write(plain,0,plain.length);i+=count-1;
            }
        }
        return decodeUtf8(out.toByteArray());
    }
    private static void write(Socket socket,String status,String html)throws IOException{
        byte[] body=html.getBytes(StandardCharsets.UTF_8);OutputStream out=socket.getOutputStream();
        String headers="HTTP/1.1 "+status+"\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nPragma: no-cache\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'\r\nContent-Length: "+body.length+"\r\nConnection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.ISO_8859_1));out.write(body);out.flush();
    }
    private InetAddress localIpv4()throws SocketException{
        // Android's actual Wi-Fi/Ethernet link wins over interface enumeration (notably VPNs).
        try{
            android.net.ConnectivityManager manager=(android.net.ConnectivityManager)app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if(manager!=null){
                InetAddress active=lanAddress(manager,manager.getActiveNetwork());
                if(active!=null)return active;
                for(android.net.Network network:manager.getAllNetworks()){
                    InetAddress address=lanAddress(manager,network);
                    if(address!=null)return address;
                }
            }
        }catch(RuntimeException ignored){} // Some TV vendors expose only NetworkInterface data.
        Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();if(interfaces==null)return null;
        List<InetAddress> fallback=new ArrayList<>();
        while(interfaces.hasMoreElements()){
            NetworkInterface network=interfaces.nextElement();
            String name=network.getName()==null?"":network.getName().toLowerCase(Locale.ROOT);
            try{if(!network.isUp()||network.isLoopback()||network.isPointToPoint()||network.isVirtual()
                    ||name.startsWith("tun")||name.startsWith("wg")||name.startsWith("ppp")||name.startsWith("rmnet"))continue;}
            catch(Exception ignored){continue;}
            Enumeration<InetAddress> addresses=network.getInetAddresses();
            while(addresses.hasMoreElements()){
                InetAddress address=addresses.nextElement();
                if(!usableIpv4(address))continue;
                if(address.isSiteLocalAddress())return address;fallback.add(address);
            }
        }
        return fallback.isEmpty()?null:fallback.get(0);
    }
    private static InetAddress lanAddress(android.net.ConnectivityManager manager,android.net.Network network){
        if(network==null)return null;
        android.net.NetworkCapabilities caps=manager.getNetworkCapabilities(network);
        if(caps==null||caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
                ||(!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                &&!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)))return null;
        android.net.LinkProperties properties=manager.getLinkProperties(network);
        if(properties!=null)for(android.net.LinkAddress link:properties.getLinkAddresses())
            if(usableIpv4(link.getAddress()))return link.getAddress();
        return null;
    }
    private static boolean usableIpv4(InetAddress address){
        return address instanceof Inet4Address&&!address.isLoopbackAddress()
                &&!address.isLinkLocalAddress()&&!address.isAnyLocalAddress()&&!address.isMulticastAddress();
    }
    private String randomToken(){byte[] bytes=new byte[24];random.nextBytes(bytes);StringBuilder out=new StringBuilder(48);for(byte b:bytes){out.append(String.format(Locale.ROOT,"%02x",b&255));}return out.toString();}
    private static String trim(String value){return value==null?"":value.trim();}
    private static String value(String value){return value==null?"":value;}
    private static String safeText(String value){String s=trim(value);return s.length()>96?s.substring(0,96):s;}
    private static String escape(String value){return value==null?"":value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
    private static String message(Exception error,String fallback){String m=error==null?"":error.getMessage();if(m==null||m.trim().isEmpty())return fallback;return m.length()>180?m.substring(0,180):m;}
    private void postReady(String url){main.post(()->{if(listener!=null&&!stopped)listener.onReady(url);});}
    private void postResult(boolean ok,String message){main.post(()->{if(listener!=null&&!stopped)listener.onResult(ok,message);});}
    private void postSearch(String query){main.post(()->{if(listener!=null&&!stopped)listener.onSearch(query);});}
    private void postStopped(String message){main.post(()->{if(listener!=null&&!stopped)listener.onStopped(message);});}
    private static void closeQuiet(Closeable closeable){if(closeable!=null)try{closeable.close();}catch(Exception ignored){}}
    @Override public void close(){
        ServerSocket server;Socket client;Thread running;
        synchronized(commitGate){
            stopped=true;server=listenerSocket;client=activeClient;running=thread;
            token="";pairUrl="";
        }
        closeQuiet(client);closeQuiet(server);
        if(running!=null)running.interrupt();
        main.removeCallbacksAndMessages(null);
    }
}
