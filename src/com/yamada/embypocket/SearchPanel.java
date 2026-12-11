package com.yamada.embypocket;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Standalone search surface. Only the three small controls refract the home background. */
public final class SearchPanel extends FrameLayout {
    public static final int REQ_PHONE_SEARCH = 0x5343;
    private final LanSearchPairing.Attempt phoneSearch = new LanSearchPairing.Attempt();
    private final Store store;
    private final String currentServerId;
    private final Runnable close;
    private final boolean television;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(3, 3, 0, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<Runnable>(), r -> { Thread t = new Thread(r, "emby-search"); t.setDaemon(true); return t; });
    private final List<Future<?>> pending = new ArrayList<>();
    private final View fallback;
    private final LinearLayout content;
    private final Glass.Panel backButton, scopeBar, searchField;
    private final ImageView backIcon, fieldIcon, idleSymbol;
    private final TextView title, allButton, currentButton, status;
    private final ProgressBar loading;
    private final EditText input;
    private final TvSearchGrid grid;
    private final LinearLayout inputRow, historyWrap, historyRow;
    private final HorizontalScrollView historyScroll;
    private final TextView historyTitle, historyClear, clearButton, submitButton, phoneSearchButton;
    private final ResultAdapter adapter = new ResultAdapter();
    private final Rect visibleFrame = new Rect();
    private final int[] windowPosition = new int[2];
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener legacyKeyboardLayout = () -> {
        if (isAttachedToWindow() && getHeight() > 0) applySafeArea(getHeight(), getWidth());
    };
    private int safeTop, safeBottom, safeLeft, safeRight, imeBottom;
    private View requestedBackdrop;
    private SearchData.Ticket ticket;
    private SearchData.State state;
    private long generation;
    private String query = "";
    private String renderedQuery;
    private boolean currentOnly, open, disposed, imeShown;
    private TvSearchFocus.State pendingFocus, focusRestore;
    private String pendingFocusQuery;
    private final Runnable debounce = () -> begin();
    private final Runnable accountWatch = new Runnable() {
        @Override public void run() {
            if (!open || disposed) return;
            if (ticket != null && !valid(ticket)) accountsChanged();
            main.postDelayed(this, 1000);
        }
    };

    public SearchPanel(Context context, Store store, String currentServerId, Runnable close) {
        super(context);
        this.store = store; this.currentServerId = currentServerId == null ? "" : currentServerId; this.close = close;
        television = TvUi.isTv(context);
        UiStyle.protect(this);
        setClickable(true);
        if (television) {
            // The input, not this container, owns the first focus stop on a TV.
            setFocusable(false);
            setFocusableInTouchMode(false);
        } else {
            setFocusableInTouchMode(true);
        }
        setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);

