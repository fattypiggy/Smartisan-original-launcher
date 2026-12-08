package com.smartisanos.launcher.compat;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ScrollView;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/**
 * Edge-to-edge system bars for the separate settings Activity (targetSdk 35+).
 *
 * <p>Since targetSdk 35 the window always draws behind the status and navigation bars and the
 * bar colors are ignored. The settings pages were written for a window that stopped at the bars:
 * pages built in code have no inset handling and their title slid under the status bar, while
 * XML pages padded themselves with fitsSystemWindows and left a flat strip above the gesture
 * handle.
 *
 * <p>The content frame now owns the system bar insets for every page it hosts. The top keeps the
 * previous look (status bar painted with the content background plus the user's extra settings
 * spacing). The bottom follows the platform style: a vertical scroller that reaches the bottom
 * edge scrolls behind the transparent navigation bar and gets matching bottom padding, so the last
 * row still clears the handle. Pages whose bottom edge is anything else are padded instead.
 */
public final class EdgeToEdgeCompat {
    private static final WeakHashMap<View, Host> HOSTS = new WeakHashMap<View, Host>();

    private EdgeToEdgeCompat() {}

    /**
     * Idempotent; safe to call each time a settings page is shown. {@code statusBarColor} paints
     * the status bar area, which the window no longer colors itself on API 35+.
     */
    public static void install(Activity activity, int statusBarColor) {
        if (activity == null || Build.VERSION.SDK_INT < 30) return;
        Window window = activity.getWindow();
        if (window == null) return;
        window.setDecorFitsSystemWindows(false);
        // Ignored on API 35+ (always transparent); keeps API 30-34 devices consistent.
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setStatusBarContrastEnforced(false);
        window.setNavigationBarContrastEnforced(false);
        View decor = window.getDecorView();
        // Settings pages are light; keep the gesture handle and 3-button icons dark.
        int flags = decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (decor.getSystemUiVisibility() != flags) decor.setSystemUiVisibility(flags);
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        if (content.getBackground() == null) content.setBackgroundColor(statusBarColor);
        host((ViewGroup) content);
    }

