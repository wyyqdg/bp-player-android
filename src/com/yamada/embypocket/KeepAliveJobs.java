package com.yamada.embypocket;

import android.app.Activity;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.SystemClock;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One persisted Android job per opted-in account, one background decoder per process.
 * Settings take effect immediately: an overdue schedule starts in-process instead of
 * waiting for JobScheduler, and "run now" always plays once more. */
public final class KeepAliveJobs extends JobService {
    static final long DAY=86_400_000L, RETRY=3_600_000L, YIELD=900_000L;
    private static final String PREFS="server_watch_schedule";
    private static final int FIRST_JOB=19000;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService CATALOG=Executors.newSingleThreadExecutor();
    private static final Set<Activity> PLAYERS=Collections.newSetFromMap(new IdentityHashMap<>());
    private static Run active;
    private Run mine;

    static final class Config {
        boolean enabled,wifiOnly=true;
        int days=30,leadDays=2,minutes=10;
        boolean customCycle=false;
        String itemId="",itemName="",itemType="",cursorItemId="",status="";
        int goalHours=KeepAliveCalendar.DEFAULT_GOAL_HOURS;
        String monthKey="";
        long monthTotalMs,lastSuccess,nextDue;
        int jobId,revision;
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,MODE_PRIVATE);}
    private static String prefix(Server s){
        String realm=clean(s.serverId);if(realm.isEmpty())realm=clean(s.url)+"|"+clean(s.path);
        return "cfg."+Util.md5(clean(s.id)+"|"+realm+"|"+clean(s.userId))+".";
    }
    private static String clean(String value){return value==null?"":value;}
    private static int range(int value,int min,int max){return Math.max(min,Math.min(max,value));}
    static Config config(Context c,Server s){
        SharedPreferences p=prefs(c);String k=prefix(s);Config a=new Config();
        a.enabled=p.getBoolean(k+"enabled",false);a.wifiOnly=p.getBoolean(k+"unmetered",true);
        a.days=p.getInt(k+"days",30);a.leadDays=p.getInt(k+"lead",2);a.minutes=p.getInt(k+"minutes",10);
        a.customCycle=p.getBoolean(k+"custom",false);
        a.itemId=p.getString(k+"item","");a.itemName=p.getString(k+"title","");a.itemType=p.getString(k+"type","");
        a.cursorItemId=p.getString(k+"cursor","");a.status=p.getString(k+"status","");
        a.goalHours=KeepAliveCalendar.clampGoalHours(p.getInt(k+"goalHours",KeepAliveCalendar.DEFAULT_GOAL_HOURS));
        long now=System.currentTimeMillis();a.monthKey=KeepAliveCalendar.monthKey(now,java.util.TimeZone.getDefault());
        String storedMonth=p.getString(k+"month","");
        a.monthTotalMs=KeepAliveCalendar.resetForMonth(storedMonth,p.getLong(k+"monthMs",0),a.monthKey);
        if(!a.monthKey.equals(storedMonth))p.edit().putString(k+"month",a.monthKey).putLong(k+"monthMs",0).apply();
        a.lastSuccess=p.getLong(k+"last",0);a.nextDue=p.getLong(k+"due",0);
        a.jobId=p.getInt(k+"job",0);a.revision=p.getInt(k+"rev",0);
        long stamped=ServerStamp.lastConfirmed(s);
        if(stamped>a.lastSuccess){
            a.lastSuccess=stamped;
            if(a.enabled&&a.nextDue>0&&a.nextDue<=now&&now-stamped<DAY)
                a.nextDue=now+RETRY;
        }
        if(active!=null&&active.key.equals(k))
            a.status="正在后台播放并回传 · 已 "+elapsed(SystemClock.elapsedRealtime()-active.startedAt);
        return a;
    }
    private static String elapsed(long ms){
        long s=Math.max(0,ms)/1000;
        return s<60? s+" 秒" : s<3600? (s/60)+" 分 "+(s%60)+" 秒" : (s/3600)+" 小时 "+((s%3600)/60)+" 分";
    }
    private static JobScheduler scheduler(Context c){return c.getSystemService(JobScheduler.class);}
    private static boolean networkAllowed(Context c,Config a){
        if(!a.wifiOnly)return true;
        try{
            ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo info=cm==null?null:cm.getActiveNetworkInfo();
            return info!=null&&info.isConnected()&&!cm.isActiveNetworkMetered();
        }catch(RuntimeException ignored){return false;}
    }
    static long next(long since,int days,int lead){return since+Math.max(1,days-lead)*DAY;}

    /** Persist, reschedule, and start right away when the new plan is already due. */
    static void save(Context c,Server s,Config a){ save(c,s,a,true); }
    /** @param startIfDue when false the caller is about to trigger a run itself. */
    static void save(Context c,Server s,Config a,boolean startIfDue){
        Config old=config(c,s);String k=prefix(s);SharedPreferences p=prefs(c);
        a.days=range(a.days,1,365);a.leadDays=range(a.leadDays,0,a.days-1);a.minutes=range(a.minutes,1,120);
        a.itemId=clean(a.itemId).trim();a.itemName=clean(a.itemName);
        a.enabled=a.enabled&&!a.itemId.isEmpty()&&s.signedIn()&&
                (a.itemType.isEmpty()||KeepAliveCalendar.playableType(a.itemType)||"Series".equals(a.itemType));
        a.jobId=old.jobId;a.revision=old.revision+1;a.lastSuccess=old.lastSuccess;
        a.nextDue=a.enabled?(old.lastSuccess>0?next(old.lastSuccess,a.days,a.leadDays):System.currentTimeMillis()):0;
        boolean due=a.enabled&&!KeepAliveCalendar.goalReached(a.monthTotalMs,a.goalHours)
                &&a.nextDue<=System.currentTimeMillis();
        a.status=!a.enabled?"已关闭":due?"即将开始":"等待系统调度";
        SharedPreferences.Editor e=p.edit();
        if(a.enabled&&a.jobId<FIRST_JOB){a.jobId=p.getInt("nextJob",FIRST_JOB);e.putInt("nextJob",a.jobId+1);}
        e.putBoolean(k+"enabled",a.enabled).putBoolean(k+"unmetered",a.wifiOnly)
         .putInt(k+"days",a.days).putInt(k+"lead",a.leadDays).putInt(k+"minutes",a.minutes)
         .putBoolean(k+"custom",a.customCycle)
         .putInt(k+"goalHours",KeepAliveCalendar.clampGoalHours(a.goalHours))
         .putString(k+"month",a.monthKey).putLong(k+"monthMs",a.monthTotalMs)
         .putInt(k+"job",a.jobId).putInt(k+"rev",a.revision)
         .putString(k+"item",a.itemId).putString(k+"title",a.itemName)
         .putString(k+"type",a.itemType).putString(k+"cursor",a.cursorItemId)
         .putString(k+"status",a.status).putLong(k+"due",a.nextDue).apply();
        cancelScheduled(c,a.jobId);
        if(!a.enabled){
            // Disabling must leave no background task behind, not only cancel future schedules.
            Run running=active;
            if(running!=null&&k.equals(running.key))stopRun(running,k,false,0);
            return;
        }
        if(due&&startIfDue&&(active==null||!prefix(s).equals(active.key)))start(c,s,false);
        else schedule(c,s,a,a.nextDue);
    }

    /** Runs one playback immediately, ignoring cycle position and previous success. */
    static boolean runNow(Context c,Server s){
        Config a=config(c,s);
        if(!s.signedIn()||a.itemId.isEmpty())return false;
        clearCredit(s);
        a.revision++;a.status="即将开始";
        prefs(c).edit().putInt(prefix(s)+"rev",a.revision)
                .putString(prefix(s)+"status",a.status).apply();
        cancelScheduled(c,a.jobId);
        return start(c,s,true);
    }

    /** Manual abort preserves future plans and defers overdue plans by the normal retry interval. */
    static boolean stop(Context c,Server s){
        String k=prefix(s);
        Run r=active;
        boolean running=r!=null&&k.equals(r.key);
        if(running)stopRun(r,k,false,0);
        Config a=config(c,s);
        long due=running&&a.enabled
                ?KeepAliveSchedulePolicy.afterManualStop(a.nextDue,System.currentTimeMillis(),RETRY):a.nextDue;
        // Persist the deferred due time before asking JobScheduler: restore() must also
        // honour the interruption if the scheduler is temporarily unavailable.
        prefs(c).edit().putString(k+"status",running?"已手动中断":"当前没有在运行")
                .putLong(k+"due",due).putInt(k+"rev",a.revision+1).apply();
        if(running&&a.enabled){
            cancelScheduled(c,a.jobId);
            // Re-read so the queued job carries the incremented revision, not the stale one.
            Config fresh=config(c,s);
            schedule(c,s,fresh,due);
        }
        return running;
    }
    static boolean running(Server s){return active!=null&&prefix(s).equals(active.key);}

    static void removed(Context c,Server s){
        String k=prefix(s);Config a=config(c,s);
        prefs(c).edit().putBoolean(k+"enabled",false).putInt(k+"rev",a.revision+1)
                .putLong(k+"due",0).putString(k+"status","已关闭").apply();
        stopRun(active,k,false,0);
        if(active!=null&&k.equals(active.key))active=null;
        cancelScheduled(c,a.jobId);
    }
    private static void cancelScheduled(Context c,int id){
        JobScheduler j=scheduler(c);if(j!=null&&id>=FIRST_JOB)j.cancel(id);
    }
    private static boolean schedule(Context c,Server s,Config a,long due){
        String k=prefix(s);JobScheduler j=scheduler(c);
        if(KeepAliveCalendar.goalReached(a.monthTotalMs,a.goalHours))
            due=Math.max(due,KeepAliveCalendar.nextMonthStart(System.currentTimeMillis(),java.util.TimeZone.getDefault()));
        try {
            PersistableBundle x=new PersistableBundle();
            x.putString("server",s.id);x.putString("key",k);x.putInt("revision",a.revision);
            JobInfo.Builder b=new JobInfo.Builder(a.jobId,new ComponentName(c,KeepAliveJobs.class))
                .setPersisted(true).setExtras(x).setMinimumLatency(Math.max(0,due-System.currentTimeMillis()))
                .setRequiredNetworkType(a.wifiOnly?JobInfo.NETWORK_TYPE_UNMETERED:JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(YIELD,JobInfo.BACKOFF_POLICY_LINEAR);
            // setRequiresBatteryNotLow is API 26; on Android 6 the job just runs without it.
            if(android.os.Build.VERSION.SDK_INT>=26)b.setRequiresBatteryNotLow(true);
            JobInfo info=b.build();
            if(j!=null&&j.schedule(info)==JobScheduler.RESULT_SUCCESS){
                prefs(c).edit().putLong(k+"due",due).apply();return true;
            }
        }catch(RuntimeException ignored){}
        prefs(c).edit().putString(k+"status","系统暂未接受调度，打开应用可重排").apply();
        return false;
    }

    private static long restoredAt;
    static void restore(Context c){
        long now=System.currentTimeMillis();
        if(now-restoredAt<60_000L)return;
        restoredAt=now;
        JobScheduler j=scheduler(c);Store store=PocketApp.store();if(j==null||store==null)return;
        for(JobInfo info:j.getAllPendingJobs()){
            if(!KeepAliveJobs.class.getName().equals(info.getService().getClassName()))continue;
            String id=info.getExtras().getString("server","");Server s=store.server(id);
            if(s==null||!prefix(s).equals(info.getExtras().getString("key","")))j.cancel(info.getId());
        }
        for(Server s:store.servers()){
            // Vault servers still need keeping alive; only search/aggregation must skip them.
            Config a=config(c,s);
            if(!a.enabled||!s.signedIn()||a.jobId<FIRST_JOB)continue;
            if(active!=null&&prefix(s).equals(active.key))continue;
            if(KeepAliveCalendar.goalReached(a.monthTotalMs,a.goalHours)){
                schedule(c,s,a,monthDue());continue;
            }
            if(a.nextDue>0&&a.nextDue<=now){start(c,s,false);continue;}
            // getPendingJob is API 24. On Android 6 schedule unconditionally: JobScheduler
            // replaces a pending job with the same id, so nothing is duplicated.
            if(android.os.Build.VERSION.SDK_INT<24||j.getPendingJob(a.jobId)==null)schedule(c,s,a,a.nextDue>0?a.nextDue:now);
        }
    }

    private static String playedKey(Server s){return prefix(s)+"played";}
    /** Playback already credited this cycle; survives a job restart or a switch to another server. */
    private static long resumeCredit(Server s){
        Context c=PocketApp.ctx();
        if(c==null)return 0;
        long saved=prefs(c).getLong(playedKey(s),0);
        if(saved<=0)return 0;
        long at=prefs(c).getLong(playedKey(s)+"at",0);
        // Credit older than 12 hours is stale: start this attempt from scratch.
        return System.currentTimeMillis()-at>12*3_600_000L?0:saved;
    }
    private static void creditPlayed(Run r){
        Context c=PocketApp.ctx();
        if(c==null)return;
        prefs(c).edit().putLong(playedKey(r.server),r.playedMs)
                .putLong(playedKey(r.server)+"at",System.currentTimeMillis()).apply();
    }
    private static void clearCredit(Server s){
        Context c=PocketApp.ctx();
        if(c!=null)prefs(c).edit().remove(playedKey(s)).remove(playedKey(s)+"at").apply();
    }
    /** {playedMs, requiredMs, approved} for the live progress UI. */
    static long[] progress(Context c,Server s){
        Run r=active;
        if(r!=null&&prefix(s).equals(r.key))return new long[]{r.playedMs,r.requiredMs,1};
        Config a=config(c,s);
        return new long[]{0,a.minutes*60_000L,0};
    }
    static String liveStatus(Server s){
        Run r=active;
        if(r==null||!prefix(s).equals(r.key))return "";
        if(!r.stall.isEmpty()&&r.playedMs<r.requiredMs)
            return "后台播放未推进 · "+r.stall+" · 已 "+fmt(r.playedMs);
        return "正在后台播放 · 已真实播放 "+fmt(r.playedMs)+" / "+fmt(r.requiredMs);
    }
    private static String fmt(long ms){
        long s=Math.max(0,ms)/1000;
        return s<60? s+" 秒" : (s/60)+" 分 "+(s%60)+" 秒";
    }

    static boolean inForegroundPlayback(){return !PLAYERS.isEmpty();}
    /** Count only position deltas sampled while the foreground player is advancing. */
    static synchronized void foregroundViewing(Server s,long deltaMs){
        creditMonth(s,deltaMs);
    }
    private static synchronized long creditMonth(Server s,long deltaMs){
        Context c=PocketApp.ctx();if(c==null||s==null||deltaMs<=0)return 0;
        String k=prefix(s),month=KeepAliveCalendar.monthKey(System.currentTimeMillis(),java.util.TimeZone.getDefault());
        SharedPreferences p=prefs(c);
        if(!p.getBoolean(k+"enabled",false))return 0;
        String saved=p.getString(k+"month","");
        long total=KeepAliveCalendar.resetForMonth(saved,p.getLong(k+"monthMs",0),month);
        int goal=KeepAliveCalendar.clampGoalHours(p.getInt(k+"goalHours",KeepAliveCalendar.DEFAULT_GOAL_HOURS));
        long cap=goal*KeepAliveCalendar.HOUR_MS;
        long next=KeepAliveCalendar.addProgress(total,deltaMs);
        p.edit().putString(k+"month",month).putLong(k+"monthMs",next).apply();
        if(next>=cap&&total<cap){
            Server live=PocketApp.store()==null?null:PocketApp.store().server(s.id);
            Config current=config(c,live==null?s:live);
            if(current.enabled){
                long due=monthDue();
                p.edit().putString(k+"status","本月观看目标已完成，等待下月").putLong(k+"due",due).apply();
                schedule(c,live==null?s:live,current,due);
            }
        }
        return next;
    }
    static long[] monthlyProgress(Context c,Server s){
        Config a=config(c,s);return new long[]{a.monthTotalMs,a.goalHours*KeepAliveCalendar.HOUR_MS,
                KeepAliveCalendar.goalReached(a.monthTotalMs,a.goalHours)?1:0};
    }
    static long monthDue(){return KeepAliveCalendar.nextMonthStart(System.currentTimeMillis(),java.util.TimeZone.getDefault());}
    private static int started;
    static boolean inForeground(){return started>0;}
    static void appStarted(){started++;}
    static void appStopped(){started=Math.max(0,started-1);}
    /** Foreground viewing runs alongside the muted background run; nothing yields. */
    static void playerStarted(Activity a){
        PLAYERS.add(a);
        Run r=active;
        if(r!=null){
            stopRun(r,r.key,false,0);
            Config current=config(PocketApp.ctx(),r.server);
            if(current.enabled){
                long due=System.currentTimeMillis()+RETRY;
                prefs(PocketApp.ctx()).edit().putString(r.key+"status","前台观影中，后台播放已暂停")
                        .putLong(r.key+"due",due).apply();
                schedule(PocketApp.ctx(),r.server,current,due);
            }
        }
    }
    static void playerStopped(Activity a,Server viewedServer){
        if(!PLAYERS.remove(a)||!PLAYERS.isEmpty()||viewedServer==null)return;
        Context c=PocketApp.ctx();if(c==null)return;
        Config cfg=config(c,viewedServer);if(!cfg.enabled||!viewedServer.signedIn())return;
        long now=System.currentTimeMillis();
        if(KeepAliveCalendar.goalReached(cfg.monthTotalMs,cfg.goalHours)){
            schedule(c,viewedServer,cfg,monthDue());return;
        }
        // Respect the explicit manual interrupt's persisted retry window.
        if("已手动中断".equals(cfg.status)&&cfg.nextDue>now){schedule(c,viewedServer,cfg,cfg.nextDue);return;}
        start(c,viewedServer,false);
    }

    // ------------------------------------------------------------------ run engine

    private static final class Run {
        final KeepAliveJobs service;final JobParameters params;
        final Server server;final Config config;final String key;final long startedAt=SystemClock.elapsedRealtime();
        Runnable cancel;
        String playbackItemId="";long monthReportedMs;
        volatile long playedMs,requiredMs,writtenAt;volatile String stall="";
        Run(KeepAliveJobs service,JobParameters params,Server server,Config config){
            this.service=service;this.params=params;this.server=server;this.config=config;key=prefix(server);
            requiredMs=config.minutes*60_000L;
            playedMs=resumeCredit(server);monthReportedMs=playedMs;
        }
    }

    /** Starts one playback for this server, replacing (and requeueing) any other run. */
    private static boolean start(Context c,Server s,boolean manual){
        Server live=PocketApp.store()==null?s:PocketApp.store().server(s.id);
        if(live==null)live=s;
        Config a=config(c,live);
        if(!live.signedIn()||a.itemId.isEmpty())return false;
        if(!networkAllowed(c,a)){
            prefs(c).edit().putString(prefix(live)+"status","等待不计费网络，稍后重试").apply();
            schedule(c,live,a,System.currentTimeMillis()+RETRY);return false;
        }
        if(!manual&&KeepAliveCalendar.goalReached(a.monthTotalMs,a.goalHours)){
            schedule(c,live,a,monthDue());return false;
        }
        if(!PLAYERS.isEmpty()){
            schedule(c,live,a,System.currentTimeMillis()+RETRY);return false;
        }
        if(active!=null){
            if(active.key.equals(prefix(live))&&!manual)return true;
            if(active.key.equals(prefix(live)))stopRun(active,active.key,false,0);
            else stopRun(active,active.key,true,RETRY);
        }
        Run r=new Run(null,null,live,a);active=r;
        prefs(c).edit().putString(r.key+"status","正在后台播放并回传").apply();
        launch(c,live,a,r);
        return true;
    }
    private static void launch(Context c,Server server,Config config,Run r){
        CATALOG.execute(()->{
            String item;
            try{item=KeepAliveCatalog.firstOrNext(server,config);}catch(RuntimeException error){item="";}
            final String resolved=item;
            MAIN.post(()->{
                if(active!=r)return;
                if(resolved==null||resolved.isEmpty()){
                    finish(r,false,"没有可播放的电影或单集");return;
                }
                r.playbackItemId=resolved;r.monthReportedMs=r.playedMs;
                try{
                    r.cancel=KeepAlivePlayback.start(c,server,resolved,config.minutes*60_000L,r.playedMs,
                            new KeepAlivePlayback.Callback(){
                                @Override public void finished(boolean ok,String detail){MAIN.post(()->finish(r,ok,detail));}
                                @Override public void progress(long playedMs,long requiredMs){
                                    if(active!=r)return;
                                    r.playedMs=playedMs;r.requiredMs=requiredMs;
                                    long delta=playedMs-r.monthReportedMs;
                                    if(delta>0){creditMonth(r.server,delta);r.monthReportedMs=playedMs;}
                                    noteProgress(r);
                                }
                                @Override public void status(String detail){r.stall=detail;}
                            });
                }catch(RuntimeException error){finish(r,false,"后台播放器启动失败");}
            });
        });
    }
    /** Writes the live line into prefs so any screen can read progress without a callback. */
    private static void noteProgress(Run r){
        long now=SystemClock.elapsedRealtime();
        if(now-r.writtenAt<10_000L)return;
        r.writtenAt=now;
        creditPlayed(r);
        Context c=PocketApp.ctx();
        if(c==null)return;
        prefs(c).edit().putString(r.key+"status",
                "正在后台播放 · 已真实播放 "+fmt(r.playedMs)+" / "+fmt(r.requiredMs)).apply();
    }
    private static void stopRun(Run r,String key,boolean retry,long delay){
        if(r==null||key==null||!key.equals(r.key))return;
        if(active==r)active=null;
        if(r.cancel!=null)r.cancel.run();
        if(r.service!=null){r.service.mine=null;r.service.jobFinished(r.params,false);}
        // The cancel path runs finish(false,...) which is ignored once active != r; keep the credit
        // so the next attempt continues instead of restarting from zero.
        creditPlayed(r);
        if(retry)reschedule(r.server,r.config,delay,"另一台服务器正在保号，稍后重试");
    }
    private static void finish(Run r,boolean ok,String detail){
        if(active!=r)return;
        active=null;
        if(r.service!=null){r.service.mine=null;r.service.jobFinished(r.params,false);}
        Context c=PocketApp.ctx();
        if(c==null)return;
        Server live=PocketApp.store()==null?null:PocketApp.store().server(r.server.id);
        if(live==null||!r.key.equals(prefix(live)))return;
        Config a=config(c,live);
        if(!ok){
            // Keep the credit: the next attempt resumes instead of restarting at zero.
            creditPlayed(r);
            reschedule(live,a,RETRY,clean(detail).isEmpty()?"播放或回传未完成，稍后重试":detail);
            return;
        }
        clearCredit(live);
        a.lastSuccess=System.currentTimeMillis();
        a.cursorItemId=r.playbackItemId;
        boolean monthlyDone=KeepAliveCalendar.goalReached(a.monthTotalMs,a.goalHours);
        long when=monthlyDone?monthDue():System.currentTimeMillis()+RETRY;
        prefs(c).edit().putLong(r.key+"last",a.lastSuccess).putString(r.key+"cursor",a.cursorItemId)
                .putString(r.key+"status",monthlyDone?"本月观看目标已完成，等待下月":"已真实播放并回传，继续播放下一部（续期以服务器为准）")
                .putLong(r.key+"due",when).apply();
        if(a.enabled){
            a.revision++;
            prefs(c).edit().putInt(r.key+"rev",a.revision).apply();
            schedule(c,live,a,when);
            if(!monthlyDone)start(c,live,false);
        }
    }
    private static void reschedule(Server s,Config a,long delay,String label){
        Context c=PocketApp.ctx();
        if(c==null||s==null)return;
        Server live=PocketApp.store()==null?null:PocketApp.store().server(s.id);
        if(live==null||!prefix(live).equals(prefix(s)))return;
        Config now=config(c,live);
        if(!now.enabled)return;
        prefs(c).edit().putString(prefix(s)+"status",label).apply();
        schedule(c,live,now,System.currentTimeMillis()+delay);
    }

    // ------------------------------------------------------------------ JobService

    @Override public boolean onStartJob(JobParameters params){
        Store store=PocketApp.store();
        Server s=store==null?null:store.server(params.getExtras().getString("server",""));
        if(s==null||!prefix(s).equals(params.getExtras().getString("key","")))return false;
        Config a=config(this,s);
        if(!a.enabled||a.jobId!=params.getJobId()||a.itemId.isEmpty())return false;
        if(KeepAliveCalendar.goalReached(a.monthTotalMs,a.goalHours)){schedule(this,s,a,monthDue());return false;}
        if(!PLAYERS.isEmpty()){schedule(this,s,a,System.currentTimeMillis()+RETRY);return false;}
        if(a.revision!=params.getExtras().getInt("revision")){
            // Settings changed after this job was queued: run the current plan instead.
            schedule(this,s,a,a.nextDue>0?a.nextDue:System.currentTimeMillis());
            return false;
        }
        // An early or system-requeued job must not start before the plan's next due time,
        // or it races the schedule and plays twice.
        if(a.nextDue>0&&a.nextDue>System.currentTimeMillis()){schedule(this,s,a,a.nextDue);return false;}
        if(active!=null){
            schedule(this,s,a,System.currentTimeMillis()+YIELD);
            return false;
        }
        Run r=new Run(this,params,s,a);mine=r;active=r;
        prefs(this).edit().putString(r.key+"status","正在后台播放并回传").apply();
        launch(this,s,a,r);
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){
        Run r=mine;if(r==null||r.params!=params)return false;
        mine=null;if(active==r)active=null;if(r.cancel!=null)r.cancel.run();
        // Mirror the manual-stop bookkeeping (keep credit + reschedule) so the system backoff and
        // our own schedule do not double-track. return false: our reschedule owns the next run.
        creditPlayed(r);
        prefs(this).edit().putString(r.key+"status","系统暂停了任务，等待重试").apply();
        reschedule(r.server,r.config,RETRY,"系统暂停了任务，等待重试");
        return false;
    }
    @Override public void onDestroy(){
        Run r=mine;if(r!=null){mine=null;if(active==r)active=null;if(r.cancel!=null)r.cancel.run();creditPlayed(r);Context c=PocketApp.ctx();if(c!=null)prefs(c).edit().putString(r.key+"status","已停止（进程销毁）").apply();}
        super.onDestroy();
    }
}