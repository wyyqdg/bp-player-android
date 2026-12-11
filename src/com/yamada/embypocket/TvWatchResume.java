package com.yamada.embypocket;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** TV presenter for the existing all-server resume data and detail/long-press actions. */
final class TvWatchResume extends LinearLayout {
    interface Cards { View card(Server server, JSONObject item, int width); }
    private final WatchPage.Host host;
    private final Cards cards;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Shelf> shelves = new LinkedHashMap<>();
    private ExecutorService worker;
    private int generation, availableWidth;
    private boolean active;

    private static final class Shelf {
        final Server server;
        JSONObject response;
        Shelf(Server server, JSONObject response) { this.server=server; this.response=response; }
    }

    TvWatchResume(WatchPage.Host host, Cards cards, Runnable changed) {
        super(host.ctx());
        this.host=host;this.cards=cards;this.changed=changed;
        setOrientation(VERTICAL);setClipChildren(false);setClipToPadding(false);
    }

    boolean setAvailableWidth(int width) {
        if (width <= 0 || width == availableWidth) return false;
        availableWidth=width;
        render();
        return true;
    }

    void restyle() { render(); }

    void stop() {
        active=false;generation++;main.removeCallbacksAndMessages(null);
        if (worker != null) worker.shutdownNow();
        worker=null;
    }

    void reload() {
        stop();active=true;
        final int token=++generation;
        worker=Executors.newFixedThreadPool(3);
        List<Server> servers=host.store().servers();
        Map<String, Shelf> previous=new LinkedHashMap<>(shelves);
        shelves.clear();
        for (Server server : servers) {
            JSONObject cache=HomeCache.read(host.ctx(),server);
            JSONObject response=cache == null ? null : cache.optJSONObject("resume");
            Shelf old=previous.get(server.id);
            if (response == null && old != null && ResumeData.accountKey(old.server).equals(ResumeData.accountKey(server))) response=old.response;
            shelves.put(server.id,new Shelf(server,response));
        }
        render();
        for (Server server : servers) {
            if (server.token == null || server.token.isEmpty()) continue;
            worker.submit(() -> {
                JSONObject response=null;
                try { response=EmbyApi.resume(server,24); } catch (Exception ignored) {}
                final JSONObject fresh=ResumeData.valid(response) ? response : null;
                if (Thread.currentThread().isInterrupted()) return;
                if (fresh != null) try { HomeCache.mergeWrite(host.ctx(),server,fresh,null,null); } catch (Exception ignored) {}
                main.post(() -> {
                    if (!active || token != generation || fresh == null) return;
                    Shelf shelf=shelves.get(server.id);
                    if (shelf == null || String.valueOf(shelf.response).equals(String.valueOf(fresh))) return;
                    shelf.response=fresh;render();
                });
            });
        }
    }

    private void render() {
        ScrollView scroll=parentScroll();
        TvHomeFocus.State saved=TvHomeFocus.capture(this,scroll);
        removeAllViews();
        int width=TvHomeLayout.resumeWidth(getContext(),availableWidth > 0 ? availableWidth : Ui.dp(getContext(),584));
        int count=0;
        addView(WatchViews.section(getContext(),"继续观看","媒体库"));
        for (Shelf shelf : shelves.values()) {
            JSONObject json=shelf.response == null ? null : shelf.response.optJSONObject("json");
            JSONArray items=json == null ? null : json.optJSONArray("Items");
            LinearLayout strip=new LinearLayout(getContext());strip.setOrientation(HORIZONTAL);strip.setClipChildren(false);
            strip.setPadding(0,Ui.dp(getContext(),8),0,Ui.dp(getContext(),12));
            for (int i=0;items != null && i<items.length();i++) {
                JSONObject item=items.optJSONObject(i);
                if (item == null || item.optString("Id").isEmpty()) continue;
                View card=cards.card(shelf.server,item,width);
                TvHomeFocus.bind(card,"watch:resume:"+shelf.server.id+":"+item.optString("Id"));
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(width,-2);
                if (strip.getChildCount()>0) lp.leftMargin=Ui.dp(getContext(),16);
                strip.addView(card,lp);count++;
            }
            if (strip.getChildCount()==0) continue;
            TextView title=WatchViews.text(getContext(),ServerLabels.displayName(shelf.server),16,Ui.TEXT_DIM);
            title.setPadding(0,Ui.dp(getContext(),14),0,0);addView(title);
            HorizontalScrollView rail=new HorizontalScrollView(getContext());
            rail.setHorizontalScrollBarEnabled(false);rail.setClipToPadding(false);rail.setFocusable(false);
            TvHomeFocus.bind(rail,"watch:resume-rail:"+shelf.server.id);
            rail.addView(strip,new FrameLayout.LayoutParams(-2,-2));addView(rail,new LinearLayout.LayoutParams(-1,-2));
        }
        if (count==0) WatchViews.empty(this,"暂无继续观看","播放过的影片和剧集将在这里显示。");
        TvUi.decorate(this);
        if (changed != null) changed.run();
        TvHomeFocus.restore(this,scroll,saved);
    }

    private ScrollView parentScroll() {
        for (View view=this;view.getParent() instanceof View;view=(View)view.getParent())
            if (view.getParent() instanceof ScrollView) return (ScrollView)view.getParent();
        return null;
    }

    @Override protected void onDetachedFromWindow() { stop();super.onDetachedFromWindow(); }
}
