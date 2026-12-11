package com.yamada.embypocket;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Native shell: four-tab chrome around a FrameLayout page stack.
 *
 * This replaces the WebView host. Pages are plain Views added/removed by
 * {@link #show(String)}; there is no fragment manager and no androidx, so the
 * tab switch is a straight removeAllViews + addView. Only the home tab keeps
 * its state (the carousel would otherwise restart on every switch), the rest
 * rebuild on entry - they are cheap and always want fresh data.
 */
public class MainActivity extends TvActivity
        implements HomePage.Host, ServersPage.ViewGroupHost, WatchPage.Host, ThemeUiDispatcher.Target {

    static final String TAB_HOME    = "home";
    static final String TAB_FAV     = "fav";
    static final String TAB_SERVERS = "servers";
    static final String TAB_SETTINGS = "settings";

    private Store store;

    private FrameLayout pageHost;
    private LinearLayout tabBar;
    private Glass.Panel glassBar;
    private ServerSwitcher serverSwitcher;
    private Glass.Panel searchButton;
    private ImageView searchIcon;
    private boolean searchBackdropBound;
    private boolean navCollapsed, navAnimating, snapSelectionOnLayout;
    private float navPhase = 1f;
    private NavChromeGeometry navGeometry;
    private ValueAnimator navTransition;
    private SearchPanel searchPanel;
    private View searchReturnFocus;
    private String searchReturnKey;
    private int searchImeBottomPx, searchNavInsetPx;
    private ServerConnections connections;
    private ServerLinesPage linesPage;
    private ServersPage serversPage;
    private boolean linesReturnToSwitcher;
    private String linesReturnServerId="";
    private long lastProbeAt;
    private HomePage home;
    private WatchPage watch;
    private SettingsPage settingsPage;
    private WallpaperView wallpaper;
    private View wallScrim;
    private FrameLayout bgLayer;
    private int topInsetPx = 0;
    private int navInsetPx = 0;
    private int leftInsetPx, rightInsetPx, navOccupiedBottom, navAllowedCount;
    private String current = TAB_HOME;

    private final List<View> tabButtons = new ArrayList<>();
    private final List<TextView> tabLabels = new ArrayList<>();
    private final List<ImageView> tabIcons = new ArrayList<>();
    private final List<LucideNavGlyph> defaultIcons = new ArrayList<>();
    private final String[] iconCache = { null, null, null, null };
    private final boolean[] rasterIcons = new boolean[4];
    private String appliedOrder = "";

    private FrameLayout shellRef;
    /** Non-null only on the television build: the left rail replaces the phone tab bar. */
    private TvRail tvRail;
    private boolean tvMode;
    /** Second press inside this window leaves the app on the television shell. */
    private long tvBackAt;
    private long appliedThemeRevision=-1;

    private static final String[] TAB_IDS = { TAB_HOME, TAB_FAV, TAB_SERVERS, TAB_SETTINGS };
    private static final String[] TAB_NAMES = { "首页", "观看", "服务器", "设置" };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = PocketApp.store();
        connections=new ServerConnections(store,(id,state)->onServerConnectionChanged(id,state));
        // Load the theme before any view is built: Ui colours are read at draw
        // time, so the very first frame already uses the user's palette.
        Theme.load(this);
        String tab = savedInstanceState == null ? TAB_HOME : savedInstanceState.getString("studio.tab", TAB_HOME);
        navCollapsed = TAB_HOME.equals(tab) && savedInstanceState != null
                && savedInstanceState.getBoolean("studio.navCollapsed");
        navPhase = navCollapsed ? 0f : 1f;
        tvMode = TvUi.isTv(this);
        setContentView(tvMode ? buildTvShell() : buildShell());
        applyInsets();
        show(validTab(tab) ? tab : TAB_HOME);
        applyOpenServer(getIntent());
        applyPlayIntent(getIntent());
        if (savedInstanceState == null) handleTraktIntent(getIntent());
        connections.startAll();DanmakuSources.probeAll(this,() -> {if(settingsPage!=null)settingsPage.refreshSources();});
    }

    /** Re-assert the TV full-screen flags: immersive-sticky is cleared by dialogs, IME and
     *  some boxes' own start-up animation, and a cleared flag lets edge gestures reach the
     *  launcher, so a DPAD-left on an empty screen could jump to the home screen. */
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && tvMode) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    /** Sent by the vault page: switch to that server and land on the home tab. */
    static final String EXTRA_OPEN_SERVER = "open_server";

    /** Set by the vault page before it returns; picked up even if the intent extra is lost. */
    static String pendingOpenServer = null;

    private void applyOpenServer(Intent intent) {
        if (intent == null) return;
        String id = intent.getStringExtra(EXTRA_OPEN_SERVER);
        if (id == null || id.isEmpty()) return;
        intent.removeExtra(EXTRA_OPEN_SERVER);
        switchServerInPlace(id,false);
        if(!TAB_HOME.equals(current))show(TAB_HOME);
        else if(home!=null){home.setActive(true);home.reload();}
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleTraktIntent(intent);
        applyOpenServer(intent);
    }

    private void handleTraktIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return;
        Uri uri = intent.getData();
        if (uri == null || !"bp-player".equals(uri.getScheme())
                || !"trakt".equals(uri.getEncodedAuthority())
                || !"/callback".equals(uri.getEncodedPath()) || uri.getEncodedFragment() != null) return;
        // Do not retain the authorization response as the Activity's current intent.
        setIntent(new Intent(Intent.ACTION_MAIN));
        if (uri.getEncodedQuery() != null && !uri.getEncodedQuery().isEmpty()) {
            TraktSync.get(this).handleBrowserCallback(uri);
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("studio.tab", current);
        out.putBoolean("studio.navCollapsed", navCollapsed);
    }

    private boolean firstResume=true;
    @Override protected void onResume() {
        super.onResume();
        if (pendingOpenServer != null) {
            String id = pendingOpenServer;
            pendingOpenServer = null;
            switchServerInPlace(id,false);
            if(!TAB_HOME.equals(current))show(TAB_HOME);
            else if(home!=null){home.setActive(true);home.reload();}
        }
        KeepAliveJobs.restore(this);
        if(firstResume) {firstResume=false;return;}
        long now=System.currentTimeMillis();
        // Background re-auth only for accounts that are not already known-good; a healthy
        // token is not worth another login (the server would send a fresh login alert).
        if(now-lastProbeAt>60000L){lastProbeAt=now;connections.refreshStale();DanmakuSources.probeAll(this,() -> {if(settingsPage!=null)settingsPage.refreshSources();});}
        store.load();
        if(serverSwitcher!=null){if(TAB_HOME.equals(current))serverSwitcher.refresh();serverSwitcher.refreshIcons();}
        if(TAB_SERVERS.equals(current)&&serversPage!=null){serversPage.refreshConnections();serversPage.refreshIcons();serversPage.refreshFromPairing();}
        if(linesPage!=null)linesPage.refreshFromPairing();
        if(settingsPage!=null)settingsPage.refreshSources();
        // Player queues its final Stopped in onPause before this Activity resumes.
        // Only read server records after that queued HTTP attempt has completed.
        PlaybackReport.runAfterPending(() -> runOnUiThread(() -> {
            if(isFinishing()||isDestroyed()) return;
            if(TAB_HOME.equals(current)&&home!=null) home.reload();
            else if(TAB_FAV.equals(current)&&watch!=null) watch.reload();
        }));
    }

    /** File picker results for backup export / restore. */
    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if(requestCode==SearchPanel.REQ_PHONE_SEARCH){
            if(searchPanel!=null)searchPanel.onPhoneSearchResult(requestCode,resultCode,data);
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == SettingsPage.REQ_BACKUP_SAVE || requestCode == SettingsPage.REQ_BACKUP_OPEN) {
            if (settingsPage != null) settingsPage.onBackupPicked(requestCode, data.getData());
        } else if (requestCode == SettingsPage.REQ_FOREIGN_SAVE
                || requestCode == SettingsPage.REQ_FOREIGN_OPEN) {
            if (settingsPage != null) settingsPage.onForeignPicked(requestCode, data.getData());
        } else if (requestCode == SettingsPage.REQ_FONT) {
            if (settingsPage != null) settingsPage.onFontPicked(data.getData());
        }
    }

    @Override protected void onDestroy() {
        cancelNavTransition();
        closeSearch();
        for (ImageView icon : tabIcons) NavIconMotion.stop(icon);
        if(searchButton!=null){searchButton.setBackdrop(null);searchButton=null;}
        if (serverSwitcher != null) {serverSwitcher.dispose();serverSwitcher=null;}
        if (connections != null) connections.close();
        GlassButton.release(this);
        if(home!=null)home.setActive(false);
        if(watch!=null)watch.release();
        if(linesPage!=null)linesPage.release();
        if(settingsPage!=null)settingsPage.release();
        if(serversPage!=null)serversPage.release();
        super.onDestroy();
    }

    // ------------------------------------------------------------ layout

    /**
     * Television shell: a fixed left rail plus the page host, and nothing else.
     *
     * The phone shell stacks a wallpaper, a blur backdrop and a floating bottom bar. None of
     * that belongs on a set-top box: blur costs real frames on cheap hardware, and a bottom
     * bar sits right where the viewer is looking. The rail carries navigation instead, and
     * the page keeps the whole remaining width.
     */
    private View buildTvShell() {
        FrameLayout shell = new FrameLayout(this);
        shellRef = shell;
        shell.setBackgroundColor(Ui.BG);
        shell.setClipChildren(false);

        tvRail = new TvRail(this, new TvRail.Host() {
            @Override public void onTvTab(String tab) { show(tab); }
            @Override public void onTvSearch() { openSearch(); }
            @Override public void onTvServerSwitcher() {
                if (serverSwitcher == null) { show(TAB_SERVERS); return; }
                // With nothing configured the quick list is empty, so land on the page that
                // owns the add button instead of opening an empty panel.
                if (store.servers().isEmpty()) { show(TAB_SERVERS); return; }
                serverSwitcher.toggle();
            }
        });
        // The rail paints its own backgrounds; keep the theme pass from stamping card
        // surfaces onto every entry (that is what turned the entries white on pale themes).
        UiStyle.protect(tvRail);
        FrameLayout.LayoutParams rlp=new FrameLayout.LayoutParams(-2,TvRail.preferredHeight(this),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        rlp.topMargin=Ui.dp(this,12);shell.addView(tvRail,rlp);

        pageHost = new FrameLayout(this);
        pageHost.setClipChildren(false);
        pageHost.setId(View.generateViewId());
        // NOT focusable itself: on an empty page that would steal focus from the rail and the
        // D-pad would be stuck on a blank container. An empty page simply leaves focus on the
        // rail (right does nothing), and a page with cards takes focus through them.
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        plp.topMargin=Ui.dp(this,12)+TvRail.preferredHeight(this)+Ui.dp(this,12);
        shell.addView(pageHost, plp);

        tvRail.setId(View.generateViewId());
        shell.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            applyTvGeometry(r-l);
            linkTvContentFocus();
        });
        pageHost.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> linkTvContentFocus());
        // Metadata can replace cards without changing the page container's bounds. Bind
        // DOWN/UP after the actual child layout, not just after a container resize.
        pageHost.getViewTreeObserver().addOnGlobalLayoutListener(this::linkTvContentFocus);

        // Phone-parity server switch: the same glass panel, only hung underneath the rail
        // entry that opens it instead of being pinned to the screen corner.
        serverSwitcher = new ServerSwitcher(this, pageHost, new ServerSwitcher.Host() {
            @Override public List<Server> servers() { return store.servers(); }
            @Override public String activeServerId() { return activeServer(); }
            @Override public boolean failed(String id) { return connections != null && connections.failed(id); }
            @Override public void selectServer(String id) {
                switchServerInPlace(id);
            }
            @Override public void openServerLines(String id) {
                Server server=store.server(id);
                if(server!=null)openLinesPage(server,true);
            }
            @Override public void expansionChanged(boolean open) {
                // Closing the panel always hands the D-pad back to the rail entry, otherwise
                // focus is left on a row that is about to be hidden.
                if (!open && tvRail != null) tvRail.focusServerEntry();
            }
        });
        serverSwitcher.anchorTo(tvRail.serverEntry());
        shell.addView(serverSwitcher, new FrameLayout.LayoutParams(-1, -1));
        return shell;
    }

    private void applyTvGeometry(int width) {
        if (!tvMode || tvRail == null || pageHost == null || width <= 0) return;
        int navHeight=TvRail.preferredHeight(this);
        float density=getResources().getDisplayMetrics().density;
        tvRail.setCompact((width-leftInsetPx-rightInsetPx)/Math.max(.01f,density)<700f);
        FrameLayout.LayoutParams rail=(FrameLayout.LayoutParams)tvRail.getLayoutParams();
        int barTop=topInsetPx+Ui.dp(this,12);
        if(rail.width!=-2||rail.height!=navHeight||rail.leftMargin!=0
                ||rail.rightMargin!=0||rail.topMargin!=barTop||rail.bottomMargin!=0){
            rail.width=-2;rail.height=navHeight;rail.leftMargin=0;rail.rightMargin=0;
            rail.topMargin=barTop;rail.bottomMargin=0;rail.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
            tvRail.setLayoutParams(rail);
        }
        FrameLayout.LayoutParams content=(FrameLayout.LayoutParams)pageHost.getLayoutParams();
        int contentTop=TAB_HOME.equals(current)?0:barTop+navHeight+Ui.dp(this,12);
        if(content.leftMargin!=leftInsetPx||content.rightMargin!=rightInsetPx
                ||content.topMargin!=contentTop||content.bottomMargin!=navInsetPx){
            content.leftMargin=leftInsetPx;content.rightMargin=rightInsetPx;
            content.topMargin=contentTop;content.bottomMargin=navInsetPx;
            pageHost.setLayoutParams(content);
        }
        if(searchPanel!=null){
            FrameLayout.LayoutParams search=(FrameLayout.LayoutParams)searchPanel.getLayoutParams();
            int searchTop=barTop+navHeight+Ui.dp(this,12);
            if(search.leftMargin!=content.leftMargin||search.rightMargin!=content.rightMargin||search.topMargin!=searchTop){
                search.leftMargin=content.leftMargin;search.rightMargin=content.rightMargin;search.topMargin=searchTop;
                searchPanel.setLayoutParams(search);
            }
        }
    }

    @Override public void pageFocusTargetsChanged() {
        if(pageHost!=null)pageHost.post(this::linkTvContentFocus);
    }

    /** Link to a real page control, not the non-focusable page container. */
    private void linkTvContentFocus() {
        if (!tvMode || tvRail == null || pageHost == null) return;
        if(searchPanel!=null)return;
        // getFocusables filters out ordinary cards while the window is in touch mode.
        // Keep a semantic inventory so the first subsequent remote DOWN still has a target.
        View first=null;
        for (View candidate : TvHomeFocus.targets(pageHost)) {
            if (candidate.isShown() && candidate.isEnabled() && candidate.isClickable()
                    && !(candidate instanceof android.webkit.WebView) && candidate.getWidth() > 0) { first = candidate;break; }
        }
        int id = View.NO_ID;
        if (first != null) {
            if (first.getId() == View.NO_ID) first.setId(View.generateViewId());
            id = first.getId();
        }
        tvRail.setContentFocusTarget(first);
        View top=tvRail.firstFocusable();
        if(top!=null&&first!=null){
            if(top.getId()==View.NO_ID)top.setId(View.generateViewId());
            int[] at=new int[2];first.getLocationInWindow(at);int firstY=at[1];
            for(View candidate:TvHomeFocus.targets(pageHost)){
                if(!candidate.isShown()||!candidate.isEnabled()||!candidate.isClickable())continue;
                candidate.getLocationInWindow(at);
                if(Math.abs(at[1]-firstY)<=Ui.dp(this,6))candidate.setNextFocusUpId(top.getId());
            }
        }
    }

    private View buildShell() {
        FrameLayout shell = new FrameLayout(this);
        shellRef = shell;
        shell.setBackgroundColor(Ui.BG);
        shell.setClipChildren(false);

        // bgLayer = wallpaper + pages. Glass samples bgLayer, not pageHost:
        // pages paint transparent so the wallpaper shows through, and sampling
        // pageHost alone would hand the blur a blank sheet.
        bgLayer = new Glass.Backdrop(this);
        bgLayer.setClipChildren(false);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        shell.addView(bgLayer, blp);

        wallpaper = new WallpaperView(this);
        bgLayer.addView(wallpaper, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        wallpaper.sync();
        GlassButton.bindScene(this,wallpaper);

        wallScrim = new View(this);
        wallScrim.setBackgroundColor(WallContrast.scrim());
        wallScrim.setClickable(false);
        wallScrim.setFocusable(false);
        bgLayer.addView(wallScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        pageHost = new FrameLayout(this);
        pageHost.setClipChildren(false);
        bgLayer.addView(pageHost, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Floating glass pill instead of a full-width bar: the page scrolls
        // behind it, so the blur has something to chew on.
        tabBar = new NavBubbleStrip(this) {
            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                paintDrawer(navPhase);
                if (snapSelectionOnLayout) {
                    snapSelectionOnLayout = false;
                    selectCurrentTab(false);
                }
            }
        };
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setGravity(Gravity.CENTER_VERTICAL);
        tabBar.setClipToOutline(false);

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 62));
        tlp.gravity = Gravity.BOTTOM | Gravity.START;

        final float chromeClearDensity = 0.27f;
        glassBar = new Glass.Panel(this);
        glassBar.setClearDensity(chromeClearDensity);
        glassBar.setClipChildren(false);
        glassBar.applyTheme(Theme.get());
        glassBar.addView(tabBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        shell.addView(glassBar, tlp);

        for (int i = 0; i < TAB_IDS.length; i++) buildTab(i);
        ((NavBubbleStrip)tabBar).bind(new NavBubbleStrip.Selection(){
            public View selected(){return tabButtons.get(tabIndex(current));}
            public boolean canDrag(){return !navCollapsed&&!navAnimating&&searchPanel==null&&glassBar.isShown();}
            public void preview(View target){previewNavBubble(target);}
            public void commit(View target){
                int i=tabButtons.indexOf(target);
                if(i<0||TAB_IDS[i].equals(current))return;
                show(TAB_IDS[i]);
                NavIconMotion.respond(tabIcons.get(i),i,1,Theme.get().style);
            }
        });

        glassBar.setBackdrop(bgLayer);
        // 1) 顶部状态栏：左侧服务器切换胶囊 + 右侧搜索圆形玻璃钮（把底部空间让给纯导航）
        serverSwitcher=new ServerSwitcher(this,bgLayer,new ServerSwitcher.Host(){
            public List<Server> servers(){return store.servers();}
            public String activeServerId(){return activeServer();}
            public boolean failed(String id){return connections!=null&&connections.failed(id);}
            public void selectServer(String id){switchServerInPlace(id);}
        });
        shell.addView(serverSwitcher,new FrameLayout.LayoutParams(-1,-1));
        searchButton = new Glass.Panel(this);
        searchButton.setClearDensity(chromeClearDensity);
        searchButton.applyTheme(Theme.get());
        searchButton.setSurfaceRadius(100);
        searchButton.setBackdrop(bgLayer);
        searchBackdropBound = true;
        searchIcon = new ImageView(this);
        searchIcon.setImageDrawable(new LucideNavGlyph(LucideNavGlyph.SEARCH, 1.8f));
        searchIcon.setColorFilter(Ui.TEXT);
        searchButton.addView(searchIcon, new FrameLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20), Gravity.CENTER));
        searchButton.setContentDescription("聚合搜索");
        searchButton.setFocusable(true);
        searchButton.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                NavIconMotion.pressSearch(searchIcon, Theme.get().style);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                NavIconMotion.releaseSearch(searchIcon, Theme.get().style);
            }
            return false;
        });
        searchButton.setOnClickListener(v -> openSearch());
        UiStyle.protect(searchButton);
        FrameLayout.LayoutParams searchLp = new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44),
                Gravity.TOP | Gravity.END);
        shell.addView(searchButton, searchLp);
        shell.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) applyChromePadding();
        });
        UiStyle.role(shell, "app.shell");
        UiStyle.role(tabBar, "nav.bar");
        refreshNavigation(false);
        return shell;
    }

    private void buildTab(final int index) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));

        ImageView icon = new ImageView(this);
        LucideNavGlyph glyph = new LucideNavGlyph(index, Theme.get().style.navIconStroke);
        defaultIcons.add(glyph);
        icon.setImageDrawable(glyph);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        UiStyle.role(icon, "nav." + TAB_IDS[index] + ".icon");
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                Ui.dp(this, 21), Ui.dp(this, 21));
        col.addView(icon, ilp);
        tabIcons.add(icon);

        TextView label = new TextView(this);
        label.setText(TAB_NAMES[index]);
        label.setTextSize(10.5f);
        label.setTextColor(Ui.TEXT_MUTE);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        UiStyle.role(label, "nav.label");
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(this, 3);
        col.addView(label, llp);
        tabLabels.add(label);

        UiStyle.role(col, "nav." + TAB_IDS[index]);
        col.setFocusable(true);
        col.setOnClickListener(v -> {
            if (!v.isClickable()) return;
            if (Theme.get().style.haptic) v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            onNavClick(TAB_IDS[index]);
        });
        tabButtons.add(col);
    }

    /** Called only by the shared appearance commit; preserves cached page data and focus. */
    @Override public void applyThemeSnapshot(Theme snapshot,long revision) {
        if(shellRef==null||appliedThemeRevision==revision)return;
        appliedThemeRevision=revision;
        updateSystemBars();
        shellRef.setBackgroundColor(Ui.BG);
        if (wallpaper != null) wallpaper.sync();
        if (wallScrim != null) wallScrim.setBackgroundColor(WallContrast.scrim());
        if (glassBar != null) glassBar.applyTheme(Theme.get());
        if (serverSwitcher != null) serverSwitcher.applyTheme();
        if (searchButton != null) {
            searchButton.applyTheme(Theme.get());
            searchIcon.setColorFilter(Ui.TEXT);
        }
        if (navTransition != null) {
            cancelNavTransition();
            navAnimating = false;
            navPhase = navCollapsed ? 0f : 1f;
        }
        if (!NavIconMotion.enabled(Theme.get().style)) {
            for (ImageView icon : tabIcons) NavIconMotion.stop(icon);
            NavIconMotion.stop(searchIcon);
        }
        // Update retained pages now, including detached Home/Watch instances. Re-entering a
        // page must not create its palette a step later or discard its scroll/focus state.
        if(home!=null)home.applyStyle();
        if(watch!=null)watch.applyStyle();
        if(serversPage!=null)serversPage.applyStyle();
        if(settingsPage!=null)settingsPage.applyTheme(snapshot);
        if(linesPage!=null)linesPage.build();
        if(pageHost!=null&&pageHost.getChildCount()>0){
            View page=pageHost.getChildAt(0);
            if(page instanceof SimpleListPage)((SimpleListPage)page).applyStyle();
        }
        if (searchPanel != null) searchPanel.applyAppearance();
        // The TV rail paints its own fills and is protected from the style walk, so it has to
        // be told about a palette switch; focus rings on screen capture their colour too.
        if (tvRail != null) tvRail.applyTheme();
        if (tvMode) {
            try { TvUi.refreshRings(getWindow().getDecorView()); } catch (Throwable ignored) {}
        }
        // UiStyle defers the role-based passes until all protected/custom components are ready.
        refreshNavigation(false);
        applyChromePadding();
        syncWallpaperScroll();
    }

    private static boolean validTab(String key) {
        for (String id : TAB_IDS) if (id.equals(key)) return true;
        return false;
    }

    /** Malformed or duplicate tab sets fall back to all four tabs in default order. */
    private static String[] navOrder(String raw) {
        if (raw == null) return TAB_IDS.clone();
        String[] order = raw.split(",", -1);
        if (order.length != TAB_IDS.length) return TAB_IDS.clone();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < order.length; i++) {
            order[i] = order[i].trim();
            if (!validTab(order[i]) || !seen.add(order[i])) return TAB_IDS.clone();
        }
        return order;
    }

    private int tabIndex(String key) {
        for (int i = 0; i < TAB_IDS.length; i++) if (TAB_IDS[i].equals(key)) return i;
        return 0;
    }

    private String navLabel(int index) {
        StyleTokens s = Theme.get().style;
        String[] values = { s.homeLabel, s.watchLabel, s.serversLabel, s.settingsLabel };
        String text = values[index] == null ? "" : values[index].trim();
        return text.isEmpty() ? TAB_NAMES[index] : text;
    }

    private void refreshNavigation(boolean animateSelection) {
        if (glassBar == null || tabButtons.size() != TAB_IDS.length) return;
        StyleTokens s = Theme.get().style;
        String[] order = navOrder(s.navOrder);
        String normalized = android.text.TextUtils.join(",", order);
        if (!normalized.equals(appliedOrder)) {
            tabBar.removeAllViews();
            for (String id : order) tabBar.addView(tabButtons.get(tabIndex(id)),
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            appliedOrder = normalized;
            snapSelectionOnLayout = true;
        }

        String[] paths = { s.homeIcon, s.watchIcon, s.serversIcon, s.settingsIcon };
        String[] keys = { "style.homeIcon", "style.watchIcon", "style.serversIcon", "style.settingsIcon" };
        int iconSize = Ui.dp(this, bounded(s.navIconSize, 10f, 72f));
        for (int i = 0; i < TAB_IDS.length; i++) {
            LucideNavGlyph glyph = defaultIcons.get(i);
            glyph.setStrokeWidth(s.navIconStroke);
            ImageView icon = tabIcons.get(i);
            String path = paths[i] == null ? "" : paths[i];
            java.io.File file = path.isEmpty() ? null : new java.io.File(path);
            String cache = path + ":" + (file == null ? 0 : file.lastModified());
            if (!cache.equals(iconCache[i])) {
                Drawable drawable = UiStyle.icon(this, keys[i], glyph);
                rasterIcons[i] = drawable != glyph;
                icon.setImageDrawable(drawable);
                iconCache[i] = cache;
            }
            LinearLayout.LayoutParams ilp = (LinearLayout.LayoutParams) icon.getLayoutParams();
            if (ilp.width != iconSize || ilp.height != iconSize) {
                ilp.width = ilp.height = iconSize;
                icon.setLayoutParams(ilp);
            }
            TextView label = tabLabels.get(i);
            String text = navLabel(i);
            if (!text.contentEquals(label.getText())) label.setText(text);
            label.setVisibility(s.navLabels ? View.VISIBLE : View.GONE);
            int pad = Ui.dp(this, s.navLabels ? 4f : 2f);
            tabButtons.get(i).setPadding(0, pad, 0, pad);
        }
        applyDrawerVisibility();
        applyNavigationGeometry();
        paintTabs(animateSelection);
    }

    private boolean compactNav() { return navCollapsed && !navAnimating; }

    private void onNavClick(String tab) {
        if (searchPanel != null) return;
        int index = tabIndex(tab), direction = 1;
        if (TAB_HOME.equals(tab)) {
            if (!TAB_HOME.equals(current)) {
                show(TAB_HOME);
            } else {
                boolean collapse = !navCollapsed;
                direction = collapse ? -1 : 1;
                setNavCollapsed(collapse, tabBar.isAttachedToWindow());
            }
            if (serverSwitcher != null && serverSwitcher.isExpanded()) serverSwitcher.collapse(false);
        } else {
            if (navCollapsed || navAnimating) return;
            show(tab);
        }
        NavIconMotion.respond(tabIcons.get(index), index, direction, Theme.get().style);
    }

    private void previewNavBubble(View hovered) {
        for (int i=0; i<tabButtons.size(); i++) {
            boolean on = hovered == null ? TAB_IDS[i].equals(current) : tabButtons.get(i)==hovered;
            if (!rasterIcons[i]) tabIcons.get(i).setColorFilter(on ? Ui.ACCENT : Ui.TEXT_DIM);
            TextView label=tabLabels.get(i);
            if (hovered!=null) label.setTextColor(on ? Ui.ACCENT : Ui.TEXT_DIM);
            else { UiStyle.role(label,"nav.label"); UiStyle.applyTree(label,"app"); }
        }
    }

    private void cancelNavTransition() {
        ValueAnimator previous = navTransition;
        navTransition = null;
        if (previous != null) previous.cancel();
    }

    private void setNavCollapsed(boolean collapse, boolean withMotion) {
        if (navCollapsed == collapse) return;
        cancelNavTransition();
        float start = navPhase, target = collapse ? 0f : 1f;
        StyleTokens style = Theme.get().style;
        boolean animate = withMotion && NavIconMotion.enabled(style) && Math.abs(target - start) > .001f;
        navCollapsed = collapse;
        navAnimating = animate;
        navPhase = animate ? start : target;
        applyDrawerVisibility();
        applyNavigationGeometry();
        paintTabs(false);
        if (!animate) return;

        ValueAnimator run = ValueAnimator.ofFloat(start, target);
        navTransition = run;
        // Time runs linearly in either direction; paintDrawer evaluates one shared spatial curve.
        run.setDuration(NavIconMotion.duration(240f * Math.abs(target - start), style));
        run.setInterpolator(new android.view.animation.LinearInterpolator());
        run.addUpdateListener(a -> paintDrawer((float) a.getAnimatedValue()));
        run.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (navTransition != run) return;
                navTransition = null;
                navAnimating = false;
                navPhase = target;
                applyDrawerVisibility();
                applyNavigationGeometry();
            }
        });
        run.start();
    }

    private void applyDrawerVisibility() {
        navAllowedCount = 0;
        for (int i = 0; i < TAB_IDS.length; i++) {
            boolean isHome = TAB_HOME.equals(TAB_IDS[i]);
            boolean allowed = UiStyle.navItemVisible("nav." + TAB_IDS[i]);
            if (allowed) navAllowedCount++;
            boolean active = allowed && (isHome || !navCollapsed && !navAnimating);
            View item = tabButtons.get(i);
            item.setClickable(active);
            item.setFocusable(active);
            item.setImportantForAccessibility(active ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            int visibility = allowed && (isHome || !compactNav()) ? View.VISIBLE : View.GONE;
            if (item.getVisibility() != visibility) {
                item.setVisibility(visibility);
                snapSelectionOnLayout = true;
            }
        }
    }

    /** The glass rim and the tab positions follow the same curve, without per-frame layout. */
    private void paintDrawer(float phase) {
        navPhase = phase;
        tabBar.invalidate();
        NavChromeGeometry g = navGeometry;
        if (g == null) return;
        float reveal = NavChromeGeometry.ease(phase);
        float radius = bounded(Theme.get().style.navRadius, 0f, 120f);
        float round = g.barHeight / (2f * getResources().getDisplayMetrics().density);
        int width = shellRef != null && shellRef.getWidth() > 0 ? shellRef.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int fullBarWidth = Math.max(g.compactWidth, width - g.barStart - g.barStart);
        int opticalW = Math.round(g.compactWidth + (fullBarWidth - g.compactWidth) * reveal);
        glassBar.setNavSurface(opticalW, round + (radius - round) * reveal);
        float landing = g.compactCenter(tabBar.getWidth());
        float otherAlpha = bounded((reveal - .24f) / .64f, 0f, 1f);
        for (int i = 0; i < TAB_IDS.length; i++) {
            View item = tabButtons.get(i);
            float center = (item.getLeft() + item.getRight()) * .5f;
            boolean isHome = TAB_HOME.equals(TAB_IDS[i]);
            item.setTranslationX((landing - center) * (1f - reveal));
            item.setAlpha(isHome ? 1f : otherAlpha);
            float size = isHome ? 1f : .84f + .16f * reveal;
            item.setScaleX(size); item.setScaleY(size);
        }
    }

    /** Only layout at a drawer endpoint or when the theme/window geometry changes. */
    private void applyNavigationGeometry() {
        if (glassBar == null || searchButton == null) return;
        StyleTokens s = Theme.get().style;
        boolean full = "full".equals(s.navStyle);
        boolean rtl = shellRef.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int width = shellRef.getWidth();
        if (width <= 0) width = getResources().getDisplayMetrics().widthPixels;
        NavChromeGeometry g = new NavChromeGeometry(getResources().getDisplayMetrics().density,
                width, rtl ? rightInsetPx : leftInsetPx, rtl ? leftInsetPx : rightInsetPx, navInsetPx,
                full, bounded(s.navHeight, 48f, 160f), bounded(s.navMargin, 0f, 80f),
                bounded(s.navBottom, 0f, 80f), navAllowedCount, rtl);
        navGeometry = g;
        navOccupiedBottom = g.occupiedBottom;
        int fullBarWidth = Math.max(g.compactWidth, width - g.barStart - g.barStart);
        int barW = compactNav() ? g.compactWidth : fullBarWidth;
        applyBottomLayout(glassBar, barW, g.barHeight, g.barStart, g.barStart, g.barBottom);
        FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) searchButton.getLayoutParams();
        int sSize = Ui.dp(this, 44);
        int sTop = topInsetPx + Ui.dp(this, 12);
        int sEnd = (rtl ? leftInsetPx : rightInsetPx) + Ui.dp(this, 18);
        if (slp.width != sSize || slp.height != sSize || slp.topMargin != sTop || slp.getMarginEnd() != sEnd) {
            slp.width = sSize; slp.height = sSize;
            slp.gravity = Gravity.TOP | Gravity.END;
            slp.topMargin = sTop; slp.setMarginEnd(sEnd);
            searchButton.setLayoutParams(slp);
        }
        paintDrawer(navPhase);
    }

    private static void applyBottomLayout(View view, int width, int height, int start, int end, int bottom) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (lp.width == width && lp.height == height && lp.isMarginRelative()
                && lp.getMarginStart() == start && lp.getMarginEnd() == end && lp.bottomMargin == bottom) return;
        lp.width = width; lp.height = height;
        lp.setMarginStart(start); lp.setMarginEnd(end); lp.bottomMargin = bottom;
        view.setLayoutParams(lp);
    }

    private static float bounded(float value, float min, float max) {
        if (Float.isNaN(value) || Float.isInfinite(value)) return min;
        return Math.max(min, Math.min(max, value));
    }

    private void syncWallpaperScroll() {
        if (wallpaper == null || pageHost == null || pageHost.getChildCount() == 0) return;
        wallpaper.setScrollOffset(pageHost.getChildAt(0).getScrollY());
    }

    private void updateSystemBars() {
        View decor = getWindow().getDecorView();
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (tvMode) {
            // Television: a real 10-foot full screen. Status and navigation bars are 3 cm of
            // wasted glass on a set and the D-pad cannot reach them, so hide both.
            flags |= View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        } else if (UiStyle.isLumenDay(this)) {
            if (android.os.Build.VERSION.SDK_INT >= 23) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }

    private void applyInsets() {
        updateSystemBars();
        View decor = getWindow().getDecorView();
        decor.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                topInsetPx = in.top; navInsetPx = in.bottom;
                leftInsetPx = in.left; rightInsetPx = in.right;
                searchNavInsetPx = navInsetPx;
                searchImeBottomPx = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
            } else {
                topInsetPx = insets.getSystemWindowInsetTop();
                navInsetPx = insets.getSystemWindowInsetBottom();
                leftInsetPx = insets.getSystemWindowInsetLeft();
                rightInsetPx = insets.getSystemWindowInsetRight();
                if (android.os.Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                    android.view.DisplayCutout cutout = insets.getDisplayCutout();
                    topInsetPx = Math.max(topInsetPx, cutout.getSafeInsetTop());
                    navInsetPx = Math.max(navInsetPx, cutout.getSafeInsetBottom());
                    leftInsetPx = Math.max(leftInsetPx, cutout.getSafeInsetLeft());
                    rightInsetPx = Math.max(rightInsetPx, cutout.getSafeInsetRight());
                }
                searchNavInsetPx = Math.max(insets.getStableInsetBottom(),
                        android.os.Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null
                            ? insets.getDisplayCutout().getSafeInsetBottom() : 0);
                searchImeBottomPx = 0; // Search uses the visible window frame on legacy Android.
            }
            applyChromePadding();
            return insets;
        });
    }

    private void applyChromePadding() {
        if (pageHost == null) return;
        if (tvMode) {
            if (shellRef != null) applyTvGeometry(shellRef.getWidth());
            if(serverSwitcher!=null)serverSwitcher.setInsets(leftInsetPx,topInsetPx,rightInsetPx,navInsetPx);
            if(searchPanel!=null)searchPanel.setInsets(0,searchNavInsetPx,0,0,searchImeBottomPx);
            if(pageHost.getChildCount()>0) {
                View page=pageHost.getChildAt(0);
                if(page instanceof WatchPage)((WatchPage)page).setBottomClearance(Ui.dp(this,12));
                if(page instanceof HomePage)((HomePage)page).setHeaderInsets(0,0);
                if(page.getPaddingTop()!=0||page.getPaddingBottom()!=0)page.setPadding(0,0,0,0);
            }
            pageHost.post(this::linkTvContentFocus);
            return;
        }
        if (glassBar == null) return;
        applyNavigationGeometry();
        if(serverSwitcher!=null)serverSwitcher.setInsets(leftInsetPx,topInsetPx,rightInsetPx,navInsetPx);
        if (searchPanel != null)
            searchPanel.setInsets(topInsetPx, searchNavInsetPx, leftInsetPx, rightInsetPx, searchImeBottomPx);
        if (pageHost.getChildCount() > 0) {
            View page = pageHost.getChildAt(0);
            int bottom = navOccupiedBottom + Ui.dp(this, 18);
            // Home runs its hero artwork behind the status bar: the strip above
            // the card was showing wallpaper and reading as a dead band.
            if(page instanceof WatchPage){((WatchPage)page).setBottomClearance(bottom);bottom=0;}
            int top = page instanceof HomePage ? 0 : topInsetPx;
            if (page.getPaddingTop() != top || page.getPaddingBottom() != bottom)
                page.setPadding(0, top, 0, bottom);
            if(page instanceof HomePage)((HomePage)page).setHeaderInsets(topInsetPx,navInsetPx);
            if (page instanceof android.widget.ScrollView)
                ((android.widget.ScrollView) page).setClipToPadding(false);
        }
    }

    // ------------------------------------------------------------- tabs

    void show(String tab) {
        if (!validTab(tab)) tab = TAB_HOME;
        closeSearch();
        if(serverSwitcher!=null)serverSwitcher.collapse(false);
        String prev = current;
        current = tab;
        if (!TAB_HOME.equals(tab) && (navCollapsed || navTransition != null)) {
            cancelNavTransition();
            navCollapsed = navAnimating = false;
            navPhase = 1f;
        }
        if(serverSwitcher!=null){serverSwitcher.setVisibility((tvMode||TAB_HOME.equals(tab))?View.VISIBLE:View.GONE);serverSwitcher.refresh();}
        if(searchButton!=null){
            searchButton.setVisibility(TAB_HOME.equals(tab)?View.VISIBLE:View.GONE);
        }
        if (serversPage != null) serversPage.release();
        if (linesPage != null) linesPage.release();
        serversPage=null;

        if (TAB_HOME.equals(prev) && home != null && !TAB_HOME.equals(tab)) {
            home.setActive(false);
        }

        pageHost.removeAllViews();
        linesPage=null;
        View page;
        if (TAB_HOME.equals(tab)) {
            if (home == null) home = new HomePage(this);
            page = home;
            home.setActive(true);
            home.reload();
        } else if (TAB_SERVERS.equals(tab)) {
            serversPage = new ServersPage(this,store,new ServersPage.Done(){
                public void onChanged(){
                    if(connections!=null)connections.manualSuccess(activeServer());
                    show(TAB_HOME);
                }
                public void onRemoved(){
                    if(serverSwitcher!=null)serverSwitcher.refresh();
                    if(home!=null){home.reload();home.setActive(false);}
                    if(watch!=null)watch.reload();
                }
                public void onOpen(String id){
                    switchServerInPlace(id,false);
                    if(serverSwitcher!=null)serverSwitcher.refresh();
                    show(TAB_HOME);
                }
            },connections,()->wallpaper);
            serversPage.setPageHost(this::openLinesPage);
            page=serversPage;
        } else if (TAB_FAV.equals(tab)) {
            // One page, all servers: nothing to navigate into, nothing to lose on a tab switch.
            if (watch == null) watch = new WatchPage(this);
            page = watch;
            watch.applyStyle();
            watch.reload();
        } else {
            if(settingsPage==null){settingsPage=new SettingsPage(this);settingsPage.setBackdrop(wallpaper);}
            else settingsPage.refresh();
            page=settingsPage;
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        pageHost.addView(page, lp);
        if (!prev.equals(tab) && Theme.get().style.animations) {
            page.setAlpha(0f);
            page.setTranslationY(Ui.dp(this, 10));
            page.animate().alpha(1f).translationY(0f).setDuration(220)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f)).start();
        }
        page.setOnScrollChangeListener((v, x, y, ox, oy) -> syncWallpaperScroll());
        refreshNavigation(true);
        if (tvRail != null) tvRail.select(tab);
        applyChromePadding();
        syncWallpaperScroll();
        UiStyle.applyTree(page, TAB_SERVERS.equals(tab) ? "servers" : TAB_HOME.equals(tab) ? "home" : "app");
    }

    /** 线路页换进页面栈，和设置分组页同一套：整页、带安全区、不盖底部导航。 */
    private void openLinesPage(Server server){openLinesPage(server,false);}
    private void openLinesPage(Server server,boolean returnToSwitcher){
        if(server==null)return;
        linesReturnToSwitcher=returnToSwitcher&&tvMode;
        linesReturnServerId=server.id==null?"":server.id;
        if(!TAB_SERVERS.equals(current))show(TAB_SERVERS);
        linesPage=new ServerLinesPage(this,store,server,new ServerLinesPage.Done(){
            public void onChanged(){
                if(serversPage!=null)serversPage.refreshConnections();
                if(serverSwitcher!=null)serverSwitcher.refresh();
            }
            public void onSwitched(){
                if(connections!=null&&server.id!=null&&!server.id.isEmpty())connections.retry(server.id);
            }
        });
        pageHost.removeAllViews();
        pageHost.addView(linesPage,new FrameLayout.LayoutParams(-1,-1));
        applyChromePadding();
        UiStyle.applyTree(linesPage,"servers");
        if(tvMode){
            final ServerLinesPage routePage=linesPage;
            final String activeLine=server.activeLineId==null?"":server.activeLineId;
            routePage.post(()->{
                if(routePage!=linesPage||!routePage.isAttachedToWindow())return;
                View target=TvConfigUi.findByTag(routePage,"line.card."+activeLine);
                if(target==null)target=TvConfigUi.findByTag(routePage,"line.card.");
                if(target!=null){
                    target.requestFocus();android.graphics.Rect rect=new android.graphics.Rect();target.getDrawingRect(rect);
                    rect.inset(-Ui.dp(this,6),-Ui.dp(this,8));target.requestRectangleOnScreen(rect,false);
                }else TvConfigUi.focusFirst(routePage);
            });
        }
        if(wallpaper!=null)wallpaper.setScrollOffset(0);
    }

    private void closeLinesPage(){
        boolean returnToSwitcher=linesReturnToSwitcher;
        String serverId=linesReturnServerId;
        linesReturnToSwitcher=false;linesReturnServerId="";
        if(linesPage!=null)linesPage.release();
        linesPage=null;
        if(returnToSwitcher){
            show(TAB_HOME);
            if(serverSwitcher!=null)serverSwitcher.openForServer(serverId);
        }else{
            show(TAB_SERVERS);
            if(serversPage!=null)serversPage.focusServer(serverId);
        }
    }
    private void paintTabs(boolean animateSelection) {
        StyleTokens s = Theme.get().style;
        for (int i = 0; i < TAB_IDS.length; i++) {
            boolean on = TAB_IDS[i].equals(current);
            View col = tabButtons.get(i); // Identity is stable even after a visual reorder.
            boolean changed = col.isSelected() != on;
            col.setSelected(on);
            ImageView icon = tabIcons.get(i);
            if (rasterIcons[i]) icon.clearColorFilter();
            else icon.setColorFilter(on ? Ui.ACCENT : Ui.TEXT_DIM);
            String action = TAB_HOME.equals(TAB_IDS[i])
                    ? (navCollapsed ? "，展开底栏" : "，收起底栏") : "";
            col.setContentDescription(navLabel(i) + (on ? "，已选中" : "") + action);
            if (changed) UiStyle.role(tabLabels.get(i), "nav.label");
        }
        selectCurrentTab(animateSelection && NavIconMotion.enabled(s));
        ((NavBubbleStrip)tabBar).selectionChanged();
        UiStyle.applyTree(tabBar, "app");
    }

    private void selectCurrentTab(boolean animate) {
        View active = tabButtons.get(tabIndex(current));
        if (active.getVisibility() == View.VISIBLE) glassBar.select(active, animate);
        else glassBar.clearSelection();
    }

    @Override
    public void onBackPressed() {
        if(searchPanel!=null){closeSearch();return;}
        if(serverSwitcher!=null&&serverSwitcher.isExpanded()){serverSwitcher.collapse(true);return;}
        if(linesPage!=null){if(linesPage.back())return;closeLinesPage();return;}
        if(TAB_SETTINGS.equals(current)&&settingsPage!=null&&settingsPage.back())return;
        if(TAB_SERVERS.equals(current)&&serversPage!=null&&serversPage.back())return;
        if (!TAB_HOME.equals(current)) { show(TAB_HOME); return; }
        if (tvMode) {
            // A remote's back key is one thumb-width from the D-pad, and leaving the app by
            // accident on a television means picking the launcher up again. Require a second
            // press inside two seconds, the same convention every TV client uses.
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - tvBackAt < 2000) { super.onBackPressed(); return; }
            tvBackAt = now;
            toastMsg("再按一次返回退出");
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------- HomePage.Host

    @Override public Context ctx() { return this; }
    @Override public Store store() { return store; }

    @Override public void openItem(String serverId, String itemId, String name) {
        DetailActivity.open(this, serverId, itemId, name);
    }
    @Override public void openSeries(String serverId,String seriesId,String name,String seasonId,String episodeId){
        DetailActivity.open(this,serverId,seriesId,name,seasonId,episodeId);
    }

    @Override public void openLibrary(String serverId, String libraryId, String name) {
        LibraryActivity.open(this, serverId, libraryId, name);
    }

    @Override public void openServers() { show(TAB_SERVERS); }
    @Override public void openContinueWatching(){
        show(TAB_FAV);
        if(watch!=null)watch.openContinueWatching();
    }
    @Override public void openServerSwitcher(){if(serverSwitcher!=null&&TAB_HOME.equals(current)&&!serverSwitcher.isExpanded())serverSwitcher.toggle();}
    private void syncSearchButton() {
        if (searchButton == null) return;
        // 搜索入口只在首页出现：返回编辑页/关掉搜索时不能无条件显示，
        // 否则在「服务器」页右上角会多出一个搜索按钮。
        boolean on = searchPanel == null && TAB_HOME.equals(current);
        int visibility = on ? View.VISIBLE : View.GONE;
        if (searchButton.getVisibility() != visibility) searchButton.setVisibility(visibility);
        if (searchBackdropBound != on) {
            searchBackdropBound = on;
            // A hidden panel must not keep a per-frame backdrop recorder registered.
            searchButton.setBackdrop(on ? bgLayer : null);
        }
        if (!on) NavIconMotion.stop(searchIcon);
    }

    @Override public void searchTitle(String term){openSearch();if(searchPanel!=null)searchPanel.searchAll(term);}
    public void openSearch() {
        if (searchPanel != null) return;
        if (serverSwitcher != null && serverSwitcher.isExpanded()) serverSwitcher.collapse(false);
        searchReturnFocus=tvMode&&shellRef!=null?shellRef.findFocus():null;
        searchReturnKey=searchReturnFocus==null?null:TvHomeFocus.keyOf(searchReturnFocus);
        searchPanel = new SearchPanel(this, store, activeServer(), this::closeSearch);
        if (tvMode) {
            // The TV shell has no glass chrome at all, so skip every glassBar/searchButton touch.
            // Keep the six-entry top bar mounted; search uses the same content rectangle as every page.
            pageHost.setVisibility(View.INVISIBLE);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            FrameLayout.LayoutParams pageBounds=(FrameLayout.LayoutParams)pageHost.getLayoutParams();
            slp.leftMargin=pageBounds.leftMargin;slp.rightMargin=pageBounds.rightMargin;
            slp.topMargin=tvMode?topInsetPx+Ui.dp(this,12)+TvRail.preferredHeight(this)+Ui.dp(this,12):pageBounds.topMargin;
            slp.bottomMargin=pageBounds.bottomMargin;
            shellRef.addView(searchPanel, slp);
            searchPanel.show();
            if (searchPanel.isAttachedToWindow()) searchPanel.requestApplyInsets();
            return;
        }
        // Keep the original page mounted with its scroll state. Leave just the
        // home's wallpaper and contrast scrim visible and available for the three lenses.
        pageHost.setVisibility(View.INVISIBLE);
        glassBar.setVisibility(View.INVISIBLE);
        if (serverSwitcher != null) serverSwitcher.setVisibility(View.INVISIBLE);
        searchPanel.setBackdrop(bgLayer);
        searchPanel.setTranslationZ(Math.max(glassBar.getZ(), searchButton.getZ()) + Ui.dp(this, 1));
        shellRef.addView(searchPanel, new FrameLayout.LayoutParams(-1, -1));
        syncSearchButton();
        applyChromePadding();
        searchPanel.show();
        if (searchPanel.isAttachedToWindow()) searchPanel.requestApplyInsets();
    }

    private void closeSearch() {
        if (searchPanel == null) return;
        SearchPanel old = searchPanel;
        searchPanel = null;
        old.dispose();
        if (old.getParent() instanceof ViewGroup) ((ViewGroup) old.getParent()).removeView(old);
        pageHost.setVisibility(View.VISIBLE);
        if (glassBar != null) glassBar.setVisibility(View.VISIBLE);
        if (serverSwitcher != null) serverSwitcher.setVisibility((tvMode||TAB_HOME.equals(current)) ? View.VISIBLE : View.GONE);
        syncSearchButton();
        if(tvMode&&tvRail!=null){
            tvRail.select(current);
            View back=searchReturnKey==null?searchReturnFocus:TvHomeFocus.findByKey(pageHost,searchReturnKey);
            if(back==null||!back.isShown()||!back.isEnabled()||!back.requestFocus())tvRail.focusSelected();
        }
        searchReturnFocus=null;searchReturnKey=null;
    }
    private String activeServer(){
        String remembered=store.setting("last_server_id","");List<Server> all=store.servers();
        for(Server server:all)if(server.id.equals(remembered))return remembered;
        return all.isEmpty()?"":all.get(0).id;
    }
    private void switchServerInPlace(String id){switchServerInPlace(id,true);}
    /** Server selection persists here; the caller owns the single current-page refresh. */
    private void switchServerInPlace(String id,boolean refreshHome){
        Server visited=store.server(id);if(visited==null)return;
        visited.lastVisitedAt=System.currentTimeMillis();store.putServer(visited);
        try{store.mergeSettings(new org.json.JSONObject().put("last_server_id",id));}catch(Exception ignored){}
        if(home!=null&&refreshHome){home.setActive(TAB_HOME.equals(current));home.reload();}
        if(serverSwitcher!=null)serverSwitcher.refresh();
        if(connections!=null&&connections.failed(id))connections.retry(id);
    }
    private void onServerConnectionChanged(String id,int state){
        if(isFinishing()||isDestroyed())return;
        if(serverSwitcher!=null)serverSwitcher.refresh();
        if(serversPage!=null&&TAB_SERVERS.equals(current))serversPage.refreshConnections();
        if(state==ServerConnections.READY&&id.equals(activeServer())){
            if(TAB_HOME.equals(current)&&home!=null)home.reload();
            else if(TAB_FAV.equals(current)&&watch!=null)watch.reload();
        }
    }

    /**
     * Launch a specific item by id on the active server:
     * {@code adb shell am start -n <pkg>/com.yamada.embypocket.MainActivity --es bp_play <itemId>}
     * Handy for checking one file (codec, resolution, subtitles) without walking the UI.
     */
    private void applyPlayIntent(android.content.Intent it) {
        if (it == null) return;
        String raw = it.getStringExtra("bp_play");
        if (raw == null || raw.trim().isEmpty()) return;
        it.removeExtra("bp_play");
        final String itemId = raw.trim();
        if (shellRef == null) return;
        shellRef.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            Server s = store.server(activeServer());
            if (s != null) Playback.start(this, s, itemId, "", 0);
        }, 700);
    }

    @Override public void play(String serverId, String itemId, String name, long positionTicks) {
        Server s = store.server(serverId);
        if (s == null) return;
        Playback.start(this, s, itemId, name, positionTicks);
    }

    void toastMsg(String m) {
        android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show();
    }

    /** Container guess for the proxy / FileProvider path. */
    static String guessMime(String url) {
        return Playback.guessMime(url);
    }

    // --------------------------------------------- ServersPage.ViewGroupHost

    private FrameLayout overlayLayer;

    @Override public void attach(android.view.View v) {
        if (overlayLayer == null) {
            overlayLayer = new FrameLayout(this);
            ((android.view.ViewGroup) findViewById(android.R.id.content)).addView(overlayLayer,
                    new FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if(Boolean.TRUE.equals(v.getTag("server.editor.fullscreen".hashCode()))){
            pageHost.setVisibility(View.INVISIBLE);
            // The TV shell has no glass chrome at all; both fields are null there.
            if (glassBar != null) glassBar.setVisibility(View.INVISIBLE);
            if (searchButton != null) searchButton.setVisibility(View.INVISIBLE);
            if(serverSwitcher!=null)serverSwitcher.setVisibility(View.INVISIBLE);
        }
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT);
        // TV editors occupy the content rectangle below the top navigation.
        if(tvMode){vlp.topMargin=topInsetPx+Ui.dp(this,12)+TvRail.preferredHeight(this)+Ui.dp(this,12);vlp.leftMargin=leftInsetPx;vlp.rightMargin=rightInsetPx;vlp.bottomMargin=navInsetPx;}
        overlayLayer.addView(v, vlp);

        UiStyle.applyTree(v, "servers");
    }

    @Override public void detach(android.view.View v) {
        if(Boolean.TRUE.equals(v.getTag("server.editor.fullscreen".hashCode()))){
            pageHost.setVisibility(View.VISIBLE);
            if (glassBar != null) glassBar.setVisibility(View.VISIBLE);
            syncSearchButton();
            if(serverSwitcher!=null)serverSwitcher.setVisibility((tvMode||TAB_HOME.equals(current))?View.VISIBLE:View.GONE);
        }
        if (overlayLayer != null) {
            overlayLayer.removeView(v);
            if (overlayLayer.getChildCount() == 0) {
                ((android.view.ViewGroup) findViewById(android.R.id.content)).removeView(overlayLayer);
                overlayLayer = null;
            }
        }
    }
}
