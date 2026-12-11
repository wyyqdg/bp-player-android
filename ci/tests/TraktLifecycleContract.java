package com.yamada.embypocket;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.*;
import java.util.concurrent.*;

/**
 * Offline host contract. The runner injects unchanged production method bodies.
 * All IDs/tokens/responses are synthetic; there is no HTTP implementation.
 * Android UI, JSON serialization, and encrypted storage are intentionally stubs.
 */
public final class TraktLifecycleContract {
    static int checks, scenarios;
    static void yes(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    static void scenario(String label){scenarios++;System.out.println("PASS "+label);}
    enum State {CONFIGURATION_NEEDED,DISCONNECTED,AUTHORIZING,CONNECTED,SYNCING,ERROR}
    static final class Activity {}
    static final class Uri {static Uri parse(String value){return new Uri();}}
    static final class Intent {
        static final String ACTION_VIEW="view",CATEGORY_BROWSABLE="browser";
        static final int FLAG_ACTIVITY_NEW_TASK=1;
        Intent(String action,Uri uri){}
        Intent addCategory(String category){return this;}
        Intent addFlags(int flags){return this;}
    }
    static final class android {
        static final class os {
            static final class SystemClock {static long now;static long elapsedRealtime(){return now;}}
        }
    }
    static final class Main {
        final Queue<Runnable> queue=new ArrayDeque<>();
        void post(Runnable runnable){queue.add(runnable);}
        void drain(){while(!queue.isEmpty())queue.remove().run();}
    }
    static final class Context {
        boolean throwOnOpen;
        int launches;
        void startActivity(Intent intent){launches++;if(throwOnOpen)throw new IllegalStateException("synthetic missing browser");}
    }
    static final class Browser {void clear(){}}
    static final class Store {
        int writes,clears;
        String session;
        void clearAccount(){clears++;session=null;}
        void write(String name,String value){yes(name.equals("session"),"only session persisted");writes++;session=value;}
    }
    static final class JSONException extends Exception {JSONException(){super("synthetic JSON error");}}
    static final class JSONObject {
        static final Map<String,JSONObject> registry=new HashMap<>();
        static int serial;
        final Map<String,Object> values=new HashMap<>();
        JSONObject(){}
        JSONObject(String encoded)throws JSONException {
            JSONObject object=registry.get(encoded);if(object==null)throw new JSONException();values.putAll(object.values);
        }
        JSONObject put(String key,Object value){values.put(key,value);return this;}
        Object opt(String key){return values.get(key);}
        String getString(String key)throws JSONException {Object v=values.get(key);if(!(v instanceof String))throw new JSONException();return (String)v;}
        JSONObject getJSONObject(String key)throws JSONException {Object v=values.get(key);if(!(v instanceof JSONObject))throw new JSONException();return (JSONObject)v;}
        String optString(String key){return optString(key,"");}
        String optString(String key,String fallback){Object v=values.get(key);return v instanceof String?(String)v:fallback;}
        int optInt(String key,int fallback){Object v=values.get(key);return v instanceof Number?((Number)v).intValue():fallback;}
        long optLong(String key,long fallback){Object v=values.get(key);return v instanceof Number?((Number)v).longValue():fallback;}
        @Override public String toString(){String key="synthetic-json-"+(++serial);registry.put(key,this);return key;}
    }
    static final class Task extends FutureTask<Void> implements RunnableScheduledFuture<Void> {
        final long due,order;
        Task(Runnable runnable,long due,long order){super(runnable,null);this.due=due;this.order=order;}
        public long getDelay(TimeUnit unit){return unit.convert(due-android.os.SystemClock.now,TimeUnit.MILLISECONDS);}
        public int compareTo(Delayed other){Task task=(Task)other;int c=Long.compare(due,task.due);return c!=0?c:Long.compare(order,task.order);}
        public boolean isPeriodic(){return false;}
    }
    static final class Worker extends ScheduledThreadPoolExecutor {
        long sequence;
        Worker(){super(1);}
        @Override public ScheduledFuture<?> schedule(Runnable runnable,long delay,TimeUnit unit){
            Task task=new Task(runnable,android.os.SystemClock.now+unit.toMillis(delay),sequence++);getQueue().add(task);return task;
        }
        @Override public void execute(Runnable runnable){schedule(runnable,0,TimeUnit.MILLISECONDS);}
        boolean next()throws Exception {
            Task task=null;for(Runnable r:getQueue()){Task candidate=(Task)r;if(task==null||candidate.compareTo(task)<0)task=candidate;}
            if(task==null)return false;getQueue().remove(task);android.os.SystemClock.now=Math.max(android.os.SystemClock.now,task.due);
            // Match ThreadPoolExecutor clearing cancellation interrupts between tasks.
            Thread.interrupted();
            try{task.run();if(!task.isCancelled())task.get();return true;}finally{Thread.interrupted();}
        }
        void drain()throws Exception {int count=0;while(next())if(++count>30)throw new AssertionError("unbounded scheduling");}
    }
    static final class Reply {
        final String path;final Object result;final Runnable beforeReturn;
        Reply(String path,Object result,Runnable hook){this.path=path;this.result=result;beforeReturn=hook;}
    }
    static final class Sync {
        final Context context=new Context();
        final Main main=new Main();
        final Worker worker=new Worker();
        final Browser browser=new Browser();
        final Store store=new Store();
        final Map<String,Object> memory=new HashMap<>();
        final Set<Object> listeners=new HashSet<>();
        final Queue<Reply> replies=new ArrayDeque<>();
        final Map<String,Integer> calls=new HashMap<>();
        State state=State.DISCONNECTED;
        String error="",clientId="SYNTHETIC-CLIENT",username="",account="",access="",refreshToken="",userCode="",verificationUrl="";
        boolean closed,browserWaiting,browserSession;
        int generation,notifications,refreshes;
        long expiresAt;
        HttpURLConnection activeConnection;
        ScheduledFuture<?> pollTask;
        void changed(){notifications++;}
        void refresh(Runnable completion){refreshes++;}
        void response(String path,Object result){replies.add(new Reply(path,result,null));}
        void response(String path,Object result,Runnable hook){replies.add(new Reply(path,result,hook));}
        int count(String path){Integer count=calls.get(path);return count==null?0:count;}
        String http(String method,String path,JSONObject body,String bearer,int g,boolean retry)throws Exception {
            require(g);calls.put(path,count(path)+1);
            yes(!retry,"account and device calls have no hidden HTTP retries");
            Reply reply=replies.remove();yes(reply.path.equals(path),"expected endpoint "+path);
            require(g);
            // Deliver the hook after the response status check, as a late body read.
            if(reply.beforeReturn!=null)reply.beforeReturn.run();
            if(reply.result instanceof Exception)throw (Exception)reply.result;
            return ((JSONObject)reply.result).toString();
        }
        /* PRODUCTION_METHODS */
    }
    static JSONObject code(int expiry){return new JSONObject().put("device_code","SYNTHETIC-DEVICE").put("user_code","TV-TEST")
        .put("verification_url","https://trakt.tv/activate").put("interval",1).put("expires_in",expiry);}
    static JSONObject token(){return new JSONObject().put("access_token","SYNTHETIC-ACCESS").put("refresh_token","SYNTHETIC-REFRESH").put("expires_in",7200);}
    static JSONObject settings(){return new JSONObject().put("user",new JSONObject().put("username","synthetic-user").put("ids",new JSONObject().put("uuid","synthetic-account")));}
    static Sync started(boolean browser,int expiry)throws Exception {
        android.os.SystemClock.now=0;Sync sync=new Sync();sync.context.throwOnOpen=browser;
        sync.response("/oauth/device/code",code(expiry));sync.authorize(new Activity(),browser);yes(sync.worker.next(),"code request runs");return sync;
    }
    static void noTokenRepoll(Sync sync){yes(sync.count("/oauth/device/token")==1,"device code exchanged exactly once");}
    static void connected(Sync sync){
        yes(sync.state==State.CONNECTED&&sync.isConnected(),"connected after account lookup");
        yes(sync.store.writes==1&&sync.store.clears==1,"one committed session");
        yes(sync.access.equals("SYNTHETIC-ACCESS")&&sync.refreshToken.equals("SYNTHETIC-REFRESH"),"correct synthetic token persisted");
        yes(sync.account.equals("synthetic-account")&&sync.username.equals("synthetic-user"),"correct synthetic account");
        yes(sync.userCode.isEmpty()&&sync.verificationUrl.isEmpty(),"authorization UI payload cleared");
        yes(sync.refreshes==1,"post-login refresh runs once");
    }
    static void failingAccount(int status,int wait,boolean recover)throws Exception {
        Sync sync=started(false,600);sync.response("/oauth/device/token",token());
        sync.response("/users/settings",new Sync.ApiException(status,wait));
        if(recover)sync.response("/users/settings",settings());
        sync.worker.drain();noTokenRepoll(sync);
        if(recover){yes(sync.count("/users/settings")==2,"account recovered on second lookup");connected(sync);}
        else{yes(sync.state==State.ERROR&&sync.store.writes==0,"permanent account failure does not persist");yes(sync.count("/users/settings")==1,"permanent failure is not retried");}
    }
    public static void main(String[] args)throws Exception {
        Sync browser=started(true,600);browser.main.drain();
        yes(browser.context.launches==1,"browser launch attempted");
        yes(browser.state==State.AUTHORIZING&&!browser.error.isEmpty(),"browser failure remains authorizing with guidance");
        yes(!browser.userCode.isEmpty()&&!browser.verificationUrl.isEmpty(),"QR/code payload retained");
        browser.cancelAuthorization();browser.worker.drain();
        yes(browser.state==State.DISCONNECTED&&browser.count("/oauth/device/token")==0,"browser fallback remains cancellable");
        yes(browser.store.writes==0&&browser.userCode.isEmpty(),"cancel clears payload without session write");
        scenario("browser failure retains QR authorization and cancellation");

        Sync success=started(false,600);success.response("/oauth/device/token",token());success.response("/users/settings",settings());
        success.worker.drain();connected(success);noTokenRepoll(success);scenario("successful token and account commit");

        for(int status:new int[]{400,401,403,404,409,410}){failingAccount(status,1,false);}
        scenario("six permanent account HTTP errors never re-exchange device code");
        failingAccount(429,3,true);failingAccount(500,1,true);failingAccount(503,1,true);
        scenario("429 and server errors recover using retained token");
        failingAccount(429,61,false);scenario("Retry-After beyond bound terminates without early retry");

        Sync io=started(false,600);io.response("/oauth/device/token",token());io.response("/users/settings",new IOException("synthetic transport"));io.response("/users/settings",settings());
        io.worker.drain();noTokenRepoll(io);connected(io);scenario("transport failure recovers using retained token");

        for(int status:new int[]{429,503}){
            Sync limit=started(false,600);limit.response("/oauth/device/token",token());
            for(int i=0;i<3;i++)limit.response("/users/settings",new Sync.ApiException(status,2));
            limit.worker.drain();noTokenRepoll(limit);
            yes(limit.count("/users/settings")==3&&limit.state==State.ERROR&&limit.store.writes==0,"three account attempts then terminal error");
        }
        scenario("account retries bounded to three total attempts");

        Sync cancel=started(false,600);cancel.response("/oauth/device/token",token());cancel.response("/users/settings",new Sync.ApiException(429,5));
        cancel.worker.next();int old=cancel.generation;Task pending=(Task)cancel.pollTask;cancel.cancelAuthorization();
        yes(cancel.generation!=old&&pending.isCancelled(),"cancel invalidates pending account lookup");
        cancel.worker.drain();
        try{cancel.completeAuthorization(token(),false,old,1);throw new AssertionError("stale generation accepted");}catch(IOException expected){}
        yes(cancel.count("/users/settings")==1&&cancel.store.writes==0,"cancelled retry cannot write");
        scenario("cancel pending account retry and reject stale completion");

        Sync late=started(false,600);late.response("/oauth/device/token",token());
        late.response("/users/settings",settings(),()->late.cancelAuthorization());
        late.worker.drain();noTokenRepoll(late);
        yes(late.state==State.DISCONNECTED&&late.store.writes==0,"cancel during account response prevents write");
        scenario("cancel in-flight account response blocks late write");

        Sync expired=started(false,1);expired.worker.drain();
        yes(expired.state==State.ERROR&&expired.count("/oauth/device/token")==0&&expired.store.writes==0,"expired code never polls");
        scenario("device code expires before poll");

        Sync poll=started(false,600);
        poll.response("/oauth/device/token",new Sync.ApiException(400,1));
        poll.response("/oauth/device/token",new Sync.ApiException(429,2));
        poll.response("/oauth/device/token",token());poll.response("/users/settings",settings());
        poll.worker.drain();connected(poll);
        yes(poll.count("/oauth/device/token")==3,"pending and throttle continue device polling");
        yes(android.os.SystemClock.now==8000,"device slow-down increases polling interval");
        scenario("pending and throttled device polling reaches success");

        for(int status:new int[]{403,404,409,410}){
            Sync terminal=started(false,600);terminal.response("/oauth/device/token",new Sync.ApiException(status,1));terminal.worker.drain();
            yes(terminal.state==State.ERROR&&terminal.count("/oauth/device/token")==1&&terminal.store.writes==0,"terminal device response stops polling");
        }
        scenario("device rejection invalid used and expired responses terminate");

        Sync malformed=started(false,600);malformed.response("/oauth/device/token",new JSONObject().put("access_token",""));
        malformed.worker.drain();yes(malformed.state==State.ERROR&&malformed.count("/users/settings")==0&&malformed.store.writes==0,"malformed token never queries account or persists");
        scenario("malformed token rejected");

        Sync superseded=started(false,600);superseded.response("/oauth/device/token",token());superseded.response("/users/settings",new Sync.ApiException(503,1));
        superseded.worker.next();int stale=superseded.generation;
        superseded.response("/oauth/device/code",code(600));superseded.authorize(new Activity(),false);
        try{superseded.completeAuthorization(token(),false,stale,1);throw new AssertionError("old auth accepted");}catch(IOException expected){}
        yes(superseded.store.writes==0&&superseded.worker.getQueue().size()==1,"new authorization drops old pending retry");
        superseded.cancelAuthorization();superseded.worker.drain();
        scenario("re-authorization invalidates prior token completion");

        Sync closed=started(false,600);closed.response("/oauth/device/token",token());closed.response("/users/settings",new Sync.ApiException(503,1));
        closed.worker.next();closed.close();
        yes(closed.closed&&closed.worker.getQueue().isEmpty()&&closed.store.writes==0,"close removes retry without persistence");
        scenario("close discards pending account lookup");
        System.out.println("Trakt lifecycle contract passed: "+checks+" checks across "+scenarios+" scenarios");
    }
}
