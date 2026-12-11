package com.yamada.embypocket;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import org.json.JSONArray;

/** Only in-memory fixture data; compiles and exercises the complete production data layer. */
public final class DanmakuSourcesHostContract {
    static int checks;
    static void check(boolean value,String label){
        if(!value)throw new AssertionError(label);
        checks++;System.out.println("PASS "+label);
    }
    interface Action { void run(); }
    static void invalid(Action action){
        try{action.run();}catch(IllegalArgumentException expected){return;}
        throw new AssertionError("invalid batch accepted");
    }
    static final class Memory extends Context implements SharedPreferences {
        final Map<String,Object> values=new HashMap<>();
        int commits,editors,failures;
        final List<Map<String,Object>> writes=new ArrayList<>();
        public SharedPreferences getSharedPreferences(String name,int mode){return this;}
        public Map<String,?> getAll(){return new HashMap<>(values);}
        public String getString(String key,String fallback){return (String)values.getOrDefault(key,fallback);}
        public boolean getBoolean(String key,boolean fallback){return (Boolean)values.getOrDefault(key,fallback);}
        public Editor edit(){
            editors++;
            return new Editor(){
                final Map<String,Object> pending=new HashMap<>();
                public Editor putString(String key,String value){pending.put(key,value);return this;}
                public Editor putBoolean(String key,boolean value){pending.put(key,value);return this;}
                public Editor remove(String key){pending.put(key,null);return this;}
                public void apply(){commit();}
                public boolean commit(){
                    commits++;
                    writes.add(new HashMap<>(pending));
                    for(Map.Entry<String,Object> entry:pending.entrySet()){
                        if(entry.getValue()==null)values.remove(entry.getKey());
                        else values.put(entry.getKey(),entry.getValue());
                    }
                    if(failures>0){failures--;return false;}
                    return true;
                }
            };
        }
    }
    static DanmakuSources.Source row(String url,String name){
        return new DanmakuSources.Source(url,name,"incoming-id","incoming-secret");
    }
    static List<DanmakuSources.Source> rows(int count){
        List<DanmakuSources.Source> result=new ArrayList<>();
        for(int i=0;i<count;i++)result.add(row("https://s"+i+".invalid/api/v2","source "+i));
        return result;
    }
    static void unchangedInvalid(Memory memory,List<DanmakuSources.Source> batch,String label){
        Map<String,?> before=memory.getAll();int edits=memory.editors;
        invalid(()->DanmakuSources.replaceChecked(memory,batch,false));
        check(before.equals(memory.getAll())&&edits==memory.editors,label);
    }
    public static void main(String[] args)throws Exception{
        Memory memory=new Memory();
        check(DanmakuSources.replaceChecked(memory,rows(0),false),"zero sources accepted");
        check("[]".equals(memory.getString("sources",""))&&!memory.getBoolean("enabled",true),
                "zero sources persist explicit array and enabled together");
        check(memory.commits==1&&memory.writes.get(0).keySet().equals(
                new HashSet<>(Arrays.asList("sources","enabled","active"))),
                "one transaction includes sources enabled and active removal");
        check(DanmakuSources.replaceChecked(memory,rows(1),true),"one source accepted");
        DanmakuSources.Source fresh=DanmakuSources.list(memory).get(0);
        check(fresh.appId.isEmpty()&&fresh.appSecret.isEmpty()
                &&DanmakuSources.STATE_UNKNOWN.equals(fresh.state)&&fresh.lastChecked==0,
                "new source never imports supplied identity or probe metadata");
        check(DanmakuSources.replaceChecked(memory,rows(5),true)&&DanmakuSources.list(memory).size()==5,
                "five ordered sources accepted");
        List<DanmakuSources.Source> five=DanmakuSources.list(memory);
        for(int i=0;i<5;i++)check(five.get(i).name.equals("source "+i),"source order "+i);
        unchangedInvalid(memory,rows(6),"six sources rejected without preference edit");
        unchangedInvalid(memory,Arrays.asList(row("https://EXAMPLE.invalid:443/api/v2/","a"),
                row("https://example.invalid/api/v2","b")),"normalized duplicate rejected without edit");
        for(String bad:new String[]{"ftp://a.invalid","a.invalid","https://a.invalid:0",
                "https://a.invalid:65536","https://a.invalid:","https://user:pass@a.invalid",
                "https://a.invalid/#frag","https://a.invalid/a b","http:///missing","https://a.invalid:-2",
                "https://a.invalid:notaport","https://a.invalid/"+String.join("",Collections.nCopies(2048,"x"))})
            unchangedInvalid(memory,Arrays.asList(row(bad,"bad")),"invalid URL rejected without edit");
        unchangedInvalid(memory,Arrays.asList(row("","named")),"named empty URL rejected without edit");
        unchangedInvalid(memory,Arrays.asList(row("https://a.invalid",String.join("",Collections.nCopies(97,"x")))),
                "overlong name rejected without edit");
        unchangedInvalid(memory,Arrays.asList((DanmakuSources.Source)null),"null row rejected without edit");
        unchangedInvalid(memory,null,"null batch rejected without edit");
        check("http://example.invalid".equals(DanmakuSourceBatch.normalizeUrl("HTTP://EXAMPLE.invalid:80/"))
                &&"https://[::1]:8443/api".equals(DanmakuSourceBatch.normalizeUrl("https://[::1]:8443/api/")),
                "default ports host case and IPv6 normalize offline");
        DanmakuSources.Source old=row("https://KEPT.invalid:443/api/v2/","old");
        old.appId="old-id";old.appSecret="old-secret";old.state=DanmakuSources.STATE_OK;old.lastChecked=1234;
        DanmakuSources.save(memory,Arrays.asList(old,row("https://gone.invalid","gone")));
        DanmakuSources.setActive(memory,old.url);
        int commits=memory.commits;
        check(DanmakuSources.replaceChecked(memory,Arrays.asList(row("https://new.invalid","first"),
                row("https://kept.invalid/api/v2","renamed")),false),"replacement accepts reorder and rename");
        List<DanmakuSources.Source> saved=DanmakuSources.list(memory);
        DanmakuSources.Source kept=saved.get(1);
        check(saved.get(0).url.equals("https://new.invalid")&&kept.name.equals("renamed")
                &&kept.appId.equals("old-id")&&kept.appSecret.equals("old-secret")
                &&kept.state.equals(DanmakuSources.STATE_OK)&&kept.lastChecked==1234,
                "order rename and old normalized URL metadata preserved");
        check(DanmakuSources.activeUrl(memory).equals("https://kept.invalid/api/v2")
                &&memory.commits==commits+1,"retained active URL normalized in one commit");
        String version=DanmakuSources.configurationVersion(memory);
        kept.state=DanmakuSources.STATE_DOWN;kept.lastChecked=9999;
        DanmakuSources.save(memory,saved);
        DanmakuSources.setActive(memory,"https://new.invalid");
        check(version.equals(DanmakuSources.configurationVersion(memory)),
                "probe state timestamp and active pin do not change configuration version");
        saved.get(0).name="changed elsewhere";
        DanmakuSources.save(memory,saved);
        check(!version.equals(DanmakuSources.configurationVersion(memory)),
                "source name edit changes configuration version");
        saved.get(0).name="first";
        DanmakuSources.save(memory,saved);
        kept.appSecret="changed-identity";
        DanmakuSources.save(memory,saved);
        check(!version.equals(DanmakuSources.configurationVersion(memory)),
                "source identity edit changes configuration version");
        kept.appSecret="old-secret";
        DanmakuSources.save(memory,saved);
        check(version.equals(DanmakuSources.configurationVersion(memory)),
                "restored configuration restores version independently of probe metadata");
        check(DanmakuSources.replaceChecked(memory,saved,true,version),"matching configuration version accepted");
        Map<String,?> before=memory.getAll();int edits=memory.editors;
        try{DanmakuSources.replaceChecked(memory,rows(1),false,version);
            throw new AssertionError("stale version accepted");}
        catch(IllegalStateException expected){}
        check(before.equals(memory.getAll())&&edits==memory.editors,"stale configuration version rejected without edit");
        check(DanmakuSources.replaceChecked(memory,rows(1),true)
                &&!memory.values.containsKey("active"),"removed active source clears pin");
        memory.values.put("active","https://s0.invalid/api/v2");
        before=memory.getAll();commits=memory.commits;memory.failures=1;
        check(!DanmakuSources.replaceChecked(memory,rows(0),false),"failed commit returns false");
        check(before.equals(memory.getAll())&&memory.commits==commits+2,
                "failed commit restores sources enabled and active values");
        Memory absent=new Memory();absent.failures=1;
        check(!DanmakuSources.replaceChecked(absent,rows(1),false)&&absent.values.isEmpty(),
                "failed commit restores absence of all three keys");
        Memory legacy=new Memory();
        legacy.values.put("api","https://legacy.invalid");
        legacy.values.put("app_id","legacy-id");legacy.values.put("app_secret","legacy-secret");
        check(DanmakuSources.replaceChecked(legacy,Arrays.asList(row("https://legacy.invalid/","renamed")),true)
                &&DanmakuSources.list(legacy).get(0).appSecret.equals("legacy-secret"),
                "legacy identity retained without an extra migration write");
        check(legacy.commits==1,"legacy replacement uses one commit");
        check(DanmakuSources.replaceChecked(legacy,rows(0),false)&&DanmakuSources.list(legacy).isEmpty()
                &&"[]".equals(legacy.getString("sources",""))&&legacy.values.containsKey("api"),
                "explicit empty array prevents old single-source resurrection");
        check(DanmakuSources.replaceChecked(memory,Arrays.asList(row("","  ")),true)
                &&DanmakuSources.list(memory).isEmpty(),"blank unnamed row represents an empty list");
        Memory append=new Memory();
        check(DanmakuSources.addChecked(append,row("https://old-add.invalid","old"))
                &&DanmakuSources.list(append).size()==1,"legacy addChecked remains compatible");
        System.out.println("RESULT PASS: "+checks+" passed, 0 failed");
    }
}
