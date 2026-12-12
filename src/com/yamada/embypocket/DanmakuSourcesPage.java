package com.yamada.embypocket;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Danmaku source list page (a real page, not a dialog/overlay). */
public final class DanmakuSourcesPage extends FrameLayout {

    private final Activity activity;
    private final Runnable onClose;
    private ScrollView scroll;
    private boolean editing;
    private int editingIndex=-1;
    /** Panels currently in the tree, so a late backdrop injection reaches all of them. */
    private final List<Glass.Panel> panels=new ArrayList<>();
    private View backdrop;
    private LinearLayout contentBox;
    private int appliedPad=-1;
    private boolean testingAll,testingOne;
    private String listReturnTag;

    public DanmakuSourcesPage(Activity activity,Runnable onClose){
        super(activity);
        this.activity=activity;
        this.onClose=onClose;
        setBackgroundColor(Color.TRANSPARENT);
        renderList();
    }

    public void reload(){if(!editing)renderList();}

    private int dp(int v){return Math.round(activity.getResources().getDisplayMetrics().density*v);}
    private boolean tv(){return TvUi.isTv(activity);}
    private float tvSize(float size){
        if(!tv())return size;
        if(size>=24)return 30;
        if(size>=22)return 28;
        if(size>=16)return 20;
        if(size>=15)return 18;
        if(size>=14)return 17;
        if(size>=12)return 15;
        return 14;
    }
    private int rowMin(){return TvConfigUi.rowHeight(activity,40,56);}

    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(activity);
        t.setText(s);t.setTextSize(tvSize(size));t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void bindContent(LinearLayout content){
        contentBox=content;appliedPad=-1;applyPad();
    }
    private void applyPad(){
        if(contentBox==null)return;
        int width=getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels;
        int pad=TvConfigUi.pagePad(activity,width);
        if(pad==appliedPad)return;
        appliedPad=pad;
        contentBox.setPadding(pad,dp(18),pad,dp(tv()?22:18));
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        super.onSizeChanged(w,h,ow,oh);
        if(w!=ow)applyPad();
    }

    private Glass.Panel panel(boolean failed){
        Glass.Panel p=new Glass.Panel(activity);
        p.setSurfaceRadius(18);
        p.applyTheme(failed?ServerConnections.failureTheme(Theme.get()):Theme.get());
        p.setBackground(Ui.round(Color.TRANSPARENT,dp(18)));
        p.setClipToOutline(true);
        if(backdrop!=null)p.setBackdrop(backdrop);
        panels.add(p);
        return p;
    }

    /** Same sibling-wallpaper contract as SettingsPage: sample the real backdrop, never this page. */
    void setBackdrop(View view){
        View parent=this;
        while(parent!=null){
            if(parent==view)throw new IllegalArgumentException("Use an independent wallpaper backdrop");
            parent=parent.getParent() instanceof View?(View)parent.getParent():null;
        }
        backdrop=view;
        for(Glass.Panel p:panels)p.setBackdrop(view);
    }

    private void dropPanels(){
        for(Glass.Panel p:panels)p.setBackdrop(null);
        panels.clear();
    }

