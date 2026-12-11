package com.yamada.embypocket;

import java.util.*;
import java.io.IOException;
import java.util.function.IntConsumer;

/** Runs selected production controller methods; all scheduling and responses are synthetic. */
public final class DanmakuRoutingHostContract {
    private final Object context=new Object();
    private final Worker worker=new Worker();
    private final QueueUi ui=new QueueUi();
    private final Drawer drawer=new Drawer();
    private final Overlay view=new Overlay();
    private Pending job;
    private int generation,episodeNumber=1,season=1,conversion;
    private boolean destroyed,truncatedResults,identityChanged;
    private String source="A",keyword="",status="",seasonAlias="",selectedLabel="";
    private long selectedId;
    private List<DanmakuApi.Episode> candidates=new ArrayList<>();
    private final Map<String,DanmakuApi> clients=new HashMap<>();
    private void cancel(){generation++;if(job!=null)job.cancel(true);job=null;}
    private boolean valid(int token,String base){
        return !destroyed&&token==generation&&DanmakuPrefs.enabled(context)&&source.equals(base);
    }
    private DanmakuApi client(String base){return clients.computeIfAbsent(base,DanmakuApi::new);}
    private void show(){drawer.shown++;}
    private static String error(Exception e){return "request failed";}
    /* PRODUCTION_METHODS */

