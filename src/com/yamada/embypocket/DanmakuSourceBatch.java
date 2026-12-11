package com.yamada.embypocket;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Offline validation shared by complete source-list editors. No Android or network calls. */
public final class DanmakuSourceBatch {
    public static final int MAX_SOURCES=5;
    private DanmakuSourceBatch(){}

    public static final class Entry {
        public final String url,name;
        public Entry(String url,String name){this.url=url;this.name=name;}
    }

    /** Blank rows are omitted; a named row without a URL is an error. Order is retained. */
    public static List<Entry> validate(List<Entry> rows){
        if(rows==null||rows.size()>MAX_SOURCES)
            throw new IllegalArgumentException("弹幕源最多 5 个");
        List<Entry> out=new ArrayList<>();
        Set<String> urls=new HashSet<>();
        for(Entry row:rows){
            if(row==null)throw new IllegalArgumentException("弹幕源条目无效");
            String name=trim(row.name),url=trim(row.url);
            if(name.length()>96)throw new IllegalArgumentException("弹幕源名称最多 96 个字符");
            if(url.isEmpty()){
                if(!name.isEmpty())throw new IllegalArgumentException("请填写弹幕接口地址");
                continue;
            }
            url=normalizeUrl(url);
            if(!urls.add(url))throw new IllegalArgumentException("弹幕接口地址重复");
            out.add(new Entry(url,name));
        }
        return out;
    }

    /** Canonical scheme/host/default port, dot segments and trailing slash; query stays literal. */
    public static String normalizeUrl(String value){
        String raw=trim(value);
        if(raw.isEmpty()||raw.length()>2048)
            throw new IllegalArgumentException("弹幕接口地址长度无效");
        try{
            URI uri=new URI(raw).parseServerAuthority().normalize();
            String scheme=uri.getScheme()==null?"":uri.getScheme().toLowerCase(Locale.ROOT);
            if((!"http".equals(scheme)&&!"https".equals(scheme))||uri.getHost()==null
                    ||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null)
                throw new IllegalArgumentException();
            int port=uri.getPort();
            if(port==0||port>65535||port< -1||uri.getRawAuthority().endsWith(":"))
                throw new IllegalArgumentException();
            String host=uri.getHost().toLowerCase(Locale.ROOT);
            String path=uri.getRawPath()==null?"":uri.getRawPath();
            while(path.endsWith("/"))path=path.substring(0,path.length()-1);
            String authority=host+((port==-1||("http".equals(scheme)&&port==80)
                    ||("https".equals(scheme)&&port==443))?"":":"+port);
            String normalized=new URI(scheme+"://"+authority+path
                    +(uri.getRawQuery()==null?"":"?"+uri.getRawQuery())).toASCIIString();
            if(normalized.length()>2048)throw new IllegalArgumentException();
            return normalized;
        }catch(Exception invalid){
            throw new IllegalArgumentException("弹幕接口必须是完整 HTTP(S) 地址，且不含账号密码或片段");
        }
    }

    private static String trim(String value){return value==null?"":value.trim();}
}
