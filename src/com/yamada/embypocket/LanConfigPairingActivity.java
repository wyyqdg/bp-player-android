package com.yamada.embypocket;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.EditText;
import android.widget.Switch;
import android.view.inputmethod.EditorInfo;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.util.EnumMap;
import java.util.Map;

/** Full-screen TV pairing page. Its LAN URL stays active until completion or page closure. */
public final class LanConfigPairingActivity extends TvActivity {
    private static final String EXTRA_MODE="pair_mode";
    private static final String EXTRA_SERVER="pair_server_id";
    static final String EXTRA_SEARCH_SESSION="pair_search_session";
    static final String EXTRA_SEARCH_QUERY="pair_search_query";
    private LanConfigPairingServer pairing;
    private String mode,serverId="",searchSession="";
    private ImageView qr;
    private TextView address,status;
    private TextView danmakuEnabled,danmakuSave,danmakuCancel;
    private Switch danmakuToggle;
    private final java.util.ArrayList<EditText> danmakuFields=new java.util.ArrayList<>();
    private String danmakuVersion="";
    private boolean danmakuOverflow,savingDanmaku;
    private ScrollView danmakuScroll;
    private LinearLayout danmakuSourceList;
    private TextView retry,closeButton,copyButton;
    private int sessionGeneration;
    private boolean completed,started;
    private String currentPairUrl="";

    public static void open(Context context,String mode,String serverId){
        Intent intent=new Intent(context,LanConfigPairingActivity.class);
        intent.putExtra(EXTRA_MODE,mode);intent.putExtra(EXTRA_SERVER,serverId==null?"":serverId);
        if(!(context instanceof Activity))intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    static void openSearch(Activity activity,String session,int requestCode){
        Intent intent=new Intent(activity,LanConfigPairingActivity.class);
        intent.putExtra(EXTRA_MODE,LanConfigPairingServer.MODE_SEARCH);
        intent.putExtra(EXTRA_SEARCH_SESSION,session);
        activity.startActivityForResult(intent,requestCode);
    }

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        mode=getIntent().getStringExtra(EXTRA_MODE);serverId=getIntent().getStringExtra(EXTRA_SERVER);
        if(serverId==null)serverId="";
        if(!LanConfigPairingServer.MODE_SERVER.equals(mode)
                &&!LanConfigPairingServer.MODE_DANMAKU.equals(mode)
                &&!LanConfigPairingServer.MODE_LINE.equals(mode)
                &&!LanConfigPairingServer.MODE_WEBDAV.equals(mode)
                &&!LanConfigPairingServer.MODE_SEARCH.equals(mode))mode=LanConfigPairingServer.MODE_SERVER;
        searchSession=getIntent().getStringExtra(EXTRA_SEARCH_SESSION);
        if(searchSession==null)searchSession="";
        if(isSearch()&&(searchSession.isEmpty()||searchSession.length()>64)){finish();return;}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                |View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                |View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        setContentView(buildPage());TvUi.install(this);
    }