    static final class Pending {void cancel(boolean interrupt){}}
    static final class Worker {
        final Deque<Runnable> tasks=new ArrayDeque<>();
        Pending submit(Runnable action){tasks.add(action);return new Pending();}
        void run(){if(!tasks.isEmpty())tasks.remove().run();}
    }
    static final class QueueUi {
        final Deque<Runnable> tasks=new ArrayDeque<>();
        void post(Runnable action){tasks.add(action);}
        void run(){if(!tasks.isEmpty())tasks.remove().run();}
    }
    static final class Drawer {
        IntConsumer choice;int shown;
        void showMessage(String title,String text){}
        void showChoice(String title,Object choices,IntConsumer callback){choice=callback;}
    }
    static final class PlayerDrawer {
        static Object choices(String[] labels,int selected){return labels;}
    }
    static final class Overlay {
        List<DanmakuApi.Comment> comments=Collections.emptyList();
        void clear(){comments=Collections.emptyList();}
        void setComments(List<DanmakuApi.Comment> values){comments=values;}
    }
    static final class DanmakuSources {
        static List<Source> values=new ArrayList<>();
        static String active="";
        static final class Source {String url;Source(String u){url=u;}}
        static List<Source> list(Object ignored){return new ArrayList<>(values);}
        static String activeUrl(Object ignored){return active;}
    }
    static final class DanmakuPrefs {
        static boolean on=true,remember=true;static int writes,drops;
        static String memoSource="",memoTitle="";static long memoId;
        static boolean enabled(Object ignored){return on;}
        static boolean remember(Object ignored){return remember;}
        static final Map<String,String[]> memos=new HashMap<>();
        static String[] memo(Object ignored,String base,String title,int season,int episode){return memos.get(base);}
        static void setMemo(Object ignored,String base,String title,int season,int episode,long id,String label){
            writes++;memoSource=base;memoTitle=title;memoId=id;
        }
        static void dropMemo(Object ignored,String base,String title,int season,int episode){drops++;}
    }
    static final class DanmakuApi {
        static final Map<String,Object> responses=new HashMap<>();
        static final List<String> calls=new ArrayList<>();
        static Runnable afterRequest;
        final String base;
        DanmakuApi(String base){this.base=base;}
        static final class Episode {
            final long id;final String animeTitle,episodeTitle;final int episodeNumber;
            Episode(long id,String title,int n){this.id=id;animeTitle=title;episodeNumber=n;episodeTitle="episode "+n;}
        }
        static final class SearchResult {
            final List<Episode> episodes;final boolean hasMore;
            SearchResult(List<Episode> rows,boolean more){
                episodes=Collections.unmodifiableList(new ArrayList<>(rows));hasMore=more;
            }
        }
        static final class Comment {final String text;Comment(String text){this.text=text;}}
        SearchResult searchDetailed(String query,String episode)throws Exception {
            if(!episode.isEmpty())throw new AssertionError("upstream episode filter");
            return (SearchResult)request(base+"|"+query);
        }
        @SuppressWarnings("unchecked")
        List<Comment> comments(long id,int conversion)throws Exception {
            return (List<Comment>)request(base+"|comments:"+id);
        }
        static Object request(String key)throws Exception {
            calls.add(key);Object value=responses.get(key);
            Runnable action=afterRequest;afterRequest=null;if(action!=null)action.run();
            if(value instanceof Exception)throw (Exception)value;
            if(value==null)return new SearchResult(Collections.emptyList(),false);
            return value;
        }
        static int episodeNumber(String text){return 0;}
    }
    private static int checks;
    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        checks++;System.out.println("PASS "+label);
    }
    private static DanmakuApi.SearchResult result(long id,String title,int number,boolean more){
        return new DanmakuApi.SearchResult(Collections.singletonList(new DanmakuApi.Episode(id,title,number)),more);
    }
    private static DanmakuRoutingHostContract fresh(String... bases){
        DanmakuApi.responses.clear();DanmakuApi.calls.clear();DanmakuApi.afterRequest=null;
        DanmakuPrefs.on=true;DanmakuPrefs.writes=0;DanmakuPrefs.drops=0;DanmakuPrefs.memos.clear();
        DanmakuSources.values.clear();DanmakuSources.active="";
        for(String base:bases)DanmakuSources.values.add(new DanmakuSources.Source(base));
        return new DanmakuRoutingHostContract();
    }
    private SearchOutcome route(boolean interactive)throws Exception {
        return searchAcross(searchBases(),"Show",1,1,"",interactive,generation,source);
    }
    private static void cancelled(DanmakuRoutingHostContract c,String label)throws Exception {
        try{c.route(false);throw new AssertionError(label);}
        catch(java.io.InterruptedIOException expected){check(true,label);}
    }
    public static void main(String[] args)throws Exception {
        DanmakuRoutingHostContract c=fresh("A","B","A"," ","C");
        check(c.searchBases().equals(Arrays.asList("A","B","C")),"saved order retained and duplicate/blank sources omitted");
        DanmakuSources.active="B";
        check(c.searchBases().equals(Collections.singletonList("B")),"manual pin queries only the chosen source");
        DanmakuSources.active="removed";
        check(c.searchBases().equals(Arrays.asList("A","B","C")),"removed pin falls back to saved source order");
        c=fresh("A","B","C");
        DanmakuApi.responses.put("A|Show",new IOException("fixture failure"));
        DanmakuApi.responses.put("C|Show",result(31,"Show",1,false));
        SearchOutcome hit=c.route(false);
        check("C".equals(hit.base)&&hit.result.episodes.get(0).id==31,"error then empty response advances to matching source");
        check(DanmakuApi.calls.equals(Arrays.asList("A|Show","B|Show","C|Show")),"requests execute sequentially in saved order");
        c=fresh("A","B");DanmakuApi.responses.put("A|Show",result(1,"Show",1,false));
        check("A".equals(c.route(false).base)&&DanmakuApi.calls.size()==1,"first complete match stops all later requests");
        c=fresh("A","B");
        DanmakuApi.responses.put("A|Show",result(1,"Unrelated",1,false));
        DanmakuApi.responses.put("B|Show",result(2,"Show",1,false));
        check("B".equals(c.route(false).base),"nonmatching episode candidates do not stop automatic routing");
        c=fresh("A","B");
        DanmakuApi.responses.put("A|Show",result(1,"Show",1,true));
        DanmakuApi.responses.put("B|Show",result(2,"Show",1,false));
        check("B".equals(c.route(false).base),"truncated match cannot stop automatic routing");
        c=fresh("A","B");
        DanmakuApi.responses.put("A|Show",result(1,"Unrelated",1,false));
        DanmakuApi.responses.put("B|Show",result(2,"Show",1,false));
        check("A".equals(c.route(true).base)&&DanmakuApi.calls.size()==1,"interactive search preserves first nonempty source for manual choice");
        c=fresh("A","B");
        DanmakuApi.responses.put("A|Show",result(11,"Other",1,false));
        DanmakuApi.responses.put("B|Show",result(22,"Another",1,false));
        hit=c.route(false);
        check(hit.base.equals("A")&&hit.result.episodes.size()==1&&hit.result.episodes.get(0).id==11,
                "unmatched fallback keeps one source list without cross-source ID merging");
        c=fresh("A","B");
        DanmakuApi.responses.put("A|Show",new IOException("first"));
        DanmakuApi.responses.put("B|Show",new IOException("last"));
        try{c.route(false);throw new AssertionError("all failures");}
        catch(IOException expected){check(expected.getMessage().equals("last"),"all-source failure reports terminal request error");}
        c=fresh("A","B");c.generation++;
        final DanmakuRoutingHostContract interrupted=c;
        DanmakuApi.afterRequest=()->interrupted.generation++;
        cancelled(c,"generation change during request cancels before next source");
        check(DanmakuApi.calls.size()==1,"cancelled request launches no fallback source");
        c=fresh("A","B");
        final DanmakuRoutingHostContract disabled=c;
        DanmakuApi.afterRequest=()->DanmakuPrefs.on=false;
        cancelled(disabled,"disabled feature cancels routing after current response");
        check(DanmakuApi.calls.size()==1,"disabled feature launches no fallback");
        c=fresh("A");Thread.currentThread().interrupt();
        try{cancelled(c,"thread interruption cancels before first source");}
        finally{Thread.interrupted();}
        check(DanmakuApi.calls.isEmpty(),"interrupted routing performs no request");

        c=fresh("A","B");
        DanmakuApi.responses.put("A|Show",new DanmakuApi.SearchResult(Collections.emptyList(),false));
        DanmakuApi.responses.put("B|Show",result(9,"Show",1,false));
        DanmakuApi.responses.put("B|comments:9",Collections.singletonList(new DanmakuApi.Comment("from B")));
        c.search("Show",false);c.worker.run();c.ui.run();c.worker.run();c.ui.run();
        check(c.source.equals("B")&&c.selectedId==9&&c.view.comments.size()==1,
                "controller loads selected episode from successful source");
        check(DanmakuApi.calls.contains("B|comments:9")&&!DanmakuApi.calls.contains("A|comments:9"),
                "episode ID is sent only to its originating source");
        check(DanmakuPrefs.writes==1&&DanmakuPrefs.memoSource.equals("B")&&DanmakuPrefs.memoId==9,
                "successful current response stores memo with its own source");

        c=fresh("A","B");DanmakuApi.responses.put("A|Show",result(1,"Show",1,true));
        c.search("Show",false);c.worker.run();c.ui.run();
        check(c.selectedId==0&&c.truncatedResults&&c.worker.tasks.isEmpty(),
                "controller never auto-loads truncated fallback candidates");
        c=fresh("A");DanmakuApi.responses.put("A|Show",result(1,"Show",1,false));
        c.search("Show",false);c.worker.run();c.cancel();c.ui.run();
        check(c.candidates.isEmpty()&&c.worker.tasks.isEmpty(),"cancelled queued search response cannot select or load");
        c=fresh("A");DanmakuApi.responses.put("A|Show",result(1,"Show",1,false));
        c.search("Show",true);c.worker.run();c.ui.run();
        IntConsumer staleChoice=c.drawer.choice;c.source="B";
        staleChoice.accept(0);
        check(c.worker.tasks.isEmpty()&&c.selectedId==0,"old choice window cannot use IDs after source change");
        c=fresh("A");DanmakuApi.responses.put("A|comments:7",Collections.singletonList(new DanmakuApi.Comment("late")));
        c.keyword="old";c.load(7,"old",false);c.worker.run();c.cancel();c.keyword="new";c.ui.run();
        check(c.view.comments.isEmpty()&&DanmakuPrefs.writes==0,"late comments cannot draw or write memo for another episode");

        c=fresh("A");
        DanmakuApi.responses.put("A|Show",result(1,"Show",1,true));
        DanmakuApi.responses.put("A|Show之Arc",result(8,"Show之Arc",1,false));
        DanmakuApi.SearchResult alias=c.searchOne("A","Show",1,2,"Show之Arc",0,"A");
        check(!alias.hasMore&&alias.episodes.get(0).id==8,"complete arc query can resolve truncated generic query");
        c=fresh("A","B");c.source="B";
        check(c.refreshSource().equals("B"),"refresh retains the successful fallback source");
        c.identityChanged=true;
        check(c.refreshSource().equals("A"),"configuration change restarts from saved source order");
        c.identityChanged=false;DanmakuSources.active="A";
        check(c.refreshSource().equals("A"),"explicit pin replaces the successful fallback on refresh");
        DanmakuSources.active="";DanmakuSources.values.clear();
        check(c.refreshSource().isEmpty(),"empty configuration clears current source on refresh");

        c=fresh("A","B");c.keyword="Show";
        DanmakuPrefs.memos.put("B",new String[]{"42","saved B"});
        check(c.recalled()&&c.source.equals("B")&&c.selectedId==42,
                "recall finds memo on the second saved source and retains source identity");
        c=fresh("A","B");c.keyword="Show";DanmakuSources.active="A";
        DanmakuPrefs.memos.put("B",new String[]{"42","saved B"});
        check(!c.recalled()&&c.worker.tasks.isEmpty(),"manual pin prevents recall from another source");
        c=fresh("A","B");c.keyword="Show";
        DanmakuPrefs.memos.put("A",new String[]{"invalid","bad"});
        DanmakuPrefs.memos.put("B",new String[]{"43","valid"});
        check(c.recalled()&&c.source.equals("B")&&c.selectedId==43,
                "invalid memo cannot block a later source's valid memo");

        check(checks>=32,"routing scenario count");
        System.out.println("RESULT PASS: "+checks+" checks; offline production routing methods");
    }
}