    /**
     * Pads {@code container} by the system bar and cutout insets while its parent keeps drawing
     * behind the bars. Used by the translucent search page: {@code backgroundRoot} keeps its
     * background inside the bars and paints the bar areas with {@code barColor}, which replaces
     * the white window bar colors that API 35+ ignores. IME insets are left to the window's
     * adjustNothing mode as before.
     */
    public static void padForSystemBars(View container, final View backgroundRoot,
            final int barColor) {
        if (container == null || Build.VERSION.SDK_INT < 30) return;
        final Drawable base = backgroundRoot == null ? null : backgroundRoot.getBackground();
        container.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            private Insets applied;

            @Override public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                if (bars.equals(applied)) return WindowInsets.CONSUMED;
                applied = bars;
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                if (backgroundRoot != null) {
                    if (base == null) {
                        backgroundRoot.setBackgroundColor(barColor);
                    } else {
                        LayerDrawable layers = new LayerDrawable(new Drawable[] {
                                new ColorDrawable(barColor), base});
                        layers.setLayerInset(1, bars.left, bars.top, bars.right, bars.bottom);
                        backgroundRoot.setBackground(layers);
                    }
                }
                return WindowInsets.CONSUMED;
            }
        });
        container.requestApplyInsets();
    }

    /** Window flags for an edge-to-edge window with light (dark-icon) system bars. */
    public static void prepareLightWindow(Window window) {
        if (window == null || Build.VERSION.SDK_INT < 30) return;
        window.setDecorFitsSystemWindows(false);
        window.setStatusBarContrastEnforced(false);
        window.setNavigationBarContrastEnforced(false);
    }

    /** Extra space above the page, in addition to the status bar inset. */
    public static boolean setTopSpacing(Activity activity, int spacing) {
        if (activity == null || Build.VERSION.SDK_INT < 30) return false;
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return false;
        Host host = host((ViewGroup) content);
        int value = Math.max(0, spacing);
        if (host.topSpacing != value) {
            host.topSpacing = value;
            host.applyPadding();
        }
        return true;
    }

    private static Host host(ViewGroup content) {
        synchronized (HOSTS) {
            Host host = HOSTS.get(content);
            if (host == null) {
                host = new Host(content);
                HOSTS.put(content, host);
                host.attach();
            }
            return host;
        }
    }

    private static final class Host implements View.OnApplyWindowInsetsListener,
            ViewTreeObserver.OnGlobalLayoutListener {
        private final WeakReference<ViewGroup> contentRef;
        private final WeakHashMap<View, Page> pages = new WeakHashMap<View, Page>();
        int topSpacing;
        private int left;
        private int top;
        private int right;
        private int bottom;
        private boolean imeVisible;

        Host(ViewGroup content) {
            contentRef = new WeakReference<ViewGroup>(content);
        }

        void attach() {
            ViewGroup content = contentRef.get();
            if (content == null) return;
            content.setOnApplyWindowInsetsListener(this);
            content.getViewTreeObserver().addOnGlobalLayoutListener(this);
            content.requestApplyInsets();
        }

        @Override public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            left = bars.left;
            top = bars.top;
            right = bars.right;
            // The settings window used adjustResize: keep content above the keyboard.
            int ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
            imeVisible = ime > bars.bottom;
            bottom = Math.max(bars.bottom, ime);
            applyPadding();
            fitPages();
            // Pages must not apply the same insets again through fitsSystemWindows.
            return WindowInsets.CONSUMED;
        }

        @Override public void onGlobalLayout() {
            fitPages();
        }

        void applyPadding() {
            ViewGroup content = contentRef.get();
            if (content == null) return;
            int newTop = top + topSpacing;
            if (content.getPaddingLeft() != left || content.getPaddingTop() != newTop
                    || content.getPaddingRight() != right || content.getPaddingBottom() != 0) {
                content.setPadding(left, newTop, right, 0);
            }
        }

        private void fitPages() {
            ViewGroup content = contentRef.get();
            if (content == null) return;
            int contentBottom = content.getHeight() - content.getPaddingBottom();
            for (int i = 0; i < content.getChildCount(); i++) {
                View child = content.getChildAt(i);
                Page page = pages.get(child);
                if (page == null) {
                    page = new Page(child);
                    pages.put(child, page);
                }
                // Only a page that reaches the bottom edge can sit behind the navigation bar.
                page.fit(child.getBottom() >= contentBottom - 2 ? bottom : 0, imeVisible);
            }
        }
    }

    /** Bottom inset placement for one page root; remembers the paddings it changed. */
    private static final class Page {
        private final WeakReference<View> rootRef;
        private final int rootPaddingBottom;
        private WeakReference<View> scrollerRef;
        private int scrollerPaddingBottom;
        private boolean scrollerClipToPadding;

        Page(View root) {
            rootRef = new WeakReference<View>(root);
            rootPaddingBottom = root.getPaddingBottom();
        }

        /**
         * {@code resize}: the keyboard is up. Pad the page root like adjustResize did, so a
         * scroller shrinks and keeps its focused field in view instead of scrolling it behind
         * the keyboard.
         */
        void fit(int inset, boolean resize) {
            View root = rootRef.get();
            if (root == null) return;
            if (root.getWidth() == 0 || root.getHeight() == 0) return;
            View scroller = null;
            boolean padRoot = false;
            if (inset > 0 && resize) {
                padRoot = true;
            } else if (inset > 0 && isVerticalScroller(root)) {
                scroller = root;
            } else if (inset > 0 && root instanceof ViewGroup) {
                Search search = new Search();
                search.run((ViewGroup) root, root.getHeight() - root.getPaddingBottom());
                scroller = search.blocked ? null : search.scroller;
                // No vertical scroller at the bottom edge: keep the page above the bar. Padding
                // moves only the children; the page background still reaches the screen edge.
                padRoot = scroller == null;
            } else if (inset > 0) {
                padRoot = true;
            }
            View previous = scrollerRef == null ? null : scrollerRef.get();
            if (previous != null && previous != scroller) {
                setBottomPadding(previous, scrollerPaddingBottom);
                if (previous instanceof ViewGroup) {
                    ((ViewGroup) previous).setClipToPadding(scrollerClipToPadding);
                }
                scrollerRef = null;
            }
            if (scroller != null) {
                if (scrollerRef == null) {
                    scrollerRef = new WeakReference<View>(scroller);
                    scrollerPaddingBottom = scroller.getPaddingBottom();
                    scrollerClipToPadding = !(scroller instanceof ViewGroup)
                            || ((ViewGroup) scroller).getClipToPadding();
                }
                setBottomPadding(scroller, scrollerPaddingBottom + inset);
                if (scroller instanceof ViewGroup) ((ViewGroup) scroller).setClipToPadding(false);
            }
            if (scroller != root) setBottomPadding(root, rootPaddingBottom + (padRoot ? inset : 0));
        }
    }

    /**
     * Walks the views touching the bottom of the page. The page can extend behind the navigation
     * bar only when such a chain ends in a vertical scroller and no other leaf view touches the
     * bottom edge.
     */
    private static final class Search {
        View scroller;
        boolean blocked;

        void run(ViewGroup group, int contentBottom) {
            for (int i = 0; i < group.getChildCount() && !blocked; i++) {
                View child = group.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE || child.getHeight() <= 0
                        || child.getAlpha() <= 0f) continue;
                if (child.getBottom() < contentBottom - 2) continue;
                if (isVerticalScroller(child)) {
                    if (scroller == null) scroller = child;
                } else if (child instanceof ViewGroup && !(child instanceof AdapterView)) {
                    ViewGroup nested = (ViewGroup) child;
                    run(nested, nested.getHeight() - nested.getPaddingBottom());
                } else {
                    blocked = true;
                }
            }
        }
    }

    private static boolean isVerticalScroller(View view) {
        if (view instanceof ScrollView || view instanceof AbsListView) return true;
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            String name = type.getName();
            if (name.endsWith(".RecyclerView") || name.endsWith(".NestedScrollView")) return true;
        }
        return false;
    }

    private static void setBottomPadding(View view, int value) {
        if (view.getPaddingBottom() == value) return;
        view.setPadding(view.getPaddingLeft(), view.getPaddingTop(),
                view.getPaddingRight(), value);
    }
}
