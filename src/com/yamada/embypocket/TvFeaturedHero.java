package com.yamada.embypocket;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

/** Static, server-art featured title for the TV home page. */
final class TvFeaturedHero extends FrameLayout {
    private final LinearLayout copy;
    private final TextView eyebrow;
    private final TextView title;
    private final TextView metadata;
    private final TextView overview;
    private final TextView details;
    private final View leftShade;
    private final View bottomShade;
    private ImageView background;
    private Runnable onOpen;
    private String selectedId="", selectedTitle="";
    private int viewportWidth,viewportHeight;
    private int bottomClearance;
    private int measuredStyleWidth=-1,measuredStyleHeight=-1;

    TvFeaturedHero(Context context){
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
        UiStyle.protect(this);

        background=new ImageView(context);
        background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        background.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(background,new FrameLayout.LayoutParams(-1,-1));

        leftShade=new View(context);
        leftShade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(leftShade,new FrameLayout.LayoutParams(-1,-1));

        bottomShade=new View(context);
        bottomShade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams bottomLp=new FrameLayout.LayoutParams(-1,Ui.dp(context,220),Gravity.BOTTOM);
        addView(bottomShade,bottomLp);

        copy=new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.BOTTOM|Gravity.START);
        FrameLayout.LayoutParams copyLp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM|Gravity.START);
        copyLp.leftMargin=Ui.dp(context,32);copyLp.rightMargin=Ui.dp(context,32);copyLp.bottomMargin=Ui.dp(context,26);
        addView(copy,copyLp);
        UiStyle.protect(copy);

        eyebrow=new TextView(context);
        eyebrow.setTextColor(0xFFE9EDF5);eyebrow.setTextSize(14);eyebrow.setIncludeFontPadding(false);
        eyebrow.setSingleLine(true);eyebrow.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(eyebrow,new LinearLayout.LayoutParams(-1,-2));

        title=new TextView(context);
        title.setTextColor(Color.WHITE);title.setTextSize(34);title.setTypeface(null,android.graphics.Typeface.BOLD);
        title.setIncludeFontPadding(false);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        title.setShadowLayer(Ui.dp(context,4),0,Ui.dp(context,2),0xA8000000);
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(-1,-2);titleLp.topMargin=Ui.dp(context,5);
        copy.addView(title,titleLp);

        metadata=new TextView(context);
        metadata.setTextColor(0xFFE3E7EE);metadata.setTextSize(16);metadata.setIncludeFontPadding(false);
        metadata.setMaxLines(1);metadata.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaLp=new LinearLayout.LayoutParams(-1,-2);metaLp.topMargin=Ui.dp(context,8);
        copy.addView(metadata,metaLp);

        overview=new TextView(context);
        overview.setTextColor(0xFFF3F5FA);overview.setTextSize(15);overview.setIncludeFontPadding(false);
        overview.setMaxLines(1);overview.setEllipsize(TextUtils.TruncateAt.END);
        overview.setShadowLayer(Ui.dp(context,2),0,Ui.dp(context,1),0xA8000000);
        LinearLayout.LayoutParams overviewLp=new LinearLayout.LayoutParams(-1,-2);overviewLp.topMargin=Ui.dp(context,9);
        copy.addView(overview,overviewLp);

        details=new TextView(context);
        details.setText("查看详情");details.setTextSize(16);details.setTypeface(null,android.graphics.Typeface.BOLD);
        details.setGravity(Gravity.CENTER);details.setIncludeFontPadding(false);
        details.setPadding(Ui.dp(context,16),0,Ui.dp(context,18),0);
        LucideNavGlyph play=new LucideNavGlyph(LucideNavGlyph.WATCH,1.8f);
        play.setBounds(0,0,Ui.dp(context,19),Ui.dp(context,19));
        details.setCompoundDrawables(play,null,null,null);
        details.setCompoundDrawablePadding(Ui.dp(context,8));
        details.setMinHeight(Ui.dp(context,48));details.setFocusable(true);details.setClickable(true);
        details.setOnClickListener(v->{if(onOpen!=null)onOpen.run();});
        details.setContentDescription("查看详情：未选择影片");
        LinearLayout.LayoutParams detailsLp=new LinearLayout.LayoutParams(-2,-2);detailsLp.topMargin=Ui.dp(context,14);
        copy.addView(details,detailsLp);
        UiStyle.protect(eyebrow);UiStyle.protect(title);UiStyle.protect(metadata);UiStyle.protect(overview);UiStyle.protect(details);
        applyStyle();
    }

    /** Bind a real Emby item and its server-owned artwork; each bind isolates stale image replies. */
    void bind(Server server,JSONObject item,Runnable onOpen){
        this.onOpen=onOpen;measuredStyleWidth=-1;
        selectedId=item==null?"":item.optString("Id","");
        selectedTitle=item==null?"":ResumeData.title(item);
        if(selectedTitle.trim().isEmpty()&&item!=null)selectedTitle=item.optString("Name","");
        if(selectedTitle.trim().isEmpty())selectedTitle="继续观看";
        eyebrow.setText("CONTINUE WATCHING  /  接着上次的故事");
        title.setText(selectedTitle);
        metadata.setText(metadata(item));
        String summary=item==null?"":item.optString("Overview","").trim().replaceAll("\\s+"," ");
        overview.setText(summary);overview.setVisibility(summary.isEmpty()?GONE:VISIBLE);
        details.setContentDescription("查看详情："+selectedTitle);
        details.setEnabled(server!=null&&item!=null&&!selectedId.isEmpty()&&onOpen!=null);

        // ImgLoader checks its request tag before applying a reply. A fresh ImageView also means
        // an older in-flight request can only paint a detached view after a selection changes.
        ImageView old=background;
        background=new ImageView(getContext());
        background.setScaleType(ImageView.ScaleType.CENTER_CROP);
        background.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int indexOfOld=indexOfChild(old);
        removeView(old);
        addView(background,Math.max(0,indexOfOld),new FrameLayout.LayoutParams(-1,-1));
        String url=artworkUrl(server,item);
        if(!url.isEmpty()&&server!=null){
            int width=viewportWidth>0?viewportWidth:getResources().getDisplayMetrics().widthPixels;
            int maxWidth=Math.max(640,Math.min(1600,width));
            Map<String,String> headers=EmbyApi.headers(server,false);
            ImgLoader.load(url,headers,maxWidth,background);
        }
        applyStyle();
        requestLayout();
    }

    /** Parent may pass its measured page viewport before/after this card is attached. */
    void setViewport(int width,int height){
        int w=Math.max(0,width),h=Math.max(0,height);
        if(viewportWidth==w&&viewportHeight==h)return;
        viewportWidth=w;viewportHeight=h;measuredStyleWidth=-1;
        requestLayout();
    }

    /** The selected card rail overlaps the artwork; keep only copy above that real rail. */
    void setBottomClearance(int pixels){
        int next=Math.max(0,pixels);
        if(next==bottomClearance)return;
        bottomClearance=next;measuredStyleWidth=-1;requestLayout();
    }

    View detailEntry(){return details;}
    String selectedId(){return selectedId;}
    String currentTitle(){return selectedTitle;}

    void applyStyle(){
        Context c=getContext();Theme theme=Theme.get();
        leftShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xD9101218,0xA6101218,0x55101218,0x00101218}));
        int page=Ui.pageSurface();
        bottomShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{page,Ui.alpha(page,.76f),Ui.alpha(page,.30f),0x00000000}));
        details.setBackground(Ui.roundStroke(0xC022263B,Ui.dp(c,99),Math.max(1,Ui.dp(c,1)),
                Ui.alpha(theme.accent,.65f)));
        details.setTextColor(0xFFF5F6FA);
        eyebrow.setTextColor(Color.WHITE);title.setTextColor(Color.WHITE);
        metadata.setTextColor(0xFFE3E7EE);overview.setTextColor(0xFFF5F6FA);
        title.setTypeface(UiStyle.typeface(c,true));
        eyebrow.setTypeface(UiStyle.typeface(c,false));metadata.setTypeface(UiStyle.typeface(c,false));
        overview.setTypeface(UiStyle.typeface(c,false));details.setTypeface(UiStyle.typeface(c,true));
        if(!details.isEnabled())details.setAlpha(.62f);else details.setAlpha(1f);
    }

    @Override protected void onMeasure(int widthMeasureSpec,int heightMeasureSpec){
        int widthMode=MeasureSpec.getMode(widthMeasureSpec),widthSize=MeasureSpec.getSize(widthMeasureSpec);
        int width=widthMode==MeasureSpec.UNSPECIFIED
                ?(viewportWidth>0?viewportWidth:getResources().getDisplayMetrics().widthPixels):widthSize;
        width=Math.max(1,width);
        int available=MeasureSpec.getSize(heightMeasureSpec),hMode=MeasureSpec.getMode(heightMeasureSpec);
        int desired=Math.round((viewportHeight>0?viewportHeight:width*.5625f)*.52f);
        desired=Math.max(Ui.dp(getContext(),160),Math.min(desired,Ui.dp(getContext(),560)));
        int height=hMode==MeasureSpec.EXACTLY?available:hMode==MeasureSpec.AT_MOST?Math.min(desired,available):desired;
        height=Math.max(1,height);
        // TextView setters request another layout even when their value is unchanged.
        // Derive responsive copy once per size/model, then let subsequent passes settle.
        if(measuredStyleWidth==width&&measuredStyleHeight==height){
            super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
            return;
        }
        measuredStyleWidth=width;measuredStyleHeight=height;
        Context c=getContext();
        boolean compact=height-bottomClearance<Ui.dp(c,260);
        int side=Ui.dp(c,28),bottom=bottomClearance+Ui.dp(c,compact?8:18);
        FrameLayout.LayoutParams copyLp=(FrameLayout.LayoutParams)copy.getLayoutParams();
        copyLp.leftMargin=side;copyLp.rightMargin=side;copyLp.bottomMargin=bottom;
        copyLp.width=Math.max(1,Math.min(width-side*2,Math.round(width*(compact?.70f:.49f))));
        // The background spans the whole stage; copy is measured above the overlapping rail.
        // Keep short windows clear of the floating navigation without shrinking primary text.
        title.setTextSize(compact?28:34);title.setMaxLines(compact?1:2);
        eyebrow.setTextSize(compact?12:14);
        eyebrow.setVisibility(compact?GONE:VISIBLE);
        metadata.setVisibility(metadata.length()==0?GONE:VISIBLE);
        overview.setVisibility(!compact&&overview.length()>0?VISIBLE:GONE);
        details.setMinHeight(Ui.dp(c,44));
        LinearLayout.LayoutParams actionLp=(LinearLayout.LayoutParams)details.getLayoutParams();
        actionLp.topMargin=Ui.dp(c,compact?8:12);
        int copyWidthSpec=MeasureSpec.makeMeasureSpec(copyLp.width,MeasureSpec.EXACTLY);
        copy.measure(copyWidthSpec,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        int safeTop=Math.min(Ui.dp(c,96),Math.max(0,height-Ui.dp(c,92)));
        int copyRoom=Math.max(1,height-safeTop-bottom);
        if(copy.getMeasuredHeight()>copyRoom&&overview.getVisibility()==VISIBLE){
            overview.setVisibility(GONE);copy.measure(copyWidthSpec,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        }
        if(copy.getMeasuredHeight()>copyRoom&&metadata.getVisibility()==VISIBLE){
            metadata.setVisibility(GONE);copy.measure(copyWidthSpec,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        }
        if(copy.getMeasuredHeight()>copyRoom){
            title.setMaxLines(1);eyebrow.setVisibility(GONE);
        }
        FrameLayout.LayoutParams seamLp=(FrameLayout.LayoutParams)bottomShade.getLayoutParams();
        seamLp.height=Math.min(height,Ui.dp(c,compact?100:180));
        super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
    }

    private static String metadata(JSONObject item){
        if(item==null)return "";
        StringBuilder text=new StringBuilder();
        int year=item.optInt("ProductionYear",0);
        if(year>0)text.append(year);
        double rating=item.optDouble("CommunityRating",0);
        if(rating>0&&rating<=10){if(text.length()>0)text.append("  ·  ");text.append(String.format(java.util.Locale.ROOT,"★ %.1f",rating));}
        long ticks=Math.max(0,item.optLong("RunTimeTicks",0));
        if(ticks>0){if(text.length()>0)text.append("  ·  ");text.append(Math.max(1,ticks/600_000_000L)).append(" 分钟");}
        if("Episode".equals(item.optString("Type",""))){
            if(text.length()>0)text.append("  ·  ");
            text.append("S").append(item.optInt("ParentIndexNumber",1)).append(" E").append(item.optInt("IndexNumber",0));
        }
        if(text.length()==0)text.append(ResumeData.subtitle(item));
        return text.toString();
    }

    /** Prefer actual wide Emby backdrop tags, then series/parent art, then the resume image resolver. */
    private static String artworkUrl(Server server,JSONObject item){
        if(server==null||item==null)return "";
        String id=item.optString("Id","");
        String tag=first(item.optJSONArray("BackdropImageTags"));
        if(!tag.isEmpty()&&!id.isEmpty())return EmbyApi.imageUrl(server,id,"Backdrop",tag,1600,0);
        String seriesId=item.optString("SeriesId",id);
        tag=first(item.optJSONArray("ParentBackdropImageTags"));
        if(tag.isEmpty())tag=first(item.optJSONArray("SeriesBackdropImageTags"));
        if(!tag.isEmpty()){
            String owner=item.optString("ParentBackdropItemId",seriesId);
            if(owner.isEmpty())owner=id;
            return EmbyApi.imageUrl(server,owner,"Backdrop",tag,1600,0);
        }
        tag=item.optString("SeriesThumbImageTag","");
        if(!tag.isEmpty())return EmbyApi.imageUrl(server,item.optString("ParentThumbItemId",seriesId),"Thumb",tag,1600,0);
        tag=item.optString("SeriesPrimaryImageTag","");
        if(!tag.isEmpty())return EmbyApi.imageUrl(server,seriesId,"Primary",tag,1600,0);
        tag=item.optString("ParentThumbImageTag","");
        if(!tag.isEmpty())return EmbyApi.imageUrl(server,item.optString("ParentThumbItemId",id),"Thumb",tag,1600,0);
        ResumeData.ImageRef fallback=ResumeData.image(item);
        return fallback==null||fallback.id.isEmpty()||fallback.tag.isEmpty()?"":
                EmbyApi.imageUrl(server,fallback.id,fallback.type,fallback.tag,1600,0);
    }
    private static String first(JSONArray values){
        if(values==null)return "";
        for(int i=0;i<values.length();i++){String value=values.optString(i,"");if(!value.isEmpty())return value;}
        return "";
    }
}
