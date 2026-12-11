package com.yamada.embypocket;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** A sibling of the home scene: one real nav-material surface unfolds downward. */
final class ServerSwitcher extends FrameLayout {
    interface Host {
        List<Server> servers();
        String activeServerId();
        boolean failed(String id);
        void selectServer(String id);
        default void openServerLines(String id) {}
        default void expansionChanged(boolean expanded) {}
    }
    private final Host host;
    private final Glass.Panel material;
    private final LinearLayout content,header,rows;
    private final TextView title;
    private final ServerIconView headerIcon;
    private String activeLabel="";
    private String rowKey;
    private Theme appliedTheme;
    private final ImageView arrow;
    private final ScrollView menu;
    private final List<View> failureRows=new ArrayList<>();
    private static final class ServerRowTag {
        final String serverId;final boolean selected;
        ServerRowTag(String id,boolean on){serverId=id;selected=on;}
    }
    private List<Server> servers=new ArrayList<>();
    private String selected="";
    private boolean expanded;
    private int safeLeft,safeTop,safeRight,safeBottom;
    private View anchor;
    private String returnServerId;
    private ValueAnimator animation;
    // The TV panel is compact but can be parked anywhere inside the safe window. Only the
    // normalized spot is persisted; pixels are rebuilt for the current window and clamped.
    private static final String PREFS="server_switcher";
    private static final String KEY_X="tv_norm_x",KEY_Y="tv_norm_y";
    private static final float MOVE_X=.015f,MOVE_Y=.03f;
    private static final String MOVE_HINT="移动位置";
    private final SharedPreferences prefs;
    private final LinearLayout actions;
    private boolean custom,moving,operating,touchDragging;
    private float normX,normY,moveStartX,moveStartY,touchX,touchY;
    private boolean moveStartCustom;
    private int actionIndex;
    private int consumedModalKey=-1;
    ServerSwitcher(Context context,View scene,Host host){
        super(context);this.host=host;setClipChildren(false);setClipToPadding(false);
        UiStyle.protect(this);
        boolean tv=TvUi.isTv(context);
        prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        custom=prefs.contains(KEY_X)&&prefs.contains(KEY_Y);
        normX=prefs.getFloat(KEY_X,.5f);normY=prefs.getFloat(KEY_Y,0f);
        material=new Glass.Panel(context);material.setDeepTint(true);
        material.setClearDensity(0.30f);material.setBackdrop(scene);material.applyTheme(Theme.get());
        content=new LinearLayout(context);content.setOrientation(LinearLayout.VERTICAL);
        header=new LinearLayout(context);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(tv?14:16),0,dp(12),0);
        headerIcon=new ServerIconView(context);headerIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(28),dp(28));iconLp.rightMargin=dp(8);header.addView(headerIcon,iconLp);
        title=new TextView(context);title.setTextSize(tv?16:12);title.setIncludeFontPadding(false);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        arrow=new ImageView(context);LinearLayout.LayoutParams arrowLp=new LinearLayout.LayoutParams(dp(tv?20:16),dp(tv?20:16));arrowLp.leftMargin=dp(8);header.addView(arrow,arrowLp);
        header.setOnClickListener(v->toggle());header.setContentDescription("展开服务器快速切换");
        header.setOnKeyListener((v,keyCode,e)->{
            if(!tv)return false;
            boolean menuKey=keyCode==android.view.KeyEvent.KEYCODE_MENU
                    ||keyCode==android.view.KeyEvent.KEYCODE_SETTINGS;
            if(menuKey){
                if(e.getAction()==android.view.KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)openOperations();
                return true;
            }
            return false;
        });
        header.setOnLongClickListener(v->{
            if(!tv||!expanded||moving||!isInTouchMode())return false;
            startMove();touchDragging=true;touchX=Float.NaN;touchY=Float.NaN;
            return true;
        });
        header.setOnTouchListener((v,e)->{
            if(!touchDragging)return false;
            int action=e.getActionMasked();
            if(action==android.view.MotionEvent.ACTION_MOVE){
                float x=e.getRawX(),y=e.getRawY();
                if(Float.isNaN(touchX)){touchX=x;touchY=y;return true;}
                float dx=x-touchX,dy=y-touchY;touchX=x;touchY=y;
                if(dx!=0f||dy!=0f){
                    normX=ServerSwitcherGeometry.progress(normX+dx/Math.max(1,getWidth()));
                    normY=ServerSwitcherGeometry.progress(normY+dy/Math.max(1,getHeight()));
                    relayout(false);
                }
                return true;
            }
            if(action==android.view.MotionEvent.ACTION_UP){touchDragging=false;saveMove();return true;}
            if(action==android.view.MotionEvent.ACTION_CANCEL){touchDragging=false;cancelMove(true);return true;}
            return true;
        });
        content.addView(header,new LinearLayout.LayoutParams(-1,dp(tv?48:44)));
        menu=new ScrollView(context);menu.setVerticalScrollBarEnabled(false);menu.setFillViewport(false);
        rows=new LinearLayout(context);rows.setOrientation(LinearLayout.VERTICAL);rows.setPadding(dp(6),dp(4),dp(6),dp(4));
        menu.setOnScrollChangeListener((v,x,y,ox,oy)->material.invalidate());
        menu.addView(rows,new ScrollView.LayoutParams(-1,-2));menu.setVisibility(GONE);content.addView(menu,new LinearLayout.LayoutParams(-1,0,1));
        material.addView(content,new FrameLayout.LayoutParams(-1,-1));
        actions=new LinearLayout(context);actions.setOrientation(LinearLayout.HORIZONTAL);actions.setVisibility(GONE);
        actions.setPadding(dp(8),dp(4),dp(8),dp(4));
        actions.addView(actionButton("移动位置"),new LinearLayout.LayoutParams(0,dp(48),.85f));
        LinearLayout.LayoutParams resetLp=new LinearLayout.LayoutParams(0,dp(48),1.15f);resetLp.leftMargin=dp(4);
        actions.addView(actionButton("恢复默认位置"),resetLp);
        FrameLayout.LayoutParams actionLp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        actionLp.topMargin=dp(tv?50:46);actionLp.leftMargin=dp(8);actionLp.rightMargin=dp(8);
        material.addView(actions,actionLp);
        addView(material,new FrameLayout.LayoutParams(dp(tv?200:150),dp(44)));
        if(tv){header.setFocusable(true);TvUi.decorate(header);}
        setOnClickListener(v->collapse(true));setClickable(false);
        refresh();styleActions();
    }
    private int dp(float value){return Ui.dp(getContext(),value);}
    void setInsets(int top,int bottom){setInsets(0,top,0,bottom);}
    void setInsets(int left,int top,int right,int bottom){
        int ownLeft=0,ownTop=0,ownWidth=getWidth(),ownHeight=getHeight(),rootWidth=0,rootHeight=0;
        if(anchor!=null&&anchor.isAttachedToWindow()){
            int[] own=new int[2];getLocationInWindow(own);ownLeft=own[0];ownTop=own[1];
            View root=getRootView();if(root!=null){rootWidth=root.getWidth();rootHeight=root.getHeight();}
        }
        int rightOutside=rootWidth>0?Math.max(0,rootWidth-ownLeft-ownWidth):0;
        int bottomOutside=rootHeight>0?Math.max(0,rootHeight-ownTop-ownHeight):0;
        safeLeft=Math.max(0,left-ownLeft);safeTop=Math.max(0,top-ownTop);
        safeRight=Math.max(0,right-rightOutside);safeBottom=Math.max(0,bottom-bottomOutside);relayout(false);
    }
    /**
     * Hang the panel under this view. Television uses it for the rail's server entry, so the
     * list opens right below the button that was pressed. Phone leaves it unset and keeps the
     * corner-anchored geometry it has always had.
     */
    void anchorTo(View view){anchor=view;relayout(false);}
    /** Return from a line page to the same server, even when it is not the active account. */
    void openForServer(String id){
        if(moving)cancelMove(false);
        if(operating)closeOperations(false);
        returnServerId=id;
        if(!expanded)expand();else{refresh();focusSelectedRow();}
    }
    /** D-pad: prefer the returning row, then the active server, then the first real row. */
    void focusSelectedRow(){
        String wanted=returnServerId;returnServerId=null;
        if(wanted!=null&&focusServerRow(wanted))return;
        if(focusServerRow(selected))return;
        for(int i=0;i<rows.getChildCount();i++)if(rows.getChildAt(i).isFocusable()){
            revealRow(rows.getChildAt(i));return;
        }
        header.requestFocus();
    }
    private boolean focusServerRow(String id){
        for(int i=0;i<servers.size()&&i<rows.getChildCount();i++)if(servers.get(i).id.equals(id)){
            revealRow(rows.getChildAt(i));return true;
        }
        return false;
    }
    private void revealRow(View row){
        row.requestFocus();
        row.post(()->{if(expanded&&row.isFocused()){
            android.graphics.Rect rect=new android.graphics.Rect();row.getDrawingRect(rect);row.requestRectangleOnScreen(rect,false);
        }});
    }
    boolean isExpanded(){return expanded;}
    void toggle(){
        if(moving)return;
        if(operating)closeOperations(false);
        if(expanded)collapse(true);else expand();
    }
    void refresh(){
        // Vault servers stay out of the quick switcher too.
        servers=new ArrayList<>();
        for (Server s : host.servers()) if (!Vault.hidden(s)) servers.add(s);
        selected=host.activeServerId();
        Server current=null;for(Server s:servers)if(s.id.equals(selected)){current=s;break;}
        if(current==null&&!servers.isEmpty())current=servers.get(0);
        activeLabel=current==null?"选择服务器":ServerLabels.displayName(current);
        if(!moving)title.setText(activeLabel);headerIcon.bindServer(current==null?null:current.id);updateHeaderDescription();
        StringBuilder key=new StringBuilder().append(selected).append('\u0001');
        for(Server s:servers)key.append(s.id).append('\u0001').append(ServerLabels.displayName(s)).append('\u0001');
        String next=key.toString();
        if(!next.equals(rowKey)){rowKey=next;buildRows();}
        updateAppearance();if(animation==null)relayout(false);
    }
    void refreshIcons(){
        headerIcon.refresh();
        for(int i=0;i<rows.getChildCount();i++){
            View row=rows.getChildAt(i);
            if(row instanceof LinearLayout)((ServerIconView)((LinearLayout)row).getChildAt(0)).refresh();
        }
    }
    private void updateHeaderDescription(){
        if(moving){header.setContentDescription("服务器快速切换：方向键移动位置，确认保存，返回取消");return;}
        if(operating){header.setContentDescription(activeLabel+"，服务器操作菜单");return;}
        header.setContentDescription(activeLabel+(expanded?"，收起服务器快速切换":"，展开服务器快速切换"));
    }
    void applyTheme(){
        material.applyTheme(Theme.get());appliedTheme=Theme.get();updateAppearance();
    }
    private void updateAppearance(){
        // Preserve the phone's failure material; TV keeps the error on text/icons for contrast.
        boolean tv = TvUi.isTv(getContext());
        if(appliedTheme!=Theme.get()){material.applyTheme(Theme.get());appliedTheme=Theme.get();}
        if(animation==null)material.setSurfaceRadius(expanded?22:Math.min(Theme.get().style.navRadius,22));
        title.setTextColor(host.failed(selected)?Ui.errorText(getContext()):(tv?Theme.get().text:Ui.TEXT));title.setTypeface(UiStyle.typeface(getContext(),false));
        arrow.setImageDrawable(new Chevron(Theme.get().textDim));if(animation==null)arrow.setRotation(expanded?180:0);
        failureRows.clear();
        if(!tv && host.failed(selected))failureRows.add(header);
        for(int i=0;i<rows.getChildCount();i++) {
            View child=rows.getChildAt(i);if(!(child instanceof LinearLayout))continue;
            LinearLayout row=(LinearLayout)child;TextView name=(TextView)row.getChildAt(1);
            String id=i<servers.size()?servers.get(i).id:"";
            Object rowTag=row.getTag();
            boolean on=rowTag instanceof ServerRowTag&&((ServerRowTag)rowTag).selected,failed=host.failed(id);
            if(tv)row.setBackground(Ui.round(on?Ui.alpha(Theme.get().accent,.16f):android.graphics.Color.TRANSPARENT,dp(12)));
            int selectedText = tv ? Theme.get().accentText : Ui.ACCENT;
            int selectedMark = Theme.get().accent;
            name.setTextColor(failed?Ui.errorText(getContext()):on?selectedText:(tv?Theme.get().text:Ui.TEXT));
            name.setTypeface(UiStyle.typeface(getContext(),on));
            if(row.getChildCount()>2)((ImageView)row.getChildAt(2)).setImageDrawable(new DetailIcons(DetailIcons.CHECK,failed?Ui.errorText(getContext()):selectedMark));
            row.setContentDescription(name.getText()+(on?"，当前服务器":"")+(failed?(tv?"，连接检查异常":"，登录失败"):""));
            if(!tv && failed)failureRows.add(row);
        }
        material.setFailureRegions(failureRows);
        styleActions();
    }

    private void buildRows(){
        material.clearSelection();rows.removeAllViews();View selectedRow=null;
        boolean tv=TvUi.isTv(getContext());
        for(Server s:servers){
            final String id=s.id;
            LinearLayout row=new LinearLayout(getContext());row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(tv?12:12),0,dp(tv?12:12),0);
            boolean on=id.equals(selected);row.setTag(new ServerRowTag(id,on));
            if(tv)row.setBackground(Ui.round(on?Ui.alpha(Theme.get().accent,.16f):android.graphics.Color.TRANSPARENT,dp(10)));
            ServerIconView icon=new ServerIconView(getContext());icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);icon.bindServer(id);
            LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(tv?30:30),dp(tv?30:30));iconLp.rightMargin=dp(tv?10:10);row.addView(icon,iconLp);
            TextView name=new TextView(getContext());name.setText(ServerLabels.displayName(s));name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);name.setTextSize(tv?16:13);name.setIncludeFontPadding(false);
            name.setTextColor(on?(tv?Theme.get().accentText:Ui.ACCENT):Ui.TEXT);name.setTypeface(UiStyle.typeface(getContext(),on));row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            if(on){ImageView check=new ImageView(getContext());check.setImageDrawable(new DetailIcons(DetailIcons.CHECK,Theme.get().accent));row.addView(check,new LinearLayout.LayoutParams(dp(tv?22:18),dp(tv?22:18)));selectedRow=row;}
            row.setContentDescription(ServerLabels.displayName(s)+(on?"，当前服务器":"")+(host.failed(id)?"，登录失败":"")
                    +(tv?"，按菜单键管理线路":""));row.setFocusable(true);
            row.setOnClickListener(v->{collapse(false);returnServerId=id;if(!id.equals(selected))host.selectServer(id);refresh();});
            if(tv){
                row.setOnKeyListener(new View.OnKeyListener(){
                    @Override public boolean onKey(View v,int keyCode,android.view.KeyEvent e){
                        boolean menuKey=keyCode==android.view.KeyEvent.KEYCODE_MENU
                                ||keyCode==android.view.KeyEvent.KEYCODE_SETTINGS;
                        if(menuKey){
                            if(e.getAction()==android.view.KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){
                                collapseForNavigation();host.openServerLines(id);
                            }
                            return true;
                        }
                        if(keyCode!=android.view.KeyEvent.KEYCODE_DPAD_CENTER&&keyCode!=android.view.KeyEvent.KEYCODE_ENTER)return false;
                        float s=e.getAction()==android.view.KeyEvent.ACTION_DOWN?0.97f:1f;
                        v.animate().scaleX(s).scaleY(s).setDuration(90).start();
                        return false;
                    }
                });
            }
            LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-1,TvConfigUi.rowHeight(getContext(),48,50));
            rows.addView(row,rowLp);
        }
        if(servers.isEmpty()){
            TextView empty=new TextView(getContext());empty.setText("还没有添加服务器");empty.setTextSize(12);empty.setTextColor(Ui.TEXT_DIM);empty.setPadding(dp(12),dp(14),dp(12),dp(14));rows.addView(empty);
        }
        if(TvUi.isTv(getContext())){
            // Trap the D-pad inside the panel. Without this a DOWN on the last row searches
            // the whole window and lands on a rail entry behind the panel, so a press meant
            // for a server switches the page instead. UP from the first row reaches the
            // header, whose MENU key owns the move/default operations.
            if(header.getId()==View.NO_ID)header.setId(View.generateViewId());
            int n=rows.getChildCount();View prev=null,first=null;
            for(int i=0;i<n;i++){
                View r=rows.getChildAt(i);
                if(!r.isFocusable())continue;
                if(r.getId()==View.NO_ID)r.setId(View.generateViewId());
                r.setNextFocusLeftId(r.getId());r.setNextFocusRightId(r.getId());
                if(prev==null){first=r;r.setNextFocusUpId(header.getId());}
                else{r.setNextFocusUpId(prev.getId());prev.setNextFocusDownId(r.getId());}
                prev=r;
            }
            if(prev!=null){prev.setNextFocusDownId(prev.getId());header.setNextFocusDownId(first.getId());}
            else header.setNextFocusDownId(header.getId());
            header.setNextFocusUpId(header.getId());header.setNextFocusLeftId(header.getId());
            header.setNextFocusRightId(header.getId());
        }
        if(TvUi.isTv(getContext()))TvUi.decorate(rows);
        if(selectedRow!=null){final View on=selectedRow;material.post(()->{if(isAttachedToWindow()&&expanded&&on.getParent()==rows)material.select(on,false);});}
    }
    private void expand(){
        if(moving)cancelMove(false);
        if(operating)closeOperations(false);
        refresh();expanded=true;setClickable(true);menu.setVisibility(VISIBLE);menu.setAlpha(0f);
        material.setVisibility(VISIBLE);
        updateHeaderDescription();host.expansionChanged(true);animateTo(true);
        // Ten-foot input has no pointer: after the panel opens the D-pad has to be inside it,
        // otherwise the viewer presses DOWN and focus walks off into the page behind.
        if(TvUi.isTv(getContext()))post(new Runnable(){@Override public void run(){if(expanded)focusSelectedRow();}});
    }
    private void collapseForNavigation(){
        if(moving)cancelMove(false);
        if(operating)closeOperations(false);
        if(!expanded)return;
        expanded=false;setClickable(false);updateHeaderDescription();host.expansionChanged(false);
        material.clearSelection();
        if(animation!=null){animation.cancel();animation=null;}
        menu.setVisibility(GONE);relayout(false);
    }
    void collapse(boolean animate){
        if(moving)cancelMove(false);
        if(operating)closeOperations(false);
        if(!expanded)return;expanded=false;setClickable(false);updateHeaderDescription();host.expansionChanged(false);
        material.clearSelection();
        if(animate)animateTo(false);else{if(animation!=null){animation.cancel();animation=null;}menu.setVisibility(GONE);relayout(false);}
        final View back=anchor;
        if(TvUi.isTv(getContext())&&back!=null)post(()->{if(!expanded&&back.isAttachedToWindow())back.requestFocus();});
    }
    private void relayout(boolean ignored){
        if(getWidth()<=0||getHeight()<=0)return;
        // On the rail the button itself is the control, so a collapsed panel would just be a
        // second capsule parked on top of the rail entries. Keep it hidden until it opens.
        if(TvUi.isTv(getContext()))material.setVisibility(expanded?VISIBLE:INVISIBLE);
        ServerSwitcherGeometry.Box b=bounds(expanded);
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)material.getLayoutParams();lp.leftMargin=b.left;lp.topMargin=b.top;lp.width=b.width;lp.height=b.height;material.setLayoutParams(lp);
        menu.setVisibility(expanded?(operating?INVISIBLE:VISIBLE):GONE);menu.setAlpha(1f);arrow.setRotation(expanded?180:0);
        material.setSurfaceRadius(expanded?22:Math.min(Theme.get().style.navRadius,22));material.refresh();
    }
    private ServerSwitcherGeometry.Box bounds(boolean opened){
        ServerSwitcherGeometry.Box base=anchorBounds(opened);
        if(!opened||!custom||!TvUi.isTv(getContext()))return base;
        ServerSwitcherGeometry.Box placed=ServerSwitcherGeometry.at(getWidth(),getHeight(),safeLeft,safeTop,safeRight,safeBottom,
                base.width,base.height,normX,normY,density());
        // A window resize can clamp the visible panel; keep the remembered spot in sync so
        // the first D-pad press after the resize moves from the edge the viewer can see.
        ServerSwitcherGeometry.Spot clamped=ServerSwitcherGeometry.spot(placed,getWidth(),getHeight(),
                safeLeft,safeTop,safeRight,safeBottom,density());
        normX=clamped.x;normY=clamped.y;
        return placed;
    }
    private ServerSwitcherGeometry.Box anchorBounds(boolean opened){
        int nameWidth=Math.round(title.getPaint().measureText(title.getText().toString()))+dp(36);
        int density=density();
        boolean tv=TvUi.isTv(getContext());
        int expandedWidth=tv?232:286,headerHeight=tv?48:44,rowHeight=tv?50:48;
        if(anchor!=null&&anchor.getWidth()>0&&anchor.getHeight()>0&&getWidth()>0&&getHeight()>0){
            int[] at=new int[2];anchor.getLocationInWindow(at);
            int[] own=new int[2];getLocationInWindow(own);
            return ServerSwitcherGeometry.boundsBelow(at[0]-own[0],at[1]-own[1],
                    anchor.getWidth(),anchor.getHeight(),getWidth(),getHeight(),safeLeft,safeTop,safeRight,safeBottom,
                    nameWidth,servers.size(),opened,density,expandedWidth,headerHeight,rowHeight);
        }
        return ServerSwitcherGeometry.bounds(getWidth(),getHeight(),safeTop,safeBottom,nameWidth,servers.size(),opened,density,
                expandedWidth,headerHeight,rowHeight);
    }
    private int density(){return Math.round(getResources().getDisplayMetrics().density*100);}
    private void animateTo(boolean opened){
        if(animation!=null){animation.cancel();animation=null;}
        if(getWidth()<=0||getHeight()<=0||!Theme.get().style.animations){relayout(false);return;}
        final ServerSwitcherGeometry.Box target=bounds(opened);
        final FrameLayout.LayoutParams start=(FrameLayout.LayoutParams)material.getLayoutParams();
        final int w=start.width,h=start.height;final float alpha=menu.getAlpha(),rotation=arrow.getRotation();
        final ValueAnimator a=ValueAnimator.ofFloat(0,1);animation=a;menu.setVisibility(VISIBLE);
        a.setDuration(Math.round(260/Math.max(.5f,Math.min(2f,Theme.get().style.animationSpeed))));
        a.setInterpolator(new android.view.animation.PathInterpolator(.20f,.80f,.20f,1f));
        a.addUpdateListener(value->{float f=(Float)value.getAnimatedValue();FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)material.getLayoutParams();
            lp.width=ServerSwitcherGeometry.mix(w,target.width,f);lp.height=ServerSwitcherGeometry.mix(h,target.height,f);lp.leftMargin=target.left;lp.topMargin=target.top;material.setLayoutParams(lp);
            menu.setAlpha(alpha+((opened?1f:0f)-alpha)*f);arrow.setRotation(rotation+((opened?180f:0f)-rotation)*f);material.refresh();
        });
        a.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator animator){if(animation!=a)return;animation=null;relayout(false);
            if(expanded){for(int i=0;i<rows.getChildCount();i++){
                Object tag=rows.getChildAt(i).getTag();
                if(tag instanceof ServerRowTag&&((ServerRowTag)tag).selected){material.select(rows.getChildAt(i),true);break;}
            }}
        }});a.start();
    }
    /**
     * DPAD_LEFT closes the panel instead of walking focus back into the page: on a television
     * the list is a popup hanging off the rail, so left means "put this away", exactly like
     * the back key. While the panel is being moved or its operations are open, every key that
     * can change focus or switch a server is consumed so the page behind cannot react.
     */
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e){
        int action=e.getAction(),key=e.getKeyCode();
        // A modal action may change modes on DOWN. Its UP still belongs to that action;
        // letting it reach the header would toggle/collapse the panel after Save or Cancel.
        if(action==android.view.KeyEvent.ACTION_UP&&key==consumedModalKey){consumedModalKey=-1;return true;}
        if(action==android.view.KeyEvent.ACTION_DOWN&&(moving||operating)
                &&(isConfirmOrBack(key)||isArrowKey(key))){
            consumedModalKey=key;
            if(isConfirmOrBack(key)&&e.getRepeatCount()>0)return true;
        }
        if(moving){
            if(action==android.view.KeyEvent.ACTION_DOWN){
                switch(key){
                    case android.view.KeyEvent.KEYCODE_DPAD_LEFT:nudge(-MOVE_X,0);return true;
                    case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:nudge(MOVE_X,0);return true;
                    case android.view.KeyEvent.KEYCODE_DPAD_UP:nudge(0,-MOVE_Y);return true;
                    case android.view.KeyEvent.KEYCODE_DPAD_DOWN:nudge(0,MOVE_Y);return true;
                    case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
                    case android.view.KeyEvent.KEYCODE_ENTER:saveMove();return true;
                    case android.view.KeyEvent.KEYCODE_BACK:cancelMove(true);return true;
                    case android.view.KeyEvent.KEYCODE_MENU:
                    case android.view.KeyEvent.KEYCODE_SETTINGS:return true;
                }
            }else if(isConfirmOrBack(key)||isArrowKey(key))return true;
        }
        if(operating){
            if(action==android.view.KeyEvent.ACTION_DOWN){
                switch(key){
                    case android.view.KeyEvent.KEYCODE_DPAD_UP:
                    case android.view.KeyEvent.KEYCODE_DPAD_LEFT:selectAction(actionIndex-1);return true;
                    case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                    case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:selectAction(actionIndex+1);return true;
                    case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
                    case android.view.KeyEvent.KEYCODE_ENTER:executeAction(actionIndex);return true;
                    case android.view.KeyEvent.KEYCODE_BACK:
                    case android.view.KeyEvent.KEYCODE_MENU:
                    case android.view.KeyEvent.KEYCODE_SETTINGS:closeOperations(true);return true;
                }
            }else if(isConfirmOrBack(key)||isArrowKey(key))return true;
        }
        if(expanded&&action==android.view.KeyEvent.ACTION_DOWN
                &&key==android.view.KeyEvent.KEYCODE_DPAD_LEFT){
            collapse(true);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
    private static boolean isConfirmOrBack(int key){
        return key==android.view.KeyEvent.KEYCODE_DPAD_CENTER
                ||key==android.view.KeyEvent.KEYCODE_ENTER
                ||key==android.view.KeyEvent.KEYCODE_BACK
                ||key==android.view.KeyEvent.KEYCODE_MENU
                ||key==android.view.KeyEvent.KEYCODE_SETTINGS;
    }
    private static boolean isArrowKey(int key){
        return key==android.view.KeyEvent.KEYCODE_DPAD_UP
                ||key==android.view.KeyEvent.KEYCODE_DPAD_DOWN
                ||key==android.view.KeyEvent.KEYCODE_DPAD_LEFT
                ||key==android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
    }
    private void nudge(float dx,float dy){
        normX=ServerSwitcherGeometry.progress(normX+dx);
        normY=ServerSwitcherGeometry.progress(normY+dy);
        relayout(false);
    }
    private void openOperations(){
        if(!TvUi.isTv(getContext())||!expanded||moving)return;
        operating=true;actionIndex=0;
        menu.setVisibility(INVISIBLE);actions.setVisibility(VISIBLE);
        styleActions();actions.post(this::styleActions);updateHeaderDescription();
        final View first=actions.getChildAt(0);
        if(first!=null){
            first.requestFocus();
            first.post(()->{if(operating&&!first.isFocused())first.requestFocus();});
        }
    }
    private void closeOperations(boolean focusHeader){
        if(!operating)return;
        operating=false;actions.setVisibility(GONE);
        menu.setVisibility(expanded?VISIBLE:GONE);
        updateHeaderDescription();
        if(focusHeader&&TvUi.isTv(getContext()))header.requestFocus();
    }
    private void selectAction(int index){
        if(!operating||actions.getChildCount()==0)return;
        actionIndex=Math.max(0,Math.min(actions.getChildCount()-1,index));
        actions.getChildAt(actionIndex).requestFocus();styleActions();
    }
    private void executeAction(int index){
        if(!operating)return;
        closeOperations(false);
        if(index==1)resetPosition();else startMove();
    }
    private void startMove(){
        if(!TvUi.isTv(getContext())||!expanded)return;
        if(operating)closeOperations(false);
        actions.setVisibility(GONE);menu.setVisibility(VISIBLE);
        moveStartCustom=custom;
        if(!custom){
            ServerSwitcherGeometry.Box box=anchorBounds(true);
            ServerSwitcherGeometry.Spot spot=ServerSwitcherGeometry.spot(box,getWidth(),getHeight(),
                    safeLeft,safeTop,safeRight,safeBottom,density());
            normX=spot.x;normY=spot.y;
        }
        custom=true;moveStartX=normX;moveStartY=normY;moving=true;touchDragging=false;
        title.setText(MOVE_HINT);updateHeaderDescription();header.requestFocus();relayout(false);
    }
    private void saveMove(){
        if(!moving)return;
        moving=false;touchDragging=false;custom=true;
        title.setText(activeLabel);updateHeaderDescription();relayout(false);
        normX=ServerSwitcherGeometry.progress(normX);normY=ServerSwitcherGeometry.progress(normY);
        prefs.edit().putFloat(KEY_X,normX).putFloat(KEY_Y,normY).apply();
        header.requestFocus();
    }
    private void cancelMove(boolean focus){
        if(!moving)return;
        moving=false;touchDragging=false;custom=moveStartCustom;
        if(custom){normX=moveStartX;normY=moveStartY;}
        title.setText(activeLabel);updateHeaderDescription();relayout(false);
        if(focus&&TvUi.isTv(getContext()))header.requestFocus();
    }
    private void resetPosition(){
        custom=false;normX=.5f;normY=0f;
        prefs.edit().remove(KEY_X).remove(KEY_Y).apply();
        title.setText(activeLabel);updateHeaderDescription();relayout(false);
        if(TvUi.isTv(getContext()))header.requestFocus();
    }
    private TextView actionButton(String text){
        TextView view=new TextView(getContext());
        view.setText(text);view.setTextSize(14);view.setSingleLine(true);view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(Gravity.CENTER);view.setIncludeFontPadding(false);
        view.setFocusable(true);view.setClickable(true);view.setContentDescription(text);
        if(android.os.Build.VERSION.SDK_INT>=26)view.setDefaultFocusHighlightEnabled(false);
        view.setOnClickListener(v->executeAction(actions.indexOfChild(v)));
        view.setOnFocusChangeListener((v,focused)->TvUi.paintCapsule(v,null,(TextView)v,focused,false));
        return view;
    }
    private void styleActions(){
        if(actions==null)return;
        actions.setBackground(Ui.round(Ui.alpha(Theme.get().card,.96f),dp(16)));
        for(int i=0;i<actions.getChildCount();i++){
            View view=actions.getChildAt(i);
            if(view instanceof TextView)TvUi.paintCapsule(view,null,(TextView)view,view.isFocused(),false);
        }
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);if(animation!=null){animation.cancel();animation=null;}relayout(false);}
    @Override protected void onDetachedFromWindow(){
        if(animation!=null){animation.cancel();animation=null;}
        moving=false;touchDragging=false;operating=false;actions.setVisibility(GONE);
        expanded=false;setClickable(false);super.onDetachedFromWindow();
    }
    void dispose(){collapse(false);material.setBackdrop(null);}
    private static final class Chevron extends Drawable {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Chevron(int color){paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);}
        @Override public void draw(Canvas c){int save=c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/16f,getBounds().height()/16f);c.drawLine(3,6,8,11,paint);c.drawLine(8,11,13,6,paint);c.restoreToCount(save);}
        @Override public void setAlpha(int a){paint.setAlpha(a);}@Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
