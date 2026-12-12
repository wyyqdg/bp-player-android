package com.yamada.embypocket;

import android.app.Activity;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.Toast;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Compact setting groups. Audio, subtitle and danmaku live inside the playback group. */
public final class SettingsPage extends FrameLayout {
    /** Nested rows shown inside the playback group. */
    private static final String[] SUB_KEYS={"audio","subtitle","danmaku","exo","mpv"};
    private static final String[] SUB_NAMES={"音频","字幕","弹幕","EXO 播放设置","MPV 播放设置"};
    private static final int[] SUB_COLORS={0xff468cac,0xff4eaa73,0xffc09531,0xff5b7fc7,0xff9a6ac4};
    private final Activity activity;
    private final boolean television;
    private final android.util.SparseArray<String> tvFocusByGroup=new android.util.SparseArray<>();
    private final android.util.SparseIntArray tvScrollByGroup=new android.util.SparseIntArray();
    private int builtGroup=-1,tvLayoutWidth=-1,tvBuildGeneration;
    private boolean tvResizePosted,tvRequestFocus,tvDeferredFocus,traktListening;
    private String tvRequestedTag,tvDeferredTag;
    private final List<Glass.Panel> panels=new ArrayList<>();
    private Theme boundTheme=Theme.get();
    private View backdrop;
    private ScrollView scroll;
    /** -1 root list, 0 playback container, >0 placeholder index inside the playback group. */
    private int group=-1;
    private int listScroll;
    private boolean released;
    private TextView traktStatus,traktLogout;
    private final TraktSync.Listener traktListener=sync->updateTraktStatus();
    private android.app.AlertDialog traktDialog;
    private boolean sourcesOpen;
    private DanmakuSourcesPage sourcesPage;

