package com.yamada.embypocket;

import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Stable, settings-local focus identities; labels may change when a preference changes. */
final class TvSettingsFocus {
    private static final String PREFIX="tv.settings.";
    private TvSettingsFocus() {}

    static void tag(View view,String key) { view.setTag(PREFIX+key); }

    static String semantic(View focused,View boundary) {
        View current=focused;
        while(current!=null && current!=boundary){
            Object tag=current.getTag();
            if(tag instanceof String && ((String)tag).startsWith(PREFIX))return (String)tag;
            current=current.getParent() instanceof View?(View)current.getParent():null;
        }
        return null;
    }

    static View find(View root,String tag) {
        if(tag==null)return null;
        if(tag.equals(root.getTag()) && root.isFocusable() && root.isEnabled() && root.getVisibility()==View.VISIBLE)return root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                View child=group.getChildAt(i);
                if(child.getVisibility()!=View.VISIBLE)continue;
                View match=find(child,tag);
                if(match!=null)return match;
            }
        }
        return null;
    }

    /** The theme capsule is painted inside one row, so the row itself must own D-pad focus. */
    private static boolean prepareThemeRow(LinearLayout row){
        if(row.getChildCount()!=2)return false;
        final View action=row.getChildAt(1);
        if(!action.isClickable())return false;
        row.setEnabled(action.isEnabled());
        row.setOnClickListener(v->{if(action.isEnabled())action.performClick();});
        if(action.hasFocus())action.clearFocus();
        action.setFocusable(false);action.setFocusableInTouchMode(false);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName("android.widget.Switch");info.setCheckable(true);
                info.setChecked(UiStyle.isLumenDay(host.getContext()));
            }
        });
        return true;
    }

    /** Expand one-action setting rows instead of leaving a tiny switch/button focus island. */
    private static boolean prepareOption(LinearLayout row){
        if(row.getChildCount()<2 || !(row.getChildAt(0) instanceof LinearLayout))return false;
        LinearLayout labels=(LinearLayout)row.getChildAt(0);
        View control=row.getChildAt(1);
        if(row.getChildCount()==2 && control instanceof TextView && !(control instanceof Switch)
                && !control.isClickable() && !control.hasOnClickListeners()){
            // Decoder / hwdec values get their own line, never the label's remaining pixels.
            row.removeView(control);
            LinearLayout.LayoutParams value=new LinearLayout.LayoutParams(-1,-2);value.topMargin=Ui.dp(row.getContext(),6);
            labels.addView(control,value);
        }else if(row.getChildCount()==2 && (control instanceof Switch
                || control instanceof TextView && control.isClickable())){
            final View action=control;
            row.setEnabled(action.isEnabled());
            row.setOnClickListener(v->{if(action.isEnabled())action.performClick();});
            action.setFocusable(false); // Keep the widget's own click/toggle callback for touch too.
            if(action instanceof Switch){
                final Switch toggle=(Switch)action;
                row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
                    @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                        super.onInitializeAccessibilityNodeInfo(host,info);
                        info.setClassName("android.widget.Switch");info.setCheckable(true);info.setChecked(toggle.isChecked());
                    }
                });
            }
            return true;
        }
        return false;
    }

    /** Tags otherwise untagged controls using a fixed setting title, not a changing value. */
    static void prepare(View root,String groupKey) {
        Object existing=root.getTag();
        boolean themeRow=root instanceof LinearLayout && (PREFIX+"root.theme").equals(existing);
        boolean rowOwnsFocus=themeRow && prepareThemeRow((LinearLayout)root)
                || root instanceof LinearLayout && existing instanceof String
                && ((String)existing).startsWith(PREFIX+"option.") && prepareOption((LinearLayout)root);
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            group.setClipChildren(false);group.setClipToPadding(false);
            group.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            for(int i=0;i<group.getChildCount();i++)prepare(group.getChildAt(i),groupKey);
            if(rowOwnsFocus){
                group.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                if(themeRow && group.getChildCount()>1){
                    group.getChildAt(1).setFocusable(false);
                    group.getChildAt(1).setFocusableInTouchMode(false);
                }
            }
        }
        if(root.isClickable() || root.hasOnClickListeners() || root instanceof android.widget.SeekBar){
            root.setFocusable(true);
            if(!(root.getTag() instanceof String) || !((String)root.getTag()).startsWith(PREFIX)){
                CharSequence description=root.getContentDescription();
                String key=description==null?"":description.toString();
                if(key.isEmpty())key=firstLabel(root);
                if(key.isEmpty() && root.getParent() instanceof View)key=firstLabel((View)root.getParent());
                if(!key.isEmpty())tag(root,groupKey+"."+key);
            }
            int minimum=Ui.dp(root.getContext(),64);
            root.setMinimumHeight(Math.max(root.getMinimumHeight(),minimum));
            root.setMinimumWidth(Math.max(root.getMinimumWidth(),minimum));
            ViewGroup.LayoutParams layout=root.getLayoutParams();
            if(layout!=null){
                if(layout.height>0 && layout.height<minimum)layout.height=minimum;
                if(layout.width>0 && layout.width<minimum)layout.width=minimum;
                root.setLayoutParams(layout);
            }
            if(android.os.Build.VERSION.SDK_INT>=26)root.setDefaultFocusHighlightEnabled(false);
            if(root.getOnFocusChangeListener()==null){
                final Drawable previous=root.getForeground();
                root.setOnFocusChangeListener((view,focused)->{
                    // Draw inside the view bounds and preserve a page's own foreground.
                    Drawable frame=new android.graphics.drawable.InsetDrawable(
                            Ui.roundStroke(Color.TRANSPARENT,Ui.dp(view.getContext(),14),
                                    Math.max(2,Ui.dp(view.getContext(),2)),Ui.ACCENT),Ui.dp(view.getContext(),2));
                    view.setForeground(focused?(previous==null?frame:
                            new android.graphics.drawable.LayerDrawable(new Drawable[]{previous,frame})):previous);
                    if(focused)reveal(view);
                });
            }
        }
    }

    /** Keep a single-column list in reading order, including options outside the viewport. */
    static void linkVerticalList(View root) {
        java.util.ArrayList<View> controls=root.getFocusables(View.FOCUS_FORWARD);
        View first=null, previous=null;
        for(View control:controls){
            if(!control.isEnabled() || control.getVisibility()!=View.VISIBLE)continue;
            if(control.getId()==View.NO_ID)control.setId(View.generateViewId());
            if(first==null)first=control;
            control.setNextFocusUpId(previous==null?control.getId():previous.getId());
            if(previous!=null)previous.setNextFocusDownId(control.getId());
            previous=control;
        }
        if(previous!=null)previous.setNextFocusDownId(previous.getId());
    }

    private static String firstLabel(View root) {
        if(root instanceof TextView){
            CharSequence value=((TextView)root).getText();
            return value==null?"":value.toString();
        }
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                String text=firstLabel(group.getChildAt(i));
                if(!text.isEmpty())return text;
            }
        }
        return "";
    }

    static void reveal(View focused) {
        if(focused==null)return;
        Rect rect=new Rect();focused.getDrawingRect(rect);
        rect.inset(-Ui.dp(focused.getContext(),6),-Ui.dp(focused.getContext(),8));
        focused.requestRectangleOnScreen(rect,false);
    }
}