        fallback = new View(context);
        fallback.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(fallback, new FrameLayout.LayoutParams(-1, -1));
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        if (television) content.setClipChildren(false);
        addView(content, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        if (television) header.setClipChildren(false);
        content.addView(header, new LinearLayout.LayoutParams(-1, television ? TvSearchLayout.headerHeight(context) : dp(46)));
        backButton = lens();
        backIcon = icon(new ControlGlyph());
        int backSide = television ? TvSearchLayout.backSize(context) : dp(46);
        backButton.addView(backIcon, new FrameLayout.LayoutParams(television ? dp(28) : dp(22), television ? dp(28) : dp(22), Gravity.CENTER));
        backButton.setContentDescription("返回"); backButton.setFocusable(true);
        backButton.setOnClickListener(v -> requestClose());
        header.addView(backButton, new LinearLayout.LayoutParams(backSide, -1));
        phoneSearchButton = television ? action("手机扫码", false) : null;
        if (phoneSearchButton != null) {
            phoneSearchButton.setSingleLine(true);
            phoneSearchButton.setContentDescription("手机扫码输入搜索词");
            LinearLayout.LayoutParams phoneLp = new LinearLayout.LayoutParams(dp(148), -1);
            phoneLp.setMarginStart(dp(12));
            header.addView(phoneSearchButton, phoneLp);
            phoneSearchButton.setOnClickListener(v -> openPhoneSearch());
        }
        addHeaderSpacer(header);
        scopeBar = lens();
        LinearLayout scopes = new LinearLayout(context);
        scopes.setGravity(Gravity.CENTER_VERTICAL); scopes.setPadding(dp(6), dp(3), dp(6), dp(3));
        scopeBar.addView(scopes, new FrameLayout.LayoutParams(-1, -1));
        allButton = filter("全部服", false); currentButton = filter("当前服", true);
        scopes.addView(allButton, new LinearLayout.LayoutParams(0, -1, 1f));
        scopes.addView(currentButton, new LinearLayout.LayoutParams(0, -1, 1f));
        header.addView(scopeBar, new LinearLayout.LayoutParams(television ? dp(252) : dp(152), -1));

        title = text("搜索", television ? 32 : 26, Ui.TEXT);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.topMargin = dp(television ? 16 : 12); titleLp.bottomMargin = dp(television ? 12 : 10);
        content.addView(title, titleLp);

        FrameLayout body = new FrameLayout(context);
        grid = new TvSearchGrid(context);
        grid.setHorizontalSpacing(television ? TvSearchLayout.horizontalGap(context) : dp(12));
        grid.setVerticalSpacing(television ? TvSearchLayout.verticalGap(context) : dp(14));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH); grid.setNumColumns(3);
        grid.setClipToPadding(false); grid.setPadding(0, dp(television ? 10 : 2), 0, dp(television ? 20 : 8));
        grid.setSelector(android.R.color.transparent); grid.setVerticalScrollBarEnabled(false);
        grid.setAdapter(adapter); grid.setVisibility(INVISIBLE);
        if (television) {
            body.setClipChildren(false);
            grid.setClipChildren(false);
            grid.setFocusable(false);
            grid.setFocusableInTouchMode(false);
            grid.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        } else {
            grid.setOnItemClickListener((parent, view, position, id) -> {
                if (position >= 0 && position < adapter.rows.size()) choose(adapter.rows.get(position));
            });
        }
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int scrollState) {
                if (scrollState == SCROLL_STATE_TOUCH_SCROLL) hideIme();
            }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) {}
        });
        body.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        idleSymbol = icon(new LucideNavGlyph(LucideNavGlyph.SEARCH, 1.32f));
        int idleSide = television ? dp(88) : dp(68);
        body.addView(idleSymbol, new FrameLayout.LayoutParams(idleSide, idleSide, Gravity.CENTER));
        loading = new ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
        loading.setVisibility(GONE); loading.setContentDescription("正在搜索");
        int loadingSide = television ? dp(32) : dp(24);
        body.addView(loading, new FrameLayout.LayoutParams(loadingSide, loadingSide, Gravity.CENTER));
        status = text("", television ? 17 : 14, Ui.TEXT_DIM); status.setGravity(Gravity.CENTER);
        status.setVisibility(GONE);
        body.addView(status, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        if (!television) content.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));

        inputRow = new LinearLayout(context); inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setClipChildren(false);
        searchField = lens();
        if (!television) searchField.setOnClickListener(v -> focusSearch());
        else searchField.setFocusable(false);
        LinearLayout fieldRow = new LinearLayout(context); fieldRow.setGravity(Gravity.CENTER_VERTICAL);
        searchField.addView(fieldRow, new FrameLayout.LayoutParams(-1, -1));
        fieldIcon = icon(new LucideNavGlyph(LucideNavGlyph.SEARCH, 1.7f));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(television ? 25 : 21), dp(television ? 25 : 21));
        iconLp.setMarginStart(dp(television ? 20 : 17)); iconLp.setMarginEnd(dp(television ? 12 : 10));
        fieldRow.addView(fieldIcon, iconLp);
        input = new EditText(context);
        input.setTextSize(television ? TvSearchLayout.inputSize(context) : 15);
        input.setIncludeFontPadding(false); input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(true); input.setHint("搜索电影、剧集…");
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setBackground(null); input.setPaddingRelative(0, 0, dp(television ? 10 : 12), 0);
        fieldRow.addView(input, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams fieldLp = new LinearLayout.LayoutParams(
                television ? 0 : -1, television ? TvSearchLayout.fieldHeight(context) : dp(56), television ? 1f : 0f);
        inputRow.addView(searchField, fieldLp);
        clearButton = television ? action("清除", false) : null;
        submitButton = television ? action("搜索", true) : null;
        if (television) {
            LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(TvSearchLayout.actionWidth(context), -1);
            clearLp.setMarginStart(dp(10));
            inputRow.addView(clearButton, clearLp);
            LinearLayout.LayoutParams submitLp = new LinearLayout.LayoutParams(TvSearchLayout.actionWidth(context), -1);
            submitLp.setMarginStart(dp(10));
            inputRow.addView(submitButton, submitLp);
            clearButton.setOnClickListener(v -> clearQuery());
            submitButton.setOnClickListener(v -> submit());
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                -1, television ? TvSearchLayout.fieldHeight(context) : dp(56));
        rowLp.topMargin = dp(television ? 14 : 9);
        content.addView(inputRow, rowLp);

        historyWrap = new LinearLayout(context);
        historyWrap.setOrientation(LinearLayout.VERTICAL);
        historyWrap.setClipChildren(false);
        historyWrap.setVisibility(GONE);
        LinearLayout historyHead = new LinearLayout(context);
        historyHead.setGravity(Gravity.CENTER_VERTICAL);
        historyHead.setClipChildren(false);
        historyTitle = text("最近搜索", television ? 16 : 13, Ui.TEXT_DIM);
        historyClear = actionSmall("清空");
        historyHead.addView(historyTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        historyHead.addView(historyClear, new LinearLayout.LayoutParams(-2, -2));
        historyWrap.addView(historyHead, new LinearLayout.LayoutParams(-1, dp(television ? 34 : 28)));
        historyScroll = new HorizontalScrollView(context);
        historyScroll.setHorizontalScrollBarEnabled(false);
        historyScroll.setFillViewport(false);
        historyScroll.setFocusable(false);
        historyScroll.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        historyScroll.setClipToPadding(false);
        historyScroll.setClipChildren(false);
        historyRow = new LinearLayout(context);
        historyRow.setOrientation(LinearLayout.HORIZONTAL);
        historyRow.setGravity(Gravity.CENTER_VERTICAL);
        historyRow.setClipChildren(false);
        historyScroll.addView(historyRow, new FrameLayout.LayoutParams(-2, -1));
        historyWrap.addView(historyScroll, new LinearLayout.LayoutParams(
                -1, television ? TvSearchLayout.historyHeight(context) : dp(46)));
        LinearLayout.LayoutParams historyLp = new LinearLayout.LayoutParams(-1, -2);
        historyLp.topMargin = dp(television ? 10 : 6);
        content.addView(historyWrap, historyLp);
        if (television) content.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        historyClear.setOnClickListener(v -> {
            TvSearchHistory.clear(getContext());
            refreshHistory();
            showBody(false, true, false, "");
            input.requestFocus();
        });

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (open && !disposed) schedule();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        input.setOnEditorActionListener((view, action, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
            if (action != EditorInfo.IME_ACTION_SEARCH && !enter) return false;
            if (open && !disposed && (!enter || event.getAction() == KeyEvent.ACTION_UP)) {
                submit();
            }
            return true;
        });
        if (television) {
            input.setOnClickListener(v -> focusSearch());
            input.setOnFocusChangeListener((view, focused) -> {
                paintSearchFocus();
                if (!focused) hideIme();
            });
            input.setOnKeyListener((view, keyCode, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                    if (!imeShown) { focusSearch(); return true; }
                    return false;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    View next = clearButton != null ? clearButton : grid;
                    return next != null && next.requestFocus();
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP)
                    return (phoneSearchButton == null ? backButton : phoneSearchButton).requestFocus();
                return false;
            });
            installTvFocus();
            grid.setUpTarget(input);
        }
        setInsets(Ui.statusBar(context), 0, 0, 0, 0);
        applyAppearance();
        refreshHistory();
        updateHistoryVisibility();
        setVisibility(GONE);
    }

    private void addHeaderSpacer(LinearLayout header) {
        View spacer = new View(getContext());
        spacer.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
    }

    void applyAppearance() {
        Theme theme = Theme.get();
        TvSearchFocus.State focusState = television ? TvSearchFocus.capture(this, grid) : null;
        for (Glass.Panel lens : new Glass.Panel[]{backButton, scopeBar, searchField}) lens.applyTheme(theme);
        fallback.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{WallContrast.over(Ui.BG, Ui.BG_ELEV, .55f), Ui.BG}));
        title.setTextSize(television ? Math.max(TvSearchLayout.titleSize(getContext()),
                Glass.bounded(theme.style.titleSize + 4f, 28f, 40f))
                : Glass.bounded(theme.style.titleSize + 2f, 22f, 38f));
        title.setTextColor(Ui.TEXT); title.setTypeface(UiStyle.typeface(getContext(), true));
        input.setTextColor(Ui.TEXT); input.setHintTextColor(Ui.TEXT_DIM);
        if (Build.VERSION.SDK_INT >= 29 && input.getTextCursorDrawable() != null) {
            Drawable cursor = input.getTextCursorDrawable().mutate();
            cursor.setTint(Ui.ACCENT); input.setTextCursorDrawable(cursor);
        }
        input.setTypeface(UiStyle.typeface(getContext(), false));
        backIcon.setColorFilter(Ui.ACCENT);
        fieldIcon.setColorFilter(Ui.TEXT_DIM);
        idleSymbol.setColorFilter(Ui.TEXT);
        idleSymbol.setAlpha(.30f);
        loading.setIndeterminateTintList(ColorStateList.valueOf(Ui.ACCENT));
        status.setTextColor(Ui.TEXT_DIM);
        if (television) {
            input.setTextSize(TvSearchLayout.inputSize(getContext()));
            status.setTextSize(TvSearchLayout.bodySize(getContext()));
            if (clearButton != null) {
                clearButton.setTextSize(TvSearchLayout.actionSize(getContext()));
                clearButton.setTextColor(Ui.TEXT);
            }
            if (submitButton != null) {
                submitButton.setTextSize(TvSearchLayout.actionSize(getContext()));
                submitButton.setTextColor(UiStyle.colorContrast(Ui.ACCENT));
            }
            if (phoneSearchButton != null) {
                phoneSearchButton.setTextSize(TvSearchLayout.actionSize(getContext()));
                phoneSearchButton.setTextColor(Ui.TEXT);
            }
            historyTitle.setTextColor(Ui.TEXT_DIM);
            historyClear.setTextColor(Ui.TEXT_DIM);
            paintSearchFocus();
            styleHistory();
        }
        updateScope();
        adapter.notifyDataSetChanged();
        if (television) restoreFocus(focusState);
        requestLayout();
    }

    public void show() {
        if (disposed) return;
        open = true; setVisibility(VISIBLE); bringToFront(); bindBackdrop();
        if (Theme.get().style.animations) {
            content.setAlpha(0f);
            content.setTranslationY(dp(18));
            content.animate().alpha(1f).translationY(0f).setDuration(240)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.85f, 0.25f, 1f)).start();
        }
        refreshHistory();
        if (television) {
            input.requestFocus();
            main.post(this::ensureTvFocus);
        } else {
            // Opening search is for browsing first. Only touching the field opens the keyboard.
            requestFocus();
        }
        main.removeCallbacks(accountWatch); main.postDelayed(accountWatch, 1000);
        schedule();
    }
    void searchAll(String term){if(!open||disposed||term==null||term.trim().isEmpty())return;currentOnly=false;updateScope();submitTerm(term.trim(),true,true);}

    private void openPhoneSearch() {
        if (!television || !open || disposed || phoneSearch.pending()) return;
        Activity host = activity(getContext());
        if (host == null) {
            showBody(false, false, false, "当前页面无法启动手机扫码");
            return;
        }
        hideIme();
        String session = phoneSearch.begin();
        try {
            LanConfigPairingActivity.openSearch(host, session, REQ_PHONE_SEARCH);
        } catch (RuntimeException error) {
            phoneSearch.cancel();
            showBody(false, false, false, "手机扫码页面启动失败，请重试");
            phoneSearchButton.requestFocus();
        }
    }

    /** Route the Activity result before MainActivity's document-picker URI checks. */
    public boolean onPhoneSearchResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_PHONE_SEARCH) return false;
        if (!television || !open || disposed || resultCode != Activity.RESULT_OK || data == null) {
            phoneSearch.cancel();
            if (television && open && !disposed) main.post(() -> phoneSearchButton.requestFocus());
            return true;
        }
        final String term;
        try {
            term = phoneSearch.consume(
                    data.getStringExtra(LanConfigPairingActivity.EXTRA_SEARCH_SESSION),
                    data.getStringExtra(LanConfigPairingActivity.EXTRA_SEARCH_QUERY));
        } catch (IllegalArgumentException invalid) {
            if (open && !disposed) main.post(() -> phoneSearchButton.requestFocus());
            return true;
        }
        if (term == null) return true;
        submitTerm(term, true, true);
        return true;
    }

    public boolean isOpen() { return open && !disposed; }
    public void collapse() {
        if (!open) return;
        open = false; phoneSearch.cancel(); invalidateQuery(); main.removeCallbacks(accountWatch);
        pendingFocus = null; pendingFocusQuery = null;
        hideIme(); input.clearFocus(); setVisibility(GONE);
    }
    public void dispose() {
        if (disposed) return;
        collapse(); disposed = true; workers.shutdownNow(); main.removeCallbacksAndMessages(null);
        requestedBackdrop = null; pendingFocus = null; focusRestore = null;
        backButton.setBackdrop(null); scopeBar.setBackdrop(null); searchField.setBackdrop(null);
    }

    void setInsets(int top, int bottom, int left, int right, int ime) {
        if (safeTop == top && safeBottom == bottom && safeLeft == left && safeRight == right && imeBottom == ime) return;
        safeTop = top; safeBottom = bottom; safeLeft = left; safeRight = right; imeBottom = ime;
        requestLayout();
    }

    /** Measure once against the visible window. Never subtract IME and nav separately. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = View.MeasureSpec.getSize(widthSpec), height = View.MeasureSpec.getSize(heightSpec);
        applySafeArea(height, width);
        int inner = Math.max(1, width - content.getPaddingLeft() - content.getPaddingRight());
        LinearLayout.LayoutParams scopeLp = (LinearLayout.LayoutParams) scopeBar.getLayoutParams();
        int phoneWidth = phoneSearchButton == null ? 0 : phoneSearchButton.getLayoutParams().width + dp(12);
        int scopeWidth = television ? TvSearchLayout.scopeWidth(getContext(), Math.max(1, inner - phoneWidth))
                : Math.min(dp(152), Math.max(1, inner - dp(52)));
        if (scopeLp.width != scopeWidth) { scopeLp.width = scopeWidth; scopeBar.setLayoutParams(scopeLp); }
        int gap = grid.getHorizontalSpacing();
        int cols = television ? TvSearchLayout.gridColumns(inner, gap, TvSearchLayout.minCardWidth(getContext()))
                : SearchFrameGeometry.columns(inner, gap, dp(96));
        if (grid.getNumColumns() != cols) grid.setNumColumns(cols);
        super.onMeasure(widthSpec, heightSpec);
    }

    private void applySafeArea(int height, int width) {
        int side = television ? TvLayout.pagePadding(getContext(), Math.max(1, width - safeLeft - safeRight))
                : dp(Glass.bounded(Theme.get().style.pagePadding, 14f, 28f));
        int overlap = bottomOverlap(height);
        boolean tight = height - safeTop - overlap < dp(television ? 250 : 215);
        int l = safeLeft + side, r = safeRight + side;
        int t = safeTop + dp(tight ? 4 : 12), b = overlap + dp(tight ? 6 : 12);
        int titleVisibility = tight ? GONE : VISIBLE;
        if (title.getVisibility() != titleVisibility) title.setVisibility(titleVisibility);
        if (l != content.getPaddingLeft() || t != content.getPaddingTop()
                || r != content.getPaddingRight() || b != content.getPaddingBottom()) content.setPadding(l, t, r, b);
    }

    private int bottomOverlap(int height) {
        if (!isAttachedToWindow()) return Math.max(safeBottom, imeBottom);
        getLocationOnScreen(windowPosition);
        int bottom = windowPosition[1] + height;
        if (Build.VERSION.SDK_INT >= 30) {
            Activity activity = activity(getContext());
            int fullBottom = activity == null ? bottom
                    : activity.getWindowManager().getCurrentWindowMetrics().getBounds().bottom;
            return SearchFrameGeometry.bottomOverlap(fullBottom, bottom, safeBottom, imeBottom);
        }
        getWindowVisibleDisplayFrame(visibleFrame);
        return visibleFrame.isEmpty() ? safeBottom : Math.max(0, bottom - visibleFrame.bottom);
    }

    private static Activity activity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    /** The visible homepage wallpaper/scrim or a safe local gradient. No scene that contains us. */
    public void setBackdrop(View source) { requestedBackdrop = source; bindBackdrop(); }
    private void bindBackdrop() {
        View source = requestedBackdrop;
        if (!safeBackdrop(source)) source = fallback;
        fallback.setVisibility(source == fallback ? VISIBLE : INVISIBLE);
        backButton.setBackdrop(source); scopeBar.setBackdrop(source); searchField.setBackdrop(source);
    }
    private boolean safeBackdrop(View source) {
        if (source == null || source == this) return false;
        for (ViewParent p = getParent(); p != null; p = p.getParent()) if (p == source) return false;
        for (ViewParent p = source.getParent(); p != null; p = p.getParent()) if (p == this) return false;
        return true;
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow(); bindBackdrop();
        if (Build.VERSION.SDK_INT < 30) getViewTreeObserver().addOnGlobalLayoutListener(legacyKeyboardLayout);
        if (open) { main.removeCallbacks(accountWatch); main.postDelayed(accountWatch, 1000); }
    }
    @Override protected void onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT < 30 && getViewTreeObserver().isAlive())
            getViewTreeObserver().removeOnGlobalLayoutListener(legacyKeyboardLayout);
        collapse(); super.onDetachedFromWindow();
    }
    @Override public void onRtlPropertiesChanged(int direction) {
        super.onRtlPropertiesChanged(direction);
        if (backIcon != null) backIcon.setScaleX(direction == LAYOUT_DIRECTION_RTL ? -1f : 1f);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (!television) return super.dispatchKeyEvent(event);
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (imeShown || imeVisibleNow()) {
                    hideIme();
                    input.requestFocus();
                } else {
                    requestClose();
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) return true;
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_CENTER
                && findFocus() == input && !imeShown) {
            focusSearch();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (television) {
            if (Build.VERSION.SDK_INT >= 30) {
                imeShown = insets.isVisible(WindowInsets.Type.ime());
            } else {
                int bottom = insets.getSystemWindowInsetBottom();
                int stable = Math.max(safeBottom, insets.getStableInsetBottom());
                if (bottom > stable + dp(96)) imeShown = true;
                else if (bottom <= stable + dp(2)) imeShown = false;
            }
        }
        return super.onApplyWindowInsets(insets);
    }

    private boolean imeVisibleNow() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsets insets = getRootWindowInsets();
            if (insets != null) return insets.isVisible(WindowInsets.Type.ime());
        }
        if (!isAttachedToWindow() || getRootView().getHeight() <= 0) return false;
        getWindowVisibleDisplayFrame(visibleFrame);
        if (visibleFrame.isEmpty()) return false;
        return getRootView().getHeight() - visibleFrame.bottom > dp(72);
    }

    private void ensureTvFocus() {
        if (!television || !open || disposed) return;
        View focus = findFocus();
        if (focus == null || focus == this) input.requestFocus();
    }

    private void requestClose() { if (close != null) close.run(); else collapse(); }
    private void focusSearch() {
        input.requestFocus();
        InputMethodManager ime = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (ime != null && input.isAttachedToWindow()) {
            ime.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            imeShown = true;
        }
        paintSearchFocus();
    }
    private void hideIme() {
        imeShown = false;
        if (input.getWindowToken() == null) return;
        InputMethodManager ime = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (ime != null) ime.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }
    private void paintSearchFocus() {
        if (!television || searchField == null) return;
        searchField.setForeground(input.isFocused()
                ? Ui.roundStroke(Color.TRANSPARENT, dp(32), Math.max(2, dp(3)), Ui.ACCENT) : null);
    }
    private int dp(float value) { return Ui.dp(getContext(), value); }
    private Glass.Panel lens() {
        Glass.Panel view = new Glass.Panel(getContext());
        view.setSurfaceRadius(100f); view.setClearDensity(.27f);
        return view;
    }
    private ImageView icon(Drawable glyph) {
        ImageView view = new ImageView(getContext());
        view.setScaleType(ImageView.ScaleType.FIT_CENTER); view.setImageDrawable(glyph);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }
    private TextView text(String value, int size, int color) {
        TextView text = new TextView(getContext()); text.setText(value); text.setTextSize(size); text.setTextColor(color);
        text.setGravity(Gravity.CENTER_VERTICAL | Gravity.START); text.setIncludeFontPadding(false);
        text.setTypeface(UiStyle.typeface(getContext(), false));
        return text;
    }
    private TextView filter(String label, boolean current) {
        TextView view = text(label, television ? 17 : 13, Ui.TEXT);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(4), 0, dp(4), 0);
        view.setMaxLines(1); view.setEllipsize(TextUtils.TruncateAt.END);
        view.setFocusable(true); view.setOnClickListener(v -> setScope(current));
        return view;
    }
    private TextView action(String label, boolean primary) {
        TextView view = text(label, television ? 17 : 14, primary ? UiStyle.colorContrast(Ui.ACCENT) : Ui.TEXT);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), 0, dp(14), 0);
        view.setMinWidth(dp(84));
        view.setFocusable(true);
        Drawable fill = Ui.round(primary ? Ui.ACCENT : Ui.CARD, dp(30));
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.alpha(Ui.TEXT, .16f)),
                fill, Ui.round(Color.WHITE, dp(30))));
        return view;
    }
    private TextView actionSmall(String label) {
        TextView view = text(label, television ? 15 : 12, Ui.TEXT_DIM);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(14), 0, dp(14), 0);
        view.setMinWidth(dp(64));
        view.setFocusable(true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.alpha(Ui.TEXT, .16f)),
                Ui.round(Ui.alpha(Ui.TEXT, .08f), dp(22)), Ui.round(Color.WHITE, dp(22))));
        return view;
    }

    private void installTvFocus() {
        TvSearchFocus.bind(backButton, "control:back");
        TvSearchFocus.bind(phoneSearchButton, "control:phone-search");
        TvSearchFocus.bind(allButton, "control:all");
        TvSearchFocus.bind(currentButton, "control:current");
        TvSearchFocus.bind(input, "control:input");
        TvSearchFocus.bind(clearButton, "control:clear");
        TvSearchFocus.bind(submitButton, "control:submit");
        TvSearchFocus.bind(historyClear, "control:history-clear");
        TvUi.decorate(backButton);
        TvUi.decorate(phoneSearchButton);
        TvUi.decorate(allButton);
        TvUi.decorate(currentButton);
        TvUi.decorate(clearButton);
        TvUi.decorate(submitButton);
        TvUi.decorate(historyClear);
        if (phoneSearchButton != null) {
            backButton.setNextFocusRightId(phoneSearchButton.getId());
            phoneSearchButton.setNextFocusLeftId(backButton.getId());
            phoneSearchButton.setNextFocusRightId(allButton.getId());
            phoneSearchButton.setNextFocusDownId(input.getId());
            allButton.setNextFocusLeftId(phoneSearchButton.getId());
            input.setNextFocusUpId(phoneSearchButton.getId());
            scopeBar.setNextFocusLeftId(phoneSearchButton.getId());
        }
        input.setNextFocusRightId(clearButton.getId());
        clearButton.setNextFocusLeftId(input.getId());
        clearButton.setNextFocusRightId(submitButton.getId());
        submitButton.setNextFocusLeftId(clearButton.getId());
        backButton.setNextFocusDownId(input.getId());
        allButton.setNextFocusDownId(input.getId());
        currentButton.setNextFocusDownId(input.getId());
    }

    private void setScope(boolean current) {
        if (currentOnly == current || disposed || current && currentServerId.isEmpty()) return;
        currentOnly = current; updateScope(); if (open) schedule();
    }
    private void updateScope() {
        currentButton.setEnabled(!currentServerId.isEmpty());
        paintScope(allButton, !currentOnly, "全部服务器");
        paintScope(currentButton, currentOnly, "当前服务器");
    }
    private void paintScope(TextView view, boolean selected, String label) {
        view.setSelected(selected);
        view.setTextColor(selected ? UiStyle.colorContrast(Ui.ACCENT)
                : view.isEnabled() ? Ui.TEXT : Ui.alpha(Ui.TEXT, .46f));
        view.setTypeface(UiStyle.typeface(getContext(), selected));
        view.setContentDescription(label);
        Drawable fill = Ui.round(selected ? Ui.ACCENT : Color.TRANSPARENT, dp(32));
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.alpha(Ui.TEXT, .16f)),
                fill, Ui.round(Color.WHITE, dp(32))));
    }

    private void refreshHistory() {
        if (!television || historyRow == null) return;
        historyRow.removeAllViews();
        List<String> terms = TvSearchHistory.load(getContext());
        for (int i = 0; i < terms.size(); i++) {
            final String term = terms.get(i);
            final int index = i;
            TextView chip = text(term, (int) TvSearchLayout.historySize(getContext()), Ui.TEXT);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(18), 0, dp(18), 0);
            chip.setMaxLines(1);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setMaxWidth(TvSearchLayout.chipMaxWidth(getContext()));
            chip.setFocusable(true);
            chip.setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.alpha(Ui.TEXT, .16f)),
                    Ui.round(Ui.alpha(Ui.CARD, .86f), dp(24)), Ui.round(Color.WHITE, dp(24))));
            chip.setContentDescription("搜索 " + term);
            TvSearchFocus.bind(chip, "recent:" + term);
            chip.setOnClickListener(v -> submitTerm(term, true, true));
            chip.setOnKeyListener((v, code, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN
                        || code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                int next = index + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                if (next < 0 || next >= historyRow.getChildCount()) return false;
                View target = historyRow.getChildAt(next);
                return target != null && target.requestFocus();
            });
            TvUi.decorate(chip);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, TvSearchLayout.chipHeight(getContext()));
            lp.setMarginEnd(dp(10));
            historyRow.addView(chip, lp);
        }
        historyClear.setVisibility(terms.isEmpty() ? GONE : VISIBLE);
        updateHistoryVisibility();
    }

    private void styleHistory() {
        if (!television || historyRow == null) return;
        historyTitle.setTextColor(Ui.TEXT_DIM);
        historyClear.setTextColor(Ui.TEXT_DIM);
        for (int i = 0; i < historyRow.getChildCount(); i++) {
            View child = historyRow.getChildAt(i);
            if (child instanceof TextView) {
                TextView chip = (TextView) child;
                chip.setTextColor(Ui.TEXT);
                chip.setTypeface(UiStyle.typeface(getContext(), false));
            }
        }
    }

    private void updateHistoryVisibility() {
        if (!television || historyWrap == null) {
            if (historyWrap != null) historyWrap.setVisibility(GONE);
            return;
        }
        boolean show = open && !disposed && input.getText().toString().trim().isEmpty()
                && historyRow.getChildCount() > 0;
        int visibility = show ? VISIBLE : GONE;
        if (historyWrap.getVisibility() != visibility) historyWrap.setVisibility(visibility);
        if (show) idleSymbol.setVisibility(GONE);
    }

    private List<Server> snapshots() {
        List<Server> result = new ArrayList<>(); Set<String> ids = new LinkedHashSet<>();
        for (Server server : store.servers()) {
            if (Vault.hidden(server)) continue;
            if (server.id == null || server.id.isEmpty() || !server.signedIn() || server.userId == null || server.userId.isEmpty()) continue;
            if (currentOnly && !currentServerId.equals(server.id)) continue;
            if (ids.add(server.id)) result.add(Server.fromJson(server.toJson()));
        }
        return result;
    }
    private Map<String, String> identities(List<Server> servers) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Server server : servers) result.put(server.id, ServerConnections.identity(server));
        return result;
    }
    private boolean valid(SearchData.Ticket candidate) {
        return candidate != null && ticket == candidate && open && !disposed
                && candidate.matches(generation, query, identities(snapshots()));
    }
    private void invalidateQuery() {
        if (television && query.equals(input.getText().toString().trim())) {
            TvSearchFocus.State state = TvSearchFocus.capture(this, grid);
            if (state != null) { pendingFocus = state; pendingFocusQuery = query; }
        }
        generation++; ticket = null; state = null; main.removeCallbacks(debounce);
        for (Future<?> future : pending) future.cancel(true);
        pending.clear(); workers.purge();
        adapter.set(Collections.<SearchData.Source>emptyList());
    }
    private void schedule() {
        invalidateQuery(); query = input.getText().toString().trim();
        showBody(false, query.isEmpty(), false, "");
        updateHistoryVisibility();
        if (!query.isEmpty()) main.postDelayed(debounce, 350);
    }
    private void accountsChanged() {
        if (!open || disposed) return;
        schedule();
    }
    private void begin() {
        if (!open || disposed) return;
        query = input.getText().toString().trim(); if (query.isEmpty()) return;
        final List<Server> servers = snapshots();
        final SearchData.Ticket attempt = new SearchData.Ticket(generation, query, identities(servers)); ticket = attempt;
        final SearchData.Batch batch = new SearchData.Batch(servers);
        render(attempt, batch.snapshot());
        for (Server snapshot : servers) {
            pending.add(workers.submit(() -> {
                if (Thread.currentThread().isInterrupted()) return;
                SearchData.Page page;
                try { page = SearchData.search(snapshot, attempt.query); }
                catch (Exception ignored) { page = SearchData.failure(snapshot, "搜索失败，请稍后重试"); }
                final SearchData.State update = batch.accept(page);
                if (Thread.currentThread().isInterrupted() || workers.isShutdown()) return;
                main.post(() -> {
                    if (ticket != attempt || generation != attempt.generation || !open || disposed) return;
                    if (!valid(attempt)) { accountsChanged(); return; }
                    render(attempt, update);
                });
            }));
        }
    }

    private void showBody(boolean results, boolean idle, boolean busy, String issue) {
        grid.setVisibility(results ? VISIBLE : INVISIBLE);
        boolean idleVisible = idle && !(television && historyWrap != null && historyWrap.getVisibility() == VISIBLE);
        idleSymbol.setVisibility(idleVisible ? VISIBLE : GONE);
        loading.setVisibility(busy ? VISIBLE : GONE);
        status.setText(issue);
        status.setVisibility(issue.isEmpty() ? GONE : VISIBLE);
    }

    private void render(SearchData.Ticket attempt, SearchData.State update) {
        if (!valid(attempt) || state != null && update.revision < state.revision) return;
        state = update;
        boolean sameQuery = attempt.query.equals(renderedQuery);
        TvSearchFocus.State focusState = television && sameQuery ? TvSearchFocus.capture(this, grid) : null;
        if (television && pendingFocus != null && attempt.query.equals(pendingFocusQuery)) {
            if (focusState == null || !focusState.gridFocused) focusState = pendingFocus;
        }
        // Same film from two servers remains two selectable cards.
        List<SearchData.Source> rows = new ArrayList<>();
        for (SearchData.Group group : update.groups) rows.addAll(group.sources);
        adapter.set(rows);
        renderedQuery = attempt.query;
        if (television && !sameQuery) grid.setSelection(0);
        updateHistoryVisibility();
        if (!rows.isEmpty()) {
            showBody(true, false, false, "");
            if (television) restoreFocus(focusState);
            pendingFocus = null; pendingFocusQuery = null;
            return;
        }
        if (!update.finished) {
            showBody(false, false, true, "");
            return;
        }
        if (television && !sameQuery) grid.setSelection(0);
        pendingFocus = null; pendingFocusQuery = null;
        String issue = update.expected == 0 ? (currentOnly ? "当前服未登录" : "暂无已登录服务器")
                : update.failures == update.expected ? "暂时搜不到，请重试"
                : update.failures > 0 ? "未找到结果，部分服务器未响应" : "未找到结果";
        showBody(false, false, false, issue);
        if (television && findFocus() == null) input.requestFocus();
    }

    private void restoreFocus(TvSearchFocus.State state) {
        if (!television || state == null) return;
        if (focusRestore != null) focusRestore.cancelled = true;
        focusRestore = state;
        int position = state.key == null ? -1 : adapter.positionOfKey(state.key);
        TvSearchFocus.restore(this, grid, state, position);
    }

    private void submit() {
        if (!open || disposed) return;
        String term = input.getText().toString().trim();
        if (term.isEmpty()) {
            refreshHistory();
            updateHistoryVisibility();
            input.requestFocus();
            return;
        }
        submitTerm(term, true, false);
    }

    private void submitTerm(String term, boolean remember, boolean focusInput) {
        if (!open || disposed || term == null || term.trim().isEmpty()) return;
        String value = term.trim();
        if (remember && television) TvSearchHistory.remember(getContext(), value);
        input.setText(value); input.setSelection(input.length());
        invalidateQuery(); begin(); hideIme();
        refreshHistory(); updateHistoryVisibility();
        if (focusInput && television) input.requestFocus();
    }

    private void clearQuery() {
        if (!open || disposed) return;
        input.setText(""); input.setSelection(0);
        query = ""; invalidateQuery();
        showBody(false, true, false, "");
        refreshHistory(); updateHistoryVisibility();
        input.requestFocus();
    }

    private void choose(SearchData.Source source) {
        final SearchData.Ticket attempt = ticket;
        if (!valid(attempt)) { accountsChanged(); return; }
        hideIme();
        openSource(attempt, source);
    }

    private void openSource(SearchData.Ticket attempt, SearchData.Source source) {
        if (!valid(attempt)) { accountsChanged(); return; }
        Server live = store.server(source.serverId);
        if (live == null || !ServerConnections.identity(live).equals(attempt.accounts.get(source.serverId))) { accountsChanged(); return; }
        DetailActivity.open(getContext(), source.serverId, source.itemId, source.name);
    }

    private String sourceKey(SearchData.Source source) {
        return "result:" + source.serverId + ":" + source.itemId;
    }

    private final class ResultAdapter extends BaseAdapter {
        private List<SearchData.Source> rows = Collections.emptyList();
        void set(List<SearchData.Source> input) { rows = input; notifyDataSetChanged(); }
        int positionOfKey(String key) {
            if (key == null) return -1;
            for (int i = 0; i < rows.size(); i++) if (key.equals(sourceKey(rows.get(i)))) return i;
            return -1;
        }
        @Override public int getCount() { return rows.size(); }
        @Override public SearchData.Source getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Card card;
            if (convertView == null) { card = new Card(); convertView = card.root; convertView.setTag(card); }
            else card = (Card) convertView.getTag();
            card.bind(getItem(position));
            return convertView;
        }
    }

    private final class Card {
        final LinearLayout root = new LinearLayout(getContext());
        final ImageView poster = new ImageView(getContext()) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                float ratio = Glass.bounded(Theme.get().style.posterAspect, 1.25f, 1.8f);
                setMeasuredDimension(width, Math.max(1, Math.round(width * ratio)));
            }
        };
        final TextView name = text("", television ? Math.round(TvSearchLayout.cardNameSize(getContext())) : 13, Ui.TEXT);
        final TextView meta = text("", television ? Math.round(TvSearchLayout.cardMetaSize(getContext())) : 11, Ui.TEXT_DIM);
        final TextView sourceLabel = text("", television ? Math.round(TvSearchLayout.cardMetaSize(getContext())) : 11, Ui.ACCENT);
        SearchData.Source source;
        Card() {
            root.setOrientation(LinearLayout.VERTICAL);
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            float radius = dp(Glass.bounded(Theme.get().style.cardRadius, 10f, 26f));
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.setBackground(Ui.roundStroke(WallContrast.over(Ui.CARD, Ui.ACCENT, .07f), radius, Math.max(1, dp(0.7f)), Ui.alpha(Ui.TEXT, 0.08f)));
            poster.setClipToOutline(true);
            poster.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(poster, new LinearLayout.LayoutParams(-1, -2));
            name.setTypeface(UiStyle.typeface(getContext(), true));
            for (TextView label : new TextView[]{name, meta, sourceLabel}) {
                label.setMaxLines(1); label.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(label == name ? 7 : 3);
                root.addView(label, lp);
            }
            root.setForeground(new RippleDrawable(ColorStateList.valueOf(Ui.alpha(Ui.TEXT, .12f)),
                    null, Ui.round(Color.WHITE, radius)));
            if (television) {
                root.setFocusable(true);
                root.setClickable(true);
                root.setOnClickListener(v -> {
                    SearchData.Source current = source;
                    if (current != null) choose(current);
                });
                TvUi.decorate(root);
            }
        }
        void bind(SearchData.Source value) {
            source = value;
            String kind = "Movie".equals(value.type) ? "电影" : "剧集";
            name.setText(value.name.isEmpty() ? "未命名" : value.name);
            meta.setText(value.year > 0 ? value.year + " · " + kind : kind);
            sourceLabel.setText(value.serverName);
            root.setContentDescription(name.getText() + "，" + meta.getText() + "，" + value.serverName);
            if (television) TvSearchFocus.bind(root, sourceKey(value));
            poster.setTag("imgloader_req".hashCode(), null); poster.setImageDrawable(null);
            if (valid(ticket) && !value.imageTag.isEmpty()) {
                Server snapshot = value.serverSnapshot();
                String url = EmbyApi.imageUrl(snapshot, value.itemId, "Primary", value.imageTag, 240);
                ImgLoader.load(url, EmbyApi.headers(snapshot, false), 240, poster);
            }
        }
    }

    private static final class ControlGlyph extends Drawable {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        ControlGlyph() {
            ink.setColor(Color.WHITE); ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(2f);
            ink.setStrokeCap(Paint.Cap.ROUND); ink.setStrokeJoin(Paint.Join.ROUND);
            path.moveTo(15, 4.5f); path.lineTo(7.5f, 12); path.lineTo(15, 19.5f);
        }
        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            int save = canvas.save(); canvas.translate(b.left, b.top);
            canvas.scale(b.width() / 24f, b.height() / 24f);
            canvas.drawPath(path, ink); canvas.restoreToCount(save);
        }
        @Override public void setAlpha(int alpha) { ink.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { ink.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