    private View buildPage(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(Ui.pageSurface());
        LinearLayout outer=new LinearLayout(this);outer.setGravity(Gravity.CENTER);outer.setPadding(dp(isDanmaku()?24:34),dp(isDanmaku()?12:30),dp(isDanmaku()?24:34),dp(isDanmaku()?12:30));
        outer.setOrientation(LinearLayout.VERTICAL);scroll.addView(outer,new ScrollView.LayoutParams(-1,-2));
        LinearLayout panel=new LinearLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int mode=MeasureSpec.getMode(widthSpec);
                if(mode!=MeasureSpec.UNSPECIFIED)widthSpec=MeasureSpec.makeMeasureSpec(
                        Math.min(MeasureSpec.getSize(widthSpec),dp(1280)),mode);
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(isDanmaku()?24:28),dp(isDanmaku()?16:22),dp(isDanmaku()?24:28),dp(isDanmaku()?16:24));panel.setBackground(Ui.round(Ui.contentSurface(),dp(24)));
        outer.addView(panel,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading=text(isSearch()?"手机扫码搜索":isDanmaku()?"弹幕配置":"局域网扫码配置",isDanmaku()?26:30,true);header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        closeButton=button("关闭",false);closeButton.setId(View.generateViewId());closeButton.setOnClickListener(v->finish());
        header.addView(closeButton,new LinearLayout.LayoutParams(dp(isDanmaku()?100:120),dp(isDanmaku()?48:56)));panel.addView(header);
        TextView kind=text(modeName(),isDanmaku()?15:18,false);kind.setTextColor(Ui.ACCENT);kind.setPadding(0,dp(isDanmaku()?8:12),0,dp(isDanmaku()?4:6));panel.addView(kind);
        TextView intro=text(isSearch()
                ?"手机和电视连接同一局域网后，用手机相机扫描二维码；输入搜索词并发送，电视会自动返回搜索结果。二维码会持续有效，直到搜索发送或关闭本页。"
                :isDanmaku()?"可在右侧直接编辑并保存，或用同一局域网的手机扫码同步。取消会退出并放弃未保存修改。"
                :"手机和电视连接同一局域网后，用手机相机扫描二维码；在手机页面填写配置并提交到电视。二维码会持续有效，直到配置提交或关闭本页。",isDanmaku()?14:16,false);
        intro.setTextColor(Ui.TEXT_DIM);intro.setMaxLines(3);intro.setPadding(0,0,0,dp(isDanmaku()?12:18));panel.addView(intro);

        LinearLayout row=new LinearLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                if(getChildCount()==2&&MeasureSpec.getMode(widthSpec)!=MeasureSpec.UNSPECIFIED){
                    int available=Math.max(1,MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight());
                    int size=Math.min(available,Math.min(dp(340),Math.max(dp(250),Math.round(available*.30f))));
                    if(isDanmaku())size=Math.min(size,Math.max(dp(160),Math.min(dp(280),getResources().getDisplayMetrics().heightPixels-dp(290))));
                    boolean horizontal=available>=size+dp(28)+dp(300);
                    int wanted=horizontal?HORIZONTAL:VERTICAL;
                    if(getOrientation()!=wanted)setOrientation(wanted);
                    LinearLayout.LayoutParams image=(LinearLayout.LayoutParams)getChildAt(0).getLayoutParams();
                    image.width=size;image.height=isDanmaku()?LinearLayout.LayoutParams.WRAP_CONTENT:size;
                    if(isDanmaku()){qr.getLayoutParams().width=size;qr.getLayoutParams().height=size;}
                    image.rightMargin=horizontal?dp(28):0;image.bottomMargin=horizontal?0:dp(20);
                    image.gravity=Gravity.CENTER;
                    LinearLayout.LayoutParams details=(LinearLayout.LayoutParams)getChildAt(1).getLayoutParams();
                    details.width=horizontal?0:LinearLayout.LayoutParams.MATCH_PARENT;details.weight=horizontal?1f:0f;
                }
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        row.setGravity(Gravity.CENTER);row.setClipChildren(false);
        qr=new ImageView(this);qr.setScaleType(ImageView.ScaleType.FIT_CENTER);qr.setBackground(Ui.round(Color.WHITE,dp(18)));
        LinearLayout qrColumn=null;
        if(isDanmaku()){
            qrColumn=new LinearLayout(this);qrColumn.setOrientation(LinearLayout.VERTICAL);
            qrColumn.addView(qr,new LinearLayout.LayoutParams(dp(250),dp(250)));
            row.addView(qrColumn,new LinearLayout.LayoutParams(dp(250),-2));
        }else row.addView(qr,new LinearLayout.LayoutParams(dp(250),dp(250)));
        LinearLayout info=new LinearLayout(this);info.setOrientation(LinearLayout.VERTICAL);info.setGravity(Gravity.CENTER_VERTICAL);
        address=text("正在启动局域网服务…",isDanmaku()?15:20,true);address.setTextColor(Ui.TEXT);
        if(isDanmaku()){address.setSingleLine(true);address.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);}
        address.setFocusable(false);address.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        info.addView(address,new LinearLayout.LayoutParams(-1,-2));
        status=text("配对服务会保持开启；手机提交完成或你关闭本页时停止。",isDanmaku()?14:16,false);
        status.setTextColor(Ui.TEXT_DIM);LinearLayout.LayoutParams statusLp=new LinearLayout.LayoutParams(-1,-2);statusLp.topMargin=dp(isDanmaku()?8:14);info.addView(status,statusLp);
        if(isDanmaku())addDanmakuSummary(info);
        copyButton=button("复制配对地址",false);copyButton.setId(View.generateViewId());copyButton.setEnabled(false);
        LinearLayout.LayoutParams copyLp=new LinearLayout.LayoutParams(-1,dp(isDanmaku()?48:56));copyLp.topMargin=dp(isDanmaku()?12:22);info.addView(copyButton,copyLp);
        copyButton.setOnClickListener(v->{String url=currentPairUrl;if(!url.isEmpty()&&!completed&&copyButton.isEnabled()){
            ClipboardManager clipboard=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
            if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("BP PLAYER 配对地址",url));status.setText("配对地址已复制；手机需连接同一局域网。");}}});
        retry=button("重新生成二维码",true);retry.setId(View.generateViewId());retry.setVisibility(View.GONE);LinearLayout.LayoutParams retryLp=new LinearLayout.LayoutParams(-1,dp(isDanmaku()?48:56));retryLp.topMargin=dp(isDanmaku()?8:10);info.addView(retry,retryLp);
        retry.setOnClickListener(v->{completed=false;startSession();});
        if(qrColumn!=null){
            info.removeView(copyButton);info.removeView(retry);
            qrColumn.addView(copyButton,copyLp);qrColumn.addView(retry,retryLp);
        }
        row.addView(info,new LinearLayout.LayoutParams(-1,-2));panel.addView(row,new LinearLayout.LayoutParams(-1,-2));
        linkRemoteFocus();closeButton.post(()->closeButton.requestFocus());
        return scroll;
    }

    @Override protected void onStart(){
        super.onStart();
        if(isFinishing())return;
        started=true;
        if(!completed&&pairing==null)startSession();
    }

    @Override protected void onStop(){
        started=false;stopSession();
        super.onStop();
    }

    private void stopSession(){
        sessionGeneration++;
        LanConfigPairingServer old=pairing;pairing=null;currentPairUrl="";
        if(old!=null)old.close();
        if(qr!=null)qr.setImageDrawable(null);
        if(copyButton!=null)copyButton.setEnabled(false);
        if(!completed&&address!=null)address.setText("配对已暂停，返回后将重新生成二维码");
    }

    private void startSession(){
        if(!started||completed)return;
        stopSession();retry.setVisibility(View.GONE);copyButton.setEnabled(false);closeButton.setEnabled(true);
        address.setText("正在启动局域网服务…");status.setText("等待连接同一局域网的手机…");linkRemoteFocus();
        final int generation=sessionGeneration;
        pairing=new LanConfigPairingServer(this,PocketApp.store(),mode,serverId,new LanConfigPairingServer.Listener(){
            @Override public void onReady(String url){
                if(generation!=sessionGeneration||!started||isFinishing())return;
                currentPairUrl=url;copyButton.setEnabled(true);address.setText(url);qr.setImageBitmap(makeQr(url));
                status.setText(isSearch()?"等待手机输入搜索词 · 完成或关闭本页时结束"
                        :"等待手机扫描并提交配置 · 完成或关闭本页时结束");linkRemoteFocus();
            }
            @Override public void onResult(boolean ok,String message){
                if(generation!=sessionGeneration||!started||isFinishing())return;
                status.setText(message);
                if(ok){refreshDanmakuSummary();completed=true;currentPairUrl="";qr.setImageDrawable(null);retry.setVisibility(View.VISIBLE);copyButton.setEnabled(false);address.setText("配置已发送到电视");}
                linkRemoteFocus();
            }
            @Override public void onSearch(String query){
                if(generation!=sessionGeneration||!started||isFinishing())return;
                completed=true;
                Intent result=new Intent();
                result.putExtra(EXTRA_SEARCH_SESSION,searchSession);
                result.putExtra(EXTRA_SEARCH_QUERY,query);
                setResult(RESULT_OK,result);
                finish();
            }
            @Override public void onStopped(String message){
                if(generation!=sessionGeneration||!started||isFinishing())return;
                pairing=null;currentPairUrl="";qr.setImageDrawable(null);copyButton.setEnabled(false);
                address.setText("配对地址已失效，请重新生成二维码");status.setText(message);retry.setVisibility(View.VISIBLE);linkRemoteFocus();
            }
        });
        pairing.start();
    }

    private void addDanmakuSummary(LinearLayout info){
        danmakuEnabled=text("弹幕配置 · 最多 5 个源",14,true);
        LinearLayout.LayoutParams headingLp=new LinearLayout.LayoutParams(-1,-2);headingLp.topMargin=dp(12);
        info.addView(danmakuEnabled,headingLp);
        danmakuScroll=new ScrollView(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int cap=Math.max(dp(88),Math.min(dp(240),getResources().getDisplayMetrics().heightPixels-dp(300)));
                if(MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED)cap=Math.min(cap,MeasureSpec.getSize(heightSpec));
                super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));
            }
        };
        danmakuScroll.setId(View.generateViewId());danmakuScroll.setFocusable(false);
        danmakuScroll.setDescendantFocusability(android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
        danmakuScroll.setVerticalScrollBarEnabled(true);danmakuScroll.setScrollbarFadingEnabled(false);
        danmakuScroll.setBackground(Ui.round(Ui.pageSurface(),dp(12)));
        danmakuSourceList=new LinearLayout(this);danmakuSourceList.setOrientation(LinearLayout.VERTICAL);
        danmakuSourceList.setPadding(dp(12),dp(10),dp(16),dp(10));
        danmakuScroll.addView(danmakuSourceList,new ScrollView.LayoutParams(-1,-2));
        LinearLayout.LayoutParams listLp=new LinearLayout.LayoutParams(-1,-2);listLp.topMargin=dp(6);
        info.addView(danmakuScroll,listLp);
        LinearLayout actions=new LinearLayout(this);
        danmakuSave=button("保存",true);danmakuSave.setId(View.generateViewId());
        danmakuSave.setOnClickListener(v->saveDanmakuDraft());
        danmakuCancel=button("取消",false);danmakuCancel.setId(View.generateViewId());
        danmakuCancel.setOnClickListener(v->{TvConfigUi.hideIme(this.getWindow().getDecorView());finish();});
        LinearLayout.LayoutParams cancelLp=new LinearLayout.LayoutParams(0,dp(48),1);cancelLp.rightMargin=dp(8);
        actions.addView(danmakuCancel,cancelLp);actions.addView(danmakuSave,new LinearLayout.LayoutParams(0,dp(48),1));
        LinearLayout.LayoutParams actionsLp=new LinearLayout.LayoutParams(-1,-2);actionsLp.topMargin=dp(10);
        info.addView(actions,actionsLp);
        refreshDanmakuSummary();
    }

    private EditText danmakuField(String label,String value,boolean url){
        TextView title=text(label,13,true);
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(-1,-2);titleLp.topMargin=dp(10);
        danmakuSourceList.addView(title,titleLp);
        EditText field=new EditText(this);field.setId(View.generateViewId());field.setSingleLine(true);
        field.setTextSize(15);field.setTextColor(Ui.TEXT);field.setHintTextColor(Ui.TEXT_DIM);
        field.setInputType(url?android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI
                :android.text.InputType.TYPE_CLASS_TEXT);
        field.setText(value==null?"":value);field.setContentDescription(label);
        field.setHint(url?"https://api.example.com":"名称（可选）");
        field.setPadding(dp(10),0,dp(10),0);field.setBackground(Ui.round(Ui.CARD,dp(8)));
        field.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnFocusChangeListener((v,focused)->{
            android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
            shape.setColor(Ui.CARD);shape.setCornerRadius(dp(8));
            shape.setStroke(dp(2),focused?Ui.ACCENT:Color.TRANSPARENT);v.setBackground(shape);
        });
        field.setOnKeyListener((v,keyCode,event)->{
            if(keyCode!=android.view.KeyEvent.KEYCODE_DPAD_UP
                    &&keyCode!=android.view.KeyEvent.KEYCODE_DPAD_DOWN)return false;
            if(event.getAction()==android.view.KeyEvent.ACTION_DOWN){
                int target=keyCode==android.view.KeyEvent.KEYCODE_DPAD_UP
                        ?v.getNextFocusUpId():v.getNextFocusDownId();
                View next=findViewById(target);
                if(next!=null&&next.isEnabled()){
                    TvConfigUi.hideIme(v);
                    next.requestFocusFromTouch();
                    next.post(()->next.requestRectangleOnScreen(
                            new android.graphics.Rect(0,0,next.getWidth(),next.getHeight()),false));
                }
            }
            return true;
        });
        field.setOnEditorActionListener((v,action,event)->{
            if(action!=EditorInfo.IME_ACTION_NEXT&&action!=EditorInfo.IME_ACTION_DONE)return false;
            int index=danmakuFields.indexOf(field);
            if(index>=0&&index+1<danmakuFields.size())danmakuFields.get(index+1).requestFocus();
            else{TvConfigUi.hideIme(field);if(danmakuSave.isEnabled())danmakuSave.requestFocus();else danmakuCancel.requestFocus();}
            return true;
        });
        danmakuFields.add(field);
        LinearLayout.LayoutParams fieldLp=new LinearLayout.LayoutParams(-1,dp(48));fieldLp.topMargin=dp(4);
        danmakuSourceList.addView(field,fieldLp);return field;
    }

    private void refreshDanmakuSummary(){
        if(!isDanmaku()||danmakuSourceList==null)return;
        java.util.List<DanmakuSources.Source> sources;
        boolean enabled;
        synchronized(DanmakuSources.class){
            sources=DanmakuSources.list(this);enabled=DanmakuPrefs.enabled(this);
            danmakuVersion=DanmakuSources.configurationVersion(this);
        }
        danmakuSourceList.removeAllViews();danmakuFields.clear();
        danmakuOverflow=sources.size()>5;
        danmakuEnabled.setText(danmakuOverflow?"现有源超过 5 个 · 已阻止覆盖":"弹幕配置 · 最多 5 个源");
        danmakuToggle=new Switch(this);danmakuToggle.setId(View.generateViewId());
        danmakuToggle.setText("启用弹幕");danmakuToggle.setTextSize(15);danmakuToggle.setTextColor(Ui.TEXT);
        danmakuToggle.setChecked(enabled);danmakuToggle.setEnabled(!danmakuOverflow);
        danmakuSourceList.addView(danmakuToggle,new LinearLayout.LayoutParams(-1,dp(48)));
        if(danmakuOverflow){
            TextView warning=text("现有配置超过 5 个源，请先在弹幕源管理页整理；本页不会截断或覆盖。",14,false);
            warning.setTextColor(Ui.TEXT_DIM);danmakuSourceList.addView(warning,new LinearLayout.LayoutParams(-1,-2));
        }else for(int i=0;i<5;i++){
            DanmakuSources.Source source=i<sources.size()?sources.get(i):null;
            danmakuField("源 "+(i+1)+" · 名称",source==null?"":source.name,false);
            EditText url=danmakuField("源 "+(i+1)+" · URL",source==null?"":source.url,true);
            if(i==4)url.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        }
        danmakuSave.setEnabled(!danmakuOverflow);danmakuSave.setAlpha(danmakuOverflow?.45f:1f);
        danmakuScroll.scrollTo(0,0);linkRemoteFocus();
    }

    private void saveDanmakuDraft(){
        if(!started||isFinishing()||savingDanmaku||danmakuOverflow)return;
        java.util.List<DanmakuSources.Source> sources=new java.util.ArrayList<>();
        for(int i=0;i<danmakuFields.size();i+=2)
            sources.add(new DanmakuSources.Source(danmakuFields.get(i+1).getText().toString(),
                    danmakuFields.get(i).getText().toString(),"",""));
        final int generation=sessionGeneration;
        savingDanmaku=true;
        try{
            // This small local commit stays on the UI thread: onStop cannot overtake the write.
            // The data-layer version guard arbitrates a simultaneous phone submission.
            if(!started||isFinishing()||generation!=sessionGeneration)return;
            if(!DanmakuSources.replaceChecked(this,sources,danmakuToggle.isChecked(),danmakuVersion)){
                status.setText("保存失败，草稿已保留，请重试。");return;
            }
            completed=true;stopSession();
            address.setText("弹幕配置已保存到电视");status.setText("保存成功；局域网配对已结束。");
            retry.setVisibility(View.VISIBLE);refreshDanmakuSummary();TvConfigUi.hideIme(getWindow().getDecorView());
            linkRemoteFocus();retry.requestFocus();
        }catch(IllegalStateException conflict){
            status.setText("409 配置冲突：其他页面已更新配置。草稿已保留，请取消后重新打开，核对最新内容。");
        }catch(IllegalArgumentException invalid){
            status.setText(invalid.getMessage()==null?"请检查填写内容；草稿已保留。":invalid.getMessage()+"；草稿已保留。");
        }catch(Exception failure){
            status.setText("保存失败，草稿已保留，请重试。");
        }finally{savingDanmaku=false;}
    }

    private Bitmap makeQr(String value){
        try{
            Map<EncodeHintType,Object> hints=new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.CHARACTER_SET,"UTF-8");hints.put(EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN,2);
            BitMatrix matrix=new MultiFormatWriter().encode(value,BarcodeFormat.QR_CODE,640,640,hints);
            Bitmap bitmap=Bitmap.createBitmap(matrix.getWidth(),matrix.getHeight(),Bitmap.Config.ARGB_8888);
            for(int y=0;y<matrix.getHeight();y++)for(int x=0;x<matrix.getWidth();x++)bitmap.setPixel(x,y,matrix.get(x,y)?Color.BLACK:Color.WHITE);
            return bitmap;
        }catch(Exception e){status.setText("二维码生成失败："+(e.getMessage()==null?"请重试":e.getMessage()));return null;}
    }
    private void linkRemoteFocus(){
        if(closeButton==null||copyButton==null||retry==null)return;
        java.util.ArrayList<View> controls=new java.util.ArrayList<>();
        controls.add(closeButton);
        if(isDanmaku()){
            if(danmakuToggle!=null&&danmakuToggle.isEnabled())controls.add(danmakuToggle);
            controls.addAll(danmakuFields);
            if(danmakuSave!=null&&danmakuSave.isEnabled())controls.add(danmakuSave);
            if(danmakuCancel!=null)controls.add(danmakuCancel);
        }
        for(View view:new View[]{copyButton,retry}){
            boolean active=view.getVisibility()==View.VISIBLE&&view.isEnabled();view.setFocusable(active);
            view.setNextFocusUpId(View.NO_ID);view.setNextFocusDownId(View.NO_ID);
            view.setNextFocusLeftId(View.NO_ID);view.setNextFocusRightId(View.NO_ID);
            if(active)controls.add(view);
        }
        if(address!=null){address.setFocusable(false);address.setClickable(false);address.setLongClickable(false);}
        for(int i=0;i<controls.size();i++){
            View view=controls.get(i);view.setFocusable(true);
            view.setNextFocusUpId(controls.get((i+controls.size()-1)%controls.size()).getId());
            view.setNextFocusDownId(controls.get((i+1)%controls.size()).getId());
            if(!(view instanceof EditText)){
                view.setNextFocusLeftId(view.getId());view.setNextFocusRightId(view.getId());
            }
        }
        if(isDanmaku()&&danmakuSave!=null&&danmakuCancel!=null){
            danmakuCancel.setNextFocusRightId(danmakuSave.isEnabled()?danmakuSave.getId():danmakuCancel.getId());
            danmakuSave.setNextFocusLeftId(danmakuCancel.getId());
        }
        if(started&&!controls.contains(getCurrentFocus())){
            View fallback=controls.contains(retry)?retry:closeButton;fallback.requestFocus();
        }
    }

    private boolean isDanmaku(){return LanConfigPairingServer.MODE_DANMAKU.equals(mode);}

    private boolean isSearch(){return LanConfigPairingServer.MODE_SEARCH.equals(mode);}

    private String modeName(){
        if(isSearch())return "当前配对类型：搜索关键词";
        if(LanConfigPairingServer.MODE_SERVER.equals(mode))return "当前配对类型：新增服务器";
        if(isDanmaku())return "电视直接编辑 / 手机扫码配置";
        if(LanConfigPairingServer.MODE_WEBDAV.equals(mode))return "当前配对类型：配置 WebDAV";
        Server target=PocketApp.store().server(serverId);
        return "当前配对类型：为"+(target==null?"指定服务器":target.label())+"新增备用线路";
    }
    private TextView text(String value,float size,boolean bold){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(Ui.TEXT);v.setIncludeFontPadding(false);if(bold)v.setTypeface(null,android.graphics.Typeface.BOLD);return v;}
    private TextView button(String value,boolean primary){
        TextView v=text(value,17,true);v.setGravity(Gravity.CENTER);v.setFocusable(true);
        v.setBackground(Ui.round(primary?Ui.ACCENT:Ui.CARD,dp(14)));if(primary)v.setTextColor(UiStyle.colorContrast(Ui.ACCENT));
        return v;
    }
    private int dp(float value){return Ui.dp(this,value);}
    @Override public void onBackPressed(){finish();}
    @Override protected void onDestroy(){started=false;stopSession();super.onDestroy();}
}