    public SettingsPage(Activity activity) {
        super(activity);
        this.activity=activity;this.television=TvUi.isTv(activity);
        if(television){setClipChildren(false);setClipToPadding(false);setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);setFocusable(false);}
        UiStyle.protect(this);
        build();
    }
    private int dp(float value){return Ui.dp(activity,value);}
    private TextView text(String value,float size,int color,boolean title){
        TextView v=new TextView(activity);v.setText(value);v.setTextColor(color);
        // Couch typography is explicit, not a side effect of the user's phone font preset.
        // Very large explicit sizes (e.g. the 40sp Trakt device code) must survive the couch
        // clamp; only mid/large body sizes are normalised down to the 28sp couch maximum.
        float resolved=television?(size>=32?size:size>=24?28:size>=15?18:14):size*Math.max(.8f,Math.min(1.35f,Theme.get().style.fontScale));
        v.setTextSize(resolved);
        v.setTypeface(UiStyle.typeface(activity,title));v.setIncludeFontPadding(false);return v;
    }
    private void openSources(){
        if(released)return;
        if(television){
            if(scroll!=null)tvScrollByGroup.put(group,scroll.getScrollY());
            String tag=TvSettingsFocus.semantic(findFocus(),this);if(tag!=null)tvFocusByGroup.put(group,tag);
            tvRequestFocus=true;
        }
        sourcesOpen=true;sourcesPage=null;build();
    }
    private void returnFromSources(){
        sourcesOpen=false;sourcesPage=null;
        if(television){tvRequestFocus=true;tvRequestedTag="tv.settings.option."+group+".弹幕 API";tvDeferredFocus=false;}
        build();
    }

    private void build(){
        if(released)return;
        boundTheme=Theme.get();
        final boolean hadPageFocus=television && hasFocus();
        if(television && scroll!=null && !sourcesOpen){
            tvScrollByGroup.put(builtGroup,scroll.getScrollY());
            String previous=TvSettingsFocus.semantic(findFocus(),this);
            if(previous!=null)tvFocusByGroup.put(builtGroup,previous);
        }
        final boolean moveFocus=television && (hadPageFocus || tvRequestFocus || tvDeferredFocus);
        final String restoreTag=tvRequestedTag!=null?tvRequestedTag:(tvDeferredFocus && tvDeferredTag!=null?tvDeferredTag:tvFocusByGroup.get(group));
        tvDeferredFocus=moveFocus;tvDeferredTag=restoreTag;
        tvRequestFocus=false;tvRequestedTag=null;
        final int generation=++tvBuildGeneration;
        builtGroup=group;
        if(television)tvLayoutWidth=getWidth();
        if(sourcesOpen){
            boolean alreadyAttached=sourcesPage!=null && sourcesPage.getParent()==this;
            if(!alreadyAttached){
                for(Glass.Panel p:panels)p.setBackdrop(null);
                removeAllViews();panels.clear();traktStatus=null;traktLogout=null;setBackgroundColor(Ui.pageSurface());
                if(sourcesPage==null)sourcesPage=new DanmakuSourcesPage(activity,this::returnFromSources);
                if(backdrop!=null)sourcesPage.setBackdrop(backdrop);
                addView(sourcesPage,new FrameLayout.LayoutParams(-1,-1));
            }
            sourcesPage.reload();
            if(television && moveFocus && !alreadyAttached){
                final DanmakuSourcesPage target=sourcesPage;
                target.post(()->{if(released || target!=sourcesPage || generation!=tvBuildGeneration)return;
                    ArrayList<View> focusables=target.getFocusables(View.FOCUS_FORWARD);
                    if(!focusables.isEmpty())focusables.get(0).requestFocus();});
            }
            tvDeferredFocus=false;tvDeferredTag=null;return;
        }
        for(Glass.Panel p:panels)p.setBackdrop(null);
        removeAllViews();panels.clear();setBackgroundColor(Ui.pageSurface());
        traktStatus=null;traktLogout=null;memoRow=null;memoHint=null;
        scroll=new ScrollView(activity);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        scroll.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        if(television){scroll.setClipChildren(false);scroll.setClipToPadding(false);scroll.setFocusable(false);}
        LinearLayout content=new LinearLayout(activity);content.setOrientation(LinearLayout.VERTICAL);
        // Only this page's measured container width participates in its horizontal geometry.
        int pageWidth=Math.max(0,getWidth());
        int pad=television?TvLayout.pagePadding(activity,pageWidth):Math.max(dp(18),Ui.pagePad(activity))+LayoutConfig.sideInset(activity,pageWidth);
        content.setPadding(pad,dp(television?28:20),pad,dp(television?36:28));
        if(television && group<0){
            buildTvDashboard(content,pageWidth);
        }else if(group<0){
            TextView heading=text("设置",25,Ui.TEXT,true);
            LinearLayout.LayoutParams title=new LinearLayout.LayoutParams(-1,-2);title.bottomMargin=dp(22);content.addView(heading,title);
            addRootRow(content,"主题",themeSwitch());
            addRow(content,"themestyle","主题风格 · "+Theme.labelOf(Theme.preset(activity)),Ui.ACCENT,this::pickThemePreset);
            String fontNow = FontStore.path(activity).isEmpty() ? "系统默认" : FontStore.name(activity);
            addRow(content,"fontfile","自定义字体 · "+fontNow,0xff7fd1a8,this::pickFont);

            addRootRow(content,"播放",null);
            addBackupRow(content);
            addTraktRow(content);
        }else if(group==0){
            // Playback is a real subpage too: give D-pad and touch users a visible way out.
            content.addView(header("播放设置"),headerParams());
            // The only place the default player is chosen: a pinned core applies to every new
            // playback, "自动" keeps following the device (mpv when bundled, else ExoPlayer).
            addRow(content,"player","首选播放器 · "+PlayerActivity.coreDefaultLabel(),Ui.ACCENT,this::pickDefaultPlayer);
            addRow(content,"clientua","客户端 UA · "+PlaybackUa.label(activity)+" · "+PlaybackUa.deviceModel(),0xff5b8fb8,this::pickClientUa);
            addRow(content,"watched","看完判定 · "+PlayerActivity.watchLabel(),0xff4eaa73,this::pickWatchThreshold);
            // Core-agnostic: the preloaded bytes are served through the loopback proxy, so
            // whichever core is chosen (EXO or MPV) starts the next episode from disk.
            addRow(content,"seekstyle","进度条样式 · "+SeekSkin.label(activity),0xff4eaa73,this::pickSeekStyle);
            // These 3-D motion preferences belong to the legacy phone shelves; the TV layout
            // uses the reference fixed-card rail, so do not advertise toggles with no TV effect.
            if(!television){
                addRow(content,"resumedepth","继续观看动效 · "+(HomePage.prefsResumeDepth(activity)?"立体卡片":"平滑滑动"),0xff9a6ac4,this::pickResumeDepth);
                addRow(content,"librarydeck","媒体库动效 · "+(HomePage.prefsLibraryDeck(activity)?"立体堆叠":"平铺卡片"),0xff9a6ac4,this::pickLibraryDeck);
            }
            addRow(content,"trailerstrict","预告片匹配 · "+(TrailerPick.strictCjk(activity)?"严格（中文只用豆瓣）":"宽松（允许 YouTube 兜底）"),0xff9a6ac4,this::pickTrailerStrict);
            addRow(content,"detailtrailer","详情页预告片 · "+(DetailActivity.detailTrailers(activity)?"开":"关"),0xff5b8fb8,this::toggleDetailTrailer);
            for(int i=0;i<SUB_KEYS.length;i++){
                final int index=i;
                addRow(content,SUB_KEYS[i],SUB_NAMES[i],SUB_COLORS[i],()->openPlaceholder(index));
            }
        }else{
            int index=group-1;
            LinearLayout header=header(SUB_NAMES[index]);
            content.addView(header,headerParams());
            if(index==2){
                buildDanmaku(content);
            }else if(index==0){
                buildAudio(content);
            }else if(index==1){
                buildSubtitle(content);
            }else if(index==3){
                buildExo(content);
            }else if(index==4){
                buildMpv(content);
            }else{
            Glass.Panel empty=panel();LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);body.setGravity(Gravity.CENTER);
            body.setPadding(dp(20),dp(32),dp(20),dp(32));
            body.addView(new SettingsGlyph(activity,SUB_KEYS[index],SUB_COLORS[index]),new LinearLayout.LayoutParams(dp(48),dp(48)));
            TextView label=text(SUB_NAMES[index],19,Ui.TEXT,true);LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(-2,-2);l.topMargin=dp(18);body.addView(label,l);
            TextView message=text("该分组的功能后续添加",14,Ui.TEXT_DIM,false);message.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams m=new LinearLayout.LayoutParams(-1,-2);m.topMargin=dp(12);body.addView(message,m);
            empty.addView(body,new FrameLayout.LayoutParams(-1,-2));content.addView(empty,new LinearLayout.LayoutParams(-1,-2));
            }
        }
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        final ScrollView target=scroll;final int position=television?tvScrollByGroup.get(group,0):(group<0?listScroll:0);
        if(television){
            TvSettingsFocus.prepare(content,"group."+group);
            if(group<0)TvSettingsFocus.linkVerticalList(content);
        }
        target.post(()->{
            if(released || target!=scroll || generation!=tvBuildGeneration)return;
            target.scrollTo(0,position);
            if(!moveFocus)return; // Building the root never takes focus away from the TV rail.
            if(!isAttachedToWindow()){tvDeferredFocus=true;tvDeferredTag=restoreTag;return;}
            restoreTvFocus(restoreTag);
            tvDeferredFocus=false;tvDeferredTag=null;
        });
    }

    // View-only handoff when the settings rows are rebuilt in a new palette. This phase is
    // never a theme state: only the switch thumb animates, while every page commits together.
    private float themeSwitchPhase = Float.NaN;

    private LumenSwitch themeSwitch() {
        return new LumenSwitch(activity, Theme.get().day, themeSwitchPhase, (day, phase) -> {
            if (released) return;
            themeSwitchPhase = phase;
            try {
                ThemeUiDispatcher.setLumenDay(activity, day);
            } finally {
                themeSwitchPhase = Float.NaN;
            }
        });
    }

    /** One vertical settings list: no cross-column navigation or nested category cards. */
    private void buildTvDashboard(LinearLayout content,int pageWidth){
        TextView title=text("设置",28,Ui.TEXT,true);
        content.addView(title,new LinearLayout.LayoutParams(-1,-2));
        TextView description=text("上下选择设置，按确认键进入",14,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams intro=new LinearLayout.LayoutParams(-1,-2);
        intro.topMargin=dp(8);intro.bottomMargin=dp(20);content.addView(description,intro);
        addRootRow(content,"主题",themeSwitch());
        addRow(content,"themestyle","主题风格 · "+Theme.labelOf(Theme.preset(activity)),Ui.ACCENT,this::pickThemePreset);
        String fontNow=FontStore.path(activity).isEmpty()?"系统默认":FontStore.name(activity);
        addRow(content,"fontfile","自定义字体 · "+fontNow,0xff7fd1a8,this::pickFont);
        addRootRow(content,"播放",null);
        addBackupRow(content);
        addTraktRow(content);
    }

    private void restoreTvFocus(String tag){
        if(!television || released)return;
        View target=TvSettingsFocus.find(this,tag);
        if(target==null && group>=0)target=TvSettingsFocus.find(this,"tv.settings.back."+group);
        if(target==null && group<0)target=TvSettingsFocus.find(this,"tv.settings.root.theme");
        if(target!=null){target.requestFocus();TvSettingsFocus.reveal(target);}
    }

    @Override public void requestChildFocus(View child,View focused){
        super.requestChildFocus(child,focused);
        if(!television || focused==null)return;
        String tag=TvSettingsFocus.semantic(focused,this);
        if(tag!=null)tvFocusByGroup.put(group,tag);
        focused.post(()->{if(!released && focused.hasFocus())TvSettingsFocus.reveal(focused);});
    }

    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);
        if(!television || released || w<=0 || w==tvLayoutWidth || tvResizePosted)return;
        tvResizePosted=true;
        post(()->{tvResizePosted=false;if(!released && getWidth()>0 && getWidth()!=tvLayoutWidth){if(sourcesOpen)tvLayoutWidth=getWidth();else build();}});
    }

    private LinearLayout header(String title){
        LinearLayout header=new LinearLayout(activity);header.setGravity(Gravity.CENTER_VERTICAL);
        View back;
        if(television){
            TextView button=text(group>0?"‹ 返回播放":"‹ 返回设置",17,Ui.TEXT,false);button.setGravity(Gravity.CENTER);
            button.setPadding(dp(12),0,dp(12),0);button.setBackground(Ui.roundStroke(Ui.alpha(Ui.CARD,.6f),dp(14),Math.max(1,dp(1)),Ui.LINE));back=button;
            TvSettingsFocus.tag(back,"back."+group);
        }else back=new Arrow(activity,true);
        back.setContentDescription(group>0?"返回播放":"返回设置");back.setFocusable(true);back.setOnClickListener(v->back());
        LinearLayout.LayoutParams backLp=new LinearLayout.LayoutParams(dp(television?136:48),dp(television?64:48));if(television)backLp.rightMargin=dp(20);header.addView(back,backLp);
        TextView label=text(title,24,Ui.TEXT,true);header.addView(label,new LinearLayout.LayoutParams(0,-2,1f));
        return header;
    }
    private LinearLayout.LayoutParams headerParams(){
        LinearLayout.LayoutParams h=new LinearLayout.LayoutParams(-1,-2);h.bottomMargin=dp(24);return h;
    }
    private void openPlayback(){if(released)return;if(scroll!=null)listScroll=scroll.getScrollY();group=0;enterTvGroup();build();}
    private void openPlaceholder(int index){if(released)return;group=index+1;enterTvGroup();build();}
    private void enterTvGroup(){if(television){tvRequestFocus=true;tvRequestedTag="tv.settings.back."+group;tvScrollByGroup.put(group,0);}}
    private android.graphics.drawable.Drawable settingRipple(){
        int radius=television?dp(18):0;
        return new RippleDrawable(ColorStateList.valueOf(Ui.alpha(Ui.TEXT,.08f)),
                Ui.round(television?Ui.alpha(Ui.CARD,.82f):Color.TRANSPARENT,radius),
                Ui.round(Color.WHITE,radius));
    }

    private Glass.Panel panel(){
        Glass.Panel panel=new Glass.Panel(activity);panel.setSurfaceRadius(18);panel.applyTheme(Theme.get());
        panel.setBackground(Ui.round(Color.TRANSPARENT,dp(18)));panel.setClipToOutline(!television);
        if(television){panel.setClipChildren(false);panel.setClipToPadding(false);panel.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);}
        if(backdrop!=null)panel.setBackdrop(backdrop);panels.add(panel);return panel;
    }
    private LinearLayout settingRow(LinearLayout parent){
        LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(television?18:14),dp(television?6:12),dp(television?18:14),dp(television?6:12));row.setMinimumHeight(dp(television?76:66));
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));return row;
    }
    private LinearLayout settingLabel(LinearLayout row,String title,String description){
        LinearLayout labels=new LinearLayout(activity);labels.setOrientation(LinearLayout.VERTICAL);
        if(television)TvSettingsFocus.tag(row,"option."+group+"."+title);
        TextView titleView=text(title,15,Ui.TEXT,false);titleView.setMaxLines(television?3:Integer.MAX_VALUE);
        labels.addView(titleView,new LinearLayout.LayoutParams(-1,-2));
        if(description!=null){
            TextView hint=text(description,12,Ui.TEXT_DIM,false);hint.setLineSpacing(dp(2),1f);
            LinearLayout.LayoutParams h=new LinearLayout.LayoutParams(-1,-2);h.topMargin=dp(5);labels.addView(hint,h);
        }
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1f));return labels;
    }
    private void divider(LinearLayout parent){
        View line=new View(activity);line.setBackgroundColor(Ui.alpha(Ui.TEXT,.09f));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.leftMargin=lp.rightMargin=dp(14);parent.addView(line,lp);
    }
    private TextView glassAction(String title){
        TextView action=text(title,television?17:13,Ui.TEXT,false);action.setGravity(Gravity.CENTER);
        action.setPadding(dp(8),dp(10),dp(8),dp(10));action.setMinimumHeight(dp(42));
        action.setFocusable(true);GlassButton.apply(action,12);UiStyle.protect(action);return action;
    }
    private void buildAudio(LinearLayout content){
        Glass.Panel surface=panel();LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout rememberRow=settingRow(body);
        settingLabel(rememberRow,"记住音轨","播放时自动选回上次听过的音轨，按语言与编码匹配，换集也生效");
        final Switch remember=new Switch(activity);remember.setChecked(AudioPrefs.remember(activity));
        remember.setContentDescription("记住音轨");remember.setShowText(false);remember.setSplitTrack(false);
        remember.setThumbTintList(ColorStateList.valueOf(Ui.TEXT));
        remember.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
                new int[]{Ui.alpha(Ui.ACCENT,.8f),Ui.alpha(Ui.TEXT,.2f)}));
        LinearLayout.LayoutParams toggle=new LinearLayout.LayoutParams(dp(54),dp(48));toggle.leftMargin=dp(12);
        rememberRow.addView(remember,toggle);
        final TextView last=text(lastAudioText(),12,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams lastParams=new LinearLayout.LayoutParams(-1,-2);
        lastParams.leftMargin=dp(14);lastParams.rightMargin=dp(14);lastParams.bottomMargin=dp(12);
        last.setPadding(0,0,0,0);
        remember.setOnCheckedChangeListener((button,on)->{
            AudioPrefs.setRemember(activity,on);
            last.setText(lastAudioText());
        });
        divider(body);
        LinearLayout labelRow=settingRow(body);
        settingLabel(labelRow,"当前记录","关闭开关后不再覆盖，播放页选中音轨时立即记下");
        body.addView(last,lastParams);
        divider(body);
        LinearLayout clearRow=settingRow(body);
        settingLabel(clearRow,"清除记录",null);
        TextView clear=glassAction("清除");
        clear.setContentDescription("清除音轨记录");
        clear.setOnClickListener(v->{
            AudioPrefs.clear(activity);
            last.setText(lastAudioText());
            Toast.makeText(activity,"已清除音轨记录",Toast.LENGTH_SHORT).show();
        });
        clearRow.addView(clear,new LinearLayout.LayoutParams(dp(76),dp(42)));
        surface.addView(body,new LinearLayout.LayoutParams(-1,-2));
        content.addView(surface,new LinearLayout.LayoutParams(-1,-2));
    }
    /** 字幕分组：记住字幕开关 + 当前记录 + 清除。关掉字幕也会被记住，和音轨一致。 */
    private void buildSubtitle(LinearLayout content){
        Glass.Panel surface=panel();LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout rememberRow=settingRow(body);
        settingLabel(rememberRow,"记住字幕","播放时自动选回上次看过的字幕，按语言与标题匹配；选过「关闭字幕」也会记住");
        final Switch remember=new Switch(activity);remember.setChecked(SubtitlePrefs.remember(activity));
        remember.setContentDescription("记住字幕");remember.setShowText(false);remember.setSplitTrack(false);
        remember.setThumbTintList(ColorStateList.valueOf(Ui.TEXT));
        remember.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
                new int[]{Ui.alpha(Ui.ACCENT,.8f),Ui.alpha(Ui.TEXT,.2f)}));
        LinearLayout.LayoutParams toggle=new LinearLayout.LayoutParams(dp(54),dp(48));toggle.leftMargin=dp(12);
        rememberRow.addView(remember,toggle);
        final TextView last=text(lastSubtitleText(),12,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams lastParams=new LinearLayout.LayoutParams(-1,-2);
        lastParams.leftMargin=dp(14);lastParams.rightMargin=dp(14);lastParams.bottomMargin=dp(12);
        last.setPadding(0,0,0,0);
        remember.setOnCheckedChangeListener((button,on)->{
            SubtitlePrefs.setRemember(activity,on);
            last.setText(lastSubtitleText());
        });
        divider(body);
        LinearLayout labelRow=settingRow(body);
        settingLabel(labelRow,"当前记录","关闭开关后不再覆盖，播放页选中字幕时立即记下");
        body.addView(last,lastParams);
        divider(body);
        LinearLayout clearRow=settingRow(body);
        settingLabel(clearRow,"清除记录",null);
        TextView clear=glassAction("清除");
        clear.setContentDescription("清除字幕记录");
        clear.setOnClickListener(v->{
            SubtitlePrefs.clear(activity);
            last.setText(lastSubtitleText());
            Toast.makeText(activity,"已清除字幕记录",Toast.LENGTH_SHORT).show();
        });
        clearRow.addView(clear,new LinearLayout.LayoutParams(dp(76),dp(42)));
        surface.addView(body,new LinearLayout.LayoutParams(-1,-2));
        content.addView(surface,new LinearLayout.LayoutParams(-1,-2));
    }
    private String lastSubtitleText(){
        String label=SubtitlePrefs.lastLabel(activity);
        if(label.isEmpty()) return "尚未记录字幕，播放时选一次字幕即可";
        return "上次记录："+label;
    }
    private String lastAudioText(){
        String label=AudioPrefs.lastLabel(activity);
        if(label.isEmpty()) return "尚未记录音轨，播放时选一次音轨即可";
        return "上次记录："+label;
    }
    private void buildDanmaku(LinearLayout content){
        Glass.Panel surface=panel();LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout enabledRow=settingRow(body);
        settingLabel(enabledRow,"启用弹幕","关闭后隐藏播放器弹幕按钮，且不请求弹幕");
        Switch enabled=new Switch(activity);enabled.setChecked(DanmakuPrefs.enabled(activity));
        enabled.setContentDescription("启用弹幕");enabled.setShowText(false);enabled.setSplitTrack(false);
        enabled.setThumbTintList(ColorStateList.valueOf(Ui.TEXT));
        enabled.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
                new int[]{Ui.alpha(Ui.ACCENT,.8f),Ui.alpha(Ui.TEXT,.2f)}));
        LinearLayout.LayoutParams toggle=new LinearLayout.LayoutParams(dp(54),dp(48));toggle.leftMargin=dp(12);enabledRow.addView(enabled,toggle);
        enabled.setOnCheckedChangeListener((button,on)->DanmakuPrefs.setEnabled(activity,on));
        divider(body);
        LinearLayout rememberRow=settingRow(body);
        settingLabel(rememberRow,"记住弹幕","同一集只匹配一次，下次直接投放并记住所选源");
        Switch remember=new Switch(activity);remember.setChecked(DanmakuPrefs.remember(activity));
        remember.setContentDescription("记住弹幕");remember.setShowText(false);remember.setSplitTrack(false);
        remember.setThumbTintList(ColorStateList.valueOf(Ui.TEXT));
        remember.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
                new int[]{Ui.alpha(Ui.ACCENT,.8f),Ui.alpha(Ui.TEXT,.2f)}));
        LinearLayout.LayoutParams memo=new LinearLayout.LayoutParams(dp(54),dp(48));memo.leftMargin=dp(12);rememberRow.addView(remember,memo);
        remember.setOnCheckedChangeListener((button,on)->{DanmakuPrefs.setRemember(activity,on);refreshMemo();});
        divider(body);
        memoRow=settingRow(body);
        LinearLayout memoLabels=settingLabel(memoRow,"已记住的剧集","点按清空，下次播放重新匹配");
        memoHint=(TextView)memoLabels.getChildAt(1);
        LinearLayout.LayoutParams memoArrow=new LinearLayout.LayoutParams(dp(24),dp(24));memoArrow.leftMargin=dp(8);memoRow.addView(new Arrow(activity,false),memoArrow);
        memoRow.setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.alpha(Ui.TEXT,.1f)),null,Ui.round(Color.WHITE,0)));
        memoRow.setOnClickListener(v->{DanmakuPrefs.clearMemo(activity);refreshMemo();});
        refreshMemo();
        divider(body);
        LinearLayout apiRow=settingRow(body);
        LinearLayout labels=settingLabel(apiRow,"弹幕 API","多个源 · 自动测活 · 失败标红");
        TextView url=text(DanmakuSources.summary(activity),12,Ui.TEXT_MUTE,false);url.setSingleLine(true);url.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams u=new LinearLayout.LayoutParams(-1,-2);u.topMargin=dp(5);labels.addView(url,u);
        LinearLayout.LayoutParams arrow=new LinearLayout.LayoutParams(dp(24),dp(24));arrow.leftMargin=dp(8);apiRow.addView(new Arrow(activity,false),arrow);
        apiRow.setFocusable(true);apiRow.setContentDescription("弹幕 API 源列表，"+DanmakuPrefs.api(activity));
        apiRow.setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.alpha(Ui.TEXT,.1f)),null,Ui.round(Color.WHITE,0)));
        apiRow.setOnClickListener(v->openSources());
        divider(body);
        LinearLayout conversion=new LinearLayout(activity);conversion.setOrientation(LinearLayout.VERTICAL);conversion.setPadding(dp(14),dp(12),dp(14),dp(14));
        conversion.addView(text("中文繁简转换",15,Ui.TEXT,false),new LinearLayout.LayoutParams(-1,-2));
        LinearLayout choices=new LinearLayout(activity);choices.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(10);conversion.addView(choices,cp);
        String[] names={"不转换","转简体","转繁体"};TextView[] options=new TextView[3];
        for(int i=0;i<options.length;i++){
            final int value=i;TextView option=glassAction(names[i]);options[i]=option;
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1f);if(i>0)lp.leftMargin=dp(6);choices.addView(option,lp);
            option.setOnClickListener(v->{DanmakuPrefs.setConversion(activity,value);updateConversion(options);});
        }
        updateConversion(options);body.addView(conversion,new LinearLayout.LayoutParams(-1,-2));
        divider(body);
        buildDanmakuAppearance(body);
        surface.addView(body,new FrameLayout.LayoutParams(-1,-2));content.addView(surface,new LinearLayout.LayoutParams(-1,-2));
    }

    /**
     * Appearance block for the overlay: one stepper for the lane cap and four sliders. Slider
     * movement previews on the live view when one exists and only commits on release, so a drag
     * across the track does not write a preference a hundred times.
     */
    private void buildDanmakuAppearance(LinearLayout body){
        LinearLayout hint=new LinearLayout(activity);hint.setOrientation(LinearLayout.VERTICAL);
        hint.setPadding(dp(14),dp(12),dp(14),dp(2));
        hint.addView(text("显示效果",15,Ui.TEXT,false),new LinearLayout.LayoutParams(-1,-2));
        TextView sub=text("拖动即时预览，松手保存；播放中同样生效",12,Ui.TEXT_MUTE,false);
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.topMargin=dp(5);hint.addView(sub,sp);
        body.addView(hint,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout linesRow=settingRow(body);
        LinearLayout linesLabel=settingLabel(linesRow,"最大行数","自动按屏幕高度算，也可手动封顶");
        final TextView linesValue=text("",12,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams lv=new LinearLayout.LayoutParams(-1,-2);lv.topMargin=dp(4);linesLabel.addView(linesValue,lv);
        LinearLayout stepper=new LinearLayout(activity);stepper.setGravity(Gravity.CENTER_VERTICAL);
        TextView minus=glassAction("−");minus.setContentDescription("最大行数减一");
        TextView plus=glassAction("+");plus.setContentDescription("最大行数加一");
        LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(dp(46),dp(40));
        stepper.addView(minus,mp);
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(dp(46),dp(40));pp.leftMargin=dp(6);stepper.addView(plus,pp);
        LinearLayout.LayoutParams st=new LinearLayout.LayoutParams(-2,-2);st.leftMargin=dp(12);linesRow.addView(stepper,st);
        final int[] lines={DanmakuPrefs.maxLines(activity)};
        java.lang.Runnable paint=()->{
            linesValue.setText(lines[0]==0?"自动":"最多 "+lines[0]+" 行");
            minus.setEnabled(lines[0]>0);minus.setAlpha(lines[0]>0?1f:.4f);
            plus.setEnabled(lines[0]<8);plus.setAlpha(lines[0]<8?1f:.4f);
            linesRow.setContentDescription("最大行数，"+(lines[0]==0?"自动":lines[0]+"行"));
        };
        minus.setOnClickListener(v->{if(lines[0]>0){lines[0]--;DanmakuPrefs.setMaxLines(activity,lines[0]);
            liveAppearance();paint.run();}});
        plus.setOnClickListener(v->{if(lines[0]<8){lines[0]++;DanmakuPrefs.setMaxLines(activity,lines[0]);
            liveAppearance();paint.run();}});
        paint.run();
        divider(body);
        danmakuSlider(body,"字号缩放","弹幕文字相对默认大小",50,150,5,
                DanmakuPrefs.scale(activity),value->DanmakuPrefs.setScale(activity,value),value->value+"%");
        divider(body);
        danmakuSlider(body,"行间距","多行弹幕之间额外留白",0,24,1,
                DanmakuPrefs.spacing(activity),value->DanmakuPrefs.setSpacing(activity,value),value->value+" dp");
        divider(body);
        danmakuSlider(body,"不透明度","文字与描边一起变淡",20,100,5,
                DanmakuPrefs.alpha(activity),value->DanmakuPrefs.setAlpha(activity,value),value->value+"%");
        divider(body);
        danmakuSlider(body,"滚动速度","越小越慢，越大越快",50,200,10,
                DanmakuPrefs.speed(activity),value->DanmakuPrefs.setSpeed(activity,value),value->value+"%");
    }

    /** Theme-colored slider chrome, same palette rules as the theme editor. */
    private void tint(SeekBar bar) {
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.alpha(Ui.TEXT,.18f)));
    }

    /** One labelled slider with a live numeric readout; the callback fires on release only. */
    private void danmakuSlider(LinearLayout body,String name,String note,int min,int max,int step,
                               int current,java.util.function.IntConsumer commit,
                               java.util.function.IntFunction<String> render){
        LinearLayout row=settingRow(body);
        LinearLayout labels=settingLabel(row,name,note);
        final TextView value=text(render.apply(current),12,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams vp=new LinearLayout.LayoutParams(-1,-2);vp.topMargin=dp(4);labels.addView(value,vp);
        SeekBar bar=new SeekBar(activity);bar.setMax((max-min)/step);bar.setProgress((current-min)/step);
        bar.setContentDescription(name);tint(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar seek,int progress,boolean fromUser){
                if(!fromUser)return;
                value.setText(render.apply(min+progress*step));liveAppearance();
            }
            @Override public void onStartTrackingTouch(SeekBar seek){}
            @Override public void onStopTrackingTouch(SeekBar seek){
                int raw=min+seek.getProgress()*step;
                commit.accept(raw);value.setText(render.apply(raw));liveAppearance();
            }
        });
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(150),dp(40));bp.leftMargin=dp(10);
        if(television){
            // Put long explanations above the track, with a full-width remote focus target.
            row.setOrientation(LinearLayout.VERTICAL);labels.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
            bp=new LinearLayout.LayoutParams(-1,dp(64));bp.topMargin=dp(8);
            bar.setKeyProgressIncrement(1);TvSettingsFocus.tag(bar,"slider."+group+"."+name);
            bar.setOnKeyListener((view,key,event)->{
                if(event.getAction()==KeyEvent.ACTION_UP && (key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT)){
                    int raw=min+bar.getProgress()*step;commit.accept(raw);value.setText(render.apply(raw));liveAppearance();
                }
                return false;
            });
        }
        row.addView(bar,bp);
    }

    /**
     * Pushes the stored appearance onto a danmaku view that happens to be alive. The player is a
     * separate activity, so this normally finds nothing and the next playback picks the values up.
     */
    private void liveAppearance(){
        DanmakuView view=DanmakuView.live();
        if(view==null)return;
        view.appearance(DanmakuPrefs.maxLines(activity),DanmakuPrefs.scale(activity),
                DanmakuPrefs.spacing(activity),DanmakuPrefs.alpha(activity),DanmakuPrefs.speed(activity));
    }
    private LinearLayout memoRow;
    private TextView memoHint;
    /** Keeps the remembered-episode row honest: count, disabled state, and description. */
    private void refreshMemo(){
        if(memoRow==null)return;
        int count=DanmakuPrefs.memoCount(activity);
        if(memoHint!=null)
            memoHint.setText(count>0?"已记住 "+count+" 集 · 点按清空":"还没有记住的剧集");
        memoRow.setEnabled(count>0);
        memoRow.setAlpha(count>0?1f:.5f);
        memoRow.setContentDescription(count>0?"已记住的剧集，共"+count+"集，点按清空":"没有已记住的剧集");
    }
    private void updateConversion(TextView[] options){
        int value=DanmakuPrefs.conversion(activity);
        for(int i=0;i<options.length;i++){
            options[i].setSelected(i==value);options[i].setTextColor(i==value?Ui.ACCENT:Ui.TEXT_DIM);
            options[i].setTypeface(UiStyle.typeface(activity,i==value));
            options[i].setContentDescription(options[i].getText()+(i==value?"，已选中":""));
        }
    }
    /** ExoPlayer engine page: decode choices first, then the buffer / disk limits. */
    private void buildExo(LinearLayout content){
        addRow(content,"preload_exo","预加载下一集 · "+PreloadNext.label(activity,"exo"),
                0xff5b7fc7,()->pickPreload("exo"));

        Glass.Panel surface=panel();
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);

        LinearLayout videoRow=settingRow(body);
        settingLabel(videoRow,"视频解码方式","自动按系统排序挑编解码器，也可以强制只用硬件或只用软件");
        final TextView videoValue=text(ExoPrefs.decoderLabel(ExoPrefs.videoDecoder(activity)),13,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams vLp=new LinearLayout.LayoutParams(-2,-2);vLp.leftMargin=dp(10);
        videoRow.addView(videoValue,vLp);
        videoRow.setFocusable(true);
        videoRow.setOnClickListener(v->pickDecoder(true,videoValue));

        divider(body);
        LinearLayout audioRow=settingRow(body);
        settingLabel(audioRow,"音频解码方式","遇到解不了的音轨时，可先试试换成软件解码");
        final TextView audioValue=text(ExoPrefs.decoderLabel(ExoPrefs.audioDecoder(activity)),13,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams aLp=new LinearLayout.LayoutParams(-2,-2);aLp.leftMargin=dp(10);
        audioRow.addView(audioValue,aLp);
        audioRow.setFocusable(true);
        audioRow.setOnClickListener(v->pickDecoder(false,audioValue));

        divider(body);
        danmakuSlider(body,"缓冲时长上限","向前预读的媒体时长，10 - 90 秒；过大会拖慢起播",10,90,10,
                ExoPrefs.bufferSecs(activity),value->ExoPrefs.setBufferSecs(activity,value),
                value->value+" 秒");

        divider(body);
        danmakuSlider(body,"缓冲大小上限","目标缓冲字节数，0 用 ExoPlayer 默认",0,512,64,
                ExoPrefs.bufferMb(activity),value->ExoPrefs.setBufferMb(activity,value),
                value->value==0?"不限制":value+" MB");

        divider(body);
        danmakuSlider(body,"磁盘缓存上限","已缓存的内容再次播放不再走网络，0 关闭",0,20,1,
                ExoPrefs.diskGb(activity),value->ExoPrefs.setDiskGb(activity,value),
                value->value==0?"关闭":value+" GB");

        divider(body);
        LinearLayout clearRow=settingRow(body);
        settingLabel(clearRow,"清空缓存",exoCacheSummary());
        TextView clear=glassAction("清空");
        clear.setContentDescription("清空 ExoPlayer 缓存");
        clear.setOnClickListener(v->{
            long before=ExoPrefs.cacheSize(activity);
            ExoPrefs.clearCache(activity);
            PreloadNext.clearAll(activity);
            Toast.makeText(activity,"已清理 "+ExoPrefs.formatSize(before),Toast.LENGTH_SHORT).show();
            build();
        });
        clearRow.addView(clear,new LinearLayout.LayoutParams(dp(76),dp(42)));

        surface.addView(body,new LinearLayout.LayoutParams(-1,-2));
        content.addView(surface,new LinearLayout.LayoutParams(-1,-2));
    }

    private String exoCacheSummary(){
        String size=ExoPrefs.formatSize(ExoPrefs.cacheSize(activity));
        if(ExoPrefs.diskGb(activity)<=0)return "当前占用 "+size+"，磁盘缓存未启用";
        return "当前占用 "+size+"，上限 "+ExoPrefs.diskGb(activity)+" GB";
    }

    private void pickDecoder(final boolean video,final TextView readout){
        if(released)return;
        final String[] values={ExoPrefs.AUTO,ExoPrefs.HW,ExoPrefs.SW};
        final String[] labels={"自动","硬件","软件"};
        String current=video?ExoPrefs.videoDecoder(activity):ExoPrefs.audioDecoder(activity);
        int checked=0;
        for(int i=0;i<values.length;i++)if(values[i].equals(current))checked=i;
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle(video?"视频解码方式":"音频解码方式")
                .setSingleChoiceItems(labels,checked,(d,w)->{
                    if(video)ExoPrefs.setVideoDecoder(activity,values[w]);
                    else ExoPrefs.setAudioDecoder(activity,values[w]);
                    readout.setText(labels[w]);
                    d.dismiss();
                })
                .setNegativeButton("取消",null)
                .create();
        dialog.show();
        try{GlassButton.styleDialog(dialog);}catch(Throwable ignored){}
    }

    /** Themed Switch matching every other toggle in this page. */
    private Switch glassSwitch(boolean checked, String description, android.widget.CompoundButton.OnCheckedChangeListener onChange) {
        Switch sw = new Switch(activity);
        sw.setChecked(checked);
        sw.setContentDescription(description);
        sw.setShowText(false);
        sw.setSplitTrack(false);
        sw.setThumbTintList(ColorStateList.valueOf(Ui.TEXT));
        sw.setTrackTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Ui.alpha(Ui.ACCENT, .8f), Ui.alpha(Ui.TEXT, .2f)}));
        if (onChange != null) sw.setOnCheckedChangeListener(onChange);
        return sw;
    }

    /** One labelled switch row; returns the Switch so the caller can re-read state. */
    private Switch toggleRow(LinearLayout parent, String title, String description,
                             boolean checked, android.widget.CompoundButton.OnCheckedChangeListener onChange) {
        LinearLayout row = settingRow(parent);
        settingLabel(row, title, description);
        Switch sw = glassSwitch(checked, title, onChange);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(54), dp(48));
        lp.leftMargin = dp(12);
        row.addView(sw, lp);
        return sw;
    }

    /** 当前档位的一句话说明，直接显示在设置行下面。 */
    private String dvCorrectionSummary() {
        String mode = MpvPrefs.dvCorrection(activity);
        if ("hw".equals(mode)) return "硬件修正：gpu-next + 硬件解码（快，但部分机型 DV 元数据被吞会发绿）";
        if ("sw".equals(mode)) return "软件修正：gpu-next + 软件解码（颜色最准）";
        return "关闭：杜比视界交给系统解码，Exo 播放；颜色发绿发紫时再打开";
    }

    /**
     * 三档选择，文案和 Hills 对齐：
     * 关闭 = Exo 直出；硬件/软件 = mpv + gpu-next 重新上色。
     */
    private void pickDvCorrection() {
        if (released) return;
        // 顺序按「能不能出正确颜色」排：关闭（Exo 直出）> 软件修正 > 硬件修正。
        // 很多机型的 MediaCodec 会把 DV 元数据吃掉，硬件修正反而发绿。
        final String[] modes = {"off", "sw", "hw"};
        final String[] labels = {
                "关闭（交给系统解码，Exo 播放 · P5 多数机型颜色正常）",
                "软件修正（gpu-next + 软件解码 · 颜色最准，吃 CPU）",
                "硬件修正（gpu-next + 硬件解码 · 速度快，部分机型会发绿）"
        };
        String now = MpvPrefs.dvCorrection(activity);
        int checked = 0;
        for (int i = 0; i < modes.length; i++) if (modes[i].equals(now)) checked = i;
        GlassSheet.showSingleChoice(activity, "杜比视界重新上色",
                "只影响 P5 片源；选修正时播放器会自动切到 MPV", labels, checked, which -> {
                    if (which < 0 || which >= modes.length) return;
                    MpvPrefs.setDvCorrection(activity, modes[which]);
                    build();
                });
    }

    /** mpv engine page: decode mode, render pipeline, a free-form option box, and cache limits. */
    private void buildMpv(LinearLayout content){
        addRow(content,"preload_mpv","预加载下一集 · "+PreloadNext.label(activity,"mpv"),
                0xff5b7fc7,()->pickPreload("mpv"));

        Glass.Panel surface=panel();
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);

        LinearLayout hwRow=settingRow(body);
        settingLabel(hwRow,"硬解与软解","自动挑：优先交给芯片，不行再退回软件。硬解回拷兼容最好，纯软解最稳但更吃 CPU");
        final TextView hwReadout=text(MpvPrefs.hwdecLabel(activity),13,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams hwLp=new LinearLayout.LayoutParams(-2,-2);hwLp.leftMargin=dp(10);
        hwRow.addView(hwReadout,hwLp);
        hwRow.setFocusable(true);
        hwRow.setOnClickListener(v->pickHwdec(hwReadout));

        divider(body);
        /*
         * Render pipeline settings, ordered by dependency: the renderer first, then the two
         * features it unlocks. HDR and Dolby Vision reshaping are libplacebo capabilities, so
         * both are unreachable on the old OpenGL ES path - which is why turning either on
         * also switches the pipeline, and why the pipeline being off clears both.
         *
         * mpv reads the render pipeline only at load time, so every change here lands on the
         * next playback rather than the running one.
         */
        final Switch gpuNext = toggleRow(body, "新版渲染管线",
                "换用 libplacebo 上色，是下面两项 HDR 功能的地基。老机器首次播放会多等一会儿",
                MpvPrefs.gpuNext(activity), null);
        gpuNext.setOnCheckedChangeListener((b, on) -> {
            MpvPrefs.setGpuNext(activity, on);
            if (!on) {
                // Leaving gpu-next on while it is off would keep the vo upgrade alive.
                MpvPrefs.setHdrOutput(activity, false);
                MpvPrefs.setDvCorrection(activity, "off");
            }
            build();
        });



        divider(body);
        final Switch hdr = toggleRow(body, "HDR 直通显示",
                MpvPrefs.hdrUnsupported(activity)
                        ? "还差两个条件：先打开上面的新版渲染管线，且系统要 Android 9 或更高"
                        : "把 HDR 片源原样交给屏幕，不先压成 SDR。屏幕不支持时自动回退",
                MpvPrefs.hdrOutput(activity), null);
        hdr.setOnCheckedChangeListener((b, on) -> {
            MpvPrefs.setHdrOutput(activity, on);
            // HDR without gpu-next would silently do nothing; turn it on with the switch.
            if (on && !MpvPrefs.gpuNext(activity)) MpvPrefs.setGpuNext(activity, true);
            build();
        });
        if (MpvPrefs.hdrUnsupported(activity)) hdr.setEnabled(false);

        divider(body);
        // 照 Hills：三档而不是开关——关闭 / 硬件修正 / 软件修正
        LinearLayout dvRow = settingRow(body);
        settingLabel(dvRow, "杜比视界重新上色", dvCorrectionSummary());
        TextView dvPick = glassAction("更改");
        dvPick.setContentDescription("选择杜比视界重新上色方式");
        dvPick.setOnClickListener(v -> pickDvCorrection());
        dvRow.addView(dvPick, new LinearLayout.LayoutParams(dp(76), dp(42)));

        divider(body);
        toggleRow(body, "画质优先 / 流畅优先",
                "关：完整解码，画面最准。开：跳过滤波换速度，高码率 4K 卡顿时才建议",
                MpvPrefs.lowQuality(activity),
                (b, on) -> MpvPrefs.setLowQuality(activity, on));

        divider(body);
        toggleRow(body, "多声道混成双声道",
                "立体声设备上只有音效没人声（中间声道被丢掉）时打开，会重新做一次 2.0 混音",
                MpvPrefs.forceStereo(activity),
                (b, on) -> MpvPrefs.setForceStereo(activity, on));

        divider(body);
        toggleRow(body, "图形字幕跟随画面缩放",
                "字幕位置整体偏移、特效字幕跑到画面外时打开，按视频实际比例重排 ASS 图形",
                MpvPrefs.fitGraphicSubs(activity),
                (b, on) -> MpvPrefs.setFitGraphicSubs(activity, on));

        divider(body);
        LinearLayout extraRow=settingRow(body);
        settingLabel(extraRow,"自定义 mpv 参数",mpvExtraSummary());
        TextView extraEdit=glassAction("编辑");
        extraEdit.setContentDescription("编辑自定义 mpv 参数");
        extraEdit.setOnClickListener(v->editMpvExtra());
        extraRow.addView(extraEdit,new LinearLayout.LayoutParams(dp(76),dp(42)));

        divider(body);
        danmakuSlider(body,"缓存大小上限","单次播放占用的内存缓存上限，100 - 1000 MB",100,1000,100,
                MpvPrefs.cacheMb(activity),value->MpvPrefs.setCacheMb(activity,value),
                value->value+" MB");

        divider(body);
        danmakuSlider(body,"缓存时长上限","缓存到多少秒就不再往后读，30 - 90 秒；过大会拖慢起播",30,90,10,
                MpvPrefs.cacheSecs(activity),value->MpvPrefs.setCacheSecs(activity,value),
                value->value+" 秒");

        divider(body);
        danmakuSlider(body,"磁盘缓存上限","写盘缓存，再次播放优先命中磁盘；0 关闭",0,20,1,
                MpvPrefs.diskGb(activity),value->MpvPrefs.setDiskGb(activity,value),
                value->value==0?"关闭":value+" GB");

        divider(body);
        LinearLayout clearRow=settingRow(body);
        settingLabel(clearRow,"清空磁盘缓存",mpvCacheSummary());
        TextView clear=glassAction("清空");
        clear.setContentDescription("清空 MPV 磁盘缓存");
        clear.setOnClickListener(v->{
            long before=MpvPrefs.cacheSize(activity);
            MpvPrefs.clearCache(activity);
            Toast.makeText(activity,"已清理 "+MpvPrefs.formatSize(before),Toast.LENGTH_SHORT).show();
            build();
        });
        clearRow.addView(clear,new LinearLayout.LayoutParams(dp(76),dp(42)));

        surface.addView(body,new LinearLayout.LayoutParams(-1,-2));
        content.addView(surface,new LinearLayout.LayoutParams(-1,-2));
    }

    /** Disk cache footprint, and whether it is even switched on. */
    private String mpvCacheSummary(){
        String size=MpvPrefs.formatSize(MpvPrefs.cacheSize(activity));
        if(MpvPrefs.diskGb(activity)<=0)return "当前占用 "+size+"，磁盘缓存未启用";
        return "当前占用 "+size+"，上限 "+MpvPrefs.diskGb(activity)+" GB";
    }

    private String mpvExtraSummary(){
        String extra=MpvPrefs.extra(activity);
        if(extra==null||extra.trim().isEmpty())return "每行一条 key=value，播放时合并进 mpv";
        int lines=0;
        for(String line:extra.split("\r?\n"))if(MpvPrefs.acceptOption(line))lines++;
        return "已配置 "+lines+" 条（脚本/配置类选项会被忽略）";
    }

    private void pickHwdec(final TextView readout){
        if(released)return;
        final String[] values={MpvPrefs.AUTO,MpvPrefs.HW_PLUS,MpvPrefs.HW,MpvPrefs.SW};
        final String[] labels={"Auto","HW+","HW","SW"};
        String current=MpvPrefs.hwdec(activity);
        int checked=0;
        for(int i=0;i<values.length;i++)if(values[i].equals(current))checked=i;
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle("硬解与软解")
                .setSingleChoiceItems(labels,checked,(d,w)->{
                    MpvPrefs.setHwdec(activity,values[w]);
                    readout.setText(labels[w]);
                    d.dismiss();
                })
                .setNegativeButton("取消",null)
                .create();
        dialog.show();
        try{GlassButton.styleDialog(dialog);}catch(Throwable ignored){}
    }

    private void editMpvExtra(){
        if(released)return;
        final EditText input=new EditText(activity);
        input.setMinLines(4);input.setMaxLines(9);
        input.setGravity(Gravity.TOP|Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.TEXT_DIM);
        input.setHint("vd-lavc-skiploopfilter=all\ncache-pause=yes");
        input.setText(MpvPrefs.extra(activity));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle("自定义 mpv 参数")
                .setView(input)
                .setPositiveButton("确定",(d,w)->{
                    MpvPrefs.setExtra(activity,input.getText().toString());
                    build();
                })
                .setNegativeButton("取消",null)
                .create();
        dialog.show();
        try{GlassButton.styleDialog(dialog);}catch(Throwable ignored){}
    }

    /** Progress percentage that makes an item count as watched. */
    private void pickWatchThreshold(){
        if(released)return;
        final int[] values={0,70,80,85,90,95};
        final String[] labels={"关闭","70%","80%","85%","90%","95%"};
        int current=PlayerActivity.watchThreshold();
        int checked=0;
        for(int i=0;i<values.length;i++)if(values[i]==current)checked=i;
        GlassSheet.showSingleChoice(activity,"看完判定","播放达到此进度自动标记为已看",labels,checked,w->{
            if(w<0||w>=values.length)return;
            PlayerActivity.setWatchThreshold(values[w]);
            build();
        });
    }

    /** Detail-page trailer playback is independent of the home shelves. */
    private void toggleDetailTrailer(){
        if(released)return;
        boolean next=!DetailActivity.detailTrailers(activity);
        DetailActivity.setDetailTrailers(activity,next);
        Toast.makeText(activity, next?"详情页会播放预告片":"详情页只显示封面", Toast.LENGTH_SHORT).show();
        build();
    }

    static final int REQ_FONT = 0x64;

    /** 导入 .ttf / .otf 替换全局字体；再点一次可以还原成系统默认。 */
    private void pickFont(){
        if(released)return;
        boolean custom = !FontStore.path(activity).isEmpty();
        final String[] options = custom
                ? new String[]{"导入字体（.ttf / .otf）", "还原系统默认字体"}
                : new String[]{"导入字体（.ttf / .otf）"};
        GlassSheet.showItems(activity, "自定义字体", "字体文件会复制进 App 私有目录，随用随取", options, which -> {
            if (which == 0) {
                android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{
                        "font/ttf", "font/otf", "application/x-font-ttf",
                        "application/x-font-opentype", "application/octet-stream", "*/*"});
                try {
                    activity.startActivityForResult(i, REQ_FONT);
                } catch (Throwable t) {
                    Toast.makeText(activity, "没有可用的文件选择器", Toast.LENGTH_LONG).show();
                }
            } else if (which == 1) {
                FontStore.clear(activity);
                UiStyle.refreshAll();
                Toast.makeText(activity, "已还原系统字体", Toast.LENGTH_SHORT).show();
                activity.recreate();
            }
        });
    }

    /** MainActivity 把选中的字体文件交进来。 */
    void onFontPicked(android.net.Uri uri){
        if (uri == null) return;
        try {
            String name = FontStore.importFrom(activity, uri);
            UiStyle.refreshAll();
            Toast.makeText(activity, "已应用字体：" + name, Toast.LENGTH_SHORT).show();
            activity.recreate();
        } catch (Throwable t) {
            Toast.makeText(activity, "导入失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** 预告片：中文片找不到豆瓣预告时，是否允许退回 YouTube 搜索。 */
    private void pickTrailerStrict(){
        if(released)return;
        final String[] names={"严格（推荐 · 中文只用豆瓣，搜不到就不播）","宽松（豆瓣没有时退回 YouTube 搜索）"};
        int checked=TrailerPick.strictCjk(activity)?0:1;
        GlassSheet.showSingleChoice(activity,"预告片匹配",null,names,checked,w->{
            if(w<0||w>1)return;
            TrailerPick.setStrictCjk(activity,w==0);
            build();
        });
    }

    /** 媒体库：立体堆叠货架还是平铺卡片。 */
    private void pickLibraryDeck(){
        if(released)return;
        final String[] names={"立体堆叠（一叠卡片，左右错位，拖动换张）","平铺卡片（16:9 横向滚动）"};
        int checked=HomePage.prefsLibraryDeck(activity)?0:1;
        GlassSheet.showSingleChoice(activity,"媒体库动效",null,names,checked,w->{
            if(w<0||w>1)return;
            HomePage.setPrefsLibraryDeck(activity,w==0);
            build();
        });
    }

    /** 继续观看：立体卡片（2.36.x 那版 3D 货架）还是平铺拖动。 */
    private void pickResumeDepth(){
        if(released)return;
        final String[] names={"立体卡片（中间正面，左右侧立，松手吸附）","平滑滑动（平铺横向拖动）"};
        int checked=HomePage.prefsResumeDepth(activity)?0:1;
        GlassSheet.showSingleChoice(activity,"继续观看动效",null,names,checked,w->{
            if(w<0||w>1)return;
            HomePage.setPrefsResumeDepth(activity,w==0);
            build();
        });
    }

    /** Progress-bar skins: the classic thin bar stays the default. */
    private void pickSeekStyle(){
        if(released)return;
        final String[] ids={SeekSkin.CLASSIC,SeekSkin.GRASS,SeekSkin.RAINBOW};
        final String[] names={"经典细条","草地小新（草地进度条 + 小新进度球）","彩虹猫（彩色进度条 + 彩虹猫）"};
        String now=SeekSkin.current(activity);
        int checked=SeekSkin.CLASSIC.equals(now)?0:SeekSkin.GRASS.equals(now)?1:2;
        GlassSheet.showSingleChoice(activity,"进度条样式",null,names,checked,w->{
            if(w<0||w>=ids.length)return;
            SeekSkin.set(activity,ids[w]);
            build();
        });
    }

    /** Preload settings: on/off, start threshold, and how much of the next episode to keep. */
    private void pickPreload(final String core){
        if(released)return;
        final String title = "mpv".equals(core) ? "预加载下一集（MPV）" : "预加载下一集（EXO）";
        final String[] items={
                "启用预加载："+(PreloadNext.enabled(activity,core)?"开":"关"),
                "开始时机："+PreloadNext.startPercent(activity,core)+"%",
                "缓存时长："+(PreloadNext.maxMs(activity,core)/60_000L)+" 分钟（最多 4 分钟）"
        };
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle(title)
                .setItems(items,(d,w)->{
                    d.dismiss();
                    if(w==0){
                        PreloadNext.setEnabled(activity,core,!PreloadNext.enabled(activity,core));
                        build();
                    }else if(w==1){
                        pickPreloadStart(core);
                    }else if(w==2){
                        pickPreloadLength(core);
                    }
                })
                .setNegativeButton("取消",null)
                .create();
        dialog.show();
        try{GlassButton.styleDialog(dialog);}catch(Throwable ignored){}
    }
    private void pickPreloadStart(final String core){
        final String[] labels={"80%","85%","90%","95%","100%"};
        int checked=0;
        for(int i=0;i<labels.length;i++)
            if(Integer.parseInt(labels[i].replace("%",""))==PreloadNext.startPercent(activity,core))checked=i;
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle("开始预加载的进度")
                .setSingleChoiceItems(labels,checked,(d,w)->{
                    if(w<0||w>=labels.length)return;
                    PreloadNext.setStartPercent(activity,core,Integer.parseInt(labels[w].replace("%","")));
                    d.dismiss();build();
                }).setNegativeButton("取消",null).create();
        dialog.show();
        try{GlassButton.styleDialog(dialog);}catch(Throwable ignored){}
    }
    private void pickPreloadLength(final String core){
        final String[] labels={"1 分钟","2 分钟","3 分钟","4 分钟"};
        final long[] values={60_000L,120_000L,180_000L,240_000L};
        int checked=3;
        for(int i=0;i<values.length;i++)if(values[i]==PreloadNext.maxMs(activity,core))checked=i;
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle("预加载缓存时长")
                .setSingleChoiceItems(labels,checked,(d,w)->{
                    if(w<0||w>=values.length)return;
                    PreloadNext.setMaxMs(activity,core,values[w]);
                    d.dismiss();build();
                }).setNegativeButton("取消",null).create();
        dialog.show();
        try{GlassButton.styleDialog(dialog);}catch(Throwable ignored){}
    }

    /** Switch visual material/color preset: Liquid Glass, Frosted Glass, Monet, Cinema Dark. */
    private void pickThemePreset(){
        if(released)return;
        final String[] keys={Theme.PRESET_LIQUID,Theme.PRESET_FROST,Theme.PRESET_MONET,Theme.PRESET_CINEMA};
        final String[] labels={
                "液态玻璃（清晰折射与高光边）",
                "磨砂玻璃（柔雾扩散与低干扰底色）",
                "莫奈取色（跟随系统/壁纸动态取色）",
                "影院暗室（沉稳深空灰与暖琥珀高光）"
        };
        String now=Theme.preset(activity);
        int checked=0;
        for(int i=0;i<keys.length;i++)if(keys[i].equals(now)){checked=i;break;}
        GlassSheet.showSingleChoice(activity,"主题风格","切换材质光影与色彩体系",labels,checked,w->{
            if(w<0||w>=keys.length)return;
            ThemeUiDispatcher.setPreset(activity,keys[w]);
        });
    }

    /** Preferred player: auto, or a pinned core for every new playback. */
    private void pickDefaultPlayer(){
        if(released)return;
        final String[] values={PlayerActivity.CORE_AUTO,PlayerActivity.CORE_EXO,PlayerActivity.CORE_MPV};
        final String[] labels={"自动（推荐）","ExoPlayer","MPV"};
        String current=PlayerActivity.coreDefaultChoice();
        int checked=0;
        for(int i=0;i<values.length;i++)if(values[i].equals(current))checked=i;
        GlassSheet.showSingleChoice(activity,"首选播放器",null,labels,checked,w->{
            if(w<0||w>=values.length)return;
            PlayerActivity.setCoreDefault(values[w]);
            build();
        });
    }

    private void addTraktRow(LinearLayout parent){
        Glass.Panel surface=panel();surface.setClearDensity(.27f);
        LinearLayout row=new LinearLayout(activity);row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(television?14:18),dp(television?18:14),dp(television?14:18),dp(television?18:14));row.setMinimumHeight(dp(television?76:64));
        TextView label=text("同步 Trakt",15,Ui.TEXT,true);row.addView(label);
        traktStatus=text("",12,Ui.TEXT_DIM,false);traktStatus.setLineSpacing(dp(2),1f);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(7);row.addView(traktStatus,lp);
        if(television)row.setBackground(settingRipple());
        row.setFocusable(true);row.setOnClickListener(v->clickTrakt());
        row.setOnLongClickListener(v->{TraktSync sync=TraktSync.get(activity);if(sync.isConnected())return false;sync.authorize(activity,!television);return true;});
        LinearLayout line=new LinearLayout(activity);line.setGravity(Gravity.CENTER_VERTICAL);line.addView(row,new LinearLayout.LayoutParams(0,-2,1));
        traktLogout=text("注销",television?17:14,Ui.TEXT,false);traktLogout.setGravity(Gravity.CENTER);traktLogout.setFocusable(true);traktLogout.setContentDescription("解除本机 Trakt 绑定");traktLogout.setOnClickListener(v->confirmTraktLogout());
        line.addView(traktLogout,new LinearLayout.LayoutParams(dp(television?76:64),dp(television?64:48)));surface.addView(line,new FrameLayout.LayoutParams(-1,-2));
        if(television){TvSettingsFocus.tag(row,"root.trakt");TvSettingsFocus.tag(traktLogout,"root.trakt.logout");}
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(-1, -2);
        lineLp.bottomMargin = dp(12);
        parent.addView(surface, lineLp);
        updateTraktStatus();
    }
    private void confirmTraktLogout(){TraktSync sync=TraktSync.get(activity);if(!sync.isConnected())return;
        new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity)).setTitle("解除 Trakt 绑定？").setMessage("只退出本机 BP PLAYER，不会删除 Trakt 账号或云端观看记录。").setNegativeButton("取消",null).setPositiveButton("解除绑定",(d,w)->{sync.disconnect();updateTraktStatus();}).show();}
    private void clickTrakt(){
        TraktSync sync=TraktSync.get(activity);
        // 开源版不带任何内置 client_id：先让用户填自己申请的那个
        if(!sync.isConfigured()){askTraktClientId();return;}
        if(sync.state()==TraktSync.State.AUTHORIZING&&!sync.userCode().isEmpty()){showTraktCode(sync);return;}
        if(sync.isConnected()&&sync.state()!=TraktSync.State.AUTHORIZING){sync.refresh(null);return;}
        if(television)sync.authorize(activity,false);else startTraktBrowser();
    }

    /**
     * 让用户填自己在 Trakt 申请的 Client ID。
     * 申请地址：trakt.tv/oauth/applications（新建应用，Redirect URI 填 urn:ietf:wg:oauth:2.0:oob）
     */
    private void askTraktClientId(){
        if(released)return;
        android.widget.EditText input=new android.widget.EditText(activity);
        input.setSingleLine(true);
        input.setText(TraktSync.get(activity).clientId());
        input.setHint("粘贴 64 位 Client ID");
        input.setTextSize(15);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.TEXT_MUTE);
        input.setPadding(dp(14),dp(12),dp(14),dp(12));
        input.setBackground(Ui.roundStroke(Ui.alpha(Ui.CARD,0.9f),dp(12),Math.max(1,dp(0.8f)),Ui.LINE));

        TextView tip=text("到 trakt.tv/oauth/applications 新建一个应用，"
                + "Redirect URI 填 urn:ietf:wg:oauth:2.0:oob，然后把 Client ID 贴进来。",
                12,Ui.TEXT_DIM,false);
        tip.setPadding(0,0,0,dp(12));

        LinearLayout box=new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tip,new LinearLayout.LayoutParams(-1,-2));
        box.addView(input,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout actions=new LinearLayout(activity);
        actions.setGravity(Gravity.END);
        TextView save=glassAction("保存");
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(dp(96),dp(44));
        sp.topMargin=dp(12);
        actions.addView(save,sp);
        box.addView(actions,new LinearLayout.LayoutParams(-1,-2));

        final android.app.Dialog[] holder=new android.app.Dialog[1];
        holder[0]=GlassSheet.showCustom(activity,"Trakt 客户端 ID",
                "开源版不内置 Trakt 凭据，请使用你自己申请的",box);
        input.requestFocus();
        save.setOnClickListener(v->{
            String id=input.getText().toString().trim();
            if(id.length()<16){Toast.makeText(activity,"Client ID 看起来不对（通常 64 位）",Toast.LENGTH_LONG).show();return;}
            TraktSync.configure(activity,id);
            if(holder[0]!=null)holder[0].dismiss();
            updateTraktStatus();
            Toast.makeText(activity,"已保存，可以开始授权了",Toast.LENGTH_SHORT).show();
        });
    }
    private void startTraktBrowser(){
        TraktSync sync=TraktSync.get(activity);
        String url=sync.startBrowserAuth();
        if(url==null)return;
        android.net.Uri uri=android.net.Uri.parse(url);
        if("https".equals(uri.getScheme())&&"trakt.tv".equals(uri.getEncodedAuthority())
                &&"/oauth/authorize".equals(uri.getEncodedPath())&&uri.getEncodedFragment()==null){
            try{
                activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,uri)
                        .addCategory(android.content.Intent.CATEGORY_BROWSABLE));
                return;
            }catch(android.content.ActivityNotFoundException|SecurityException ignored){}
        }
        sync.cancelAuthorization();
        new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity)).setMessage("无法打开 Trakt 授权页面。改用设备码授权？")
                .setPositiveButton("使用设备码",(d,w)->sync.authorize(activity)).setNegativeButton("取消",null).show();
    }
    private void updateTraktStatus(){
        if(released)return;
        TraktSync sync=TraktSync.get(activity);
        if(traktLogout!=null)traktLogout.setVisibility(sync.isConnected()?View.VISIBLE:View.GONE);
        String user=sync.username();String value;
        if(television && traktLogout!=null && traktLogout.hasFocus() && !sync.isConnected()){
            View fallback=TvSettingsFocus.find(this,"tv.settings.root.trakt");if(fallback!=null)fallback.requestFocus();
        }
        if(sync.state()==TraktSync.State.AUTHORIZING){
            value=sync.userCode().isEmpty()?"正在准备授权…":"授权码 · "+sync.userCode();
            if(!sync.userCode().isEmpty())showTraktCode(sync);
        }else if(sync.isConnected())value=user+(sync.state()==TraktSync.State.SYNCING?" · 正在同步":" · 已连接");
        else value=(sync.error().isEmpty()?"点击在浏览器中授权":sync.error())+" · 长按可使用设备码";
        if(traktStatus!=null)traktStatus.setText(value);
        if(sync.state()!=TraktSync.State.AUTHORIZING&&traktDialog!=null){traktDialog.dismiss();traktDialog=null;}
    }
    private void showTraktCode(TraktSync sync){
        if(activity.isFinishing()||sync.userCode().isEmpty())return;
        if(traktDialog!=null&&traktDialog.isShowing())return;
        // Copying to the clipboard only helps where something can paste; on TV show the code on screen.
        if(!television){
            android.content.ClipboardManager clip=(android.content.ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if(clip!=null)clip.setPrimaryClip(android.content.ClipData.newPlainText("Trakt 授权码",sync.userCode()));
        }
        LinearLayout content=new LinearLayout(activity);content.setOrientation(LinearLayout.VERTICAL);content.setGravity(Gravity.CENTER);content.setPadding(dp(20),dp(14),dp(20),dp(8));
        TextView instruction=text("手机浏览器打开 "+sync.verificationUrl()+"，输入下方设备码",13,Ui.TEXT_DIM,false);instruction.setGravity(Gravity.CENTER);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(-1,-2);content.addView(instruction,ip);
        // Device code sits ABOVE the QR, large and high-contrast, so the QR can never cover it.
        TextView code=text(sync.userCode(),television?40:30,Ui.ACCENT,true);code.setGravity(Gravity.CENTER);code.setLetterSpacing(.10f);code.setPadding(dp(18),dp(10),dp(18),dp(10));code.setBackground(Ui.inputSurface(activity));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.topMargin=dp(12);content.addView(code,cp);
        android.widget.ImageView qr=new android.widget.ImageView(activity);qr.setAdjustViewBounds(true);qr.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        int qp=television?dp(200):dp(240);
        try{
            boolean[][] matrix=TraktQrCode.encode(sync.verificationUrl(),qp);int size=matrix.length;
            int[] pixels=new int[size*size];for(int y=0;y<size;y++)for(int x=0;x<size;x++)pixels[y*size+x]=matrix[y][x]?Color.BLACK:Color.WHITE;
            android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(size,size,android.graphics.Bitmap.Config.ARGB_8888);bitmap.setPixels(pixels,0,size,0,0,size,size);qr.setImageBitmap(bitmap);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(qp,qp);lp.topMargin=dp(12);content.addView(qr,lp);
        }catch(Exception ignored){TextView fallback=text("请手动打开授权页面",14,Ui.TEXT_DIM,false);content.addView(fallback);}
        TextView foot=text("授权完成后本机自动连接",12,Ui.TEXT_MUTE,false);foot.setGravity(Gravity.CENTER);LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(-1,-2);mp.topMargin=dp(8);content.addView(foot,mp);
        traktDialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity)).setTitle("Trakt 手机扫码授权").setView(content)
            .setPositiveButton("重新打开授权页面",(d,which)->{try{activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(sync.verificationUrl())).addCategory(android.content.Intent.CATEGORY_BROWSABLE));}catch(Exception ignored){}})
            .setNegativeButton("取消授权",(d,which)->sync.cancelAuthorization()).create();
        traktDialog.setOnCancelListener(d->sync.cancelAuthorization());traktDialog.show();
    }
            //+"\n已复制，浏览器中确认后会自动同步。")
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        if(!released && !traktListening){TraktSync.get(activity).addListener(traktListener);traktListening=true;}
        updateTraktStatus();
        if(television && tvDeferredFocus)post(()->{if(!released && isAttachedToWindow() && tvDeferredFocus){restoreTvFocus(tvDeferredTag);tvDeferredFocus=false;tvDeferredTag=null;}});
    }
    @Override protected void onDetachedFromWindow(){
        if(traktListening){TraktSync.get(activity).removeListener(traktListener);traktListening=false;}
        if(traktDialog!=null){traktDialog.dismiss();traktDialog=null;}
        super.onDetachedFromWindow();
    }

    private interface RowAction{void run();}
    /** Backup & restore sits directly under 播放 on the settings home. */
    private void addBackupRow(LinearLayout content){
        Glass.Panel shell=panel();LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(television?14:18),dp(television?14:0),dp(14),dp(television?14:0));row.setMinimumHeight(dp(television?76:64));
        TextView label=text("备份与还原",15,Ui.TEXT,false);label.setMaxLines(2);
        row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(dp(24),dp(24));ap.leftMargin=dp(8);
        row.addView(new Arrow(activity,false),ap);
        row.setBackground(settingRipple());
        row.setOnClickListener(v->{if(!released)showBackupSheet();});
        if(television)TvSettingsFocus.tag(row,"root.backup");
        shell.addView(row,new FrameLayout.LayoutParams(-1,television?-2:dp(64)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,television?-2:dp(64));lp.bottomMargin=dp(12);
        content.addView(shell,lp);
    }

    /** Export writes a .bpbackup file; restore reads one back through the system file picker. */
    /** Folder presets: the same WebDAV account can host all four clients side by side. */
    // Only clients that actually support a WebDAV backup folder.
    private static final String[] DAV_PRESETS={
            "BP-PLAYER","Hills","CapyPlayer"
    };

    private void showBackupSheet(){
        final String[] items={
                "创建备份（账号、设置、偏好）",
                "从文件还原",
                "WebDAV 设置"+(WebDav.configured(activity)?"":"（未配置）"),
                "上传到 WebDAV",
                "从 WebDAV 还原",
                "Hills 导出 / 导入",
                "CapyPlayer 导出 / 导入",
                "Yamby 导出 / 导入"
        };
        GlassSheet.showItems(activity,"备份与还原","本机备份与多端格式互导",items,w->{
            if(w==0)exportBackup();
            else if(w==1)importBackup();
            else if(w==2)editWebDav();
            else if(w==3)uploadWebDav();
            else if(w==4)davRestore();
            else showForeignSheet(w==5?FMT_HILLS:w==6?FMT_CAPY:FMT_YAMBY);
        });
    }

    static final int FMT_HILLS=0,FMT_CAPY=1,FMT_YAMBY=2;
    static final String[] FMT_NAMES={"Hills","CapyPlayer","Yamby"};
    static final int REQ_FOREIGN_SAVE=0x61;
    static final int REQ_FOREIGN_OPEN=0x62;

    /** One row per other client: same file format they write, so they can read ours back. */
    private void showForeignSheet(int fmt){
        final String name=FMT_NAMES[fmt];
        final String[] items={"导出为 "+name+" 备份","从 "+name+" 备份导入"};
        GlassSheet.showItems(activity,name,"兼容 "+name+" 本地备份格式",items,w->{
            if(w==0)exportForeign(fmt); else importForeignFile(fmt);
        });
    }

    private String foreignFileName(int fmt){
        String stamp=new java.text.SimpleDateFormat("yyyyMMdd-HHmm",java.util.Locale.US)
                .format(new java.util.Date());
        if(fmt==FMT_HILLS)return "HillsBackup.json";
        if(fmt==FMT_YAMBY)return "YambyBackup-"+stamp+".json";
        return "backup_local_"+new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",java.util.Locale.US)
                .format(new java.util.Date())+".json";
    }

    private void exportForeign(int fmt){
        try{
            android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(android.content.Intent.EXTRA_TITLE, foreignFileName(fmt));
            pendingForeignSave=fmt;
            activity.startActivityForResult(i,REQ_FOREIGN_SAVE);
        }catch(Throwable t){
            Toast.makeText(activity,"无法打开文件选择器",Toast.LENGTH_SHORT).show();
        }
    }

    private void importForeignFile(int fmt){
        try{
            android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            pendingForeignOpen=fmt;
            activity.startActivityForResult(i,REQ_FOREIGN_OPEN);
        }catch(Throwable t){
            Toast.makeText(activity,"无法打开文件选择器",Toast.LENGTH_SHORT).show();
        }
    }

    private int pendingForeignSave=-1,pendingForeignOpen=-1;

    private String foreignPayload(int fmt) throws Exception {
        if(fmt==FMT_HILLS)return HillsBackup.write(activity);
        if(fmt==FMT_YAMBY)return YambyBackup.write(activity);
        return CapyBackup.write(activity);
    }

    void onForeignPicked(int requestCode,android.net.Uri uri){
        if(uri==null)return;
        final int fmt=requestCode==REQ_FOREIGN_SAVE?pendingForeignSave:pendingForeignOpen;
        if(fmt<0)return;
        try{
            if(requestCode==REQ_FOREIGN_SAVE){
                java.io.OutputStream out=activity.getContentResolver().openOutputStream(uri);
                if(out==null)throw new java.io.IOException("无法写入");
                try{out.write(foreignPayload(fmt).getBytes("UTF-8"));out.flush();}finally{out.close();}
                Toast.makeText(activity,"已导出 "+FMT_NAMES[fmt]+" 格式的备份",Toast.LENGTH_LONG).show();
            }else{
                java.io.InputStream in=activity.getContentResolver().openInputStream(uri);
                if(in==null)throw new java.io.IOException("无法读取");
                byte[] data;
                try{data=BackupManager.readBytes(in);}finally{in.close();}
                String summary=BackupManager.importAnyBytes(activity,data,FMT_NAMES[fmt]);
                Toast.makeText(activity,summary,Toast.LENGTH_LONG).show();
                build();
            }
        }catch(Throwable t){
            Toast.makeText(activity,(requestCode==REQ_FOREIGN_SAVE?"导出失败：":"导入失败：")+t.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
        pendingForeignSave=-1;pendingForeignOpen=-1;
    }

    private void exportBackup(){ askExportPassword(this::pickExportTarget); }

    private void pickExportTarget(){
        try{
            android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(android.content.Intent.EXTRA_TITLE, BackupManager.suggestedName());
            activity.startActivityForResult(i,REQ_BACKUP_SAVE);
        }catch(Throwable t){
            Toast.makeText(activity,"无法打开文件选择器",Toast.LENGTH_SHORT).show();
        }
    }

    private void importBackup(){
        try{
            android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            activity.startActivityForResult(i,REQ_BACKUP_OPEN);
        }catch(Throwable t){
            Toast.makeText(activity,"无法打开文件选择器",Toast.LENGTH_SHORT).show();
        }
    }

    /** TV WebDAV form with direct entry, scan-to-fill and read-only connectivity test. */
    private void editWebDav(){
        if(released)return;
        LinearLayout box=new LinearLayout(activity);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18),dp(8),dp(18),dp(4));
        final android.widget.EditText url=webDavField(WebDav.url(activity),"完整服务地址，例如 https://dav.example.com/dav");
        final android.widget.EditText user=webDavField(WebDav.user(activity),"账号（可留空）");
        final android.widget.EditText pass=webDavField(WebDav.pass(activity),"密码（可留空）");
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final android.widget.EditText dir=webDavField(WebDav.dir(activity),"备份目录");
        webDavFieldRow(box,"服务地址",url);webDavFieldRow(box,"账号",user);
        webDavFieldRow(box,"密码",pass);webDavFieldRow(box,"目录",dir);
        TextView hint=text("连接信息仅保存在本机。手机扫码后在手机页面填写；离开本页前未保存的输入不会保留。",13,Ui.TEXT_DIM,false);
        hint.setLineSpacing(dp(2),1f);LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=dp(4);box.addView(hint,hp);
        LinearLayout presets=new LinearLayout(activity);presets.setGravity(Gravity.CENTER_VERTICAL);presets.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams presetLp=new LinearLayout.LayoutParams(-1,-2);presetLp.topMargin=dp(14);box.addView(presets,presetLp);
        for(String preset:DAV_PRESETS){
            TextView chip=webDavAction(preset,false);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,dp(54),1f);
            if(presets.getChildCount()>0)cp.leftMargin=dp(10);presets.addView(chip,cp);
            chip.setOnClickListener(v->dir.setText("/"+preset));
        }
        TextView status=text("尚未检查连接",13,Ui.TEXT_MUTE,false);status.setMaxLines(2);status.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statusLp=new LinearLayout.LayoutParams(-1,-2);statusLp.topMargin=dp(12);box.addView(status,statusLp);
        LinearLayout tools=new LinearLayout(activity);tools.setGravity(Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams toolsLp=new LinearLayout.LayoutParams(-1,-2);toolsLp.topMargin=dp(12);box.addView(tools,toolsLp);
        TextView scan=webDavAction("手机扫码配置",true),test=webDavAction("只读测试",false);
        tools.addView(scan,new LinearLayout.LayoutParams(0,dp(58),1f));LinearLayout.LayoutParams testLp=new LinearLayout.LayoutParams(0,dp(58),1f);testLp.leftMargin=dp(10);tools.addView(test,testLp);
        LinearLayout actions=new LinearLayout(activity);actions.setGravity(Gravity.CENTER_VERTICAL);LinearLayout.LayoutParams actionsLp=new LinearLayout.LayoutParams(-1,-2);actionsLp.topMargin=dp(18);box.addView(actions,actionsLp);
        TextView cancel=webDavAction("取消",false),save=webDavAction("保存",true);
        actions.addView(cancel,new LinearLayout.LayoutParams(0,dp(60),1f));LinearLayout.LayoutParams saveLp=new LinearLayout.LayoutParams(0,dp(60),1f);saveLp.leftMargin=dp(12);actions.addView(save,saveLp);
        linkWebDavFocus(url,user,pass,dir,presets,scan,test,cancel,save);
        android.app.Dialog dialog=GlassSheet.showCustom(activity,"WebDAV 设置","TV 输入或用手机扫描配置二维码",box);
        scan.setOnClickListener(v->{dialog.dismiss();LanConfigPairingActivity.open(activity,LanConfigPairingServer.MODE_WEBDAV,"");});
        test.setOnClickListener(v->{
            DavConfig values=readDavConfig(url,user,pass,dir,status);if(values==null)return;
            status.setText("正在向服务器发送只读 PROPFIND…");test.setEnabled(false);
            new Thread(()->{
                String result;
                try{WebDav.ProbeResult probe=WebDav.probe(activity,values.directory,values.url,values.username,values.password);
                    result=probe.directoryExists?"连接成功 · 目录中 "+probe.itemCount+" 个备份项目"
                            :"服务可连接 · 根目录可列出 "+probe.itemCount+" 个项目；所选目录尚未创建，上传时会建立";
                }catch(WebDav.HttpStatusException error){
                    result=error.status==401||error.status==403?"连接失败 · 账号或密码未通过"
                            :"服务可达但响应异常 · HTTP "+error.status;
                }catch(Throwable error){result="连接失败 · 请检查网络、地址和账号";}
                final String message=result;activity.runOnUiThread(()->{if(!released&&dialog.isShowing()){status.setText(message);test.setEnabled(true);}});
            },"webdav-probe").start();
        });
        cancel.setOnClickListener(v->dialog.dismiss());
        save.setOnClickListener(v->{
            DavConfig values=readDavConfig(url,user,pass,dir,status);if(values==null)return;
            WebDav.save(activity,values.url,values.username,values.password,values.directory);
            status.setText("已保存到本机 WebDAV 配置");build();dialog.dismiss();
        });
        url.requestFocus();
        url.post(()->{if(url.isAttachedToWindow())url.requestRectangleOnScreen(new android.graphics.Rect(0,0,url.getWidth(),url.getHeight()),true);});
    }

    private static final class DavConfig{
        final String url,username,password,directory;
        DavConfig(String u,String n,String p,String d){url=u;username=n;password=p;directory=d;}
    }
    private DavConfig readDavConfig(android.widget.EditText url,android.widget.EditText user,
            android.widget.EditText pass,android.widget.EditText dir,TextView status){
        String raw=url.getText().toString().trim(),directory=dir.getText().toString().trim();
        try{
            java.net.URI uri=new java.net.URI(raw);
            String scheme=uri.getScheme()==null?"":uri.getScheme().toLowerCase(java.util.Locale.ROOT);
            if((!"http".equals(scheme)&&!"https".equals(scheme))||uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null)
                throw new IllegalArgumentException();
            int port=uri.getPort();if(port==0||port>65535||port< -1||uri.getRawAuthority().endsWith(":"))throw new IllegalArgumentException();
            if(directory.isEmpty())directory="/BP-PLAYER";if(!directory.startsWith("/"))directory="/"+directory;
            if(directory.length()>256||directory.indexOf((char)92)>=0||directory.indexOf((char)13)>=0||directory.indexOf((char)10)>=0)throw new IllegalArgumentException();
            for(String component:directory.split("/"))if(".".equals(component)||"..".equals(component))throw new IllegalArgumentException();
            if(!directory.endsWith("/"))directory+="/";
            return new DavConfig(uri.toASCIIString(),user.getText().toString().trim(),pass.getText().toString(),directory);
        }catch(Exception ignored){status.setText("请输入完整 HTTP(S) 地址和有效目录");url.requestFocus();url.setError("地址无效");return null;}
    }
    private android.widget.EditText webDavField(String value,String hint){
        android.widget.EditText field=plainField(value,hint);field.setTextSize(television?18:15);field.setPadding(dp(16),dp(12),dp(16),dp(12));
        field.setBackground(Ui.roundStroke(Ui.alpha(Ui.CARD,.88f),dp(14),Math.max(1,dp(1)),Ui.LINE));
        if(television)TvUi.decorate(field);return field;
    }
    private void webDavFieldRow(LinearLayout box,String label,android.widget.EditText field){
        TextView caption=text(label,television?16:13,Ui.TEXT_DIM,true);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(television?9:7);box.addView(caption,cp);
        LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-1,dp(television?62:52));fp.topMargin=dp(5);box.addView(field,fp);
    }
    private TextView webDavAction(String label,boolean primary){
        TextView button=text(label,television?17:14,primary?UiStyle.colorContrast(Ui.ACCENT):Ui.TEXT,false);button.setGravity(Gravity.CENTER);button.setFocusable(true);button.setClickable(true);
        button.setBackground(Ui.roundStroke(primary?Ui.ACCENT:Ui.alpha(Ui.CARD,.8f),dp(16),Math.max(1,dp(1)),primary?Ui.ACCENT:Ui.LINE));
        if(television)TvUi.decorate(button);return button;
    }
    private void linkWebDavFocus(android.widget.EditText url,android.widget.EditText user,android.widget.EditText pass,
            android.widget.EditText dir,LinearLayout presets,TextView scan,TextView test,TextView cancel,TextView save){
        android.widget.EditText[] fields={url,user,pass,dir};for(View v:fields)if(v.getId()==View.NO_ID)v.setId(View.generateViewId());
        int count=presets.getChildCount();for(int i=0;i<count;i++)if(presets.getChildAt(i).getId()==View.NO_ID)presets.getChildAt(i).setId(View.generateViewId());
        View[] buttons={scan,test,cancel,save};for(View v:buttons)if(v.getId()==View.NO_ID)v.setId(View.generateViewId());
        presets.setFocusable(false);
        for(int i=0;i<fields.length;i++){
            final View previous=fields[Math.max(0,i-1)];
            final View next=i+1<fields.length?fields[i+1]:count>0?presets.getChildAt(0):scan;
            fields[i].setNextFocusUpId(previous.getId());fields[i].setNextFocusDownId(next.getId());
            fields[i].setNextFocusLeftId(fields[i].getId());fields[i].setNextFocusRightId(fields[i].getId());
            fields[i].setImeOptions(i+1<fields.length?android.view.inputmethod.EditorInfo.IME_ACTION_NEXT:android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            fields[i].setOnKeyListener((view,key,event)->{
                if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
                if(key==KeyEvent.KEYCODE_DPAD_DOWN){focusWebDavTarget(next);return true;}
                if(key==KeyEvent.KEYCODE_DPAD_UP){focusWebDavTarget(previous);return true;}
                return false;
            });
            final int fieldIndex=i;
            fields[i].setOnEditorActionListener((text,action,event)->{
                if(action==android.view.inputmethod.EditorInfo.IME_ACTION_NEXT&&fieldIndex+1<fields.length){fields[fieldIndex+1].requestFocus();return true;}
                if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){dir.clearFocus();scan.requestFocus();return true;}
                return false;
            });
        }
        for(int i=0;i<count;i++){
            View chip=presets.getChildAt(i);chip.setNextFocusUpId(dir.getId());
            chip.setNextFocusDownId(scan.getId());
            chip.setNextFocusLeftId(presets.getChildAt(Math.max(0,i-1)).getId());
            chip.setNextFocusRightId(presets.getChildAt(Math.min(count-1,i+1)).getId());
            chip.setOnKeyListener((view,key,event)->{
                if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
                if(key==KeyEvent.KEYCODE_DPAD_UP){focusWebDavTarget(dir);return true;}
                if(key==KeyEvent.KEYCODE_DPAD_DOWN){focusWebDavTarget(scan);return true;}
                return false;
            });
        }
        scan.setNextFocusLeftId(scan.getId());scan.setNextFocusRightId(test.getId());
        test.setNextFocusLeftId(scan.getId());test.setNextFocusRightId(test.getId());
        scan.setNextFocusUpId(count>0?presets.getChildAt(count-1).getId():dir.getId());
        test.setNextFocusUpId(count>0?presets.getChildAt(count-1).getId():dir.getId());
        scan.setNextFocusDownId(cancel.getId());test.setNextFocusDownId(save.getId());
        cancel.setNextFocusLeftId(cancel.getId());cancel.setNextFocusRightId(save.getId());
        save.setNextFocusLeftId(cancel.getId());save.setNextFocusRightId(save.getId());
        cancel.setNextFocusUpId(scan.getId());save.setNextFocusUpId(test.getId());
        cancel.setNextFocusDownId(cancel.getId());save.setNextFocusDownId(save.getId());
        for(View[] pair:new View[][]{{scan,cancel},{test,save}})pair[0].setOnKeyListener((view,key,event)->{
            if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
            if(key==KeyEvent.KEYCODE_DPAD_UP){focusWebDavTarget(count>0?presets.getChildAt(count-1):dir);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_DOWN){focusWebDavTarget(pair[1]);return true;}
            return false;
        });
        cancel.setOnKeyListener((view,key,event)->{
            if(event.getAction()==KeyEvent.ACTION_DOWN&&key==KeyEvent.KEYCODE_DPAD_UP){focusWebDavTarget(scan);return true;}
            return false;
        });
        save.setOnKeyListener((view,key,event)->{
            if(event.getAction()==KeyEvent.ACTION_DOWN&&key==KeyEvent.KEYCODE_DPAD_UP){focusWebDavTarget(test);return true;}
            return false;
        });
    }

    private boolean focusWebDavTarget(View target){
        if(target==null||!target.isEnabled()||target.getVisibility()!=View.VISIBLE)return false;
        boolean focused=target.requestFocus();
        if(focused)target.post(()->{if(target.isAttachedToWindow()){
            android.graphics.Rect rect=new android.graphics.Rect();target.getDrawingRect(rect);target.requestRectangleOnScreen(rect,true);
        }});
        return focused;
    }

    private void pickDavPreset(final android.widget.EditText dir){
        GlassSheet.showItems(activity,"WebDAV 目录","选择备份目录",new String[]{"/BP-PLAYER","/Hills","/CapyPlayer"},w->{if(w>=0&&w<DAV_PRESETS.length)dir.setText("/"+DAV_PRESETS[w]);});
    }

    private android.widget.EditText plainField(String value,String hint){
        android.widget.EditText e=new android.widget.EditText(activity);
        e.setText(value==null?"":value);e.setHint(hint);e.setTextSize(14);
        e.setTextColor(Ui.TEXT);e.setHintTextColor(Ui.TEXT_DIM);
        e.setSingleLine(true);
        return e;
    }

    private void uploadWebDav(){
        if(!WebDav.configured(activity)){editWebDav();return;}
        pickDavFolder("上传到哪个目录", folder -> startUpload(folder));
    }

    /** The five clients keep their own folder under the same account; pick one. */
    private void pickDavFolder(String title, final FolderChoice onPick){
        final String[] labels=new String[DAV_PRESETS.length];
        for(int i=0;i<DAV_PRESETS.length;i++) labels[i]="/"+DAV_PRESETS[i];
        new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle(title)
                .setItems(labels,(d,w)->onPick.picked("/"+DAV_PRESETS[w]+"/"))
                .setNegativeButton("取消",null).show();
    }

    private interface FolderChoice { void picked(String folder); }

    private void startUpload(final String folder){
        // Writing into another client's folder means writing in ITS format, otherwise that
        // client cannot restore the file it finds there.
        final String lower = folder.toLowerCase(java.util.Locale.ROOT);
        final boolean hills = lower.contains("hills");
        final boolean yamby = lower.contains("yamby");
        final boolean capy = lower.contains("capy");
        Toast.makeText(activity,"正在上传到 "+folder+" …",Toast.LENGTH_SHORT).show();
        new Thread(()->{
            String msg;
            try{
                String name;
                byte[] payload;
                if(hills){
                    name="HillsBackup.json";
                    payload=HillsBackup.write(activity).getBytes("UTF-8");
                }else if(capy){
                    java.text.SimpleDateFormat f=new java.text.SimpleDateFormat(
                            "yyyyMMdd_HHmmss", java.util.Locale.US);
                    name="backup_local_"+f.format(new java.util.Date())+".json";
                    payload=CapyBackup.write(activity).getBytes("UTF-8");
                }else if(yamby){
                    java.text.SimpleDateFormat f=new java.text.SimpleDateFormat(
                            "yyyyMMdd-HHmm", java.util.Locale.US);
                    name="YambyBackup-"+f.format(new java.util.Date())+".json";
                    payload=YambyBackup.write(activity).getBytes("UTF-8");
                }else{
                    java.io.ByteArrayOutputStream buf=new java.io.ByteArrayOutputStream();
                    BackupManager.write(activity,buf,pendingBackupPassword);
                    name=BackupManager.suggestedName();
                    payload=buf.toByteArray();
                }
                WebDav.upload(activity,folder,name,payload);
                msg="已上传到 "+folder+"："+name;
            }catch(Throwable t){msg="上传失败："+t.getMessage();}
            final String m=msg;
            activity.runOnUiThread(()->{if(!released)Toast.makeText(activity,m,Toast.LENGTH_LONG).show();});
        },"webdav-up").start();
    }

    private void davRestore(){
        if(!WebDav.configured(activity)){editWebDav();return;}
        pickDavFolder("从哪个目录还原", folder -> startRestore(folder));
    }

    private void startRestore(final String folder){
        Toast.makeText(activity,"正在读取 "+folder+" …",Toast.LENGTH_SHORT).show();
        new Thread(()->{
            String msg; java.util.List<String> names=null;
            try{
                names=WebDav.list(activity,folder);
                msg=names.isEmpty()?"目录里没有备份文件":"找到 "+names.size()+" 个文件";
            }catch(Throwable t){msg="读取失败："+t.getMessage();}
            final String m=msg; final java.util.List<String> found=names;
            activity.runOnUiThread(()->{
                if(released)return;
                Toast.makeText(activity,m,Toast.LENGTH_SHORT).show();
                if(found==null||found.isEmpty())return;
                // Always take the newest file: list() is sorted by the server's modified time.
                restoreDavFile(folder,found.get(found.size()-1));
            });
        },"webdav-down").start();
    }

    private void restoreDavFile(final String folder,final String name){
        Toast.makeText(activity,"正在还原 "+name+" …",Toast.LENGTH_SHORT).show();
        new Thread(()->{
            String msg;
            boolean ok=false;
            try{
                byte[] data=WebDav.download(activity,folder,name);
                msg=BackupManager.importAnyBytes(activity,data,name);
                ok=true;
            }catch(Throwable t){msg="还原失败："+t.getMessage();}
            final String m=msg;
            activity.runOnUiThread(()->{
                if(released)return;
                Toast.makeText(activity,m,Toast.LENGTH_LONG).show();
                if(m!=null&&m.startsWith("还原失败"))return;
                build();
            });
        },"webdav-apply").start();
    }

    /** Password used for the next export; null means "write it in clear text". */
    private String pendingBackupPassword=null;

    /** Ask for a password (twice) before exporting. Empty input is allowed on purpose. */
    private void askExportPassword(Runnable onReady){
        LinearLayout box=new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(20);
        box.setPadding(pad,dp(8),pad,0);

        EditText first=passwordField("设置密码（留空则不加密）");
        EditText second=passwordField("再输一次");
        box.addView(first,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-1,-2);
        gap.topMargin=dp(10);
        box.addView(second,gap);

        TextView hint=text("密码用于加密备份内容。忘记密码后这份备份无法再还原，请记牢。",12,Ui.TEXT_DIM,false);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);
        hp.topMargin=dp(10);
        box.addView(hint,hp);

        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle("加密备份")
                .setView(box)
                .setPositiveButton("下一步",null)
                .setNegativeButton("取消",null)
                .create();
        dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v->{
                    String a=first.getText().toString();
                    String b=second.getText().toString();
                    if(!a.equals(b)){
                        Toast.makeText(activity,"两次输入不一致",Toast.LENGTH_SHORT).show();
                        return;
                    }
                    pendingBackupPassword=a.isEmpty()?null:a;
                    dialog.dismiss();
                    onReady.run();
                }));
        dialog.show();
        try{GlassButton.styleDialog(dialog);}catch(Throwable ignored){}
    }

    private android.widget.EditText passwordField(String hint){
        android.widget.EditText e=new android.widget.EditText(activity);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(15);
        e.setTextColor(0xFF1A1A1E);
        e.setHintTextColor(0xFF8A8A94);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private interface PasswordSink{void accept(String password);}

    private void askImportPassword(PasswordSink sink){
        LinearLayout box=new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(20);
        box.setPadding(pad,dp(8),pad,0);
        EditText field=passwordField("输入备份密码");
        box.addView(field,new LinearLayout.LayoutParams(-1,-2));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle("这个备份已加密")
                .setView(box)
                .setPositiveButton("还原",null)
                .setNegativeButton("取消",null)
                .create();
        dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v->{
                    dialog.dismiss();
                    sink.accept(field.getText().toString());
                }));
        dialog.show();
        try{GlassButton.styleDialog(dialog);}catch(Throwable ignored){}
    }

    /** Reads the file first; only asks for a password when the envelope says it is encrypted. */
    private void restoreFromUri(final android.net.Uri uri,final Runnable done){
        try{
            java.io.InputStream in=activity.getContentResolver().openInputStream(uri);
            if(in==null)throw new java.io.IOException("无法读取");
            final byte[] data;
            try{data=BackupManager.readBytes(in);}finally{in.close();}
            String head=new String(data,0,Math.min(data.length,4096),"UTF-8");
            if(!BackupManager.needsPassword(head)){
                String summary=BackupManager.importAnyBytes(activity,data,"");
                Toast.makeText(activity,summary,Toast.LENGTH_LONG).show();
                if(done!=null)done.run();
                return;
            }
            askImportPassword(password->{
                try{
                    BackupManager.pendingPassword=password;
                    String summary=BackupManager.importAnyBytes(activity,data,"");
                    Toast.makeText(activity,summary,Toast.LENGTH_LONG).show();
                    if(done!=null)done.run();
                }catch(Throwable t){
                    Toast.makeText(activity,"还原失败："+t.getMessage(),Toast.LENGTH_LONG).show();
                }finally{
                    BackupManager.pendingPassword=null;
                }
            });
        }catch(Throwable t){
            Toast.makeText(activity,"还原失败："+t.getMessage(),Toast.LENGTH_LONG).show();
        }
    }

    static final int REQ_BACKUP_SAVE=0x51;
    static final int REQ_BACKUP_OPEN=0x52;

    /** Called by the hosting activity with the picked document. */
    void onBackupPicked(int requestCode,android.net.Uri uri){
        if(uri==null)return;
        try{
            if(requestCode==REQ_BACKUP_SAVE){
                java.io.OutputStream out=activity.getContentResolver().openOutputStream(uri);
                if(out==null)throw new java.io.IOException("无法写入");
                try{BackupManager.write(activity,out,pendingBackupPassword);}finally{out.close();}
                Toast.makeText(activity,pendingBackupPassword==null||pendingBackupPassword.isEmpty()
                        ? "备份已保存（未加密）":"备份已保存（已加密）",Toast.LENGTH_LONG).show();
                pendingBackupPassword=null;
            }else if(requestCode==REQ_BACKUP_OPEN){
                restoreFromUri(uri,this::build);
            }
        }catch(Throwable t){
            Toast.makeText(activity,"备份失败："+t.getMessage(),Toast.LENGTH_LONG).show();
        }
    }

    private void addRootRow(LinearLayout content,String title,LumenSwitch toggle){
        Glass.Panel shell=panel();LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(television?14:18),dp(television?6:0),dp(14),dp(television?6:0));
        TextView label=text(title,15,Ui.TEXT,false);label.setMaxLines(television?2:1);
        row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        if(toggle!=null){
            LinearLayout.LayoutParams control=new LinearLayout.LayoutParams(dp(television?112:88),dp(television?64:48));control.leftMargin=dp(12);
            row.addView(toggle,control);
            if(television)TvSettingsFocus.tag(toggle,"theme.switch");
        }else{
            LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(dp(24),dp(24));ap.leftMargin=dp(8);
            row.addView(new Arrow(activity,false),ap);
        }
        row.setMinimumHeight(dp(television?76:64));
        row.setBackground(settingRipple());
        row.setOnClickListener(v->{if(!released){if(toggle==null)openPlayback();else toggle.performClick();}});
        if(television){TvSettingsFocus.tag(row,toggle==null?"root.playback":"root.theme");row.setContentDescription(toggle==null?"播放设置，音频、字幕、弹幕与播放器":"主题，切换亮色与暗色模式");}
        shell.addView(row,new FrameLayout.LayoutParams(-1,television?-2:dp(64)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,television?-2:dp(64));lp.bottomMargin=dp(12);content.addView(shell,lp);
    }
    /** 客户端身份：预设 + 自定义 UA，改完对登录 / 取流 / 上报同时生效。 */
    private void pickClientUa(){
        if(released)return;
        final String[] names=new String[PlaybackUa.NAMES.length];
        for(int i=0;i<names.length;i++){
            names[i]=PlaybackUa.NAMES[i];
            if(i<PlaybackUa.CLIENTS.length) names[i]+="  ·  "+PlaybackUa.CLIENTS[i]+" "+PlaybackUa.VERSIONS[i];
        }
        final String[] shown=new String[names.length+1];
        System.arraycopy(names,0,shown,0,names.length);
        shown[names.length]="填写自定义 UA…";
        int checked=PlaybackUa.selected(activity);
        GlassSheet.showSingleChoice(activity,"客户端 UA",
                "登录、取流、进度上报都会用这个身份。部分私服只放行白名单客户端。",
                shown,checked,w->{
            if(w<0)return;
            if(w==names.length){ askCustomUa(); return; }
            PlaybackUa.set(activity,w);
            build();
            Toast.makeText(activity,"客户端 UA 已切换",Toast.LENGTH_SHORT).show();
        });
    }

    private void askCustomUa(){
        final android.widget.EditText input=new android.widget.EditText(activity);
        input.setText(PlaybackUa.custom(activity));
        input.setSingleLine(true);
        input.setHint("Hills/1.11.0 (android; 15)");
        input.setTextSize(13);
        input.setPadding(dp(14),dp(12),dp(14),dp(12));
        input.setBackground(Ui.roundStroke(Ui.BG_ELEV,dp(14),1,Ui.alpha(Ui.TEXT,0.10f)));

        LinearLayout box=new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(14),dp(20),dp(4));
        TextView tip=text("格式：客户端名/版本号 (平台; 版本)，Client 名取斜杠前的部分",11,Ui.TEXT_DIM,false);
        tip.setPadding(0,0,0,dp(8));
        box.addView(tip);
        box.addView(input,new LinearLayout.LayoutParams(-1,dp(48)));

        new android.app.AlertDialog.Builder(activity,Ui.alertTheme(activity))
                .setTitle("自定义客户端 UA")
                .setView(box)
                .setPositiveButton("保存",(d,w)->{
                    String ua=input.getText().toString().trim();
                    if(ua.isEmpty()){Toast.makeText(activity,"UA 不能为空",Toast.LENGTH_SHORT).show();return;}
                    PlaybackUa.setCustom(activity,ua);
                    build();
                    Toast.makeText(activity,"已使用自定义 UA",Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消",null)
                .show();
    }
    private void addRow(LinearLayout content,String key,String name,int color,RowAction action){
        Glass.Panel panel=panel();LinearLayout row=new LinearLayout(activity);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(television?14:18),dp(television?14:6),dp(14),dp(television?14:6));row.setMinimumHeight(dp(television?76:64));
        if(television){
            TvSettingsFocus.tag(row,"row."+group+"."+key);
            LinearLayout labels=new LinearLayout(activity);labels.setOrientation(LinearLayout.VERTICAL);
            int split=name.indexOf(" · ");
            TextView label=text(split<0?name:name.substring(0,split),18,Ui.TEXT,false);
            label.setMaxLines(3);labels.addView(label,new LinearLayout.LayoutParams(-1,-2));
            if(split>=0){
                TextView value=text(name.substring(split+3),14,Ui.TEXT_DIM,false);value.setLineSpacing(dp(2),1f);
                LinearLayout.LayoutParams valueLp=new LinearLayout.LayoutParams(-1,-2);valueLp.topMargin=dp(6);labels.addView(value,valueLp);
            }
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1f));
        }else{
            TextView label=text(name,15,Ui.TEXT,false);label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1f));
        }
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(dp(24),dp(24));ap.leftMargin=dp(8);
        row.addView(new Arrow(activity,false),ap);
        row.setBackground(settingRipple());
        row.setContentDescription(name);row.setFocusable(true);row.setOnClickListener(v->{if(!released)action.run();});
        panel.addView(row,new FrameLayout.LayoutParams(-1,-2));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);content.addView(panel,lp);
    }
    /** Supply the sibling wallpaper itself, never this page or an ancestor containing it. */
    public void setBackdrop(View view){
        View parent=this;
        while(parent!=null){if(parent==view)throw new IllegalArgumentException("Use an independent wallpaper backdrop");parent=parent.getParent() instanceof View?(View)parent.getParent():null;}
        if(released)return;backdrop=view;for(Glass.Panel p:panels)p.setBackdrop(view);
        if(sourcesPage!=null)sourcesPage.setBackdrop(view);
    }
    /** True consumes Back from a nested group and restores the parent list. */
    public boolean back(){
        if(released)return false;
        if(sourcesOpen){if(sourcesPage!=null&&sourcesPage.back())return true;returnFromSources();return true;}
        if(group<0)return false;
        int parent=group<1?-1:0;
        if(television){
            tvRequestFocus=true;tvRequestedTag=tvFocusByGroup.get(parent);
            if(tvRequestedTag==null)tvRequestedTag=parent<0?"tv.settings.root.playback":"tv.settings.row.0."+SUB_KEYS[group-1];
        }
        group=parent;build();
        if(!television && group<0)scroll.scrollTo(0,listScroll);
        return true;
    }
    /** A day/night choice only repaints the existing TV root, so no remote focus is lost. */
    void applyTheme(Theme snapshot){
        if(released)return;
        Theme previous=boundTheme;
        if(!television||group>=0||sourcesOpen||previous==null||!previous.preset.equals(snapshot.preset)){
            refresh();return;
        }
        boundTheme=snapshot;
        setBackgroundColor(Ui.pageSurface());
        for(Glass.Panel panel:panels)panel.applyTheme(snapshot);
        repaintRoot(this,previous,snapshot);
        updateTraktStatus();
    }
    private void repaintRoot(View view,Theme previous,Theme next){
        if(view instanceof TextView){
            TextView label=(TextView)view;
            int color=label.getCurrentTextColor();
            if(color==previous.text)label.setTextColor(next.text);
            else if(color==previous.textDim)label.setTextColor(next.textDim);
            else if(color==previous.textMute)label.setTextColor(next.textMute);
            else if(color==previous.accentText)label.setTextColor(next.accentText);
            else if(color==previous.accent)label.setTextColor(next.accent);
        }
        if(view instanceof LumenSwitch)((LumenSwitch)view).syncTheme(next.day);
        Object tag=view.getTag();
        if(tag instanceof String&&(((String)tag).startsWith("tv.settings.root.")
                ||((String)tag).startsWith("tv.settings.row."))
                &&view.getBackground() instanceof android.graphics.drawable.RippleDrawable)
            view.setBackground(settingRipple());
        view.invalidate();
        if(view instanceof android.view.ViewGroup){
            android.view.ViewGroup children=(android.view.ViewGroup)view;
            for(int i=0;i<children.getChildCount();i++)repaintRoot(children.getChildAt(i),previous,next);
        }
    }
    public void refresh(){
        if(released)return;if(group<0&&scroll!=null)listScroll=scroll.getScrollY();build();
    }
    public void refreshSources(){if(!released&&sourcesOpen&&sourcesPage!=null)sourcesPage.reload();}
    public void release(){
        if(released)return;released=true;
        if(traktListening){TraktSync.get(activity).removeListener(traktListener);traktListening=false;}
        if(traktDialog!=null){traktDialog.dismiss();traktDialog=null;}
        tvBuildGeneration++;tvDeferredFocus=false;tvDeferredTag=null;tvRequestFocus=false;tvRequestedTag=null;
        sourcesOpen=false;sourcesPage=null;traktStatus=null;traktLogout=null;memoRow=null;memoHint=null;
        for(Glass.Panel p:panels)p.setBackdrop(null);backdrop=null;removeAllViews();panels.clear();
    }
    /** Tiny vector chevron follows the active text palette, including light themes. */
    private static final class Arrow extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final boolean back;
        Arrow(Activity activity,boolean back){super(activity);this.back=back;if(!back)setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float d=getResources().getDisplayMetrics().density;float x=getWidth()*.5f,y=getHeight()*.5f;
            paint.setStyle(Paint.Style.STROKE);paint.setColor(back?Ui.TEXT:Ui.TEXT_MUTE);paint.setStrokeWidth(d*1.8f);paint.setStrokeCap(Paint.Cap.ROUND);
            float sign=back?-1:1;c.drawLine(x-sign*2*d,y-4*d,x+sign*2*d,y,paint);c.drawLine(x+sign*2*d,y,x-sign*2*d,y+4*d,paint);
        }
    }
}