    private void renderList(){
        editing=false;editingIndex=-1;
        String current=tv()?TvConfigUi.focusedTag(findFocus(),"danmaku."):null;
        String restoreTag=current!=null&&!current.startsWith("danmaku.field.")?current:listReturnTag;
        listReturnTag=null;
        dropPanels();
        setBackgroundColor(Color.TRANSPARENT);
        removeAllViews();
        List<DanmakuSources.Source> all=DanmakuSources.list(activity);
        scroll=new ScrollView(activity);
        LinearLayout content=new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        bindContent(content);

        LinearLayout header=new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back=text("‹ 返回",16,Ui.TEXT,false);
        back.setPadding(dp(8),dp(12),dp(16),dp(12));
        if(tv())back.setMinHeight(rowMin());
        back.setTag("danmaku.back");
        back.setOnClickListener(v->{TvConfigUi.hideIme(this);if(onClose!=null)onClose.run();});
        header.addView(back,new LinearLayout.LayoutParams(-2,-2));
        TextView title=text("弹幕 API",24,Ui.TEXT,true);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1f));
        TextView testAll=text(testingAll?"测试中…":"全部测试",14,Ui.TEXT,false);
        testAll.setGravity(Gravity.CENTER);
        testAll.setPadding(dp(12),dp(12),dp(12),dp(12));
        if(tv())testAll.setMinHeight(rowMin());
        testAll.setTag("danmaku.test.all");
        testAll.setEnabled(!testingAll);testAll.setAlpha(testingAll?0.5f:1f);
        testAll.setOnClickListener(v->{
            if(testingAll)return;
            testingAll=true;testAll.setText("测试中…");testAll.setEnabled(false);testAll.setAlpha(0.5f);
            DanmakuSources.probeAll(activity,()->{if(!testingAll)return;testingAll=false;renderList();});
        });
        header.addView(testAll,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.bottomMargin=dp(18);
        content.addView(header,hp);

        if(all.isEmpty()){
            Glass.Panel empty=panel(false);
            TextView none=text("还没有弹幕源，点下方添加",14,Ui.TEXT_DIM,false);
            none.setPadding(dp(20),dp(30),dp(20),dp(30));
            empty.addView(none,new FrameLayout.LayoutParams(-1,-2));
            content.addView(empty,new LinearLayout.LayoutParams(-1,-2));
        }

        for(int i=0;i<all.size();i++){
            final int index=i;
            final DanmakuSources.Source src=all.get(i);
            final String key=src.url==null?"":src.url;
            String state=src.state==null?DanmakuSources.STATE_UNKNOWN:src.state;
            boolean down=DanmakuSources.STATE_DOWN.equals(state);
            Glass.Panel row=panel(down);
            LinearLayout body=new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(tv()?20:16),dp(tv()?16:14),dp(tv()?20:16),dp(tv()?14:14));

            LinearLayout line=new LinearLayout(activity);
            line.setGravity(Gravity.CENTER_VERTICAL);
            View dot=new View(activity);
            dot.setBackground(Ui.round(DanmakuSources.STATE_OK.equals(state)?Ui.successText(activity):(down?Ui.errorText(activity):Ui.TEXT_DIM),dp(5)));
            LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(dp(tv()?12:10),dp(tv()?12:10));dlp.rightMargin=dp(10);
            line.addView(dot,dlp);
            String label=(src.name==null||src.name.trim().length()==0)?src.host():src.name;
            line.addView(text(label,16,Ui.TEXT,true),new LinearLayout.LayoutParams(0,-2,1f));
            line.addView(text(state,12,Ui.TEXT_DIM,false),new LinearLayout.LayoutParams(-2,-2));
            body.addView(line,new LinearLayout.LayoutParams(-1,-2));

            TextView host=text(src.host(),12,Ui.TEXT_DIM,false);
            LinearLayout.LayoutParams hlp=new LinearLayout.LayoutParams(-1,-2);hlp.topMargin=dp(5);
            body.addView(host,hlp);

            LinearLayout actions=new LinearLayout(activity);
            actions.setGravity(Gravity.END);
            TextView edit=text("编辑",14,Ui.TEXT,false);
            edit.setGravity(Gravity.CENTER);
            edit.setPadding(dp(14),dp(10),dp(14),dp(10));
            if(tv())edit.setMinHeight(rowMin());
            edit.setTag("danmaku.edit."+key);
            edit.setOnClickListener(v->openEditor(index));
            TextView del=text("删除",14,Ui.TEXT_DIM,false);
            del.setGravity(Gravity.CENTER);
            del.setPadding(dp(14),dp(10),dp(8),dp(10));
            if(tv())del.setMinHeight(rowMin());
            del.setTag("danmaku.del."+key);
            del.setOnClickListener(v->{
                List<DanmakuSources.Source> cur=DanmakuSources.list(activity);
                // Match by URL, not the render index: a phone sync can shift indices before this tap.
                int at=-1;for(int j=0;j<cur.size();j++){String u=cur.get(j).url==null?"":cur.get(j).url;if(u.equals(key)){at=j;break;}}
                if(at>=0){
                    cur.remove(at);
                    try{
                        // Same atomic path clears the active pin when the removed source was pinned.
                        if(!DanmakuSources.replaceChecked(activity,cur,DanmakuPrefs.enabled(activity)))return;
                    }catch(IllegalArgumentException invalid){return;}
                }
                renderList();
            });
            actions.addView(edit,new LinearLayout.LayoutParams(-2,-2));
            actions.addView(del,new LinearLayout.LayoutParams(-2,-2));
            LinearLayout.LayoutParams alp=new LinearLayout.LayoutParams(-1,-2);alp.topMargin=dp(tv()?10:6);
            body.addView(actions,alp);

            row.addView(body,new FrameLayout.LayoutParams(-1,-2));
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=dp(tv()?14:12);
            content.addView(row,rp);
        }

        Glass.Panel add=panel(false);
        TextView addText=text("＋ 添加弹幕源",16,Ui.TEXT,true);
        addText.setGravity(Gravity.CENTER);
        addText.setPadding(dp(16),dp(tv()?20:18),dp(16),dp(tv()?20:18));
        if(tv())addText.setMinHeight(TvConfigUi.rowHeight(activity,64,68));
        addText.setTag("danmaku.add");
        addText.setOnClickListener(v->openEditor(-1));
        add.addView(addText,new FrameLayout.LayoutParams(-1,-2));
        content.addView(add,new LinearLayout.LayoutParams(-1,-2));
        if(tv()){
            TextView pair=text("▦ 手机扫码添加",16,Ui.ACCENT,true);pair.setGravity(Gravity.CENTER);pair.setPadding(dp(16),dp(18),dp(16),dp(18));
            pair.setMinHeight(TvConfigUi.rowHeight(activity,64,68));pair.setTag("danmaku.pair");
            pair.setOnClickListener(v->LanConfigPairingActivity.open(activity,LanConfigPairingServer.MODE_DANMAKU,""));
            LinearLayout.LayoutParams pairLp=new LinearLayout.LayoutParams(-1,-2);pairLp.topMargin=dp(10);content.addView(pair,pairLp);
        }

        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        if(tv()){
            UiStyle.protect(this);
            TvUi.decorate(content);
            TvConfigUi.linkTree(content);
            final String tag=restoreTag;
            post(()->{
                View restored=tag==null?null:TvConfigUi.findByTag(this,tag);
                if(restored!=null&&restored.isAttachedToWindow()){if(!restored.isFocused())restored.requestFocus();}
                else if(findFocus()==null)TvConfigUi.focusFirst(content);
            });
        }
    }

    private void openEditor(int index){
        if(tv())listReturnTag=TvConfigUi.focusedTag(findFocus(),"danmaku.");
        renderEditor(index);
    }

    private void renderEditor(int index){
        editing=true;editingIndex=index;
        final String baseVersion=DanmakuSources.configurationVersion(activity);
        dropPanels();
        setBackgroundColor(Color.TRANSPARENT);
        removeAllViews();
        List<DanmakuSources.Source> all=DanmakuSources.list(activity);
        DanmakuSources.Source src=(index>=0&&index<all.size())?all.get(index):new DanmakuSources.Source("","","","");

        ScrollView sc=new ScrollView(activity);
        LinearLayout content=new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        bindContent(content);

        content.addView(text(index>=0?"编辑弹幕源":"添加弹幕源",22,Ui.TEXT,true),new LinearLayout.LayoutParams(-1,-2));

        // Only two inputs are asked for: a display name and the API endpoint.
        EditText name=field("弹幕名称（留空用域名）",src.name,false);
        EditText url=field("弹幕接口",src.url,false);
        name.setTag("danmaku.field.name");url.setTag("danmaku.field.url");
        content.addView(name,fieldParams());
        content.addView(url,fieldParams());

        LinearLayout actions=new LinearLayout(activity);
        actions.setGravity(Gravity.END);
        TextView test=text("测试",15,Ui.TEXT,false);
        test.setGravity(Gravity.CENTER);
        test.setPadding(dp(14),dp(12),dp(14),dp(12));
        if(tv())test.setMinHeight(rowMin());
        test.setTag("danmaku.field.test");
        test.setOnClickListener(v->{
            if(testingOne)return;
            final String pu=url.getText().toString().trim();
            if(pu.length()==0){url.setHint("接口地址不能为空");url.setHintTextColor(Ui.errorText(activity));return;}
            testingOne=true;test.setText("测试中…");test.setTextColor(Ui.TEXT_DIM);test.setEnabled(false);
            new Thread(() -> {
                boolean ok=DanmakuSources.probe(activity,new DanmakuSources.Source(pu,"","",""));
                post(() -> {testingOne=false;test.setEnabled(true);test.setText(ok?"测试：可达":"测试：不可达");test.setTextColor(ok?Ui.successText(activity):Ui.errorText(activity));});
            }).start();
        });
        TextView cancel=text("取消",15,Ui.TEXT_DIM,false);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(14),dp(12),dp(14),dp(12));
        if(tv())cancel.setMinHeight(rowMin());
        cancel.setTag("danmaku.field.cancel");
        cancel.setOnClickListener(v->{TvConfigUi.hideIme(this);renderList();});
        TextView save=text("保存",15,Ui.TEXT,true);
        save.setGravity(Gravity.CENTER);
        save.setPadding(dp(14),dp(12),dp(14),dp(12));
        if(tv())save.setMinHeight(rowMin());
        save.setTag("danmaku.field.save");
        save.setOnClickListener(v->{
            List<DanmakuSources.Source> cur=DanmakuSources.list(activity);
            String u=url.getText().toString().trim();
            String n=name.getText().toString().trim();
            if(u.length()==0){url.setHint("接口地址不能为空");url.setHintTextColor(Ui.errorText(activity));return;}
            DanmakuSources.Source target;
            if(index>=0&&index<cur.size()){
                target=cur.get(index);
                target.url=u;
                // appId/appSecret stay untouched: they are no longer edited here.
            }else{
                target=new DanmakuSources.Source(u,n,"","");
                cur.add(target);
            }
            target.name=n.length()==0?target.host():n;
            try{
                // Same duplicate/URL/5-source rules as the phone batch editor, in one atomic commit.
                if(!DanmakuSources.replaceChecked(activity,cur,DanmakuPrefs.enabled(activity),baseVersion)){
                    url.setHint("保存失败，请检查存储空间");url.setHintTextColor(Ui.errorText(activity));return;
                }
            }catch(IllegalStateException conflict){
                url.setHint(conflict.getMessage()==null?"弹幕配置已更改，请重新打开":conflict.getMessage());
                url.setHintTextColor(Ui.errorText(activity));return;
            }catch(IllegalArgumentException invalid){
                url.setHint(invalid.getMessage()==null?"弹幕源无效":invalid.getMessage());
                url.setHintTextColor(Ui.errorText(activity));return;
            }
            TvConfigUi.hideIme(this);
            renderList();
        });
        actions.addView(test,new LinearLayout.LayoutParams(-2,-2));
        actions.addView(cancel,new LinearLayout.LayoutParams(-2,-2));
        actions.addView(save,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams alp=new LinearLayout.LayoutParams(-1,-2);alp.topMargin=dp(tv()?14:10);
        content.addView(actions,alp);

        sc.addView(content,new ScrollView.LayoutParams(-1,-2));
        addView(sc,new FrameLayout.LayoutParams(-1,-1));
        if(tv()){
            UiStyle.protect(this);
            TvUi.decorate(content);
            TvConfigUi.linkTree(content);
            TvConfigUi.imeNext(name,url);
            TvConfigUi.imeSubmit(url,save);
            post(()->{if(editing&&name.isAttachedToWindow())name.requestFocus();});
        }
    }

    private EditText field(String hint,String value,boolean secret){
        EditText e=new EditText(activity);
        e.setHint(hint);
        e.setText(value==null?"":value);
        TvConfigUi.field(e,14f,18f);
        e.setSingleLine(true);
        e.setHintTextColor(Ui.TEXT_MUTE);
        e.setTextColor(Ui.TEXT);
        UiStyle.role(e,"servers.input");
        e.setBackground(Ui.inputSurface(activity));
        e.setPadding(dp(12),dp(tv()?15:13),dp(12),dp(tv()?15:13));
        if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private LinearLayout.LayoutParams fieldParams(){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=dp(10);
        return p;
    }

    /** true when this page consumed the back press. */
    public boolean back(){
        if(editing){TvConfigUi.hideIme(this);renderList();return true;}
        return false;
    }
}
